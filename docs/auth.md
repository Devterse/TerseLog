# 인증(auth) 동작 명세

규칙의 원본은 `CLAUDE.md`와 `docs/rules/`다. 이 문서는 auth 기능의 상세 동작(키 형식, 순서, 응답 코드, 한계)을 적는다.
auth를 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다.

## Access Token
- `JwtUtil.parseAccessToken`은 서명·만료 검증 뒤 `exp`·`userId`·`tokenVersion` 클레임이 하나라도 없으면 거부한다(`MalformedJwtException` → JWT 필터가 인증 없이 통과 → 보호 API는 401). jjwt는 `exp`가 있을 때만 만료를 검사하므로, 발급은 항상 `exp`를 넣지만 서명키가 샌 경우 만든 무기한 토큰이 통하지 않게 `exp` 누락도 막는다.
- 보호 API의 401은 이유(토큰 없음·만료·위조·`tokenVersion` 불일치)와 관계없이 `a009`다(JWT 필터는 실패한 토큰을 인증 없이 통과시키고, 인증을 요구하는 matcher에서 `SecurityErrorHandler`가 응답한다). `a012`(`SecurityCode.UNAUTHORIZED_ACCESS`)는 서비스의 `SecurityUtil.getLoginUserId()` 방어용이라 matcher가 인증을 요구하는 경로에서는 나가지 않는다.
- 클라이언트 흐름: 보호 API가 401(`a009`, `a012`도 같게 처리)이면 `POST /api/v1/auth/refresh`를 **한 번만** 호출해 새 Access Token으로 원래 요청을 다시 보낸다. `/refresh`가 401(`a007`·`a015`)이면 재시도하지 않고 로그인 화면으로 보낸다(갱신 후 재시도한 요청이 또 401이어도 다시 갱신하지 않는다, 무한 반복 방지).

## Refresh Token
- `RefreshTokenRepository.issue`가 256비트 토큰(Base64URL 43자, `TokenHashUtil.newToken`)을 만들어 원문은 쿠키로만 보내고, Redis에는 **SHA-256 해시(hex)만** 키로 쓴다(Redis가 유출돼도 Refresh 쿠키를 만들 수 없게). `refresh:{SHA-256(token) hex}` → `"{userId}:{tokenVersion}:{세션 시작 epoch초}"`로 저장하고(세션 시작은 최초 로그인 시각, 로테이션해도 유지), 회원별 Set `refresh:user:{id}`에도 해시를 넣는다(일괄 삭제·만료 멤버 정리는 멤버를 다시 해시하지 않고 그대로 키로 쓴다). 배포 전 변경이라 원문 키(옛 UUID 토큰)와의 호환은 두지 않는다(옛 쿠키는 401 `a007`·쿠키 삭제 후 재로그인, 옛 키는 TTL로 사라진다).
- HttpOnly 쿠키(Path `/api/v1/auth`)로 전달하고, `/refresh` 때마다 GETDEL로 로테이션하며 저장된 버전과 현재 `tokenVersion`을 비교한다(다르거나 회원이 없으면 401).
- 로테이션 때 `refresh:used:{SHA-256(token) hex}` → `"{폐기 epochms}:{토큰 값}"`(토큰 값은 위 `refresh:` 키의 값 그대로, TTL은 Refresh TTL)를 남긴다.
  - 폐기된 토큰이 `app.jwt.refresh-reuse-grace`(10s) 뒤에 다시 오면 탈취로 보고 `SessionRevocationService.revokeAllSessionsOrDeleteRefresh`(tokenVersion 증가 → 기존 Access Token도 즉시 무효, 커밋 후 Refresh 일괄 삭제. 무효화 실패 시 Refresh만 바로 삭제) 후 401(a015).
  - grace 안이면 **새 토큰과 쿠키를 다시 발급한다**(200 `a008`). 갱신 응답이 오기 전에 새로고침하면 서버는 토큰을 바꿨는데 브라우저는 새 쿠키를 못 받아 옛 쿠키로 다시 오므로, 거부하면 로그인이 풀린다(왕복 300ms에서 실제 브라우저로 재현). 여러 탭의 동시 갱신도 모두 성공한다.
    - 회원·버전·절대 만료를 첫 갱신과 똑같이 검증하고, 세션 시작 시각도 유지한다. 폐기 시각은 바꾸지 않아 다시 발급해도 grace가 늘어나지 않는다.
    - 로그아웃한 세션이면 거부한다. 로그아웃(`RefreshTokenRepository.endSession`)이 `refresh:ended:{userId}:{세션 시작 epoch초}`(TTL은 grace)를 남기고, 재발급 전에 이를 확인한다. 응답을 못 받아 이미 폐기된 토큰으로 로그아웃해도 폐기 표시에서 세션을 찾아 남긴다. 비밀번호 변경·모든 기기 로그아웃·탈퇴는 버전 비교로 막힌다.
    - 거부하면 401(`a007`)이고 **쿠키는 지우지 않는다**(늦게 도착한 응답이 다른 요청의 새 쿠키를 지우지 않게).
    - 감수하는 점: 훔친 토큰을 폐기 후 10초 안에 쓰면 탈취로 잡지 못하고 새 토큰을 준다. 받지 못한 토큰은 Redis에 TTL까지 남지만 원문이 어디에도 없어 쓸 수 없다.
  - 폐기 표시(`refresh:used`)는 GETDEL과 **같은 Lua 실행 안에서** 남기고(`RefreshTokenRepository.rotateAndGetOwner`, 두 명령 사이나 검증 중에 같은 쿠키로 온 동시 요청도 grace로 판정되게), 이후 회원·버전·절대 만료 검증이나 발급에 실패하면 지운다(이미 무효인 토큰이 grace 뒤에 다시 와도 전 세션을 끊지 않게). 값 형식이 깨진 토큰은 401(a007)이고, 표시가 남아도 표시 값 역시 읽을 수 없어 재사용으로 판정하지 않는다. 표시를 남긴 뒤의 회원 Set SREM 실패는 warn만 남기고 로테이션을 계속한다(예외로 나가면 표시가 지워지지 않아 grace 뒤 재시도가 재사용으로 판정된다). 스크립트 호출 자체가 Redis 오류로 실패하면(실행됐는데 응답만 잃었을 수 있다) 표시를 지우고 요청은 실패시킨다(fail-closed). 로그아웃은 폐기 표시를 남기지 않고 GETDEL한다.
