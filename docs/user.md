# 회원(user) 동작 명세

규칙의 원본은 `CLAUDE.md`다. 이 문서는 회원 기능의 상세 동작(가입 제한, 탈퇴, 역할, 관리자 부트스트랩)을 적는다.
user를 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다. 자격 증명(비밀번호·계정 변경)은 `docs/auth.md`에 있다.

## 회원가입 횟수 제한
- `UserJoinRateLimiter`(user, `common.ratelimit.RateLimiter` 래퍼)가 IP별 고정 창(`app.user.join-rate-limit`·`join-rate-window`, 기본 1시간 5번)으로 센다.
- 서비스가 중복 확인 **전에, 트랜잭션 밖에서** `check(clientIp)`를 부른다(중복 확인으로 아이디·이메일 대량 조회 방지, Redis 장애 때 DB 연결을 쥔 채 기다리지 않게). 비밀번호 bcrypt 해시도 트랜잭션 밖에서 만들고, 중복 확인·저장·`UserJoinedEvent` 발행만 `TransactionOperations`로 감싼다(인증 메일 리스너는 이 트랜잭션 안에서 실행된다, `MANDATORY`).
- 초과 429(`u017`), Redis 오류 시 허용(fail-open).
- 한계(계정 존재 노출): 가입의 중복 응답 409(`u008`, 아이디·이메일)와 `u012`(닉네임)는 그 값의 가입 여부를 드러낸다(가입 폼이 중복을 알려 줘야 하므로). 가입 횟수 제한으로 대량 조회를 막고 감수한다. 로그인·비밀번호 재설정·인증 메일 재발송은 가입 여부와 관계없이 같은 응답이다(`docs/auth.md`).

## 회원 목록
- `GET /api/v1/users`는 ADMIN 전용이고 `PagingDto`로 페이징(id 오름차순, 탈퇴 회원 제외)한다.

## 탈퇴
- `DELETE /api/v1/users/{id}`, 본인 또는 ADMIN, 본문 `UserWithdraw`(`currentPassword`). 엔드포인트는 auth의 `CredentialController`에 있고, `CredentialService.withdraw`가 권한(403 `a013`) → **요청한 사람의 현재 비밀번호** 확인(관리자의 타인 탈퇴는 관리자 자신의 비밀번호, 시도 키·한도는 비밀번호·계정 변경과 공용, 틀리면 400 `u009`, 넘으면 429 `u013`, `docs/auth.md`) 뒤 `UserService.deleteUser`를 부른다. 비밀번호 확인에 실패하면 상태 변화·이벤트가 없다.
- `deleteUser`는 트랜잭션 밖에서 불려 자기 READ_COMMITTED 트랜잭션을 시작한다(아래 락 규칙. `withdraw`에는 `@Transactional`을 두지 않는다 — 바깥 트랜잭션에 합류하면 격리 수준이 바뀌고, 비밀번호 확인에서 먼저 올린 호출자 엔티티를 락 조회가 그대로 돌려준다).
- 행을 지우지 않고 `User.withdraw()`로 익명화한다(아이디·이메일·닉네임 → `deleted-{id}`, 비밀번호 비움, deleted=true, tokenVersion 증가). 글·댓글은 남는다.
- user는 `UserWithdrawnEvent`만 발행하고, 같은 트랜잭션의 동기 `@EventListener`가 정리한다: auth의 `SessionRevocationService.onUserWithdrawn`(Refresh Token 커밋 후 일괄 삭제).
- 탈퇴 회원은 `CustomUserDetailsService`에서 없는 회원으로 처리하고, 회원 조회·수정은 `findByIdAndDeletedFalse`로 제외한다.
- 탈퇴로 활성 관리자가 0명이 되면 409(`u016`)로 거부한다(본인 탈퇴·관리자의 타인 탈퇴 모두, info 로그는 id만).
- 관리자의 타인 탈퇴는 락 뒤 호출자가 비관리자·탈퇴면 403(`a013`)이다(관리자 감소 작업의 락 규칙, 본인 탈퇴는 확인하지 않음).
- 확인 순서: 권한(403) → 현재 비밀번호(429 `u013` / 400 `u009`) → 락 뒤 호출자 재확인 → 대상 활성(404 `u003`) → 마지막 관리자(409 `u016`).

