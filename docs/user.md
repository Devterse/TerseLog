# 회원(user) 동작 명세

규칙의 원본은 `CLAUDE.md`와 `docs/rules/`다. 이 문서는 회원 기능의 상세 동작(가입 제한, 미인증 회원 정리, 탈퇴, 역할, 관리자 부트스트랩)을 적는다.
user를 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다. 자격 증명(비밀번호·계정 변경)은 `docs/auth.md`에 있다.

## 회원가입 횟수 제한
- `UserJoinRateLimiter`(user, `common.ratelimit.RateLimiter` 래퍼)가 IP별 고정 창(`app.user.join-rate-limit`·`join-rate-window`, 기본 1시간 5번)으로 센다.
- 하루 한도(`app.user.join-daily-limit`, 기본 24시간 10번, 키 `rate:user:join:day:ip:{ip}`)도 함께 센다. 가입마다 인증 메일이 나가므로, 한 사람이 가입만 반복해 메일 서비스의 하루 한도(Resend 무료 100통)를 다 쓰는 것을 막는다. 한계: 같은 공인 IP를 쓰는 사람들(회사·학교·일부 이동통신망)은 한도를 나눠 쓴다. 붐비면 `.env.prod`의 `APP_USER_JOIN_DAILY_LIMIT`으로 늘린다.
- 서비스가 중복 확인 **전에, 트랜잭션 밖에서** `check(clientIp)`를 부른다(중복 확인으로 이메일 대량 조회 방지, Redis 장애 때 DB 연결을 쥔 채 기다리지 않게). 비밀번호 bcrypt 해시도 트랜잭션 밖에서 만들고, 중복 확인·저장·`UserJoinedEvent` 발행만 `TransactionOperations`로 감싼다(인증 메일 리스너는 이 트랜잭션 안에서 실행된다, `MANDATORY`).
- 초과 429(`u017`), Redis 오류 시 허용(fail-open).
- 소셜 로그인 가입(`joinWithVerifiedEmail`)도 같은 한도로 세고 같은 중복·사칭 닉네임 검사를 거친다. 제공자가 확인한 이메일이라 인증된 상태로 저장하고 인증 메일은 보내지 않는다(`docs/auth.md` "소셜 로그인").
- 한계(계정 존재 노출): 가입의 중복 응답 409(`u008`, 이메일)와 `u012`(닉네임)는 그 값의 가입 여부를 드러낸다(가입 폼이 중복을 알려 줘야 하므로). 가입 횟수 제한으로 대량 조회를 막고 감수한다. 로그인·비밀번호 재설정·인증 메일 재발송은 가입 여부와 관계없이 같은 응답이다(`docs/auth.md`).

## 운영자 사칭 닉네임 차단
- `관리자`·`운영자`·`운영진`·`운영팀`·`어드민`·`admin`·`terselog`(영문은 대소문자 무시)가 들어간 닉네임은 가입과 닉네임 수정에서 400(`u018`)으로 막는다(`User.isReservedNickname`). 앞뒤에 다른 글자를 붙여도 막고, `badminton`처럼 `adminton`이 되는 단어는 허용한다.
- 관리자 회원은 쓸 수 있다. 첫 관리자 부트스트랩(`ADMIN_NICKNAME`)도 막지 않는다. 관리자 권한을 회수해도 이미 쓰던 닉네임은 자동으로 바뀌지 않는다.
- 한계: `adm1n`처럼 모양만 비슷하게 바꾼 이름은 막지 못한다. 규칙을 넓혀도 기존 회원에게 소급하지 않는다.

## 미인증 회원 정리
- `UnverifiedUserCleaner`가 매일(`app.user.unverified-cleanup-cron`, 기본 UTC 19:30) 가입 뒤 `app.user.unverified-retention`(기본 7일)이 지나도록 이메일을 인증하지 않은 회원을 지운다. 남의 이메일·없는 이메일로 가입해 그 이메일·닉네임을 계속 선점하는 것을 막는다.
- 대상: `email_verified = false`, `deleted = false`, `create_at < 지금 - 보존 기간`, **`version = 0`**(가입 INSERT 뒤 한 번도 UPDATE되지 않음). 인증한 적 있는 회원이 이메일을 바꿔 미인증이 된 경우(글·댓글이 있을 수 있음)는 인증·이메일 변경 UPDATE로 version이 0보다 커서 빠진다(`UnverifiedUserCleanerDbTest`). 관리자가 역할을 바꾼 미인증 회원도 빠진다(안전한 쪽).
- 탈퇴(익명화) 대신 행을 지운다: 미인증 회원은 로그인할 수 없어 글·댓글·이미지·Refresh Token이 없다. 예상하지 못한 FK가 있으면 삭제가 실패하고 로그(warn)만 남긴다.
- 회원마다 따로 트랜잭션에서 다시 읽어 조건을 확인하고 엔티티로 지운다(`user_roles` 함께 삭제). 엔티티 삭제는 `WHERE id = ? AND version = ?`라 확인과 삭제 사이에 인증되면 낙관적 락 충돌로 지우지 않는다. 한 회원의 실패는 건너뛰고 다음 실행에서 다시 확인한다.
- 보존 기간은 인증 토큰 유효 시간(`app.email-verification.token-ttl`, 24h)보다 길게 둔다(재발송으로 인증할 여유).
- 한계: 대상 조회는 인덱스 없이 `tb_user`를 id 순으로 훑는다(야간 1회·회원 수 규모 전제). 지운 회원의 재발송 횟수 제한 키는 TTL로 사라진다.