- `/refresh`가 401이면(grace 안 재사용을 거부한 경우 제외) Refresh 쿠키 삭제 Set-Cookie를 함께 보낸다.
- `app.jwt.refresh-absolute-max`(30d)가 지나면 401이고 새 토큰 TTL·쿠키 Max-Age는 절대 만료까지 남은 시간 이하로 줄인다.
- 비밀번호 변경·회원 삭제 시 `SessionRevocationService.deleteRefreshTokensAfterCommit`으로 일괄 무효화하되, **커밋 후**(`TransactionSynchronization.afterCommit`) 실행한다(롤백 시 세션이 끊기지 않게). 커밋 후 일괄 삭제 등록은 이 메서드 하나만 쓴다.
  - 한계(DB 연결 점유): `afterCommit`은 DB 연결을 놓기 **전에** 실행된다(Hibernate 연결 해제 모드 HOLD: 트랜잭션 시작 때 잡은 연결을 완료 처리 뒤에 돌려준다). 그래서 Redis가 응답하지 않으면 커밋 직후 이 호출 1회가 최대 `spring.data.redis.timeout`(`docs/environment.md` "Redis 접속 옵션") 동안 연결을 쥔다. 커밋 후 시도 기록 초기화(비밀번호 재설정 확인)도 같다. 둘 다 인증·일회용 토큰이 필요한 드문 요청이라 그대로 두고, 공개 경로(가입의 인증 메일 발급)만 실행기로 넘긴다(아래 "가입 이메일 인증").
- Refresh Token 저장 시 `refresh:user:{id}` Set에서 값 키가 사라진(만료된) 멤버를 정리한다. Set의 TTL은 Lua(SADD → PTTL → PEXPIRE)로 **늘릴 때만** 갱신한다(절대 만료가 가까운 세션이 갱신해도 다른 기기 토큰보다 Set이 먼저 사라지지 않게).
- 한계: `/refresh` 응답이 유실된 뒤 10초(grace) 넘게 지나 옛 쿠키로 갱신하면 재사용으로 판단해 모든 세션이 끊긴다(로테이션 재사용 탐지의 업계 공통 트레이드오프).

## 모든 기기 로그아웃
- `POST /api/v1/auth/logout-all`(로그인 필요): `AuthService.logoutAll`이 `SessionRevocationService.revokeAllSessions`(tokenVersion 증가 + 커밋 후 Refresh 일괄 삭제)를 부르고 이 기기의 Refresh 쿠키를 지운다(200 `a016`).
- `/api/v1/auth/**`는 공개라 `SecurityConfig`에서 이 경로만 먼저 `authenticated()`로 둔다.

