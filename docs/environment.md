# 실행 환경·설정 명세

규칙의 원본은 `CLAUDE.md`와 `docs/rules/`다. 이 문서는 로컬 설정, 프로필, DB 접속 옵션, Redis 접속 옵션, 프록시·CORS 설정, Actuator(관리 포트), 요청 추적 ID(traceId), 컨테이너 이미지, 운영 compose, 백업·복원, 이미지 배포(CD)의 상세를 적는다.
설정을 바꾸면 같은 변경에서 이 문서도 고친다.

## 로컬 설정(.env)
- 로컬 설정(DB 이름·계정·비밀번호, JWT secret)은 프로젝트 루트의 `.env`(git 제외, `.env.example`을 복사)에 둔다.
- `docker compose`(`docker-compose.yml`, MariaDB 11.4·Redis 7·Mailpit, `127.0.0.1`에만 바인딩)와 앱이 같은 파일을 읽는다.
- 앱은 `application.properties`의 `!prod` 문서에서만 `spring.config.import=optional:file:.env[.properties]`로 읽고(실행 위치 기준), `MARIADB_DATABASE/USER/PASSWORD`, `JWT_SECRET`을 참조한다. `.env` 대신 같은 이름의 환경변수를 줘도 된다(CI).
- `JWT_SECRET`이 없으면 기동 시 `Could not resolve placeholder 'JWT_SECRET'`으로 실패한다.
- `.env.example`의 JWT secret과 관리자 예시 비밀번호(`ADMIN_PASSWORD`)는 공개된 로컬 전용 값이라 prod에서 쓰면 `ProdEnvironmentValidator`가 기동을 막는다(`ADMIN_PASSWORD`는 선택 값이라 필수 목록에는 없다).
- `.env`의 `ADMIN_*`(선택)는 첫 관리자 부트스트랩에 쓴다(`docs/user.md`).
- 예전 방식의 `src/main/resources/local-secrets.properties`는 더 이상 읽지 않는다(남아 있어도 열거나 출력하지 않는다). 과거 커밋에는 옛 DB 비밀번호와 JWT secret이 남아 있다.

## 구글·GitHub 로그인
- 환경변수 `GOOGLE_CLIENT_ID`·`GOOGLE_CLIENT_SECRET`, `GITHUB_CLIENT_ID`·`GITHUB_CLIENT_SECRET`(모두 선택, 비우면 그 제공자가 꺼진다). 키 받는 방법은 `docs/deploy.md` "구글·GitHub 로그인 켜기", 동작은 `docs/auth.md` "소셜 로그인".
- 제공자에 등록할 콜백 주소는 `{app.oauth.redirect-base}/google`, `/github`이고 글자 하나까지 같아야 한다. 로컬 기본값은 `http://localhost:5173/oauth/callback`, prod는 `APP_OAUTH_REDIRECT_BASE`(`https://terselog.com/oauth/callback`)다.
- prod에서 ID와 SECRET 중 하나만 있거나, 키가 있는데 `APP_OAUTH_REDIRECT_BASE`가 https 주소가 아니면 `ProdEnvironmentValidator`가 기동을 막는다.
- 테스트는 키를 비워 덮어쓴다. 켜서 보는 테스트(`OAuthFlowDbTest`)는 `app.oauth.providers.*`의 주소를 가짜 제공자로 바꾼다.

## 프로필
- 기본 = 로컬 개발(p6spy).
- `prod` = p6spy 비활성, 접속 정보·비밀값은 환경변수(`SPRING_DATASOURCE_URL/USERNAME/PASSWORD`, `JWT_SECRET`, `SPRING_DATA_REDIS_HOST/PASSWORD`, 선택 `ADMIN_EMAIL/NICKNAME/PASSWORD`)로만 받고, 필수 값이 없으면 기동 시 바로 실패한다(`ProdEnvironmentValidator`).
- prod는 `app.admin.fail-on-invalid=true`라 관리자 설정이 잘못됐으면 기동하지 않는다.
- Redis 비밀번호는 비밀번호 없는 Redis를 고려해 선택 값이다. 운영 compose는 `REDIS_PASSWORD`를 필수로 받는다("운영 compose").
- 메일 관련 prod 환경변수는 `docs/auth.md`(비밀번호 재설정·가입 이메일 인증), 이미지 공개 주소·업로드 폴더는 `docs/image.md`에 있다.

## DB 접속 옵션
- `spring.datasource.hikari.data-source-properties.readOnlyPropagatesToServer=false`(공통, 모든 프로필): `@Transactional(readOnly = true)`에서 MariaDB Connector/J가 연결을 READ ONLY로 바꿨다 되돌리는 SET을 서버로 보내지 않는다. prod는 URL을 `SPRING_DATASOURCE_URL`로 통째로 받으므로 URL 옵션이 아니라 드라이버 속성으로 준다.
  - 이유: 기본값이면 readOnly 요청마다 SET 2번이 더해진다. 목록 1페이지 500건에서 SET(`Com_set_option`) 2000 → 1000(요청당 4 → 2), 처리량 1,641 → 1,990 req/s(+21%, VU 50, 3회 중앙값).
  - 대가: 서버 쪽 READ ONLY 강제가 사라져 readOnly 트랜잭션에서 실수로 쓰기 쿼리를 보내도 DB가 거부하지 않는다. Hibernate의 readOnly(플러시 안 함, 엔티티 변경 미반영)는 그대로다.
- `spring.datasource.hikari.connection-timeout=5000`·`validation-timeout=2000`(공통, 모든 프로필): DB 연결을 최대 5초 기다리고 500(`2000`)으로 답한다. 연결 확인 시간은 연결 대기보다 짧아야 한다(HikariCP 문서).
  - 이유: 기본값(30초)이면 DB가 꺼졌을 때 응답까지 30초가 걸려 프론트(15초)가 먼저 시간 초과로 끊고, 그동안 요청이 서버 스레드를 잡는다. 운영 compose로 확인한 최대 응답: DB 중지 30.0초 → 5.1초. DB를 다시 켜면 앱 재시작 없이 복구된다.
  - 대가: DB가 살아 있어도 풀(기본 10개)이 바빠 5초 넘게 차례를 기다린 요청은 500이 된다. 목록 200건 동시 요청에서는 실패 없이 최대 0.44초였다.
  - 이 값은 연결을 **얻는** 시간만 제한한다. 이미 연결을 쓰던 요청의 대기는 아래 `socketTimeout`이 제한한다. DB가 응답 없이 멈췄을 때(컨테이너 일시 정지) 새 요청은 5초가 아니라 약 6초(6.03~6.05초)에 500(`2000`)이 된다(연결 확인 2초 단위로 연결 대기를 넘긴다).
