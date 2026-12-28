# 인증·권한·로그 규칙

`CLAUDE.md` "인증 / 권한"·"로그"의 상세다. 로그인·토큰·권한·개인정보·`SecurityConfig`·로그를 다룰 때 읽는다. 기능별 동작은 `docs/auth.md`·`docs/user.md`에 있다.

## 인증 / 권한
- Access Token: JWT(subject=회원 id, claims: `userId`, `tokenVersion`), `Authorization: Bearer` 헤더로 전달한다. **인증 주체는 `userId` 클레임으로 조회한다**(`loadUserByAccessToken`). JWT 필터는 요청마다 회원을 DB에서 읽어 `tokenVersion`을 비교하고, 다르면 인증하지 않는다. 이메일은 바뀔 수 있으므로 인증 조회에 쓰지 않고(로그인만 예외) 토큰에도 넣지 않는다(누구나 디코드할 수 있다). 권한 부여·회수도 다음 요청부터 반영된다.
- 세션 무효화는 `User.tokenVersion` 증가로 한다(비밀번호 변경·재설정, 관리자 권한 회수, 탈퇴, 모든 기기 로그아웃, Refresh 재사용 탐지). `User`는 `@Version`(낙관적 락)을 가지며, 동시 수정 충돌(MariaDB 1020 포함)은 409(`1003`)로 응답한다.
- Refresh Token 일괄 삭제는 **커밋 후**에만 한다: 등록은 `SessionRevocationService.deleteRefreshTokensAfterCommit` 하나만 쓴다(롤백 시 세션이 끊기지 않게). Refresh 로테이션·재사용 탐지의 상세는 `docs/auth.md`.
- 계정 존재를 드러내지 않는다: 로그인 실패·비밀번호 재설정·인증 메일 재발송은 가입 여부와 관계없이 같은 응답이고, 메일은 `@Async`로 보낸다(응답 시간으로도 드러나지 않게). 일회용 토큰·Refresh Token은 해시만 저장한다(`docs/auth.md`). 예외: 회원가입의 중복 응답(`u008`·`u012`)은 가입 폼에 필요해 그 값의 존재를 드러내며, 가입 횟수 제한으로 대량 조회를 막고 감수한다(`docs/user.md`).
- 비밀번호는 8~64자 + UTF-8 72바이트 이하(bcrypt 한계)로 검증한다(값은 `PasswordPolicy` 한 곳). 비밀번호·계정(로그인에 쓰는 이메일) 변경과 탈퇴는 **호출자의 현재 비밀번호**를 확인한다(관리자가 타인을 대상으로 할 때는 관리자 자신의 비밀번호).
- 로그인은 이메일로 한다. 별도 로그인 아이디(username)는 없다(2026-12-26 제거, `V14__drop_username.sql`). 닉네임은 `User.NICKNAME_PATTERN`(한글·영문·숫자 2~20자, 유니크 `uk_user_nickname`)으로 검증한다. 로그인 요청(`LoginRequest`)에는 형식 검증을 걸지 않고 길이 상한만 둔다.
- 공개 응답(`AuthorResponse`)에는 이메일이 아니라 닉네임만 담고, 탈퇴 회원은 "탈퇴한 회원"(`User.WITHDRAWN_DISPLAY_NAME`)으로 바꾼다(이 규칙은 `AuthorResponse` 한 곳에 둔다).
- 로그인 사용자는 `SecurityUtil.getLoginUserId()`로 얻는다.
- 수정·삭제는 반드시 본인(또는 ADMIN)인지 확인한다: `SecurityUtil.isOwnerOrAdmin(ownerId)`(예: `post.getUser().getId()`), 본인만 허용할 때는 `SecurityUtil.isCurrentUser(id)`. 요청 DTO에 roles·userId 등 권한 관련 필드를 넣지 않는다(본인 정보 수정 DTO로 권한을 올리는 mass assignment 방지). 예외: ADMIN 전용 역할 변경 요청 `UserRoleUpdate.role`(대상 회원의 역할 지정이 목적이고, 권한·자기 변경 금지는 서버가 확인한다).
- 엔드포인트를 추가하거나 바꾸면 `SecurityConfig`의 matcher(HTTP 메서드별)도 함께 맞춘다. **`/api/v1/auth/**`는 통째로 공개(`permitAll`)** 이므로, 그 아래에 로그인이 필요한 엔드포인트를 추가하면 공개 matcher보다 앞에 `authenticated()` matcher를 따로 둔다(예: `logout-all`). 안 두면 인증 없이 열린다.
- Actuator는 `EndpointRequest`로 `health`·`info`·`metrics`의 GET만 `permitAll`한다. 이 matcher는 관리 포트가 앱 포트와 다를 때 관리 포트 요청에만 맞으므로, 관리 포트를 앱 포트와 같게 두지 않는다(prod는 `ProdEnvironmentValidator`가 막는다). 노출 엔드포인트를 늘릴 때는 공개해도 되는지 먼저 판단한다(`env`·`heapdump` 등 금지).
- API 문서(springdoc, `OpenApiConfig`): 전역 Bearer JWT가 기본이고, 공개 API는 `@SecurityRequirements`(빈 값)로 뺀다. 엔드포인트를 추가하면 `@Operation(summary)`를 붙이고 공개 여부를 `SecurityConfig`와 맞춘다. 문서 경로(`OpenApiConfig.DOC_PATHS`)는 GET만 공개, prod는 `SPRINGDOC_ENABLED`(기본 false)로 끈다.
- JWT 설정은 `app.jwt.*`(`secret`=`${JWT_SECRET}`, `access-ttl`, `refresh-ttl`, `refresh-absolute-max`, `refresh-reuse-grace`) 하나의 접두사로 두고 `JwtProperties`(`@ConfigurationProperties`)로만 읽는다.
- `AuthConstants`에는 auth의 여러 클래스가 함께 쓰는 값만 둔다. 한 클래스만 쓰는 값(Redis 키, JWT 클레임 이름, 쿠키 경로 등)은 그 클래스의 `private static final`로 둔다.
- 컨트롤러와 `SecurityConfig`의 주소는 모든 도메인이 문자열로 그대로 적는다(상수로 조립하지 않는다). 둘이 맞는지는 `EndpointAccessDbTest`가 확인한다.

## 로그
- 로그는 `@Slf4j`로 남긴다(`System.out` 금지).
- 로그 줄에는 요청 추적 ID(MDC `traceId`)가 찍힌다(`logging.pattern.correlation`). 비동기 작업은 `MdcTaskDecorator`(Boot 실행기·스케줄러에 자동 적용)로 ID가 이어지므로, 실행기를 직접 만들면 이 데코레이터를 붙인다.
- 오류 로그에 요청 본문·사용자 입력을 남기지 않는다. 깨진 JSON은 고정 문구 + 원인 예외 클래스명만, DB 제약 위반은 제약 이름·SQL 오류 코드만 남긴다. 입력값이 그대로 찍히는 `org.hibernate.orm.jdbc.error` 로거는 끄고(`OFF`), `spring.mvc.log-resolved-exception=false`로 "Resolved [예외 메시지]" 로그도 끈다.
- 메일 주소·토큰·비밀번호·관리자 설정값은 로그와 예외 메시지에 넣지 않는다(id만). 감사 로그도 이메일 대신 id를 쓴다. 비밀값을 담는 `@ConfigurationProperties`에는 Lombok `@ToString`·`@Data`와 `@Validated`를 쓰지 않는다(바인딩·검증 실패 메시지와 toString으로 값이 출력된다, 예: `AdminAccountProperties`).