## 비밀번호 재설정
- `PasswordResetController`·`PasswordResetService`, `/api/v1/auth/password-reset` 공개.
- 요청(`{email}`)은 가입 여부와 관계없이 같은 200(`a017`)이다(계정 존재 노출 방지). 트랜잭션 없이 실행한다(횟수 제한·토큰 저장을 DB 연결 없이, 회원 조회는 리포지토리 호출 한 번이고 엔티티의 기본 컬럼만 읽는다).
- 같은 IP·같은 이메일 요청을 `MailRequestRateLimiter`가 고정 창으로 센다(재발송과 공용, 키 `rate:pwreset:ip:{ip}`, `rate:pwreset:email:{이메일(앞뒤 공백 제거·소문자) SHA-256}`: 이메일을 Redis에 평문으로 남기지 않는다. `app.password-reset.ip-request-limit`·`email-request-limit`·`request-window`, 초과 429 `a020`).
- **하루 메일 한도**: 재설정·인증 메일 재발송·이메일 변경은 같은 IP의 하루 요청 수를 `MailRequestRateLimiter`가 합쳐서 센다(키 `rate:mail:day:ip:{ip}`, `app.mail.ip-daily-limit` 기본 24시간 20번, 초과 429: 재설정 `a020`, 재발송·이메일 변경 `a026`). 기능별 1시간 제한만으로는 하루 합계가 메일 서비스의 하루 한도(Resend 무료 100통)를 넘기 때문이다. 가입 여부·실제 발송 여부와 관계없이 센다. 가입은 user가 따로 센다(`docs/user.md`). 한계: 여러 IP로 나눈 요청은 막지 못한다.
- DB collation은 악센트 등을 무시하고 비교해 `víctim@…`으로도 `victim@…` 회원을 찾는다. 이메일별 한도를 글자만 바꿔 피하지 못하게, 찾은 회원의 이메일 해시가 입력의 해시(제한 키)와 같을 때만 메일을 보낸다(다르면 메일 없이 같은 200. 재발송도 같다).
- 활성 회원이면 `MailTokenRepository`(이메일 인증과 공용)가 256비트 토큰을 만들어 **SHA-256 해시만** Redis `pwreset:token:{hash}` → `"{userId}:{tokenVersion}:{발급 때 이메일(앞뒤 공백 제거·소문자) SHA-256}"`(TTL `token-ttl` 30m, 이메일 해시는 가입 이메일 인증 토큰과 같은 `TokenHashUtil.emailHash`)로 저장하고, `AuthMailer`가 `{link-base}?token=...` 메일을 **`@Async`로** 보낸다(동기로 보내면 응답 시간으로 가입 여부가 드러남, `AsyncConfig`). 메일 주소·토큰은 로그에 남기지 않는다.
- SMTP(`spring.mail.host`)·`link-base`·`app.mail.from`(이메일 인증과 공용) 중 하나라도 없으면 요청은 503(`a021`).
- Redis 장애: 횟수 제한은 허용(fail-open)되고, 토큰 저장(`issue`)이 Redis 접근 실패(`DataAccessException`)로 실패하면 메일을 보내지 않고 가입 여부와 관계없이 같은 200(`a017`)을 준다(warn 로그는 userId·예외 클래스명 + 스택, 이메일·토큰·키 없음). 그 밖의 예외는 전파한다. 한계: 장애 중에는 가입된 이메일만 Redis 연결 대기(`spring.data.redis.timeout`, `docs/environment.md` "Redis 접속 옵션")를 한 번 더 겪어 응답 시간 차이가 남을 수 있다(장애 동안만). `CLAUDE.md` "Redis 장애 정책" 참고.
- 확인(`/confirm`, `{token, newPassword}`)은 GETDEL(토큰 소비)과 새 비밀번호 bcrypt 해시를 트랜잭션 밖에서 먼저 하고 회원 확인·변경·커밋 후 작업 등록만 트랜잭션에서 한다. 토큰은 한 번만 쓰고, 회원이 없거나 탈퇴했거나 발급 때와 tokenVersion이 다르거나 **현재 이메일의 해시가 발급 때와 다르면** 400(`a018`, 이유를 구분하지 않는다).
  - 이메일 바인딩 이유: 계정 변경(이메일 변경)은 세션을 유지하려고 tokenVersion을 올리지 않으므로, tokenVersion만 보면 이메일을 바꾼 뒤에도 바꾸기 전 링크가 유효했다. 그러면 ① 재설정 요청 → 이메일을 남의 주소로 변경 → 옛 링크로 확인해 확인하지 않은 새 이메일이 인증되고(확인은 이메일 인증으로도 본다), ② 옛 메일함을 빼앗긴 회원이 이메일을 바꿔도 바꾸기 전 링크로 비밀번호를 바꿔 계정을 가져갈 수 있었다. 이메일 대소문자만 바꾼 경우는 같은 이메일로 본다.
  - 이메일 해시가 없는 옛 형식 값(`"{userId}:{tokenVersion}"`)은 깨진 값으로 보고 400(`a018`)이다(배포 전 변경이라 운영에 남은 토큰은 없다). 성공하면 비밀번호 변경과 같이 tokenVersion 증가 + 커밋 후 Refresh 일괄 삭제, 현재 비밀번호 확인 시도 기록(`pwchange:fail:user:{id}`)도 **커밋 후** 초기화한다(롤백되면 풀지 않음. Redis 접근 실패는 warn 로그(userId·예외 클래스명)만 남기고 재설정은 성공으로 끝나며, 잠금은 TTL로 풀린다).
