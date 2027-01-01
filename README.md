# TerseLog

블로그 백엔드 REST API 서버입니다. 게시판·게시글·댓글·이미지 기능과 JWT 인증을 제공합니다.

## 기술 스택

| 구분 | 사용 기술 |
|---|---|
| Language / Build | Java 25 (Gradle toolchain), Gradle 9.9.4 wrapper |
| Framework | Spring Boot 4.2.1, Spring Security 7 |
| 인증 | JWT (jjwt 0.13.0) Access Token + Redis Refresh Token (HttpOnly 쿠키) |
| DB / ORM | MariaDB, Spring Data JPA (Hibernate 7), QueryDSL 7.9 (OpenFeign), Flyway, p6spy |
| Cache | Redis (Jedis) — Refresh Token·일회용 토큰 저장, 횟수 제한·잠금, 조회수 중복 방지 |
| JSON | Jackson 3 |
| API 문서 | springdoc-openapi 3.3 (Swagger UI) |
| 모니터링 | Spring Boot Actuator (내부 전용 관리 포트: health·info·metrics) |
| Test | JUnit 5, AssertJ, Mockito, Testcontainers |

## 주요 기능

- **인증**: 이메일·비밀번호 로그인, 토큰 갱신(Refresh Token 로테이션), 로그아웃. 비밀번호를 바꾸면 `tokenVersion`이 올라가 기존 Access/Refresh Token이 모두 무효화됩니다. 같은 IP에서 같은 이메일로 5번 연속 실패하면 15분 동안 그 IP의 그 계정 로그인을 막고, 같은 IP의 전체 실패가 첫 시도부터 15분 안에 50번을 넘으면 그 IP의 로그인을 막습니다(429). 남이 내 이메일로 일부러 틀려도 공격자 IP에서만 잠깁니다. 폐기된 Refresh Token이 다시 쓰이면 탈취로 보고 그 회원의 모든 세션(Access Token 포함)을 끊습니다.
- **소셜 로그인**: 구글·GitHub 계정으로 로그인하고, 처음이면 닉네임만 정해 가입합니다. 제공자와 TerseLog 양쪽에서 확인된 같은 이메일이면 기존 회원에 자동으로 연결합니다. 소셜로 가입한 회원은 비밀번호가 없고, 비밀번호 재설정 메일로 정할 수 있습니다. 키를 설정하지 않은 제공자는 꺼집니다.
- **회원**: 가입, 조회, 수정, 탈퇴, 비밀번호 변경, 권한 변경(ADMIN). 활성 관리자가 없으면 기동 시 `ADMIN_*` 설정으로 첫 관리자를 만들고, 마지막 관리자는 탈퇴할 수 없습니다. 별도 아이디 없이 이메일로 로그인하고, 닉네임은 한글·영문·숫자 2~20자입니다. 글·댓글 작성자로는 이메일 대신 닉네임이 보입니다. 탈퇴하면 글·댓글은 남고 작성자는 "탈퇴한 회원"으로 보이며, 같은 이메일·닉네임으로 다시 가입할 수 있습니다.
- **게시판**: 조회는 공개, 등록·수정·삭제는 ADMIN만 가능합니다. 게시판마다 글쓰기 권한(`writePermission`, 글쓰기 최소 역할: `USER` 로그인 회원 누구나, `ADMIN` 관리자만)을 정할 수 있습니다(등록 때 생략하면 `USER`, 수정 때는 필수). 메뉴에 보이는 아이콘(`icon`)도 고를 수 있습니다(생략하면 등록 때 `FOLDER`, 수정 때는 그대로).
- **게시글**: CRUD, 제목/내용 검색, 정렬(최신·댓글·조회순), 페이징. 같은 조회자(회원 ID, 비로그인은 IP)의 재조회는 24시간 동안 조회수를 올리지 않습니다. 글마다 공개 범위(`visibility`: `PUBLIC` 누구나, `PRIVATE` 나만 보기)를 정할 수 있고, 나만 보기 글은 관리자에게도 보이지 않습니다. 같은 게시판의 이전 글·다음 글을 이어 볼 수 있습니다.
- **임시저장**: 쓰는 중인 새 글을 서버에 저장해 두고 이어 씁니다. 회원마다 50개까지, 본인 것만 볼 수 있고, 게시하면 그 임시저장은 지워집니다.
- **일정과 알림**: 달력에 일정을 적습니다(종일·시각, 매일·매주·매달·매년 반복). 본인만 볼 수 있습니다. 시작 10분·1시간·하루 전에 사이트와 이메일로 알려 주고, 둘은 따로 끌 수 있습니다. 알림 메일은 하루 한도가 있고 넘으면 사이트로만 알립니다.
- **이미지 업로드**: 게시글 본문에 넣을 이미지를 올립니다(JPEG·PNG만, 최대 5MB·4096×4096 픽셀). 파일 형식은 확장자가 아니라 파일 내용으로 판별하고, 다시 인코딩해 EXIF(GPS 등) 메타데이터를 지웁니다. 회원별로 하루 업로드 개수·용량 한도가 있고, 서버 메모리를 지키기 위해 동시에 처리하는 이미지 수를 제한합니다(초과 시 503).
- **댓글**: 댓글과 대댓글. 대댓글이 달린 댓글을 지우면 "삭제된 댓글입니다."로 표시하고 대댓글은 남깁니다. 대댓글은 오래된 순으로 보여 주고, 댓글 목록에는 댓글마다 대댓글 수(`replyCount`)가 들어 있습니다.
- **요청 크기 제한**: JSON 등 요청 본문은 1MB까지 받습니다(`app.request.max-body-size`, 초과 시 413 `1006`). 이미지 업로드는 위의 업로드 제한을 따릅니다.