- `spring.datasource.hikari.data-source-properties.socketTimeout=10000`(공통, 모든 프로필): MariaDB Connector/J(3.5.11)가 응답을 10초 넘게 기다리면 읽기를 끊는다(기본 0 = 무제한). prod는 URL을 환경변수로 받으므로 드라이버 속성으로 준다. Flyway도 같은 데이터소스를 쓰므로 마이그레이션 문장에도 적용된다.
  - 이유: DB가 응답 없이 멈추면(프로세스 정지, 네트워크 단절) 그 순간 이미 연결을 쓰던 요청은 멈춘 시간 내내 기다리고, 그동안 요청 스레드와 DB 연결이 묶인다. 30초 일시 정지 재현에서 연결을 쓰던 요청이 32.3초 뒤에 응답했다(프론트는 15초만 기다린다). 이 설정에서는 10.1초(10.05~10.13초)에 500(`2000`, 공통 문구, 내부 정보 없음)으로 끝나고, Hikari가 그 연결을 버리며(`marked as broken because of SQLSTATE(08000)`), 정지가 풀리면 앱 재시작 없이 바로 복구된다. queryTimeout·`@Transactional(timeout)`은 서버 쪽 제한(`max_statement_time`)이라 서버가 멈추면 끊지 못한다(15초 정지 중 3초 제한이 16.8초에 끊김).
  - 대가: 10초 넘게 걸리는 단일 문장은 실패한다. 측정한 최장 정상 문장은 게시글 10만 건에서 고아 이미지 정리의 본문 LIKE 전체 검색 0.92초(콜드), 마이그레이션은 `ALTER TABLE tb_post FORCE`(전체 재작성) 1.45초라 여유가 있다. 재작성 기준 약 70만 건부터 10초에 닿는다(선형 추정). MariaDB DDL은 트랜잭션이 아니므로 중간에 끊긴 마이그레이션은 Flyway 이력 정리(repair)가 필요할 수 있다.
  - 고아 이미지 정리와 이미지 삭제 API의 사용 여부 확인(본문 LIKE 전체 검색)은 게시글 10만 건 0.92초라 약 110만 건부터 10초에 닿아 500이 된다(선형 추정).
  - 10초 넘는 마이그레이션을 배포할 때만 그 기동에서 제한을 끈다. 운영 URL은 `compose.prod.yml`에 고정돼 있어 `.env.prod`로는 바꿀 수 없으므로 임시 override 파일을 쓴다("프록시와 실제 IP"의 확인 절차와 같은 방식, 서버의 `deploy/`에서 실행):
    1. 임시 override 파일 `compose.long-migration.yml`을 만든다(저장소에 올리지 않는다). URL 옵션은 드라이버 속성보다 우선한다:
       ```yaml
       services:
         app:
           environment:
             SPRING_DATASOURCE_URL: jdbc:mariadb://mariadb:3306/${MARIADB_DATABASE:?}?socketTimeout=0
       ```
    2. "이미지 배포(CD)"대로 `TERSELOG_TAG`를 바꾸고 `pull app`한 뒤 `docker compose --env-file .env.prod -f compose.prod.yml -f compose.long-migration.yml up -d app`.
    3. 마이그레이션이 끝나 app이 healthy가 되면 `docker compose --env-file .env.prod -f compose.prod.yml up -d app`(override 없이 다시 만들어 제한을 되돌린다)으로 되돌리고 `compose.long-migration.yml`을 지운다. override를 남겨 두지 않는다(남기면 평소 요청도 무제한 대기로 돌아간다).
  - Flyway 잠금(`GET_LOCK(?,10)`)도 최대 10초라 다른 인스턴스가 잠금을 쥐고 있으면 기동이 실패할 수 있다. 운영은 앱 1개(옛 컨테이너를 멈춘 뒤 새로 띄움)라 경합이 없다.
  - 남는 한계: 이 값은 클라이언트만 끊는다. 서버에서 10초 넘게 도는 SELECT는 끝까지 실행된다(행 락 대기는 아래 5초 제한으로 막는다).
- `spring.datasource.hikari.data-source-properties.sessionVariables=innodb_lock_wait_timeout=5`(공통, 모든 프로필): 앱 연결의 행 락 대기를 5초로 둔다(서버 기본 50초). 연결을 만들 때 한 번만 SET하므로 요청당 DB 명령 수는 같다(게시판 목록 200건에서 `Com_set_option`·`Questions` 차이 동일).
  - 이유: 락 대기는 `socketTimeout`보다 짧아야 한다(락 대기 5초 < `socketTimeout` 10초 < 프론트 15초). 기본 50초로 두면 10초 넘는 락 대기가 409(`1003`) 대신 연결 끊김 500(`2000`)이 되고(다른 세션이 행을 20초 쥐었을 때 10.05초에 500), 서버에는 버려진 문장이 `LOCK WAIT`으로 남는다. 5초면 같은 상황이 5.16초에 409(`1003`, `sqlErrorCode=1205`)로 끝나고 버려진 트랜잭션이 없다.
  - 대가: 5초 넘는 락 경합은 409다(이전에는 50초까지 기다렸다). 평소 락 보유는 짧은 트랜잭션(밀리초)이라 5초 대기는 경합이 아니라 장애 신호다. 서버가 멈추면 락 타임아웃도 동작하지 않으므로 그때는 `socketTimeout`(약 10초, 500)이 끝낸다.
  - 남는 한계: 줄인 것은 행 락(`innodb_lock_wait_timeout`)뿐이다. 메타데이터 락 대기(`lock_wait_timeout`, DDL과 겹친 문장)는 서버 기본값 그대로이므로 10초를 넘으면 `socketTimeout`의 500이 된다.

## Redis 접속 옵션
- `spring.data.redis.timeout=1s`(읽기), `spring.data.redis.connect-timeout=1s`(연결, 기본은 Jedis 2s), `spring.data.redis.jedis.pool.max-active=32`·`max-idle=32`, `max-wait=200ms`(공통, 모든 프로필).
  - 이유: Redis가 응답하지 않으면 Redis를 쓰는 요청은 타임아웃까지 기다린다. 기본값(타임아웃 3s, 풀 8개, 풀 대기 무제한)에서는 풀 차례를 기다리는 시간까지 쌓여, 무응답 가짜 Redis에 게시글 조회 30건을 동시에 보내면 최대 12.85초가 걸렸다. 위 설정에서는 최대 1.75초다(설정 파일로 기동, 3회 중앙값). 모두 200(조회수만 안 올림).
  - 풀 크기: 풀을 8개로 둔 채 대기 상한(200ms)만 두면 평소 부하(VU 100, 조회마다 Redis 기록)에서도 풀이 바닥나 Redis 실패가 11건 났다(fail-open이라 HTTP는 200, 조회수만 빠짐). 32·64개는 0건이라 32로 둔다.
  - 타임아웃 값: 평소 Redis 지연은 최대 1ms(로컬 `redis-cli --latency-history`)다. 500ms로 줄여도 장애 중 최대 지연은 1.68초로 거의 같아, 일시 지연에 여유가 큰 1s를 쓴다.
  - 남는 한계(장애 중): Redis 호출 1번이 타임아웃 1번(약 1s)만큼 요청 스레드를 잡는다(빠른 실패가 아님). Jedis는 새 연결의 초기 명령(`CLIENT SETINFO`)이 시간 초과되면 그 자리에서 실패하므로 실제 명령은 보내지 않는다(Jedis·Spring 계층 재현으로 확인: 호출당 1.01~1.10s). 측정 최대 1.75s와의 차이(약 0.65s)는 원인 미확인이다.
  - Redis를 차례로 여러 번 부르는 허용(fail-open) 경로는 호출 수만큼 쌓인다. 예: 비밀번호 재설정 요청·인증 메일 재발송은 횟수 제한 2번 + 토큰 저장 1번이라 가입된 이메일이면 약 3s다(`docs/auth.md`).
  - 풀 대기 상한(200ms)은 새 실패 경로이기도 하다. 평소 순간 폭주로 풀 32개가 모두 쓰이면 조회수 같은 허용 경로는 조회수만 빠지지만, 실패해야 하는(fail-closed) 경로(로그인 잠금, Refresh, 업로드 한도)는 500이 된다. VU 100 측정에서는 0건이었다.

## 프록시와 실제 IP
- prod는 `server.request.header.forwarded.strategy=web-server`로 프록시(Caddy)의 X-Forwarded-For에서 실제 IP를 읽는다(Tomcat 기본 신뢰 대역은 사설망 CIDR — 앱 포트를 외부에 직접 노출하지 않는다).
  - Spring Boot 4.2에서 deprecated된 `server.forward-headers-strategy=native`의 새 이름이다. 옛 속성을 함께 설정하면 기동에 실패하므로 환경변수(`SERVER_FORWARD_HEADERS_STRATEGY`)로도 넣지 않는다.