- 확인에 성공하면 연결된 구글·GitHub도 모두 끊는다(`tb_social_account` 삭제, 같은 트랜잭션). 남이 이메일을 내 주소로 바꿔 둔 계정을 재설정으로 되찾아도 연결이 남으면 그 사람이 자기 소셜 계정으로 계속 들어올 수 있기 때문이다. 이메일 인증 여부는 보지 않는다(되찾기 전에 인증 메일의 링크를 먼저 눌렀을 수 있다). 본인의 소셜 계정은 이메일이 같으면 다음 로그인 때 다시 연결된다. 한계: 제공자의 이메일이 TerseLog와 다르면 다시 연결되지 않아 이메일과 새 비밀번호로 로그인한다.
- 한계(응답 시간): 메일은 비동기지만, 계정이 있을 때만 토큰 저장(Redis SET)과 회원 roles 조회(EAGER)를 동기로 해 응답 시간이 약 1ms 다를 수 있다(추정, IP·이메일 횟수 제한 때문에 반복 측정으로 구분하기 어렵다). 인증 메일 재발송도 같다(인증이 필요한 계정일 때만 토큰 저장). 횟수 제한으로 대량 조회를 막고 감수한다.
- 로컬은 docker compose의 Mailpit(`spring.mail.host=localhost:1025`, 기본 프로필), prod는 `SPRING_MAIL_*`·`APP_PASSWORD_RESET_LINK_BASE`(https)·`APP_MAIL_FROM`이며 SMTP를 주고 나머지가 없으면 `ProdEnvironmentValidator`가 기동을 막는다. prod SMTP는 인증 + STARTTLS 필수라 587 포트를 쓴다(운영은 Resend `smtp.resend.com:587`, 상세 `docs/environment.md` "운영 compose").