## API

서버를 띄운 뒤 **Swagger UI**(`http://localhost:8080/swagger-ui.html`)에서 API를 바로 호출해 볼 수 있습니다. 로그인 응답의 `accessToken`을 오른쪽 위 **Authorize**에 넣으면 인증이 필요한 API도 실행됩니다. OpenAPI JSON은 `/v3/api-docs`입니다.

게시글·댓글 응답에는 작성일(`createAt`)과 수정일(`updateAt`)이 UTC 기준 ISO 형식(`2026-12-14T10:00:00Z`)으로 들어 있습니다. 화면에서는 브라우저가 사용자 시간대(한국 시간 등)로 바꿔 보여 줍니다.

모든 응답은 `ResponseDto` 형식(`success`, `status`, `code`, `message`, `data`, `traceId`)으로 감싸서 반환합니다. `traceId`는 요청 추적 ID로 응답 헤더 `X-Trace-Id`와 같은 값이며(필터를 거치지 않으면 null), 오류를 신고할 때 이 값을 알려 주면 해당 요청의 로그를 찾을 수 있습니다. 인증이 필요한 요청은 `Authorization: Bearer {accessToken}` 헤더를 보냅니다.

### 인증 `/api/v1/auth`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| POST | `/login` | 이메일로 로그인 (`{"email","password"}`. Access Token 반환, Refresh Token 쿠키 발급, 연속 실패 시 잠금) | 공개 |
| POST | `/refresh` | 토큰 갱신 | 공개(쿠키) |
| POST | `/logout` | 로그아웃 | 공개 |
| POST | `/password-reset` | 비밀번호 재설정 메일 요청 (`{"email"}`. 가입 여부와 관계없이 같은 200, 요청이 많으면 429) | 공개 |
| POST | `/password-reset/confirm` | 비밀번호 재설정 (`{"token","newPassword"}`, 메일 링크의 토큰. 30분·1회용, 기존 토큰 모두 무효화, 구글·GitHub 연결 해제. 이메일 인증도 함께 처리) | 공개 |
| POST | `/email-verification` | 인증 메일 재발송 (`{"email"}`. 가입 여부와 관계없이 같은 200, 요청이 많으면 429) | 공개 |
| POST | `/email-verification/confirm` | 이메일 인증 (`{"token"}`, 메일 링크의 토큰. 24시간·1회용) | 공개 |
| POST | `/logout-all` | 모든 기기에서 로그아웃 (이 회원의 모든 Access·Refresh Token 무효화) | 로그인 |

가입하면 이메일로 인증 링크를 보내고, **인증하기 전에는 로그인할 수 없습니다**(비밀번호가 맞으면 403 `a022`). 이메일을 바꾸면 새 주소로 다시 인증해야 합니다(현재 로그인은 유지). 인증 메일을 보낼 수 없는 환경은 `app.email-verification.required=false`로 끕니다.

### 소셜 로그인 `/api/v1/auth/oauth`
`{provider}`는 `google` 또는 `github`입니다. 자세한 흐름은 [`docs/auth.md`](docs/auth.md) "소셜 로그인"에 있습니다.

| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/providers` | 쓸 수 있는 제공자 목록 (키가 설정된 것만) | 공개 |
| POST | `/{provider}/start` | 로그인 시작 (`data.authorizationUrl`로 브라우저를 보냄. 키가 없는 제공자는 503 `a036`, 요청이 많으면 429 `a037`) | 공개 |
| POST | `/{provider}/login` | 로그인 (`{"code","state"}`, 제공자가 돌려준 값. 회원이면 Access Token과 Refresh Token 쿠키, 처음이면 `signupToken`과 `email`(200 `a030`)) | 공개 |
| POST | `/signup` | 가입하고 로그인 (`{"signupToken","nickname"}`. 가입 횟수 제한은 회원가입과 함께 셈) | 공개 |
| GET | `/accounts` | 내 계정에 연결된 제공자 | 로그인 |
| POST | `/{provider}/withdraw/start` | 비밀번호가 없는 회원의 탈퇴 확인 시작 | 로그인 |
| POST | `/{provider}/withdraw` | 제공자에게 확인받아 탈퇴 (`{"code","state"}`. 연결되지 않은 계정이면 403 `a038`) | 로그인 |

### 회원 `/api/v1/users`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| POST | `/` | 회원가입 (`{"email","nickname","password"}`. `data`는 새 회원 id, 인증 메일 발송. 같은 IP 1시간 5번이나 하루 10번을 넘으면 429 `u017`, 운영자로 오해할 닉네임은 400 `u018`) | 공개 |
| GET | `/` | 전체 회원 목록 | ADMIN |
| GET | `/me` | 내 정보 | 로그인 |
| GET | `/{id}` | 회원 조회 | 본인·ADMIN |
| PUT | `/{id}` | 프로필(닉네임) 수정 | 본인·ADMIN |
| PATCH | `/{id}/account` | 이메일 변경 (`{"email","currentPassword"}`. 요청한 사람의 현재 비밀번호 `currentPassword` 필요. 관리자가 타인을 바꿀 때는 관리자 자신의 비밀번호. 같은 IP의 하루 메일 요청 한도를 넘으면 429 `a026`) | 본인·ADMIN |
| PATCH | `/{id}/password` | 비밀번호 변경 | 본인 |
| DELETE | `/{id}` | 회원 탈퇴 (본문에 요청한 사람의 현재 비밀번호 `currentPassword` 필요. 관리자가 타인을 탈퇴시킬 때는 관리자 자신의 비밀번호. 비밀번호가 없는 회원은 400 `u019`이고 위의 소셜 로그인 탈퇴를 씀. 익명화, 글·댓글 유지. 마지막 관리자면 409 `u016`) | 본인·ADMIN |
| PATCH | `/{id}/role` | 권한 변경 (`{"role":"USER"}` 또는 `"ADMIN"`. 자신의 권한은 403 `u015`, 같은 역할이면 변경 없이 200, 관리자 권한을 회수하면 대상의 기존 토큰 무효화) | ADMIN |

### 게시판 `/api/v1/boards`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/` | 게시판 목록 | 공개 |
| GET | `/{boardId}` | 게시판 조회 | 공개 |
| POST | `/` | 게시판 등록 (`data`는 새 게시판 id) | ADMIN |
| PUT | `/{boardId}` | 게시판 수정 | ADMIN |
| DELETE | `/{boardId}` | 게시판 삭제 (게시글이 있으면 409) | ADMIN |
| GET | `/{boardId}/posts` | 게시글 목록 (검색·정렬·페이징, 본문 대신 마크다운 기호를 걷어낸 앞 100자 미리보기, 없는 게시판이면 404) | 공개 |
| POST | `/{boardId}/posts` | 게시글 등록 (`data`는 새 게시글 id, `draftId`를 함께 보내면 그 임시저장을 지움, `visibility`를 생략하면 `PUBLIC`, 게시판 글쓰기 권한이 없으면 403, 회원별 1분 10개를 넘으면 429 `p013`) | 로그인 |

### 게시글 `/api/v1/posts`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/{postId}` | 게시글 조회 (`?countView=false`면 조회수를 올리지 않음, 남의 나만 보기 글은 404) | 공개 |
| GET | `/{postId}/adjacent` | 같은 게시판의 이전 글·다음 글 (번호와 제목, 없으면 null) | 공개 |
| PUT | `/{postId}` | 게시글 수정 (`visibility`를 생략하면 지금 공개 범위를 유지) | 작성자·ADMIN |
| DELETE | `/{postId}` | 게시글 삭제 (댓글 함께 삭제) | 작성자·ADMIN |

본문은 **마크다운 원문**으로 저장합니다. 서버는 HTML을 거르지 않고, 프론트가 화면에 그릴 때 `markdown-it`(원시 HTML 비활성) → `DOMPurify` 순서로 안전한 HTML을 만듭니다. 제목·댓글·닉네임·미리보기는 일반 텍스트로만 출력합니다.