- Caddy 설정은 `deploy/Caddyfile`이다("운영 compose"). `reverse_proxy` 기본 동작대로 클라이언트가 보낸 X-Forwarded-For·Proto를 버리고 새로 붙인다(로컬 확인: `X-Forwarded-For: 6.6.6.6`, `X-Forwarded-Proto: http`를 보내도 앱의 원격 주소는 Docker 호스트 주소, proto는 https). 모든 응답에 `X-Robots-Tag: noindex`를 붙여 글·이미지 주소를 검색에서 뺀다(되돌리는 방법은 프론트 `docs/deploy.md` "공유 미리보기와 검색").
- 한계(IPv6): 서버에서 IPv6로 들어온 요청은 Docker가 docker-proxy로 받으면 출발지가 게이트웨이 IP로 바뀔 수 있다(Docker 문서 기준, 미확인). IPv4는 iptables DNAT라 출발지가 유지된다. 배포 때 아래 방법으로 실제 IP를 확인하고, 안 맞으면 AAAA 레코드를 두지 않거나 Docker daemon의 `ip6tables`를 켜거나 Caddy만 `network_mode: host`로 둔다. 로컬 Docker Desktop은 IPv4도 출발지가 VM 주소(`192.168.65.1`)로 바뀌어 재현할 수 없다.
- 실제 IP 확인(배포 직후 한 번, 끝나면 되돌린다): 앱이 RemoteIpValve 처리 뒤 본 주소를 Tomcat 접근 로그 `%a`로 찍는다. Caddy(접속 출발지)와 앱(X-Forwarded-For 해석)을 한 번에 확인할 수 있어, Caddy 쪽만 보는 Caddy 접근 로그보다 이 방법을 쓴다.
  1. 서버의 `deploy/`에 임시 override 파일 `compose.ip-check.yml`을 만든다(저장소에 올리지 않는다):
     ```yaml
     services:
       app:
         environment:
           SERVER_TOMCAT_ACCESSLOG_ENABLED: "true"
           SERVER_TOMCAT_ACCESSLOG_DIRECTORY: /tmp
           SERVER_TOMCAT_ACCESSLOG_PATTERN: "%a %{X-Forwarded-Proto}i %m %U %H %s"
           SERVER_TOMCAT_ACCESSLOG_BUFFERED: "false"
           SERVER_TOMCAT_ACCESSLOG_REQUESTATTRIBUTESENABLED: "true"
     ```
     - 환경변수 이름은 Boot 규칙(점 → `_`, `-` 제거, 대문자)으로 `server.tomcat.accesslog.*`에 대응한다(`REQUESTATTRIBUTESENABLED` 바인딩은 Boot 4.2.1 Binder로 확인).
     - `REQUESTATTRIBUTESENABLED`가 필요한 이유: RemoteIpValve는 요청이 끝나면 원격 주소를 원래 값(Caddy 컨테이너 IP)으로 되돌리고, 접근 로그는 그 뒤에 찍히므로 이 옵션이 없으면 `%a`가 늘 Caddy IP다(로컬 확인). `BUFFERED=false`가 없으면 로그가 버퍼에 남아 파일이 비어 보인다.
  2. `docker compose --env-file .env.prod -f compose.prod.yml -f compose.ip-check.yml up -d app`(app만 다시 만든다. 재시작 동안 요청은 Caddy `lb_try_duration`으로 기다린다).
  3. 서버 밖(휴대폰 LTE 등, 자기 공인 IP를 아는 곳)에서 `curl https://<API_DOMAIN>/api/v1/boards`를 보내고(IPv6가 있으면 `curl -4`·`curl -6` 각각), `docker compose --env-file .env.prod -f compose.prod.yml exec app sh -c 'cat /tmp/access_log*'`로 `%a`가 그 공인 IP인지 본다. Docker 게이트웨이(172.x)나 Caddy IP면 실제 IP가 보존되지 않은 것이다(위 IPv6 한계의 대안 적용). `-H 'X-Forwarded-For: 6.6.6.6'`을 붙여도 `%a`가 바뀌지 않는지도 함께 본다.
  4. 되돌린다: `docker compose --env-file .env.prod -f compose.prod.yml up -d app`(override 없이 다시 만들면 환경변수와 컨테이너 안 `/tmp` 로그가 함께 사라진다), `compose.ip-check.yml`을 지운다.
  - 운영에 상시 켜지 않는 이유: 요청마다 한 줄씩 컨테이너 안 파일에 쌓이는데, 이 파일은 Docker 로그 회전(json-file)의 대상이 아니고 Tomcat은 날짜별로 파일만 바꿀 뿐 기본으로 지우지 않아(`max-days` 기본 무제한) 디스크를 계속 쓴다. 클라이언트 IP(개인정보)를 따로 오래 남기게 되는 것도 이유다.
- `api.`에 Cloudflare 프록시(주황 구름)를 켜면 Caddy의 `trusted_proxies`에 Cloudflare 대역을 넣고 `CF-Connecting-IP`(또는 Cloudflare가 붙인 X-Forwarded-For)를 실제 IP로 쓰도록 설정해야 한다. 안 하면 모든 요청이 Cloudflare IP로 보여 IP 기반 로그인 잠금·조회수 중복 방지가 잘못 동작한다.

## CORS 허용 Origin
- 설정값 `app.cors.allowed-origin-patterns`(쉼표 구분)로 관리한다. 기본 프로필은 `localhost`/`127.0.0.1`, prod는 환경변수 `APP_CORS_ALLOWED_ORIGIN_PATTERNS`(비우면 브라우저 교차 출처 요청 불허, 모바일 앱은 Origin이 없어 무관).
- credentials를 허용하므로 넓은 와일드카드는 쓰지 않는다. prod는 호스트 와일드카드를 **맨 왼쪽 라벨에만** 허용하고, 그 오른쪽은 모두 와일드카드 없는 고정 라벨이 2개 이상이어야 한다. 어기면 기동 시 거부한다(`*`, `https://*`, `*:*`, `https://*.com`, `https://example.*`, `https://www.example.*`, `https://app.*.com` 거부, `https://*.example.com` 허용).

## Actuator(관리 포트)
- 모니터링(같은 서버의 TerseWatch)이 읽는 **내부 전용** 엔드포인트다. 공개 API가 아니므로 API 계약(springdoc)에 넣지 않는다.
- 포트·주소: `management.server.port=8081`, `management.server.address=127.0.0.1`(공통). 앱 포트(8080)와 다른 관리 포트에서만 열리고, 앱 포트에는 `/actuator`가 없다(앱 포트로 요청하면 매핑이 없어 다른 경로처럼 인증 필요 401). Caddy는 관리 포트를 프록시하지 않는다.
- 노출 엔드포인트: `health`, `info`, `metrics`(`management.endpoints.web.exposure.include`). `env`·`heapdump` 등은 비밀값·메모리가 드러나므로 열지 않는다(관리 포트에서도 401).
  - `health`: `show-details=always`로 구성 요소(`db`·`redis`·`diskSpace`·`ssl`·`ping`, liveness/readiness)별 상태를 준다. 하나라도 DOWN이면 503. 메일 health는 끈다(`management.health.mail.enabled=false`): 조회마다 SMTP에 연결해 모니터링 주기마다 SMTP 연결이 생기고, 비동기 부가 경로인 메일 장애가 앱 전체 DOWN으로 보이기 때문이다.
  - `info`: 빌드 정보(`build.group/artifact/name/version/time`, `build.gradle`의 `springBoot { buildInfo() }`). git 커밋 정보는 넣지 않았다(플러그인 필요).
  - `metrics`: `hikaricp.connections.*`, `jvm.memory.*`, `jvm.gc.*`, `jvm.threads.live`, `process.uptime`, `http.server.requests` 등. `http.server.requests`의 퍼센타일(`http.server.requests.percentile`)은 켜지 않았다(404).
- 보안: `SecurityConfig`가 Boot의 `EndpointRequest`로 위 세 엔드포인트의 GET만 `permitAll`한다. 관리 포트가 따로 있으면 `EndpointRequest`는 **관리 포트로 들어온 요청에만** 맞고 앱 포트 요청에는 맞지 않는다. 포트가 같아지면 앱 포트에서 metrics가 공개되므로 막는 장치를 둔다.
  - Boot는 `management.server.address`가 설정된 채 관리 포트가 앱 포트와 같으면 기동을 거부한다(빈 값도 설정으로 본다, 실제 jar로 확인).
  - prod는 `ProdEnvironmentValidator`가 관리 포트가 앱 포트와 같으면(관리 포트 설정이 없을 때 포함) 기동을 막는다(Boot의 `ManagementPortType` 판정, 음수 = Actuator HTTP 끔은 허용).