## 가입 이메일 인증
- `EmailVerificationService`·`EmailVerificationController`, `/api/v1/auth/email-verification` 공개, `app.email-verification.*`.
- `User.emailVerified`(V6, 기존 회원은 true로 채움)가 false면 로그인은 비밀번호 확인 **뒤에** 403(`a022`)이다(인증 여부로 계정 존재가 드러나지 않게, 시도 기록은 성공처럼 정리). 인증 여부는 비밀번호 비교에 쓴 같은 조회 결과(`CustomUserDetails.emailVerified`)로 판단하고 회원을 다시 조회하지 않는다(토큰 인증은 이 값을 보지 않는다).
- 가입은 미인증으로 저장하고 user가 `UserJoinedEvent`만 발행하면, auth가 같은 트랜잭션의 동기 리스너(`MANDATORY`)로 받아 **커밋 후**(`afterCommit`) 토큰 발급 + `@Async` 메일을 보낸다(롤백되면 안 보냄, 커밋 후 실패는 로그만).
  - 커밋 후 토큰 발급(Redis)은 **`applicationTaskExecutor`로 넘겨 비동기로** 한다. `afterCommit`은 DB 연결을 놓기 전에 실행되므로(위 "Refresh Token"의 한계), 직접 부르면 Redis 장애 때 공개 API인 가입이 타임아웃 동안 연결을 쥔다. 실행기가 거부하거나 발급이 실패해도 로그만 남기고 요청은 성공이다(회원은 재발송을 요청할 수 있다). 이메일 변경 뒤 발송도 같은 경로다.
  - 한계(실행기 공유): 이 실행기는 재설정·인증 메일의 `@Async`와 같은 `applicationTaskExecutor`(Boot 기본 설정: 동시 실행 스레드 8개, 대기열 상한 없음이라 그 이상은 늘지 않고 줄을 선다)다. Redis 장애 중에는 발급 작업마다 타임아웃(`spring.data.redis.timeout`, `docs/environment.md` "Redis 접속 옵션")씩 스레드를 잡아, 실행기가 1초에 약 8건(스레드 8개)만 처리한다. 장애가 길고 가입이 몰리면 대기열이 늘고 재설정 메일(`@Async`)이 그 뒤에 밀린다. 그래도 대기열 상한은 두지 않는다: 장애 중에는 가입 요청도 횟수 제한 확인에서 타임아웃을 기다리고 bcrypt·DB 저장을 거쳐 들어오는 속도가 Tomcat 스레드 수로 묶이고, 대기 작업은 userId·email만 담은 작은 람다이며, Redis가 돌아오면 작업이 ms 단위로 끝나 대기열이 금방 빈다(상한을 두면 거부될 때 `@Async` 메일 호출 쪽 처리를 따로 설계해야 한다).
- 토큰은 비밀번호 재설정과 같은 저장소(`MailTokenRepository`: 256비트, SHA-256 해시만 Redis `emailverify:token:{hash}` → 재설정과 같은 형식의 값(tokenVersion 자리는 0이고 확인하지 않는다), TTL `token-ttl` 24h, GETDEL 1회용)이고, 발급 뒤 이메일을 바꿨으면 400(`a025`).
- 재발송(`{email}`)은 가입·인증 여부와 관계없이 같은 200(`a023`), IP·이메일 고정 창 제한(429 `a026`, 키는 재설정과 같이 이메일 대신 해시 `rate:emailverify:email:{SHA-256}`), 메일 설정이 없으면 503(`a027`). 트랜잭션 없이 실행한다(비밀번호 재설정 요청과 같은 이유).
- 확인(`/confirm`)은 토큰 소비(GETDEL)를 트랜잭션 밖에서 먼저 하고(무효면 400 `a025`), 회원 확인·인증 처리만 트랜잭션에서 한다.
- 이메일 변경은 현재 비밀번호 확인 뒤, 트랜잭션 전에 하루 메일 한도를 센다(429 `a026`, 위 "비밀번호 재설정"의 하루 메일 한도).
- 이메일 변경(`User.changeAccount`가 대소문자 무시로 비교해 바뀌면 미인증으로 돌리고 true 반환)은 `onEmailChanged`로 새 주소에 커밋 후 메일을 보낸다(현재 세션 유지).
- 비밀번호 재설정 확인도 이메일 인증으로 본다(남이 내 이메일로 먼저 가입한 계정을 되찾는 경로).
- `required=false`면 가입·이메일 변경 즉시 인증 처리하고 메일을 보내지 않는다. 관리자 부트스트랩은 인증된 상태로 만든다.
- prod는 `required`(기본 true)면 SMTP·`APP_EMAIL_VERIFICATION_LINK_BASE`(https)·`APP_MAIL_FROM`이 없을 때 `ProdEnvironmentValidator`가 기동을 막는다.
- 미인증 계정은 가입 뒤 `app.user.unverified-retention`(기본 7일)이 지나면 user의 `UnverifiedUserCleaner`가 지운다(`docs/user.md` "미인증 회원 정리"). 그 전의 이메일 선점은 재설정으로 되찾는다.