목록 쿼리 파라미터:

| 파라미터 | 값 | 기본값 |
|---|---|---|
| `searchType` | `TITLE`, `CONTENT` | 없음 |
| `keyValue` | 검색어 | 없음 |
| `sortType` | `RECENT`, `COMMENT`(댓글), `HITS`(조회) | `RECENT` |
| `page` | 1부터 시작 | 1 |
| `size` | 최대 100 | 10 |

### 임시저장 `/api/v1/drafts`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/` | 내 임시저장 목록 (최근에 저장한 순서로 모두) | 로그인 |
| GET | `/{draftId}` | 임시저장 조회 (남의 것은 404) | 본인 |
| POST | `/` | 임시저장 등록 (`{"title","content","boardId","visibility"}`. 제목·본문은 빈 문자열도 되고 `boardId`·`visibility`는 생략 가능, `data`는 새 임시저장 id) | 로그인 |
| PUT | `/{draftId}` | 임시저장 수정 | 본인 |
| DELETE | `/{draftId}` | 임시저장 삭제 | 본인 |

### 일정 `/api/v1/schedules`
날짜(`YYYY-MM-DD`)와 시각(`HH:mm`)은 한국 시간입니다.

| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/?from=&to=` | 기간 안의 내 일정 (양 끝 포함, 최대 100일. 반복 일정은 열리는 날마다 하나씩) | 로그인 |
| POST | `/` | 일정 추가 (`{"title","memo","date","time","repeat","reminders"}`. `time`이 null이면 종일, `data`는 새 일정 id) | 로그인 |
| PUT | `/{scheduleId}` | 일정 수정 (반복 일정은 모든 날이 함께 바뀜) | 본인 |
| DELETE | `/{scheduleId}` | 일정 삭제 | 본인 |

### 알림 `/api/v1/alerts`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/` | 최근 알림 30개 | 로그인 |
| GET | `/unread-count` | 읽지 않은 알림 수 | 로그인 |
| PATCH | `/{alertId}/read` | 알림 읽음 | 본인 |
| PATCH | `/read` | 모두 읽음 | 로그인 |
| GET | `/settings` | 알림 설정 조회 (`site` 사이트, `email` 이메일) | 로그인 |
| PUT | `/settings` | 알림 설정 변경 | 로그인 |

### 댓글 `/api/v1/posts/{postId}/comments`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/` | 댓글 목록 (대댓글 수 포함) | 공개 |
| GET | `/{commentId}/replies` | 대댓글 목록(오래된 순) | 공개 |
| POST | `/` | 댓글·대댓글 등록 (`data`는 새 댓글 id, 회원별 1분 10개를 넘으면 429 `c010`) | 로그인 |
| PUT | `/{commentId}` | 댓글 수정 | 작성자·ADMIN |
| DELETE | `/{commentId}` | 댓글 삭제 (대댓글이 있으면 삭제 표시만) | 작성자·ADMIN |

### 이미지

| Method | Path | 설명 | 권한 |
|---|---|---|---|
| POST | `/api/v1/images` | 이미지 업로드 (`multipart/form-data`, 파트 이름 `file`). 응답 `url`은 `/images/{UUID}.{확장자}`(공개 주소를 설정하면 `https://api.../images/...`) | 로그인 |
| GET | `/images/{파일 이름}` | 업로드한 이미지 파일. 공개 글에 쓰인 이미지는 누구나, 나만 보기 글·임시저장의 이미지는 본인만 (볼 수 없으면 404) | 공개 |
| DELETE | `/api/v1/images/{파일 이름}` | 이미지 삭제 (올린 본인·ADMIN). 게시글 본문에서 쓰는 이미지는 409, 업로드 한도는 되돌리지 않음 | 로그인 |

이미지는 서버 디스크(`app.image.upload-dir`, 기본 `uploads/images`)에 저장합니다. 응답 `url`은 `app.image.public-base-url`(운영 `APP_IMAGE_PUBLIC_BASE_URL`)을 설정하면 그 주소를 붙인 절대 주소이고, 비우면 서버 기준 경로라 클라이언트가 API 주소를 앞에 붙여 씁니다.
글에 쓰이지 않는 이미지(업로드 후 글을 저장하지 않았거나, 글을 고치거나 지워 더 쓰이지 않게 된 이미지)는 올린 지 하루가 지나면 매일 새벽(한국 04:00) 정리 작업이 지웁니다(`app.image.orphan-grace`, `app.image.cleanup-cron`).