## 역할 모델
- 회원 역할은 `{USER}` 또는 `{ADMIN}` 하나다.
- 현재 역할은 `User.getRole()`(ADMIN이 있으면 ADMIN, 아니면 USER — 수동으로 넣은 `{USER, ADMIN}`·빈 집합도 처리), 바꿀 때는 `User.changeRole()`로 집합을 `{새 역할}`로 교체한다.
- 권한은 JWT 필터가 요청마다 DB에서 읽으므로 부여·회수 모두 다음 요청부터 반영된다.

## 역할 변경
- `PATCH /api/v1/users/{id}/role`, ADMIN, `UserRoleUpdate`.
- 자기 자신은 403(`u015`), 같은 역할이면 변경·이벤트·로그 없이 200(멱등), 대상 없음·탈퇴는 404(`u003`), 호출자가 락 뒤 DB상 비관리자·탈퇴면 403(`a013`).
- 회수(ADMIN → USER)는 엔티티 안에서 tokenVersion을 올리고 `UserAdminRevokedEvent`를 발행해 auth `SessionRevocationService.onUserAdminRevoked`가 Refresh Token을 커밋 후 일괄 삭제한다. 부여는 세션을 무효화하지 않는다.
- 감사 로그 `회원 권한 변경: actorId, targetId, 이전 -> 새 역할`은 flush 뒤에 남기고 아이디·이메일은 넣지 않는다.

## 관리자 감소 작업의 락 규칙
- 관리자 수를 줄일 수 있는 작업(역할 변경, 탈퇴)은 `@Transactional(isolation = READ_COMMITTED)`로 실행한다.
- 처음에 `UserService.lockAdminsAnd`로 **활성 관리자 전체 + 관련 회원(대상·호출자)을 id 오름차순 한 문장**(`UserRepository.findAllByIdForUpdate`, QueryDSL `setLockMode`, `SELECT ... FOR UPDATE`)으로 잠근 뒤, 잠근 행의 DB 값으로 판단한다(호출자가 여전히 활성 관리자인지, 변경 후 활성 관리자가 1명 이상인지).
- 관리자 id는 락 전에 id만 읽는다(엔티티를 먼저 올리면 락 조회가 락 전 상태의 인스턴스를 돌려준다).
- READ_COMMITTED가 필요한 이유: MariaDB 기본 REPEATABLE READ는 첫 SELECT의 스냅샷을 계속 써서 락을 기다린 뒤 읽는 roles가 다른 트랜잭션의 커밋을 못 본다.
- 새로 관리자 수에 영향을 주는 작업도 같은 경로를 쓴다(락 순서가 달라지면 데드락). 남는 드문 1213은 409(`1003`)다.

## 첫 관리자 부트스트랩
- `user.bootstrap.AdminAccountInitializer`, `app.admin.*` = `ADMIN_USERNAME/EMAIL/NICKNAME/PASSWORD`.
- 활성 관리자가 있으면 만들지 않는다(값이 있으면 무시하고 제거 권장 로그). 관리자가 없고 값이 모두 없으면 warn 후 기동한다(로컬·운영 모두).
- 값 일부만 있음·회원가입 규칙(`UserJoin`을 `jakarta.validation.Validator`로 검증) 위반·같은 아이디·이메일·닉네임 회원 존재는 `app.admin.fail-on-invalid`(기본 false = warn 후 건너뜀, prod true = 기동 실패)로 처리한다. 같은 아이디 회원을 관리자로 올리지 않는다.
- 여러 인스턴스 동시 기동의 유니크 충돌은 트랜잭션 밖에서 잡아 관리자가 생겼으면 넘어간다.
- 로그·예외에는 환경변수 이름과 새 관리자 id만 남긴다(`AdminAccountProperties`에 `@Validated`·Lombok `@ToString`/`@Data` 금지: 입력값이 출력된다).
- 관리자를 만든 뒤에는 `ADMIN_PASSWORD`를 환경에서 제거한다.