## 소셜 로그인(구글·GitHub)
- `OAuthController`·`OAuthService`·`OAuthClient`, `/api/v1/auth/oauth`, 설정 `app.oauth.*`(`OAuthProperties`). 키(client-id·client-secret)와 `redirect-base`가 모두 있는 제공자만 켜진다. 꺼진 제공자는 `GET /providers` 목록에서 빠지고 나머지 요청은 503(`a036`)이며, 이메일 로그인은 영향이 없다.
- **흐름**: 프론트가 `POST /{provider}/start`로 받은 주소로 브라우저를 보낸다 → 제공자가 프론트의 `{redirect-base}/{provider}?code&state`로 돌려보낸다 → 프론트가 `POST /{provider}/login`에 `{code, state}`를 보낸다. 연결된 회원이면 이메일 로그인과 같은 토큰을 주고(`a000`), 처음이면 `signupToken`과 이메일을 준다(200 `a030`) → `POST /signup`(`{signupToken, nickname}`)이 회원을 만들고 로그인한다(201 `a031`).
- 제공자 통신은 `RestClient`로 직접 한다. `spring-security-oauth2-client`는 서버가 콜백을 받아 세션에 상태를 두는 구조라, 프론트가 콜백을 받는 STATELESS API와 맞지 않아 쓰지 않는다. 회원 정보는 방금 받은 access token으로 제공자에게 직접 물어보므로 ID 토큰을 쓰지 않고, access token은 저장하지 않는다.
- **state**(`OAuthStateRepository`): 256비트 값의 해시만 Redis `oauth:state:{SHA-256}` → `"{제공자}:{탈퇴를 요청한 회원 id, 로그인이면 0}:{PKCE verifier}"`(TTL `state-ttl` 10m, GETDEL 1회용)로 둔다. 원문은 주소와 `oauthState` 쿠키(HttpOnly·Secure·Strict, 경로 `/api/v1/auth/oauth`)로 준다.
  - 쿠키와 본문의 state가 다르면 400(`a032`, state는 소비하지 않음)이다. 공격자가 자기 코드가 담긴 주소를 남에게 열게 해 공격자 계정으로 로그인시키는 것을 막는다. 콜백 화면이 부르는 요청은 같은 사이트 요청이라 Strict 쿠키가 전달된다.
  - 탈퇴용 state로 로그인하거나 로그인용 state로 탈퇴할 수 없다. PKCE(S256)로 다른 요청에서 새어 나온 코드도 쓸 수 없다.
- **기존 회원 연결**: `tb_social_account`(제공자 + 제공자의 회원 번호 유니크)로 찾고, 없으면 이메일로 찾는다. **제공자와 TerseLog 양쪽에서 모두 확인된 이메일일 때만** 자동으로 연결한다.
  - 제공자가 확인하지 않은 이메일이면 400(`a033`). 구글은 `email_verified`, GitHub는 `/user/emails`의 대표(primary)이면서 `verified`인 주소만 쓴다.
  - TerseLog에서 인증하지 않은 회원이면 연결하지 않고 409(`a034`)다. 남이 이 이메일로 먼저 만들어 둔 계정이면, 연결한 뒤에도 그 사람이 자기 비밀번호로 들어올 수 있기 때문이다. 비밀번호 재설정으로 되찾으면(비밀번호가 바뀌고 인증되며 전에 연결된 소셜 계정은 끊김) 연결된다. 이 응답은 그 이메일의 주인에게만 보인다.
  - DB가 악센트를 무시하고 찾은 다른 주소의 회원이면 연결하지 않고 409(`u008`)다(`TokenHashUtil.isSameEmail`).
  - 연결은 회원 행을 잠그고 다시 확인한 뒤 저장한다(탈퇴와 겹치면 409 `1003`). 동시에 같은 계정을 연결·가입하면 유니크 제약으로 하나만 되고 나머지는 409(`1003`·`u008`)다.
  - 연결된 뒤에는 어느 쪽 이메일이 바뀌어도 회원 번호로 로그인한다. 바꾼 이메일을 인증하지 않은 회원은 이메일 로그인과 같이 403(`a022`)이다.