## 실행 방법

### 사전 준비
- JDK 25 (기본 JDK 버전이 달라도 Gradle toolchain이 25로 빌드합니다)
- [Docker Desktop](https://www.docker.com/products/docker-desktop/) (MariaDB·Redis를 컨테이너로 띄웁니다). 설치하고 **실행 중**이어야 합니다.
- 로컬에 MariaDB/Redis가 이미 3306/6379 포트로(또는 다른 프로그램이 1025/8025 포트를) 쓰고 있으면 포트 충돌로 `docker compose up`이 실패하니 먼저 중지합니다.

### 처음 실행 (새 PC)
```bash
# 1. 로컬 설정 파일 만들기 (.env는 git에 올라가지 않습니다)
cp .env.example .env

# 2. MariaDB(11.4)·Redis(7)·Mailpit 실행. 포트는 이 PC(127.0.0.1)에서만 열립니다
#    Mailpit은 로컬 메일 서버입니다. 가입 인증·비밀번호 재설정 메일은 밖으로 나가지 않고 http://localhost:8025 에서 볼 수 있습니다
docker compose up -d

# 3. 두 서비스가 healthy인지 확인
docker compose ps

# 4. 앱 실행 (프로젝트 루트에서)
./gradlew bootRun
```

IntelliJ에서는 `TerselogApplication`을 그대로 실행하면 됩니다. 작업 디렉터리가 프로젝트 루트여야 `.env`를 읽습니다(기본값).

`.env`의 `ADMIN_EMAIL`·`ADMIN_NICKNAME`·`ADMIN_PASSWORD`는 첫 관리자 계정입니다. 활성 관리자가 없을 때 기동하면 이 값으로 관리자를 만들고(이미 있으면 무시), 모두 비우면 경고만 남기고 기동합니다. 값이 일부만 있거나 회원가입 규칙에 맞지 않거나 같은 이메일·닉네임 회원이 있으면 로컬은 경고 후 관리자 없이, 운영(prod)은 기동을 실패합니다. 기존 회원을 관리자로 올리지 않습니다.

`.env`의 DB 이름·계정은 컨테이너를 처음 만들 때 적용됩니다. 값을 바꿨다면 `docker compose down -v`로 데이터를 지운 뒤 다시 띄웁니다. `JWT_SECRET`이 없으면 기동 시 `Could not resolve placeholder 'JWT_SECRET'` 오류로 실패합니다.

### 종료·초기화
```bash
docker compose down        # 컨테이너 중지 (데이터는 볼륨에 남음)
docker compose down -v     # 컨테이너와 DB·Redis 데이터까지 삭제
```

### 명령어
```bash
./gradlew bootRun          # 실행
./gradlew compileJava      # 컴파일 + QueryDSL Q클래스 생성 (build/generated/querydsl)
./gradlew test             # 테스트
./gradlew clean            # 빌드 결과물(Q클래스 포함) 정리
```

테스트는 **Docker만 실행 중이면** 됩니다. `contextLoads`, `*DbTest`, `*RedisTest`는 테스트 전용 MariaDB·Redis 컨테이너를 자동으로 띄우고 끝나면 지우므로(Testcontainers), `docker compose up -d`나 `.env`가 필요 없고 개발용 DB의 데이터도 건드리지 않습니다.

## 프로필

| 프로필 | 설명 |
|---|---|
| 기본 | 로컬 개발. p6spy SQL 로그, 프로젝트 루트의 `.env` 로드, CORS는 `localhost`/`127.0.0.1` 허용 |
| `prod` | p6spy 비활성. 접속 정보와 비밀값은 환경변수로만 받고, 필수 값이 없으면 기동 시 바로 실패 |

`prod` 환경변수:

| 변수 | 필수 |
|---|---|
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | O |
| `JWT_SECRET` | O (`.env.example`의 로컬 예시값이면 기동 실패) |
| `SPRING_DATA_REDIS_HOST` | O |
| `SPRING_DATA_REDIS_PORT` | X (기본 6379) |
| `SPRING_DATA_REDIS_PASSWORD` | X |
| `APP_CORS_ALLOWED_ORIGIN_PATTERNS` | X (쉼표 구분. 비우면 교차 출처 요청 불허, `*` 패턴은 거부) |
| `SPRINGDOC_ENABLED` | X (기본 `false`. `true`면 운영에서도 Swagger UI와 API 문서를 연다) |
| `APP_IMAGE_UPLOAD_DIR` | X (기본 실행 위치의 `uploads/images`. 컨테이너라면 볼륨을 붙인 경로로 지정) |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | 이메일 인증을 쓰면 O (가입 인증·비밀번호 재설정 메일 SMTP. STARTTLS 필수) |
| `APP_EMAIL_VERIFICATION_REQUIRED` | X (기본 `true`. `true`면 SMTP·`APP_EMAIL_VERIFICATION_LINK_BASE`·`APP_MAIL_FROM`이 없을 때 기동 실패. `false`면 가입 즉시 인증된 것으로 봄) |
| `APP_EMAIL_VERIFICATION_LINK_BASE` | 이메일 인증을 쓰면 O (프론트 인증 페이지 주소(https), 메일 링크는 `{주소}?token=...`) |
| `APP_PASSWORD_RESET_LINK_BASE`, `APP_MAIL_FROM` | SMTP를 주면 O (프론트 재설정 페이지 주소(https, 메일 링크는 `{주소}?token=...`)와 보내는 사람 주소) |
| `APP_IMAGE_PUBLIC_BASE_URL` | X (예: `https://api.example.com`. 업로드 응답 `url`을 절대 주소로 준다. 프론트와 API 도메인이 다르면 지정) |
| `ADMIN_EMAIL`, `ADMIN_NICKNAME`, `ADMIN_PASSWORD` | X (활성 관리자가 없을 때 첫 관리자 생성. 값이 잘못됐으면 기동 실패, `ADMIN_PASSWORD`가 `.env.example` 예시값이면 기동 실패. 관리자를 만든 뒤 제거 권장) |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | X (비우면 그 제공자의 소셜 로그인이 꺼짐. ID와 SECRET 중 하나만 있으면 기동 실패) |
| `APP_OAUTH_REDIRECT_BASE` | 소셜 로그인 키를 주면 O (프론트 콜백 주소(https). 예: `https://terselog.com/oauth/callback`, 제공자에는 뒤에 `/google`, `/github`를 붙여 등록) |
| `MANAGEMENT_SERVER_PORT`, `MANAGEMENT_SERVER_ADDRESS` | X (Actuator 관리 포트, 기본 `8081`·`127.0.0.1`. 컨테이너는 주소를 `0.0.0.0`으로 바꾸고 호스트 `127.0.0.1`에만 publish. 앱 포트와 같으면 기동 실패, `docs/environment.md` "Actuator(관리 포트)") |

```bash
java -jar build/libs/*.jar --spring.profiles.active=prod
```

실제 서버에 처음 배포하는 순서(서버 만들기부터 백업까지)는 [`docs/deploy.md`](docs/deploy.md)에 있습니다.

## DB 스키마

모든 프로필에서 Flyway가 기동 시 `src/main/resources/db/migration`의 마이그레이션을 적용하고, Hibernate는 엔티티와 스키마가 맞는지만 확인합니다(`ddl-auto=validate`).

- 빈 DB(새 PC, 운영 첫 배포)는 `V1__baseline.sql`부터 실행해 전체 스키마를 만듭니다.
- Flyway 도입 전부터 테이블이 있던 **로컬** DB는 V1을 건너뛰고 기준점만 기록합니다(`baseline-on-migrate`). 이런 DB는 제약 이름이 V1과 달라 이후 마이그레이션에서 문제가 될 수 있으니, 데이터가 필요 없으면 `docker compose down -v` 후 `docker compose up -d`로 새로 만들어 V1부터 적용하는 것을 권장합니다.
- 운영(prod)은 기준점 자동 기록을 끕니다(`baseline-on-migrate=false`). 첫 배포는 빈 스키마에서 V1부터 적용합니다.
- 스키마를 바꿀 때는 엔티티와 함께 `V{n}__설명.sql`(예: `V2__add_post_pinned.sql`)을 새로 추가합니다. 이미 적용된 파일은 고치지 않습니다.

## 프로젝트 구조

```
com.devterse.terselog
└── api/
    ├── auth/     로그인·소셜 로그인·토큰 갱신·로그아웃, 비밀번호 변경, JWT 필터
    ├── user/     회원 (탈퇴 시 이벤트 발행 → 토큰 정리는 auth가 처리)
    ├── board/    게시판
    ├── post/     게시글 (QueryDSL 검색·정렬·페이징), 임시저장
    ├── comment/  댓글·대댓글
    ├── schedule/ 일정, 반복, 알릴 시각
    ├── alert/    알림 (목록·읽음·설정, 메일 발송. 다른 도메인이 보내 달라고 부른다)
    ├── image/    이미지 업로드·삭제, 글에 쓰이지 않는 이미지 정리 (저장소 인터페이스 + 로컬 디스크 구현)
    ├── common/   공통 응답(ResponseDto), 예외 처리, BaseEntity, 보안 도구(SecurityUtil)
    └── config/   Security, QueryDSL, JPA Auditing, 비동기·예약 작업, OpenAPI, 정적 파일(이미지) 설정, 운영 환경변수 검사
```

도메인 패키지는 `controller / service / repository / entity / dto(request, response) / constants / exception`으로 나뉩니다.

## 트러블슈팅

### 1. 좋아요 동시 요청 시 데드락

> 좋아요 기능은 2026-12-20에 제거했습니다. 같은 락 순서는 댓글 등록·삭제와 게시글 수정·삭제에 그대로 남아 있습니다(아래 "같은 원인이 댓글에도 있었음").

**문제**
같은 사용자가 좋아요를 동시에 10번 보내는 테스트에서 6건이 500 오류로 끝났습니다. 좋아요 수와 실제 좋아요 행 수는 맞았지만, 사용자에게는 서버 오류가 보였습니다.

**원인**
서버 로그에서 MariaDB `Deadlock found when trying to get lock (1213)`을 확인했습니다.
1. 좋아요 INSERT는 외래키 검사를 위해 부모인 게시글 행에 공유 락(S)을 겁니다.
2. 이어서 좋아요 수를 올리는 UPDATE는 같은 게시글 행에 배타 락(X)을 요청합니다.
3. 여러 트랜잭션이 공유 락을 쥔 채 서로의 배타 락을 기다리면서 데드락이 났습니다.

**해결**
- 좋아요와 취소 모두 트랜잭션 시작 시 게시글 행을 먼저 배타 락으로 잡도록 했습니다(`SELECT ... FOR UPDATE`, 당시에는 본문을 읽지 않고 좋아요 수만 읽는 `PostRepository.findLikeCountByIdForUpdate`를 썼습니다. 지금은 댓글 등록·수정·삭제가 같은 방식으로 id만 읽는 `PostRepository.lockById`를 씁니다). 락을 잡는 순서가 통일되어 같은 글의 좋아요 처리가 차례로 실행됐습니다.
- 락을 잡은 뒤 "이미 눌렀는지" 확인하므로 같은 요청이 동시에 와도 한 건만 저장됩니다(멱등). `(post_id, user_id)` 유니크 제약은 최후의 안전장치로 둡니다.
- 혹시 남는 락 충돌(`PessimisticLockingFailureException`)은 500 대신 409로 응답하도록 공통 예외 처리를 추가했습니다.

**결과**
- 같은 사용자의 동시 요청 20건: 모두 200
- 사용자 8명의 좋아요·취소 동시 요청 48건: 모두 200
- 데드락 0건, 좋아요 수와 실제 행 수 일치

**같은 원인이 댓글에도 있었음**
댓글 등록도 "댓글 INSERT(FK 검사로 게시글 행 공유 락) → 댓글 수 UPDATE(배타 락)" 구조라서 같은 문제가 있었습니다. 같은 글에 댓글 30건을 동시에 보내자 19건이 데드락으로 실패했습니다. 댓글 등록·삭제와 게시글 삭제도 게시글 행 락을 먼저 잡도록 락 순서를 통일했습니다.
- 수정 후 같은 요청 30건 모두 201, 데드락 0건, 댓글 수와 실제 댓글 수 일치
- 회원 10명이 동시에 요청하는 DB 테스트(`PostConcurrencyDbTest`)를 추가했습니다. 수정 전 코드에서는 30건 중 25건이 실패하고, 수정 후에는 모두 성공합니다.

### 2. 비밀번호를 바꿔도 기존 토큰이 계속 유효함

**문제**
JWT는 서버에 상태를 두지 않아서, 비밀번호를 바꾸거나 탈퇴해도 이미 발급된 Access Token과 Refresh Token을 만료 전까지 그대로 쓸 수 있었습니다. 토큰이 유출되면 비밀번호를 바꿔도 막을 방법이 없었습니다.

**해결**
- 회원에 `tokenVersion`을 두고 Access Token 클레임과 Refresh Token(Redis 값)에 함께 담습니다.
- 비밀번호 변경·탈퇴 시 `tokenVersion`을 올립니다. JWT 필터는 요청마다 회원의 현재 버전과 토큰의 버전을 비교해, 다르면 인증하지 않습니다.
- Refresh Token은 회원별 Set에도 저장해 두고 일괄 삭제합니다. 이 삭제는 **트랜잭션 커밋 후**(`TransactionSynchronization.afterCommit`) 실행해, 비밀번호 변경이 롤백되면 세션도 유지되게 했습니다.
- Refresh Token은 `/refresh` 때마다 Redis `GETDEL`로 꺼내고 새로 발급합니다(로테이션). 같은 토큰을 두 번 쓸 수 없습니다.

**결과**
비밀번호를 바꾸거나 탈퇴한 직후 기존 토큰으로 요청하면 401이 됩니다.

### 3. 동시 요청 시 조회수·댓글 수 누락

**문제**
조회수와 댓글 수를 엔티티에서 `viewCnt++`처럼 올리고 있었습니다. 이 방식은 "읽기 → 1 더하기 → 쓰기"라서, 같은 글에 요청이 동시에 오면 두 요청이 같은 값을 읽고 둘 다 +1한 값을 써서 증가분이 사라질 수 있습니다(갱신 손실).

**해결**
- 카운터는 엔티티 변경 대신 DB에서 한 번에 계산하는 원자적 UPDATE로 바꿨습니다.
  ```sql
  update Post p set p.viewCnt = p.viewCnt + 1 where p.id = :id
  ```
- QueryDSL 원자 UPDATE 전에 `em.flush()`로 대기 중인 변경을 먼저 반영하고, 갱신 뒤에는 `em.clear()`로 영속성 컨텍스트를 비워 이전 값이 남지 않게 했습니다.
- 조회수는 같은 조회자(회원 ID, 비로그인은 IP)의 재조회를 24시간 동안 세지 않도록 Redis `SET NX` + TTL로 중복을 걸렀습니다. Redis에 문제가 생겨도 게시글 조회는 성공하고 조회수만 올리지 않습니다.

### 4. 댓글을 지우면 다른 사람의 대댓글까지 사라짐

**문제**
댓글과 대댓글이 `cascade = ALL, orphanRemoval = true`로 묶여 있어서, 부모 댓글을 지우면 **다른 사람이 단 대댓글까지 함께 삭제**됐습니다. 또 게시글의 댓글 수는 1만 줄어서, 함께 지워진 대댓글 수만큼 실제 댓글 수와 어긋났습니다.

**해결**
- 대댓글이 있는 부모 댓글은 행을 지우지 않고 **삭제 표시**(소프트 삭제)만 합니다. 응답에서는 본문을 "삭제된 댓글입니다."로, 작성자를 비공개로 바꿔 보여 줍니다.
- 대댓글은 바로 지우고, 삭제 표시된 부모의 마지막 대댓글이었다면 부모도 함께 지웁니다.
- 댓글 수는 "삭제되지 않은 댓글 수"로 정의하고 원자적 UPDATE로 맞춥니다.

### 5. 이미지 업로드 위장 파일

**문제 (설계 시 고려)**
업로드 파일의 형식을 확장자나 클라이언트가 보낸 `Content-Type`으로 판단하면, HTML·스크립트를 `.png`로 위장해 올릴 수 있습니다. 이 파일이 같은 도메인에서 열리면 XSS로 이어질 수 있습니다. SVG도 이미지지만 안에 스크립트를 넣을 수 있습니다.

**해결**
- 파일 앞부분의 **매직 바이트**(파일 시그니처)로 JPEG·PNG만 허용합니다(`ImageType`). SVG는 스크립트 위험으로, GIF·WEBP는 JDK로 안전하게 다시 인코딩할 수 없어 받지 않습니다.
- 디코드 후 같은 형식으로 **다시 인코딩**해 EXIF(GPS·기기 정보)·텍스트 청크·이미지 뒤에 덧붙인 데이터를 지웁니다(`ImageSanitizer`). JPEG의 회전 정보는 픽셀에 반영합니다.
- 디코드 전에 헤더의 해상도로 픽셀 수 상한(4096×4096)을 확인해 압축 폭탄을 막고(413), 동시에 디코드하는 이미지 수를 제한해(초과 시 503) 메모리 부족을 막습니다. 회원별 하루 업로드 개수·용량 한도도 있습니다(429).
- 원래 파일 이름은 쓰지 않고 `UUID + 판별한 확장자`로 저장합니다. 경로 조작과 덮어쓰기를 막습니다.
- 크기는 5MB로 제한하고(초과 시 413), 응답에 `X-Content-Type-Options: nosniff`를 붙여 브라우저가 형식을 추측하지 않게 합니다.

**결과**
HTML을 `.png`로 위장한 파일과 SVG는 415, 6MB 파일은 413으로 거부되는 것을 확인했습니다.
