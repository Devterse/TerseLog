# 실행 환경·설정 명세

규칙의 원본은 `CLAUDE.md`다. 이 문서는 로컬 설정, 프로필, DB 접속 옵션, 프록시·CORS 설정의 상세를 적는다.
설정을 바꾸면 같은 변경에서 이 문서도 고친다.

## 로컬 설정(.env)
- 로컬 설정(DB 이름·계정·비밀번호, JWT secret)은 프로젝트 루트의 `.env`(git 제외, `.env.example`을 복사)에 둔다.
- `docker compose`(`docker-compose.yml`, MariaDB 11.4·Redis 7·Mailpit, `127.0.0.1`에만 바인딩)와 앱이 같은 파일을 읽는다.
- 앱은 `application.properties`의 `!prod` 문서에서만 `spring.config.import=optional:file:.env[.properties]`로 읽고(실행 위치 기준), `MARIADB_DATABASE/USER/PASSWORD`, `JWT_SECRET`을 참조한다. `.env` 대신 같은 이름의 환경변수를 줘도 된다(CI).
- `JWT_SECRET`이 없으면 기동 시 `Could not resolve placeholder 'JWT_SECRET'`으로 실패한다.
- `.env.example`의 JWT secret과 관리자 예시 비밀번호(`ADMIN_PASSWORD`)는 공개된 로컬 전용 값이라 prod에서 쓰면 `ProdEnvironmentValidator`가 기동을 막는다(`ADMIN_PASSWORD`는 선택 값이라 필수 목록에는 없다).
- `.env`의 `ADMIN_*`(선택)는 첫 관리자 부트스트랩에 쓴다(`docs/user.md`).
- 예전 방식의 `src/main/resources/local-secrets.properties`는 더 이상 읽지 않는다(남아 있어도 열거나 출력하지 않는다). 과거 커밋에는 옛 DB 비밀번호와 JWT secret이 남아 있다.

## 프로필
- 기본 = 로컬 개발(p6spy).
- `prod` = p6spy 비활성, 접속 정보·비밀값은 환경변수(`SPRING_DATASOURCE_URL/USERNAME/PASSWORD`, `JWT_SECRET`, `SPRING_DATA_REDIS_HOST/PASSWORD`, 선택 `ADMIN_USERNAME/EMAIL/NICKNAME/PASSWORD`)로만 받고, 필수 값이 없으면 기동 시 바로 실패한다(`ProdEnvironmentValidator`).
- prod는 `app.admin.fail-on-invalid=true`라 관리자 설정이 잘못됐으면 기동하지 않는다.
- Redis 비밀번호는 비밀번호 없는 Redis를 고려해 선택 값이다.
- 메일 관련 prod 환경변수는 `docs/auth.md`(비밀번호 재설정·가입 이메일 인증), 이미지 공개 주소·업로드 폴더는 `docs/image.md`에 있다.

## DB 접속 옵션
- `spring.datasource.hikari.data-source-properties.readOnlyPropagatesToServer=false`(공통, 모든 프로필): `@Transactional(readOnly = true)`에서 MariaDB Connector/J가 연결을 READ ONLY로 바꿨다 되돌리는 SET을 서버로 보내지 않는다. prod는 URL을 `SPRING_DATASOURCE_URL`로 통째로 받으므로 URL 옵션이 아니라 드라이버 속성으로 준다.
  - 이유: 기본값이면 readOnly 요청마다 SET 2번이 더해진다. 목록 1페이지 500건에서 SET(`Com_set_option`) 2000 → 1000(요청당 4 → 2), 처리량 1,641 → 1,990 req/s(+21%, VU 50, 3회 중앙값).
  - 대가: 서버 쪽 READ ONLY 강제가 사라져 readOnly 트랜잭션에서 실수로 쓰기 쿼리를 보내도 DB가 거부하지 않는다. Hibernate의 readOnly(플러시 안 함, 엔티티 변경 미반영)는 그대로다.

## 프록시와 실제 IP
- prod는 `server.forward-headers-strategy=native`로 프록시(Caddy)의 X-Forwarded-For에서 실제 IP를 읽는다(Tomcat 기본 신뢰 대역은 사설망 CIDR — 앱 포트를 외부에 직접 노출하지 않는다).
- `api.`에 Cloudflare 프록시(주황 구름)를 켜면 Caddy의 `trusted_proxies`에 Cloudflare 대역을 넣고 `CF-Connecting-IP`(또는 Cloudflare가 붙인 X-Forwarded-For)를 실제 IP로 쓰도록 설정해야 한다. 안 하면 모든 요청이 Cloudflare IP로 보여 IP 기반 로그인 잠금·조회수 중복 방지가 잘못 동작한다.

## CORS 허용 Origin
- 설정값 `app.cors.allowed-origin-patterns`(쉼표 구분)로 관리한다. 기본 프로필은 `localhost`/`127.0.0.1`, prod는 환경변수 `APP_CORS_ALLOWED_ORIGIN_PATTERNS`(비우면 브라우저 교차 출처 요청 불허, 모바일 앱은 Origin이 없어 무관).
- credentials를 허용하므로 넓은 와일드카드는 쓰지 않는다. prod는 호스트 와일드카드를 **맨 왼쪽 라벨에만** 허용하고, 그 오른쪽은 모두 와일드카드 없는 고정 라벨이 2개 이상이어야 한다. 어기면 기동 시 거부한다(`*`, `https://*`, `*:*`, `https://*.com`, `https://example.*`, `https://www.example.*`, `https://app.*.com` 거부, `https://*.example.com` 허용).