- prod(컨테이너): 컨테이너 안에서는 루프백으로 받으면 호스트에서 닿지 않으므로 `MANAGEMENT_SERVER_ADDRESS=0.0.0.0`으로 바꾸고, Docker Compose는 호스트의 `127.0.0.1`에만 publish한다(예: `127.0.0.1:8081:8081`). 관리 포트를 외부(`0.0.0.0`)에 publish하지 않는다. Docker의 publish는 ufw 같은 호스트 방화벽을 우회하므로 `127.0.0.1:` 접두사가 유일한 보호다(`"8081:8081"`로 쓰면 인증 없는 metrics·health 상세가 인터넷에 열린다). 컨테이너 안에서 `0.0.0.0`으로 열면 같은 Docker 네트워크의 다른 컨테이너(Caddy 등)도 `app:8081`에 닿으므로, health 상세(디스크 경로, Redis 버전)가 보이는 범위는 "같은 호스트와 그 Docker 네트워크"다.
- 컨테이너 healthcheck는 전체 `health`가 아니라 `/actuator/health/liveness`로 한다. 전체 `health`는 DB·Redis가 DOWN이면 503이라, healthcheck에 쓰면 autoheal·`depends_on: service_healthy`와 엮일 때 Redis 장애가 앱 재시작·기동 대기로 번지고 fail-open 기능까지 막는다. 전체 `health`는 모니터링(TerseWatch)이 읽는다. 포트를 바꾸려면 `MANAGEMENT_SERVER_PORT`.
- 로컬에서 앱을 여러 개 띄울 때: 관리 포트도 앱마다 다르게 준다(`--management.server.port=19081`, 필요 없으면 `-1`). 안 주면 모두 8081을 잡으려 해 두 번째 앱이 기동하지 못하고, `--server.port=8081`을 고르면 관리 포트와 같아져 Boot가 기동을 거부한다.
- 테스트: `@SpringBootTest(webEnvironment = RANDOM_PORT)`는 Boot가 관리 포트를 임의 포트(0)로 바꾸므로 고정 8081을 잡지 않는다(`SpringBootTestRandomPortContextCustomizer`). MOCK 환경은 관리 서버를 띄우지 않는다.
- TerseWatch는 `http://127.0.0.1:8081/actuator/health`와 `http://127.0.0.1:8081/actuator`를 읽는다. 나머지 연결은 "모니터링(TerseWatch)".