- **가입 토큰**(`JwtUtil.createSignupToken`, TTL `signup-token-ttl` 15m): 이메일을 Redis에 평문으로 남기지 않으려고 서명한 JWT에 담는다. `userId`가 없어 Access Token으로 쓸 수 없고, Access Token은 제공자 클레임이 없어 가입에 쓸 수 없다(400 `a035`). 닉네임 중복(409 `u012`)·사칭(400 `u018`)이면 같은 토큰으로 다시 시도한다. 나이 확인(만 14세)은 이메일 가입과 같이 프론트가 한다.
- **비밀번호 없는 회원**: 소셜로 가입하면 `password`가 빈 문자열이다(`User.hasPassword()`, `UserResponse.hasPassword`). 이메일 로그인은 더미 해시와 비교한 뒤 같은 401(`a001`)이고, 현재 비밀번호를 묻는 API는 시도로 세지 않고 400(`u019`)이다. 비밀번호 재설정 메일로 처음 비밀번호를 정할 수 있다(소셜 연결은 끊겼다가 다음 소셜 로그인 때 다시 연결된다).
- **탈퇴**: 비밀번호 대신 제공자에게 다시 확인받는다. `POST /{provider}/withdraw/start` → 제공자 화면 → `POST /{provider}/withdraw`(200 `u006`). 이 회원에게 연결된 계정이 아니면 403(`a038`)이다. 탈퇴하면 연결 행을 같은 트랜잭션에서 지운다(`OAuthService.onUserWithdrawn`). 같은 계정으로 다시 가입할 수 있다.
- 횟수 제한: 시작 요청을 IP별로 센다(`rate:oauth:ip:{ip}`, `ip-request-limit` 10분 30번, 429 `a037`). 가입은 회원가입과 같은 한도를 함께 쓴다(429 `u017`).
- 장애: 제공자가 응답하지 않거나(연결 2초·응답 3초), 오류·이상한 응답이면 503(`a036`)이다. 만료·재사용된 코드는 400(`a032`), 키가 틀린 것(`invalid_client` 등)은 503과 error 로그(오류 이름만)다. 제공자·Redis 호출은 모두 트랜잭션 밖에서 한다. Redis 장애면 시작과 로그인이 실패한다(state의 원본).
- 한계: 설정 화면에서 계정을 직접 연결하거나 연결을 푸는 기능은 없다. 비밀번호가 없는 관리자는 비밀번호를 정하기 전까지 다른 회원의 이메일 변경·탈퇴를 할 수 없다(`u019`).

## 로그인 잠금
- `AttemptLimitRepository`(비밀번호 변경 시도도 셈): 비밀번호 비교 **전에** Lua 스크립트로 INCR+PEXPIRE를 원자 실행해 시도를 센다(동시 요청 우회 방지).
- 키는 클라이언트 IP를 포함한다.
  - 있는 회원 `login:fail:user:{userId}:ip:{ip}`(DB collation이 같다고 보는 이메일 변형(대소문자 등)을 한 키로 모음), 없는 회원 `login:fail:email:{strip+소문자 이메일의 SHA-256}:ip:{ip}`(이메일을 Redis에 평문으로 남기지 않는다. 한도 `app.login.max-failures`). 남의 이메일로 틀려도 공격자 IP에서만 잠긴다.
  - 여러 이메일 대입은 IP 전체 키 `login:fail:ip:{ip}`(한도 `app.login.ip-max-failures`)로 막는다.
- 두 키 모두 비교 전에 세고(IP 먼저), 넘으면 429(`LOGIN_LOCKED`). 성공 시 회원 키는 초기화하고 IP 키는 이번 시도만 되돌린다(`undoIpAttempt`). 회원 키 잠금으로 비교 없이 거부한 시도도 IP 키에서 되돌린다.
- IP는 컨트롤러가 `getRemoteAddr()`로 넘기고, 키에 넣을 때 `common.web.ClientIp.normalize`로 정규화한다(앞뒤 공백 제거, 비면 `unknown`. 가입·재설정·인증 메일 재발송 횟수 제한도 같은 도구를 쓴다).
- 로그인 한 번의 회원 조회: 잠금 키용 id(`UserRepository.findIdByEmail`, id만) → 비밀번호 비교용 회원(`CustomUserDetailsService.loadUserByUsername`, roles 포함). 미인증 확인은 두 번째 결과를 쓴다. 한계(응답 시간): 없는 회원은 roles 조회가 없어 있는 회원만 쿼리가 한 번 더 나간다(1ms 미만 차이로 추정, 응답 시간은 bcrypt 비교가 지배적이고 두 경우 모두 비교한다).
- TTL(`app.login.lock-duration`)은 회원 키는 허용된 시도마다 다시 걸고(잠긴 뒤 시도는 늘리지 않음), IP 키는 **고정 창**(키가 처음 생길 때 또는 TTL이 없을 때만)이다. IP 키를 시도마다 연장하면 NAT 뒤 사용자들의 시도가 이어지는 동안 합계가 만료되지 않아 그 IP 전체가 잠긴다.
- 로그인은 이메일로 한다(별도 아이디 없음, 2026-12-26). 대소문자는 구분하지 않는다(DB collation). 로그인 요청(`LoginRequest`)은 이메일 앞뒤 공백을 지우고 길이 상한만 검증한다(형식이 틀려도 없는 회원과 같은 401).
- Redis 장애 시 로그인은 실패한다(fail-closed, `CLAUDE.md` "Redis 장애 정책").
- 한계: 여러 IP(IPv6 대역·봇넷)로 나눠 시도하는 분산 대입은 막지 못한다.