## 회원 목록
- `GET /api/v1/users`는 ADMIN 전용이고 `PagingDto`로 페이징(id 오름차순, 탈퇴 회원 제외)한다.

## 탈퇴
- `DELETE /api/v1/users/{id}`, 본인 또는 ADMIN, 본문 `UserWithdraw`(`currentPassword`). 엔드포인트는 auth의 `CredentialController`에 있고, `CredentialService.withdraw`가 권한(403 `a013`) → **요청한 사람의 현재 비밀번호** 확인(관리자의 타인 탈퇴는 관리자 자신의 비밀번호, 시도 키·한도는 비밀번호·계정 변경과 공용, 틀리면 400 `u009`, 넘으면 429 `u013`, `docs/auth.md`) 뒤 `UserService.deleteUser`를 부른다. 비밀번호 확인에 실패하면 상태 변화·이벤트가 없다.
- `deleteUser`는 트랜잭션 밖에서 불려 자기 READ_COMMITTED 트랜잭션을 시작한다(아래 락 규칙. `withdraw`에는 `@Transactional`을 두지 않는다 — 바깥 트랜잭션에 합류하면 격리 수준이 바뀌고, 비밀번호 확인에서 먼저 올린 호출자 엔티티를 락 조회가 그대로 돌려준다).
- 행을 지우지 않고 `User.withdraw()`로 익명화한다(이메일·닉네임 → `deleted-{id}`, 비밀번호 비움, deleted=true, tokenVersion 증가). 공개한 글과 댓글은 남는다.
- user는 `UserWithdrawnEvent`만 발행하고, 같은 트랜잭션의 동기 `@EventListener`가 정리한다: auth의 `SessionRevocationService.onUserWithdrawn`(Refresh Token 커밋 후 일괄 삭제), `OAuthService.onUserWithdrawn`(구글·GitHub 연결 삭제), post의 `PostDraftService.onUserWithdrawn`(임시저장 삭제)·`PostService.onUserWithdrawn`(나만 보기 글과 그 댓글 삭제), schedule의 `ScheduleService.onUserWithdrawn`(일정 삭제)·`NotificationService.onUserWithdrawn`(알림과 알림 설정 삭제).
- 비밀번호가 없는 회원(소셜 로그인 가입)은 이 API에서 400(`u019`)이고, 구글·GitHub로 확인받아 탈퇴한다(`docs/auth.md` "소셜 로그인"). `deleteUser`는 같다.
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
- 감사 로그 `회원 권한 변경: actorId, targetId, 이전 -> 새 역할`은 flush 뒤에 남기고 이메일은 넣지 않는다.

## 관리자 감소 작업의 락 규칙
- 관리자 수를 줄일 수 있는 작업(역할 변경, 탈퇴)은 `@Transactional(isolation = READ_COMMITTED)`로 실행한다.
- 처음에 `UserService.lockAdminsAnd`로 **활성 관리자 전체 + 관련 회원(대상·호출자)을 id 오름차순 한 문장**(`UserRepository.findAllByIdForUpdate`, QueryDSL `setLockMode`, `SELECT ... FOR UPDATE`)으로 잠근 뒤, 잠근 행의 DB 값으로 판단한다(호출자가 여전히 활성 관리자인지, 변경 후 활성 관리자가 1명 이상인지).
- 관리자 id는 락 전에 id만 읽는다(엔티티를 먼저 올리면 락 조회가 락 전 상태의 인스턴스를 돌려준다).
- READ_COMMITTED가 필요한 이유: MariaDB 기본 REPEATABLE READ는 첫 SELECT의 스냅샷을 계속 써서 락을 기다린 뒤 읽는 roles가 다른 트랜잭션의 커밋을 못 본다.
- 새로 관리자 수에 영향을 주는 작업도 같은 경로를 쓴다(락 순서가 달라지면 데드락). 남는 드문 1213은 409(`1003`)다.

## 첫 관리자 부트스트랩
- `user.bootstrap.AdminAccountInitializer`, `app.admin.*` = `ADMIN_EMAIL/NICKNAME/PASSWORD`.
- 활성 관리자가 있으면 만들지 않는다(값이 있으면 무시하고 제거 권장 로그). 관리자가 없고 값이 모두 없으면 warn 후 기동한다(로컬·운영 모두).
- 값 일부만 있음·회원가입 규칙(`UserJoin`을 `jakarta.validation.Validator`로 검증) 위반·같은 이메일·닉네임 회원 존재는 `app.admin.fail-on-invalid`(기본 false = warn 후 건너뜀, prod true = 기동 실패)로 처리한다. 기존 회원을 관리자로 올리지 않는다.
- 여러 인스턴스 동시 기동의 유니크 충돌은 트랜잭션 밖에서 잡아 관리자가 생겼으면 넘어간다.
- 로그·예외에는 환경변수 이름과 새 관리자 id만 남긴다(`AdminAccountProperties`에 `@Validated`·Lombok `@ToString`/`@Data` 금지: 입력값이 출력된다).
- 관리자를 만든 뒤에는 `ADMIN_PASSWORD`를 환경에서 제거한다.