## 요청 추적 ID(traceId)
- 목적: 사용자가 오류 화면의 ID를 알려 주면 그 요청의 로그를 바로 찾는다. 분산 추적(Micrometer Tracing·OpenTelemetry)은 쓰지 않는다(호출할 다른 서비스가 없고, 서블릿 필터 + MDC면 의존성 추가가 없다).
- 생성: `common.trace.TraceIdFilter`가 요청마다 **서버에서 새로** 만든다. 32자 소문자 hex(`ThreadLocalRandom` 128비트, W3C trace-id와 같은 형식이라 나중에 Tracing을 들여도 로그 열·응답 형식이 같다). 요청의 `X-Trace-Id` 헤더는 읽지 않는다(사용자 입력이 로그·응답에 들어가는 위조·로그 주입 방지). `UUID.randomUUID()`는 전역 `SecureRandom` 경합(약 0.4µs/op, 스레드 수와 무관)이 있어 쓰지 않는다.
- 응답: 헤더 `X-Trace-Id`와 모든 `ResponseDto`의 `traceId` 필드(같은 값). `ResponseDto` 생성자가 MDC에서 읽으므로 컨트롤러·예외 핸들러·`SecurityErrorHandler`(401/403) 응답 모두에 붙는다. HTTP 요청 밖(단위 테스트 등)에서 만들면 `null`이다. CORS `exposedHeaders`에 넣어 브라우저 JS가 헤더를 읽을 수 있다(`SecurityConfig`).
- 필터 순서: `WebMvcConfig`가 `FilterRegistrationBean`으로 `HIGHEST_PRECEDENCE`에 등록한다. Observation 필터(`HIGHEST_PRECEDENCE + 1`)·Security 체인(-100)보다 바깥이라 401/403·필터 단계 예외에도 ID가 있다. 등록 빈은 일반 빈을 주입받지 않는다(필터 등록 빈이 먼저 만들어지는 기동 순서, #44).
- 로그: `logging.pattern.correlation=%correlationId{traceId(32)}`(모든 프로필). Boot 기본 패턴은 tracing 의존성이 없으면 MDC `traceId`를 찍지 않는다(`logging.expect-correlation-id`를 켜는 쪽이 없음). 32자 고정 폭이고, 요청 밖 로그(기동·스케줄 작업)는 같은 폭의 공백이다. 길이를 빼고 `%correlationId{traceId}`로 쓰면 기동이 실패한다.
- 비동기 전파: `AsyncConfig`의 `TaskDecorator` 빈(`MdcTaskDecorator`)을 Boot가 `applicationTaskExecutor`(`@Async` 메일 발송, `EmailVerificationService`의 커밋 후 토큰 발급)와 스케줄러에 자동으로 붙인다. 제출 스레드의 MDC를 실행 스레드로 옮기고 끝나면 이전 MDC를 되돌린다(풀 스레드 누수 방지). 실행기를 직접 만들면 이 데코레이터를 붙인다.
- 필터 단계 예외: JWT 필터 등에서 전파된 예외(DB 장애 등)는 `GlobalExceptionHandler`를 거치지 않는다. 그대로 두면 `TraceIdFilter`가 MDC를 지운 뒤 Tomcat이 오류 로그를 남겨 ID가 빠지므로, `TraceIdFilter`가 잡아 ID가 있는 상태로 고정 문구 `[2000] 처리되지 않은 예외: {예외 클래스명}` + 예외 객체로 남기고 `sendError(500)`을 보낸다. 응답 상태·본문(Boot 기본 오류 본문)은 이전과 같다. `Error`(OutOfMemoryError 등)는 잡지 않는다.
- 한계:
  - 필터 단계 500의 본문은 Boot 기본 형식이라 `traceId` 필드가 없다(헤더 `X-Trace-Id`에는 있다).
  - 응답이 이미 커밋된 뒤의 예외는 다시 던지므로 Tomcat 로그에 ID가 없다.
  - Tomcat이 필터 전에 거부하는 요청(잘못된 HTTP 등)과 관리 포트(Actuator)는 대상 밖이다.
  - `@Scheduled` 작업 로그에는 ID가 없다(스레드 이름으로 구분한다).

## 컨테이너 이미지
- 루트 `Dockerfile`(멀티 스테이지)로 운영 앱 이미지를 만든다: `docker build -t terselog:dev .`(BuildKit 필요, Docker Desktop·최신 Engine 기본).
  - 빌드: `eclipse-temurin:25-jdk`에서 `./gradlew bootJar`(테스트 제외. 테스트는 CI가 돌린다). Gradle 배포본·의존성은 BuildKit 캐시 마운트(`/root/.gradle`)에 남아, 코드만 바뀌면 Gradle 단계가 약 5초다(첫 빌드 52초, 로컬 Mac 측정).
  - 실행: `eclipse-temurin:25-jre`(Ubuntu). jar는 `-Djarmode=tools extract --layers --launcher`로 `dependencies`·`spring-boot-loader`·`snapshot-dependencies`·`application` 레이어로 풀어 복사한다(코드만 바뀌면 `application` 레이어 약 1.6MB만 바뀐다). 실행은 `org.springframework.boot.loader.launch.JarLauncher`.
- 빌드 컨텍스트: `.dockerignore`는 허용 목록이다(`gradlew`, `gradle/wrapper/`, `build.gradle`, `settings.gradle`, `lombok.config`, `src/main/`만). `.env`·`perf/`·`.git`·`build/`·`uploads/`·`local-secrets.properties`는 들어가지 않는다. 새 빌드 입력 파일을 추가하면 `.dockerignore`에 `!` 줄을 넣는다.
- 이미지에는 프로필·비밀값이 없다. `SPRING_PROFILES_ACTIVE=prod`와 접속 정보·비밀값은 compose가 환경변수로 준다("프로필"). 작업 디렉터리 `/app`에는 `.env`가 없으므로 prod가 아니어도 `.env`를 읽지 않는다.
- 사용자: root가 아닌 `terselog`(UID·GID 10001, 빌드 인자 `APP_UID`로 바꿀 수 있다). 앱 파일은 root 소유(읽기 전용)이고, 업로드 폴더 `/app/uploads/images`(기본 `app.image.upload-dir`의 실행 위치 기준 경로)만 이 사용자가 쓸 수 있다. 볼륨을 붙일 때 호스트 디렉터리면 소유자를 10001로 맞춘다(이름 있는 볼륨은 이미지의 소유권을 처음에 복사한다).
  - 업로드 볼륨은 업로드 경로 `/app/uploads/images`에 마운트한다. `APP_IMAGE_UPLOAD_DIR`를 다른 경로로 바꾸면 그 폴더는 이 사용자가 쓸 수 없어 업로드가 실패하므로, 바꿀 때는 마운트 경로를 같게 하고 소유자를 10001로 맞춘다.
- JVM 옵션: `JAVA_TOOL_OPTIONS` 기본값 `-XX:MaxRAMPercentage=50.0 -XX:+ExitOnOutOfMemoryError`, 환경변수 `MALLOC_ARENA_MAX=2`. 같은 이름의 환경변수로 통째로 덮어쓴다(ENTRYPOINT가 exec 형식이라 셸 변수를 펼치지 않으므로 JVM이 직접 읽는 변수를 쓴다). 운영 compose(`deploy/compose.prod.yml`)의 app `environment`는 지금 `JAVA_TOOL_OPTIONS`·`MALLOC_ARENA_MAX`를 넘기지 않으므로, 덮어쓰려면 그 `environment`에 추가해야 한다(`.env.prod`에만 넣으면 컨테이너로 전달되지 않는다). 덮어쓸 때는 `-XX:+ExitOnOutOfMemoryError`도 다시 넣는다(빠지면 OOM 뒤 종료하지 않는다). 시작 로그에 `Picked up JAVA_TOOL_OPTIONS`가 찍힌다.
  - 50%: 힙 밖 메모리가 제한의 25%보다 크다. 측정에서 비힙(메타스페이스·코드 캐시) 약 175MB + JVM 밖 네이티브 약 300MB였고, 제한이 1792MB 미만(JDK 25 실측 경계, 1g 포함)이거나 CPU가 1개면 JVM이 Serial GC를 골라 부하가 이어지면 힙이 최대치까지 커진다. 그래서 75%(1g에서 최대 힙 768MB)는 1g 제한에서 cgroup OOM kill(종료 코드 137)됐다. 제한 1792MB 이상이고 CPU 2개 이상이면 G1이다(CPU 1개면 2g여도 Serial). 컨테이너 메모리 제한이 없으면 호스트 메모리 기준이 되므로 compose에서 메모리 제한을 둔다.
  - `MALLOC_ARENA_MAX=2`: glibc가 스레드마다 malloc arena를 늘려 생기는 네이티브 메모리를 줄인다(약 300MB → 85~140MB, 1g·75% 짧은 실행 각 1회. 원인이 arena라는 것은 추정). 50%만 쓰면 1g에서 버티지만 회수할 수 없는 메모리(cgroup anon) 최대가 제한의 97%였다.
  - 측정(2026-12-26, 운영 이미지, CPU 4, 스왑 없음, 로그인 조회 VU 200 5분 + 목록·비로그인 조회·로그인 조회 VU 100 60초 반복 3회 + 로그인 조회 30분):

    | 제한·옵션 | 결과 | anon 최대/제한 | 처리량(2g 대비) |
    |---|---|---|---|
    | 1g·75% | 4회 모두 cgroup OOM kill(137) | - | - |
    | 1g·50% | 버팀 | 97% | - |
    | 1g·50% + arena 2(기본값) | 버팀. 30분 VU 200: 9,297 req/s, p95 50.3ms, 실패 0%, GC 시간 비율 30초 구간 6~9%(전체 7.2%)·최대 326ms(시작 직후), 이후 127ms 이하. 반복 60초: GC 2~4%·최대 152ms | 80~83%(10분 이후 661~803MB에서 평탄, 누수 없음) | -1~-2% |
    | 768m·40% + arena 2, 512m·35% + arena 2 | 장시간 부하에서 힙 부족 종료(ExitOnOutOfMemoryError, 종료 코드 3) | - | - |
    | 2g·75%(G1) | 버팀 | 장시간 74% | 기준 |

    한계: 스왑 없음·CPU 4 가정이고 운영 서버 사양은 아직 정하지 않았다. 사양이 정해지면 그 조건으로 다시 잰다.
  - `ExitOnOutOfMemoryError`: OOM 뒤 일부 스레드만 죽은 채 떠 있지 않고 종료해 재시작 정책이 새로 띄운다.
- 종료: ENTRYPOINT가 exec 형식이라 java가 PID 1로 SIGTERM을 직접 받고 graceful shutdown(Boot 기본, 최대 30초)을 한다. `docker stop`의 종료 코드는 143(SIGTERM으로 끝난 JVM의 정상 값)이고, 137(SIGKILL)이 아니다. compose의 `stop_grace_period`는 30초보다 길게 둔다(기본 10초면 요청이 남았을 때 graceful shutdown 도중 SIGKILL된다).
- 관리 포트: 기본 `management.server.address=127.0.0.1`이면 컨테이너 안 루프백에서만 받아 호스트 publish로 닿지 않는다(확인: 연결이 바로 끊김). compose에서는 "Actuator(관리 포트)"대로 `MANAGEMENT_SERVER_ADDRESS=0.0.0.0` + `127.0.0.1:8081:8081` publish로 연다(확인: 호스트 127.0.0.1에서 liveness 200, `env` 401, 앱 포트 `/actuator/health` 401).
- compose 헬스 체크(`/actuator/health/liveness`)용으로 실행 이미지에 `curl`을 넣었다(temurin jre 이미지 기본에는 `curl`·`wget`이 없다). 크기: 641MB → 657MB(디스크, 압축 크기 184MB → 189MB, 로컬 arm64 측정).
- 아키텍처: 운영 이미지는 CI가 `linux/amd64`·`linux/arm64` 두 아키텍처로 만든다("이미지 배포(CD)"). 로컬 `docker build`는 호스트 아키텍처로 만든다(Mac Apple Silicon이면 arm64). 다른 아키텍처가 필요하면 `docker buildx build --platform linux/amd64,linux/arm64 -t <이름> .`을 쓴다(기반 이미지는 두 아키텍처 모두 있다).
  - 빌드 단계는 `FROM --platform=$BUILDPLATFORM`으로 빌드 기계 아키텍처에 고정해 Gradle을 한 번만 돌리고, 실행 단계만 아키텍처별로 만든다(jar는 아키텍처와 무관하다. 다른 아키텍처의 실행 단계 `RUN`은 QEMU 에뮬레이션). 확인: 두 아키텍처 빌드 로그에 `RUN ./gradlew bootJar`가 1회, 각 이미지가 `x86_64`·`aarch64`로 실행됨. 로컬 측정: 두 아키텍처 콜드 빌드 293초(Mac arm64, 캐시 마운트 비어 있음). 에뮬레이션으로 Gradle을 돌리면 그 단계만 6분 36초(콜드)라 이 방식을 택했다.
- CA 인증서: ENTRYPOINT가 기반 이미지의 `/__cacert_entrypoint.sh`를 덮어쓰므로 `USE_SYSTEM_CA_CERTS`(사용자 CA를 JVM 신뢰 저장소에 넣는 기능)는 동작하지 않는다. 사설 CA가 필요해지면 다시 검토한다.

## 운영 compose
- 서버에 두는 파일은 `deploy/`에 모은다: `compose.prod.yml`(MariaDB·Redis·app·Caddy), `Caddyfile`, `.env.prod.example`(견본). 서버는 이 폴더만 받는다(`git sparse-checkout`). 처음 배포하는 순서는 `docs/deploy.md`에 있다.
  - `cp .env.prod.example .env.prod && chmod 600 .env.prod`로 값을 채운다(`.env.prod`는 `.gitignore`의 `.env.*`로 무시되고, 견본만 `!.env.prod.example`로 추적한다). 견본에 실제 비밀값을 넣지 않는다.
  - 실행: `docker compose --env-file .env.prod -f compose.prod.yml up -d`. `--env-file`을 항상 붙인다(compose는 기본으로 `.env`를 읽는다).
  - 값에 `$`·따옴표·공백을 쓰지 않는다. compose가 `$`를 변수로 해석해 값이 경고만 남기고 잘린다(`ab$cd` → `ab`). 비밀번호는 `openssl rand -hex 32`, `JWT_SECRET`은 `openssl rand -base64 48`로 만든다.
  - 필수 값은 `${VAR:?}`(빈 값도 실패)로 받는다. 견본의 빈 칸을 채우지 않으면 `up`이 그 변수 이름으로 실패한다(`required variable JWT_SECRET is missing a value`). 견본에 `CHANGE_ME` 같은 자리값을 두지 않는다(그대로 기동될 수 있다).
  - 최상위 `name: terselog-prod`로 프로젝트·볼륨 이름을 고정한다(없으면 폴더 이름이 프로젝트 이름이 되어 폴더를 바꾸면 데이터가 안 보인다).
- 이미지: app은 `ghcr.io/devterse/terselog:${TERSELOG_TAG}`이고 `build:`는 두지 않는다(서버에는 소스가 없다). MariaDB `mariadb:11.4`·Redis `redis:7`은 테스트(TestContainers)·개발 compose와 같은 태그다. Caddy는 `caddy:2`.
- 비밀값은 서비스별 `environment:`에 필요한 것만 넘긴다(`env_file:`로 통째로 넘기면 `JWT_SECRET` 등이 MariaDB·Caddy에도 들어간다).
- 포트 공개 범위:

  | 서비스 | 공개 | 비고 |
  |---|---|---|
  | caddy | `${HTTP_PORT:-80}`, `${HTTPS_PORT:-443}`(tcp·udp) | 외부에 여는 유일한 포트. 80은 https로 308 리다이렉트, 443/udp는 HTTP/3 |
  | app | 관리 포트만 `127.0.0.1:${MANAGEMENT_HOST_PORT:-8081}` | `127.0.0.1:` 접두사는 파일에 고정해 변수로 바꿀 수 없다("Actuator(관리 포트)"). 8080은 publish하지 않는다 |
  | mariadb, redis | `127.0.0.1:${MARIADB_HOST_PORT:-3306}`, `127.0.0.1:${REDIS_HOST_PORT:-6379}` | 같은 서버의 모니터링용("모니터링(TerseWatch)"). app은 Docker 네트워크로 접속한다. 관리 포트처럼 `127.0.0.1:` 접두사를 지우지 않는다 |

  - 네트워크는 기본 네트워크 하나다(Caddy도 MariaDB·Redis에 닿는다). 나누면 범위가 줄지만 이 규모에서는 단순함을 택했다.
- 볼륨: `mariadb-data`, `redis-data`(Redis 기본 RDB 스냅샷), `app-logs`(로그 파일을 켜지 않았을 때 붙는 빈 볼륨), `uploads`(`/app/uploads/images`, 이름 있는 볼륨이라 이미지의 소유권 10001을 처음에 복사한다), `caddy-data`(인증서·ACME 계정. 지우면 재발급되므로 발급 횟수 한도에 주의), `caddy-config`.
  - Redis는 RDB만 쓴다. 비정상 종료 시 마지막 스냅샷 뒤의 Refresh Token 등은 사라진다(재로그인). 정상 종료(`docker stop`)는 종료 때 스냅샷을 저장한다.
- 헬스 체크:
  - app: `curl -fsS http://127.0.0.1:8081/actuator/health/liveness`(전체 health가 아니라 liveness, 이유는 "Actuator(관리 포트)").
  - MariaDB: 이미지의 `healthcheck.sh --connect --innodb_initialized`(헬스 체크 계정은 이미지가 초기화 때 만든다. `MARIADB_AUTO_UPGRADE=1`은 이미지 버전을 올릴 때 시스템 테이블 업그레이드와 그 계정 생성을 맡는다).
  - Redis: `redis-cli ping | grep -q PONG`. `redis-cli ping`은 인증 실패(`NOAUTH`)여도 종료 코드가 0이라 종료 코드로는 판정할 수 없다.
  - 일반 Docker(swarm 아님)는 unhealthy 컨테이너를 자동 재시작하지 않는다. 헬스 상태는 표시·`depends_on`·`up --wait`용이고, 프로세스가 죽으면 restart 정책(`unless-stopped`)이 재시작한다.
  - app은 MariaDB·Redis가 healthy가 된 뒤 시작한다(`depends_on: service_healthy`). Caddy는 app이 시작만 되면 뜬다(앱 헬스와 무관하게 TLS 발급·응답, `depends_on`은 종료 순서용).
- Redis 비밀번호: `REDIS_PASSWORD`를 Redis 컨테이너의 `REDISCLI_AUTH`로 넘기고 `redis-server --requirepass "$REDISCLI_AUTH"`로 띄운다(헬스 체크의 `redis-cli`도 같은 값으로 인증). redis-server가 프로세스 제목을 `redis-server *:6379`로 바꿔 `ps`·`docker top`에 비밀번호가 보이지 않는다. 앱은 `SPRING_DATA_REDIS_PASSWORD`로 받는다.
  - 한계: 환경변수 값(Redis 비밀번호·`JWT_SECRET` 등)은 `docker inspect`로 보인다. docker 권한은 사실상 root 권한이라 감수하고, 서버의 docker 그룹 멤버를 최소화한다.
- 메일: 메일 변수(`SPRING_MAIL_HOST/PORT/USERNAME/PASSWORD`, `APP_MAIL_FROM`, 링크 2개)는 compose에서 필수다. prod 기본이 가입 이메일 인증 필수이고, `SPRING_MAIL_HOST`를 빈 값으로 넘겨도 Boot의 `@ConditionalOnProperty("spring.mail.host")`가 맞아 메일 빈이 만들어지기 때문이다.
  - Resend SMTP: `smtp.resend.com`, 포트 587(prod 설정이 STARTTLS 필수라 465는 맞지 않는다), 사용자 `resend`, 비밀번호 = API 키(`re_...`), 보내는 사람 = Resend에서 인증한 도메인 주소.
  - 실제 발송은 아직 확인하지 않았다(도메인 구매 후). 시험 방법: API 키만 있으면 `APP_MAIL_FROM=onboarding@resend.dev`, 받는 주소 = Resend 계정 이메일로 비밀번호 재설정을 요청해 확인할 수 있다(Resend 정책).
- 메모리 제한: `deploy.resources.limits.memory`(swarm 없이 적용)로 app `${APP_MEM_LIMIT:-1g}`, MariaDB `${MARIADB_MEM_LIMIT:-512m}`, Redis `${REDIS_MEM_LIMIT:-256m}`. app은 필수다(없으면 `MaxRAMPercentage=50`이 호스트 메모리 기준이 된다, "컨테이너 이미지"). 1g면 최대 힙 약 512MB. app은 1g 미만으로 낮추지 않는다(768m·40%, 512m·35%는 지속 부하에서 힙 부족으로 종료, 768m·50%는 재지 않았다). 2g(CPU 2개 이상)면 G1이 선택되고 여유가 크다(2g는 75%로 측정, 50%는 추정). 기본 합계 약 1.8GB + Caddy·OS라 **1GB 서버에는 맞지 않는다**. 서버 사양이 정해지면 `.env.prod`에서만 바꾼다.
- 로그: 모든 서비스가 json-file `max-size=10m`, `max-file=3`으로 회전한다(Docker 기본은 무제한으로 쌓인다). 시간대(TZ)는 넣지 않는다(로그는 UTC, 스케줄 작업 cron은 `zone = "UTC"`, 앱은 DB 시간대에 의존하지 않는다).
- 재시작 정책: 모두 `unless-stopped`.
- 종료(graceful shutdown):
  - 앱은 Boot 기본 `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase=30s`다. 처리 중 요청은 끝까지 기다리고, 30초를 넘으면 남은 요청을 끊고 종료한다. graceful 중 새 연결은 바로 거부된다(connection refused).
  - `stop_grace_period: 40s`(app·caddy): 30초 뒤 SIGKILL 전 여유. Caddy는 전역 `grace_period 30s`(기본은 무제한이라 40초에 SIGKILL된다).
  - 순서: `docker compose stop`·`down`은 `depends_on`의 역순으로 caddy → app → mariadb·redis를 멈춘다(새 요청이 먼저 끊기고, 앱이 끝난 뒤 DB·Redis가 멈춘다).
  - 측정(로컬, 운영 compose 그대로): 약 9초 걸리는 요청(200KB 본문을 20KB/s로 전송) 도중 `stop app` → 요청은 응답을 정상 수신(400, 9.06s), stop 5.3초, 종료 코드 143. 약 45초 요청(900KB) → stop 30.4초, 종료 코드 143(137 아님), 로그 `Graceful shutdown aborted with one or more requests still active`, 요청은 끊김. 전체 `stop`(처리 중 요청 없음) → caddy 0, app 143, mariadb 0, redis 0.
- 재배포 중 요청: Caddyfile의 `lb_try_duration 30s`로 앱이 내려가 있는 동안의 연결 실패를 30초까지 재시도한다(연결 단계 실패만 재시도하므로 요청이 중복 전달되지 않는다, Caddy 문서 기준).
  - 측정(로컬): 0.2초 간격 요청 중 `up -d --force-recreate --no-deps app` → 162건 모두 200, 최대 응답 4.1초(앱 기동 시간). 앱을 멈춰 둔 채 요청하면 30.1초 뒤 502.
  - 한계: 앱이 한 개라 재배포마다 앱 기동 시간만큼 요청이 기다린다. 30초를 넘기면 502다.
  - 재배포: `.env.prod`의 `TERSELOG_TAG`를 바꾸고 `pull app` → `up -d`하면 app만 다시 만든다(MariaDB·Redis는 그대로). 업데이트·롤백 절차와 한계는 "이미지 배포(CD)".
- 로컬 검증: 개발 compose(`terselog`)와 겹치지 않게 프로젝트 이름·포트를 바꾼다. `-p`는 파일의 `name`보다 우선한다.
  ```bash
  docker build -t ghcr.io/devterse/terselog:local .
  # 임시 env 파일(저장소 밖): 견본을 복사해 TERSELOG_TAG=local, API_DOMAIN=localhost(Caddy 내부 CA로 HTTPS),
  #   HTTP_PORT=18080, HTTPS_PORT=18443, MANAGEMENT_HOST_PORT=18081, MARIADB_HOST_PORT=13306, REDIS_HOST_PORT=16379, 비밀값 생성, 메일은 가짜 키
  docker compose -p terselog-prodtest --env-file <임시 env> -f deploy/compose.prod.yml up -d
  curl -sk https://localhost:18443/api/v1/boards                    # 200
  curl -s http://127.0.0.1:18081/actuator/health/liveness           # 200
  docker compose -p terselog-prodtest --env-file <임시 env> -f deploy/compose.prod.yml down -v   # 정리
  ```
  - 로컬은 HTTPS 포트가 443이 아니라 80 → https 리다이렉트가 `https://localhost/`(443)로 간다(서버에서는 문제없음).
- 한계(미확인): 서버에서 Caddy가 실제 클라이언트 IP를 보는지(특히 IPv6, "프록시와 실제 IP"), Resend 실제 발송(위 "메일")은 배포 때 확인한다.

## 모니터링(TerseWatch)
같은 서버에서 systemd로 도는 [TerseWatch](https://github.com/Devterse/TerseWatch)가 운영 compose를 밖에서 읽는다. 설치 순서는 `docs/deploy.md` "11. 모니터링 붙이기"이고, 설정은 TerseWatch의 `config.example.yaml`이 이 compose에 맞춰져 있다. 아래 이름·포트·경로를 바꾸면 그 파일도 함께 고친다.

| 읽는 것 | 연결 | 이 저장소에서 정하는 것 |
|---|---|---|
| 앱 상태·지표 | `127.0.0.1:8081/actuator` | "Actuator(관리 포트)" |
| MariaDB | `127.0.0.1:3306`, 계정 `tersewatch`@`%` | TerseWatch의 `deploy/mysql-readonly.sql`로 만든다(`PROCESS`와 `performance_schema` 조회뿐, 서비스 테이블 권한 없음. 다만 `PROCESS`는 실행 중인 SQL 원문을 볼 수 있다). Docker를 거친 접속은 서버에 `172.x.0.1`로 보여 `@127.0.0.1` 계정은 거부된다 |
| Redis | `127.0.0.1:6379`, 계정 `tersewatch` | `TERSEWATCH_REDIS_PASSWORD`가 있으면 compose가 읽기 전용 계정을 만든다. 비면 만들지 않는다 |
| 로그의 `ERROR` | 서버 폴더의 `app.log` | `APP_LOG_DIR`(아래) |
| 컨테이너 | 읽기 전용 socket proxy `127.0.0.1:2375` | 컨테이너 이름 `terselog-prod-<서비스>-1` |

- Redis 계정을 `redis-server --user` 인자로 주는 이유: 설정 파일 없이 띄우므로 `ACL SETUSER`로 만든 계정은 재시작 때 사라지고 `ACL SAVE`·`CONFIG REWRITE`도 실패한다. 명령 목록은 TerseWatch의 `deploy/redis-acl.txt`와 같다.
- `APP_LOG_DIR`(서버의 절대 경로): 있으면 콘솔 로그와 함께 그 폴더에 `app.log`를 남긴다. Docker의 json 로그는 root만 읽을 수 있어 모니터링 계정에 줄 수 없다. 비면 파일을 만들지 않는다.
  - 폴더 소유자는 앱 사용자(UID 10001), 그룹은 `tersewatch`, 권한은 2750이다. 없는 폴더를 적으면 Docker가 root 소유로 만들어 로그 파일이 생기지 않는다(확인: 앱은 정상 기동하고 콘솔 로그도 남으며, 시작 로그에 `openFile(/app/logs/app.log,true) call failed`가 찍힌다).
  - 회전은 Boot 기본(10MB마다, 7일)에 합계 200MB 상한을 더했다. 내용은 콘솔 로그와 같아 "로그" 규칙(개인정보·비밀값 없음)이 그대로 적용된다.
- 개인정보: 장애 때 저장하는 증거에 실행 중이던 SQL이 들어가고 `/incident` 답장으로 텔레그램에 갈 수 있다. SQL에 이메일 같은 값이 있을 수 있으므로 알림 대화방은 운영자만 있는 곳으로 한다.
- Redis는 `maxmemory`가 없어 TerseWatch가 사용률을 계산하지 못한다. 대신 컨테이너 메모리 제한 대비 사용률(`docker.mem_percent`)을 본다.

## 백업·복원
사용법은 `docs/deploy.md` "백업"이다. 스크립트는 서버의 `deploy/`에서 운영 compose 그대로(프로젝트 `terselog-prod`) 동작한다.
- `deploy/backup.sh`: `mariadb-dump --single-transaction`(InnoDB라 쓰기를 막지 않는다)과 `uploads` 볼륨 tar를 `$BACKUP_DIR/<UTC 시각>/`에 만든다. DB를 먼저 받는다(반대면 그 사이 올라온 이미지가 글에만 있을 수 있다). 임시 이름으로 만들고 덤프 마지막 줄 `Dump completed`와 tar를 확인한 뒤 이름을 바꾸며, 성공했을 때만 `KEEP_DAYS`(기본 7)가 지난 것을 지운다.
- `deploy/restore.sh`: 백업이 온전한지 먼저 확인하고 app을 멈춘 뒤 DB를 다시 만들고 이미지를 바꾼다. 이어서 Redis를 비운다(`FLUSHALL`).
  - Redis를 비우는 이유: 백업 뒤에 가입한 회원의 id는 복원 뒤 새 회원이 다시 받을 수 있다. 남은 Refresh Token(`userId:tokenVersion`)이 그 새 회원의 것으로 통과할 수 있다.
  - 한계: 이미 발급된 Access Token은 만료(`app.jwt.access-ttl`)까지 같은 문제가 남는다. 그래서 `docs/deploy.md`는 복원 **전에** `.env.prod`의 `JWT_SECRET`을 바꾸게 한다(`restore.sh`가 마지막에 app을 새 값으로 다시 만들므로 옛 토큰이 통하는 틈이 없다).
- 백업하지 않는 것: Redis(로그인·일회용 토큰·횟수 제한·조회 기록), 인증서(Caddy가 다시 받는다), 모니터링용 DB 계정(`docs/deploy.md` 11단계에서 다시 만든다), `.env.prod`(비밀값이라 따로 보관).
- 한계: 이미지를 매번 통째로 담으므로 이미지가 많아지면 디스크를 (이미지 크기 × 보관 일수)만큼 쓴다. 서버 밖으로 보내는 것은 아직 수동이다.

## 이미지 배포(CD)
CI(`.github/workflows/ci.yml`)가 테스트를 통과한 main 커밋을 GHCR 이미지로 올리고, 서버는 그 이미지를 받아 띄운다. 서버 배포는 수동이다(SSH 자동 배포·이미지 서명·SBOM은 범위 밖).

- 흐름:
  - PR: `test` job 통과 후 `image` job이 두 아키텍처 이미지를 **빌드만** 한다(GHCR 로그인·push 없음). Dockerfile이 깨지면 PR에서 드러난다.
  - main push: `test` 통과 후 `image` job이 빌드하고 GHCR에 push한다. `needs: test`라 같은 run의 같은 커밋(`github.sha`)이고, 테스트가 실패하면 `image`는 건너뛴다.
  - concurrency: 그룹이 `ci-${{ github.event_name == 'pull_request' && github.ref || github.sha }}`다. PR은 ref별 그룹이라 새 push가 진행 중인 이전 run을 취소한다. main은 커밋마다 별도 그룹이라 취소·교체되지 않아 모든 main 커밋에 `sha-` 이미지가 남는다(롤백 대상이 빠지지 않는다). 같은 그룹을 쓰면 `cancel-in-progress: false`여도 대기 중인 run은 새 run으로 교체되므로(GitHub 기본 동작) 그룹을 커밋별로 나눴다.
    - 대가: main run이 병렬로 돌 수 있어, 늦게 끝난 옛 커밋의 run이 `main` 태그를 덮을 수 있다(`sha-` 태그는 영향 없음).
- 이미지와 태그: `ghcr.io/devterse/terselog`(소문자)

  | 태그 | 용도 |
  |---|---|
  | `sha-<커밋 7자>`(예: `sha-06867be`) | **운영 `TERSELOG_TAG`는 이것만 쓴다.** `git log --oneline`의 앞 7자와 같다. 한 번 올린 태그는 다시 쓰지 않는다 |
  | `main` | 가장 최근에 push가 끝난 main run의 이미지(확인용). main run이 병렬로 돌면 최신 커밋이 아닐 수 있다(위 concurrency). 운영에 쓰지 않는다: 무엇이 떠 있는지 알 수 없다 |
  | `latest` | 만들지 않는다(compose도 태그를 필수로 받는다, `${TERSELOG_TAG:?}`) |

  - 아키텍처: `linux/amd64`·`linux/arm64`(Oracle Ampere·AMD 모두). 빌드 방식은 "컨테이너 이미지 - 아키텍처".
  - main run의 Step Summary("이미지")에 올린 태그 목록과 배포에 쓸 `TERSELOG_TAG=sha-<7자>` 줄이 남는다.
  - 이미지에 OCI 라벨(`org.opencontainers.image.source`·`revision`·`created` 등)이 붙어 패키지가 저장소와 연결되고, 이미지에서 커밋을 찾을 수 있다.
- 빌드 캐시: GitHub Actions 캐시(`type=gha`)에 레이어를 저장한다. 쓰기는 main push에서만 하고 PR은 읽기만 한다(기본 브랜치 캐시는 모든 브랜치가 읽는다). Dockerfile의 Gradle 캐시 마운트(`/root/.gradle`)는 CI 캐시에 남지 않으므로 소스가 바뀌면 CI의 Gradle 단계는 매번 의존성을 새로 받는다(빌드당 1회, 감수).
- 권한: 저장소 기본 토큰 권한이 read라 `image` job에만 `packages: write`(+ `contents: read`)를 준다. GHCR 로그인은 main push에서만 한다(PR run의 토큰에도 권한은 표시되지만 로그인·push 단계가 조건으로 막혀 있다. 포크 PR은 GitHub가 토큰을 read로 낮춘다).
- provenance: build-push-action 기본값을 그대로 쓴다(public 저장소는 `mode=max`로 빌드 인자 값까지 기록한다). 그래서 **빌드 인자에 비밀값을 넣지 않는다**(현재 빌드 인자는 `APP_UID`뿐). GHCR 패키지 화면의 `unknown/unknown` 항목은 이 attestation이라 정상이다.

### 최초 1회: 패키지 가시성
개인 계정 패키지는 첫 push 때 **private**이고 저장소의 가시성(public)을 상속하지 않는다. **지금은 Public이다**(2026-12-26, 로그인 없이 `sha-91e62e6` manifest를 받아 확인). 서버에서 `docker login`이 필요 없다. 패키지를 새로 만들 때만 둘 중 하나를 고른다.

| 선택 | 할 일 | 비고 |
|---|---|---|
| Public | GitHub 패키지 화면 → Package settings → Danger Zone → Change visibility → Public | **되돌릴 수 없다**(public 패키지는 다시 private으로 바꿀 수 없다). 서버는 로그인 없이 pull한다. 저장소가 public이고 이미지에 비밀값이 없어(`.dockerignore` 허용 목록, "컨테이너 이미지") 새로 드러나는 것은 없다 |
| Private 유지 | 서버에서 `read:packages` 권한만 준 PAT(classic)로 로그인: `echo <PAT> \| docker login ghcr.io -u <GitHub 아이디> --password-stdin` | 토큰 만료·교체를 관리해야 한다. 인증 정보는 서버의 `~/.docker/config.json`에 남으므로 권한을 그 사용자로 제한한다 |

- 확인: `docker buildx imagetools inspect ghcr.io/devterse/terselog:sha-<7자>`에 `linux/amd64`·`linux/arm64`가 보인다. Public이면 `docker logout ghcr.io` 뒤 `docker pull ghcr.io/devterse/terselog:main`이 성공한다.

### 첫 배포·업데이트(서버, 수동)
`deploy/` 폴더를 서버에 두고 `.env.prod`를 채운 상태에서("운영 compose") 그 폴더에서 실행한다.

```bash
# 1. .env.prod의 TERSELOG_TAG를 배포할 커밋으로 바꾼다(예: TERSELOG_TAG=sha-06867be)
# 2. 새 이미지 받기(app만)
docker compose --env-file .env.prod -f compose.prod.yml pull app
# 3. 바뀐 app만 다시 만든다(첫 배포면 전체가 뜬다. MariaDB·Redis는 설정이 같으면 그대로)
docker compose --env-file .env.prod -f compose.prod.yml up -d
# 4. 확인
docker compose --env-file .env.prod -f compose.prod.yml ps        # app healthy, IMAGE 열에 새 태그
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8081/actuator/health/liveness   # 200
curl -s https://<API_DOMAIN>/api/v1/boards                       # 200(외부에서)
```

- pull을 먼저 하는 이유: `up -d`도 없는 이미지는 받지만, 받는 동안에도 옛 app이 떠 있게 하고 다운로드 실패를 재생성 전에 알기 위해서다.
- 무중단에 가깝게: 옛 app은 graceful shutdown(최대 30초)으로 처리 중 요청을 끝내고, 새 app이 뜰 때까지 들어온 요청은 Caddy가 `lb_try_duration 30s`로 재시도한다("운영 compose - 종료", "재배포 중 요청"). 앱이 한 개라 기동 시간만큼 응답이 늦어지고, 30초를 넘기면 502다.
- 새 이미지의 Flyway 마이그레이션은 app 기동 때 적용된다. 마이그레이션이 실패하면 app이 기동하지 않으므로 로그(`docker compose ... logs app`)를 보고 고친 이미지로 다시 배포하거나 아래 롤백을 한다.
- 떠 있는 커밋 확인: `docker inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' <app 컨테이너>`.

### 롤백
- 이전 태그(GitHub 패키지 화면이나 `git log --oneline`의 이전 커밋)로 `TERSELOG_TAG`를 되돌리고 위 2~4단계를 같은 명령으로 한다. 서버에 옛 이미지가 남아 있으면 pull 없이 바로 된다.
- **한계(스키마 호환 범위 안에서만 롤백된다)**: 마이그레이션은 되돌리지 않는다. Flyway는 DB에 기록된 미래 버전 마이그레이션을 무시하므로(기본 `ignoreMigrationPatterns=*:future`, 이 프로젝트는 덮어쓰지 않는다) 그것만으로는 막히지 않지만, Hibernate `ddl-auto=validate`가 옛 엔티티와 새 스키마를 비교한다. 그래서 롤백 대상과 현재 사이에 **컬럼·테이블 삭제나 이름 변경** 마이그레이션(예: V12 좋아요 컬럼 삭제)이 있으면 옛 이미지는 기동하지 않는다. 컬럼·테이블·인덱스 **추가**만 있었다면 옛 이미지가 기동한다(옛 엔티티가 모르는 컬럼은 validate가 보지 않는다. 단 새 NOT NULL 컬럼에 DEFAULT가 없으면 옛 코드의 INSERT가 실패한다). ENUM 상수 추가(`ALTER ... MODIFY`)도 옛 이미지가 validate는 통과해 기동하지만(validate는 ENUM 값 목록을 비교하지 않는다), 새 값이 든 행을 읽는 순간 옛 코드의 enum 변환이 실패한다(기동했다고 정상 동작하는 것은 아니다). 새 값이 저장됐다면 롤백 전에 그 행을 정리하거나 fix forward한다.
  - 그런 경우는 이미지 롤백 대신 앞으로 고치는 수정(fix forward)을 배포하거나, 배포 전 DB 백업("백업·복원")을 복원한 뒤 옛 이미지를 띄운다.
  - 그래서 파괴적 스키마 변경은 배포를 나눈다: (1) 새 컬럼·테이블 추가 + 새 코드가 새 것을 쓰도록 전환 → (2) 다음 배포에서 옛 컬럼·테이블 삭제. (1)까지는 이전 이미지로 롤백할 수 있다.
- 디스크 정리: `docker image prune`(태그 없는 이미지만)으로 정리하고, 롤백용으로 최근 몇 개 태그는 남긴다(`-a`는 쓰지 않는 태그 이미지까지 지운다).