## 비밀번호 변경·계정 변경·탈퇴
- 비밀번호 변경(`PATCH /api/v1/users/{id}/password`, 본인만)과 계정 변경(`PATCH /api/v1/users/{id}/account`, 로그인에 쓰는 이메일, 본인 또는 ADMIN), 탈퇴(`DELETE /api/v1/users/{id}`, 본문 `currentPassword`, 본인 또는 ADMIN)는 auth의 `CredentialController`·`CredentialService`가 맡는다(자격 증명 관리, 응답 코드는 u004·u006·u008·u009·u010·u013 유지). 탈퇴는 비밀번호 확인 뒤 user의 `UserService.deleteUser`(락·마지막 관리자·이벤트)를 트랜잭션 밖에서 부른다(`docs/user.md` "탈퇴").
- 셋 다 **요청한 사람(호출자)의 현재 비밀번호**를 확인한다(탈취한 Access Token만으로 이메일을 바꿔 계정을 빼앗거나 계정을 영구 익명화하지 못하게. 관리자가 타인의 계정을 바꾸거나 탈퇴시킬 때는 관리자 자신의 비밀번호).
- 닉네임은 공개 프로필이라 user의 `PUT /api/v1/users/{id}`(`UserEdit`)에서 확인 없이 바꾼다. 계정 변경은 세션을 끊지 않는다(인증은 userId로 한다). 바꾼 뒤에는 새 이메일로만 로그인되고 인증 전에는 403(`a022`)이므로, 잘못 적었으면 로그인된 화면에서 다시 바꿔야 한다(로그아웃했으면 관리자가 같은 API로 바꿔 줘야 한다).
- 비밀번호 변경·계정 변경도 탈퇴와 같이 **현재 비밀번호 확인(시도 기록 Redis, bcrypt 비교)을 트랜잭션 밖에서** 끝내고 변경만 트랜잭션(`TransactionOperations`)에서 한다(Redis 장애·bcrypt 동안 DB 연결을 쥐지 않게). 새 비밀번호 bcrypt 해시도 밖에서 만든다. 트랜잭션 안에서 회원을 다시 읽어, 확인에 쓴 회원과 `@Version`이 다르면(그 사이 다른 변경이 있었으면) 409(`1003`)로 거부한다(확인한 비밀번호가 이미 바뀌었을 수 있다). 다시 읽을 때 탈퇴했으면 404(`u003`).
  - 확인 순서: 권한(403 `a013`) → 호출자 활성(404 `u003`) → 현재 비밀번호(429 `u013` / 400 `u009`) → (트랜잭션) 호출자 재확인(404 `u003` / 409 `1003`) → 계정 변경은 대상 활성(404 `u003`) → 중복(409 `u008`).
- 현재 비밀번호 확인은 로그인 잠금과 같은 Lua 방식·같은 한도로 센다(`pwchange:fail:user:{호출자 id}`, 비밀번호 변경·계정 변경·탈퇴 공용, 초과 시 429 `u013`).
- 한도를 처음 넘으면(`AttemptResult.LOCKED_NOW`) `SessionRevocationService.revokeAllSessionsOrDeleteRefresh`가 새 트랜잭션(REQUIRES_NEW)으로 tokenVersion을 올려 커밋하고 커밋 후 Refresh Token을 일괄 삭제한다(무효화 실패 시 Refresh만 바로 삭제, Refresh 재사용 탐지와 같은 메서드). 토큰 탈취자도 쫓겨나고, 본인은 재로그인 후 잠금이 풀리면 변경할 수 있다.
- `u013` 문구는 처음 넘은 경우(무효화)와 그 뒤 재시도·무효화 실패를 구분하지 않는 중립 문구다("로그아웃되었을 수 있음").

## JWT 필터 등록
- `JwtAuthenticationFilter`는 빈이 아니고 `SecurityConfig`가 `new`로 만들어 Security 체인(`addFilterBefore`)에만 넣는다(서블릿 자동 등록 대상 아님). `@Component`·`@Bean`으로 만들면 Boot가 서블릿 필터로도 자동 등록해 Security 체인 밖에서도 실행되므로 그렇게 하지 않는다.
