# TerseLog

블로그 백엔드 REST API 서버입니다. 게시판·게시글·댓글 기능과 JWT 인증, Redis Pub/Sub 기반 실시간 채팅(개발 중)을 제공합니다.

## 기술 스택

| 구분 | 사용 기술 |
|---|---|
| Language / Build | Java 17 (Gradle toolchain), Gradle 8.10 wrapper |
| Framework | Spring Boot 3.2.1, Spring Security 6 |
| 인증 | JWT (jjwt 0.12.6) Access Token + Redis Refresh Token (HttpOnly 쿠키) |
| DB / ORM | MariaDB, Spring Data JPA (Hibernate 6), QueryDSL 5.0.0 (jakarta), p6spy |
| Cache / Messaging | Redis (Jedis) — Refresh Token 저장, 채팅 Pub/Sub |
| 실시간 | WebSocket (STOMP + SockJS) |
| API 문서 | springdoc-openapi 2.3 (Swagger UI) |
| Test | JUnit 5, AssertJ, Mockito |

## 주요 기능

- **인증**: 로그인, 토큰 갱신(Refresh Token 로테이션), 로그아웃. 비밀번호를 바꾸면 `tokenVersion`이 올라가 기존 Access/Refresh Token이 모두 무효화됩니다. 같은 아이디로 5번 연속 실패하면 15분 동안 로그인을 막습니다(429).
- **회원**: 가입, 조회, 수정, 탈퇴, 비밀번호 변경. 아이디는 영문 소문자·숫자·밑줄 4~20자, 닉네임은 한글·영문·숫자 2~20자입니다. 글·댓글 작성자로는 로그인 아이디 대신 닉네임이 보입니다. 탈퇴하면 글·댓글은 남고 작성자는 "탈퇴한 회원"으로 보이며, 같은 아이디·이메일·닉네임으로 다시 가입할 수 있습니다.
- **게시판**: 조회는 공개, 등록·수정·삭제는 ADMIN만 가능합니다.
- **게시글**: CRUD, 제목/내용 검색, 정렬(최신·좋아요·댓글·조회순), 페이징. 같은 조회자(회원 ID, 비로그인은 IP)의 재조회는 24시간 동안 조회수를 올리지 않습니다.
- **좋아요**: 한 회원은 한 글에 한 번만 누를 수 있습니다. 여러 번 눌러도 결과가 같고(멱등), 동시에 눌러도 좋아요 수가 어긋나지 않습니다. 게시글 조회 응답의 `liked`로 내가 눌렀는지 알 수 있습니다.
- **이미지 업로드**: 게시글 본문에 넣을 이미지를 올립니다(JPEG·PNG·GIF·WEBP, 최대 5MB). 파일 형식은 확장자가 아니라 파일 내용으로 판별합니다.
- **마이페이지**: 내가 쓴 글·댓글 목록.
- **댓글**: 댓글과 대댓글. 대댓글이 달린 댓글을 지우면 "삭제된 댓글입니다."로 표시하고 대댓글은 남깁니다. 대댓글은 오래된 순으로 보여 주고, 댓글 목록에는 댓글마다 대댓글 수(`replyCount`)가 들어 있습니다.
- **채팅**: 채팅방 생성, STOMP 메시지 송수신, Redis Pub/Sub으로 인스턴스 간 전파. *(개발 중)*

## API

서버를 띄운 뒤 **Swagger UI**(`http://localhost:8080/swagger-ui.html`)에서 API를 바로 호출해 볼 수 있습니다. 로그인 응답의 `accessToken`을 오른쪽 위 **Authorize**에 넣으면 인증이 필요한 API도 실행됩니다. OpenAPI JSON은 `/v3/api-docs`입니다.

게시글·댓글 응답에는 작성일(`createAt`)과 수정일(`updateAt`)이 ISO 형식으로 들어 있습니다.

모든 응답은 `ResponseDto` 형식(`success`, `status`, `code`, `message`, `data`)으로 감싸서 반환합니다. 인증이 필요한 요청은 `Authorization: Bearer {accessToken}` 헤더를 보냅니다.

### 인증 `/api/v1/auth`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| POST | `/login` | 로그인 (Access Token 반환, Refresh Token 쿠키 발급, 연속 실패 시 잠금) | 공개 |
| POST | `/refresh` | 토큰 갱신 | 공개(쿠키) |
| POST | `/logout` | 로그아웃 | 공개 |

### 회원 `/api/v1/users`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| POST | `/` | 회원가입 | 공개 |
| GET | `/` | 전체 회원 목록 | ADMIN |
| GET | `/me` | 내 정보 | 로그인 |
| GET | `/{id}` | 회원 조회 | 본인·ADMIN |
| PUT | `/{id}` | 회원 수정 | 본인·ADMIN |
| PATCH | `/{id}/password` | 비밀번호 변경 | 본인 |
| DELETE | `/{id}` | 회원 탈퇴 (익명화, 글·댓글 유지) | 본인·ADMIN |
| GET | `/me/posts` | 내 글 목록 (최신순, 페이징) | 로그인 |
| GET | `/me/comments` | 내 댓글 목록 (최신순, 게시글 제목 포함, 페이징) | 로그인 |

### 게시판 `/api/v1/boards`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/` | 게시판 목록 | 공개 |
| GET | `/{boardId}` | 게시판 조회 | 공개 |
| POST | `/` | 게시판 등록 | ADMIN |
| PUT | `/{boardId}` | 게시판 수정 | ADMIN |
| DELETE | `/{boardId}` | 게시판 삭제 (게시글이 있으면 409) | ADMIN |

### 게시글 `/api/v1/posts`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/board/{boardId}` | 게시글 목록 (검색·정렬·페이징, 본문 대신 앞 100자 미리보기) | 공개 |
| GET | `/{postId}` | 게시글 조회 | 공개 |
| POST | `/board/{boardId}` | 게시글 등록 | 로그인 |
| PUT | `/{postId}` | 게시글 수정 | 작성자·ADMIN |
| DELETE | `/{postId}` | 게시글 삭제 (댓글·좋아요 함께 삭제) | 작성자·ADMIN |
| POST | `/{postId}/likes` | 좋아요 (`liked`, `likeCnt` 반환) | 로그인 |
| DELETE | `/{postId}/likes` | 좋아요 취소 | 로그인 |

목록 쿼리 파라미터:

| 파라미터 | 값 | 기본값 |
|---|---|---|
| `searchType` | `TITLE`, `CONTENT` | 없음 |
| `keyValue` | 검색어 | 없음 |
| `sortType` | `RECENT`, `GREAT`(좋아요), `COMMENT`, `HITS`(조회) | `RECENT` |
| `page` | 1부터 시작 | 1 |
| `size` | 최대 100 | 10 |

### 댓글 `/api/v1/posts/{postId}/comments`
| Method | Path | 설명 | 권한 |
|---|---|---|---|
| GET | `/` | 댓글 목록 (대댓글 수 포함) | 공개 |
| GET | `/{commentId}/replies` | 대댓글 목록(오래된 순) | 공개 |
| POST | `/` | 댓글·대댓글 등록 | 로그인 |
| PUT | `/{commentId}` | 댓글 수정 | 작성자·ADMIN |
| DELETE | `/{commentId}` | 댓글 삭제 (대댓글이 있으면 삭제 표시만) | 작성자·ADMIN |

### 이미지

| Method | Path | 설명 | 권한 |
|---|---|---|---|
| POST | `/api/v1/images` | 이미지 업로드 (`multipart/form-data`, 파트 이름 `file`). 응답 `url`은 `/images/{UUID}.{확장자}` | 로그인 |
| GET | `/images/{파일 이름}` | 업로드한 이미지 파일 | 공개 |

이미지는 서버 디스크(`app.image.upload-dir`, 기본 `uploads/images`)에 저장합니다. 응답 `url`은 서버 기준 경로이므로 클라이언트가 API 주소를 앞에 붙여 씁니다.

### 채팅
| 종류 | 경로 | 설명 |
|---|---|---|
| POST | `/api/v1/rooms` | 채팅방 생성 (생성자는 자동으로 멤버 등록) |
| GET | `/api/v1/rooms` | 채팅방 목록 *(미완성)* |
| WebSocket | `/ws-chat` (SockJS) | 연결 엔드포인트 (JWT로 인증) |
| SEND | `/pub/chat/message` | 메시지 전송 |
| SUBSCRIBE | `/sub/chat/room/{roomId}` | 방 메시지 수신 (활성 멤버만) |
| SUBSCRIBE | `/user/queue/errors` | 내 메시지 처리 오류 수신 |

메시지 흐름: `/pub/chat/message` → 멤버 확인·저장 → 커밋 후 Redis `chat:room:{id}` 발행 → 구독자가 `/sub/chat/room/{id}`로 전달

## 실행 방법

### 사전 준비
- JDK 17 (기본 JDK 버전이 달라도 Gradle toolchain이 17로 빌드합니다)
- MariaDB `localhost:3306`, 데이터베이스 `test`
- Redis `localhost:6379`

### 로컬 비밀값 설정
DB 비밀번호, JWT secret, Redis 비밀번호는 git에 올리지 않는 `local-secrets.properties`에 둡니다.

```bash
cp src/main/resources/local-secrets.properties.example src/main/resources/local-secrets.properties
# 파일을 열어 값을 채운다. JWT secret 생성 예: openssl rand -base64 32
```

이 파일이 없으면 기동 시 `Decode argument cannot be null` 오류로 실패합니다.

### 명령어
```bash
./gradlew bootRun          # 실행
./gradlew compileJava      # 컴파일 + QueryDSL Q클래스 생성 (build/generated/querydsl)
./gradlew test             # 테스트
./gradlew clean            # 빌드 결과물(Q클래스 포함) 정리
```

`contextLoads`, `*DbTest`, `*RedisTest` 테스트는 로컬 MariaDB와 Redis가 실행 중이어야 통과합니다.

## 프로필

| 프로필 | 설명 |
|---|---|
| 기본 | 로컬 개발. `ddl-auto=update`, p6spy SQL 로그, `local-secrets.properties` 로드, CORS는 `localhost`/`127.0.0.1` 허용 |
| `prod` | `ddl-auto=validate`, p6spy 비활성. 접속 정보와 비밀값은 환경변수로만 받고, 필수 값이 없으면 기동 시 바로 실패 |

`prod` 환경변수:

| 변수 | 필수 |
|---|---|
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | O |
| `JWT_SECRET` | O |
| `SPRING_DATA_REDIS_HOST` | O |
| `SPRING_DATA_REDIS_PORT` | X (기본 6379) |
| `SPRING_DATA_REDIS_PASSWORD` | X |
| `APP_CORS_ALLOWED_ORIGIN_PATTERNS` | X (쉼표 구분. 비우면 교차 출처 요청 불허, `*` 패턴은 거부) |
| `SPRINGDOC_ENABLED` | X (기본 `false`. `true`면 운영에서도 Swagger UI와 API 문서를 연다) |
| `APP_IMAGE_UPLOAD_DIR` | X (기본 실행 위치의 `uploads/images`. 컨테이너라면 볼륨을 붙인 경로로 지정) |

```bash
java -jar build/libs/*.jar --spring.profiles.active=prod
```

운영 DB 스키마는 자동으로 바꾸지 않습니다. 변경이 있으면 `docs/db-migration-*.sql`을 단계 순서대로 직접 실행합니다.

## 프로젝트 구조

```
com.devterse.terselog
├── api/
│   ├── auth/     로그인·토큰 갱신·로그아웃, JWT 필터, WebSocket 인증
│   ├── user/     회원
│   ├── board/    게시판
│   ├── post/     게시글 (QueryDSL 검색·정렬·페이징)
│   ├── comment/  댓글·대댓글
│   ├── image/    이미지 업로드 (저장소 인터페이스 + 로컬 디스크 구현)
│   ├── chat/     채팅방·메시지, Redis Pub/Sub
│   ├── common/   공통 응답(ResponseDto), 예외 처리, BaseEntity
│   └── config/   Security, WebSocket, Redis, QueryDSL, JPA Auditing, 정적 파일(이미지) 설정
└── payment/      전략 패턴 학습 예제 (블로그 기능과 무관)
```

도메인 패키지는 `controller / service / repository / entity / dto(request, response) / constants / exception`으로 나뉩니다.

## 개발 중인 기능

- 채팅방 목록 조회
- 1:1 / 그룹 채팅방 생성, 채팅방 나가기
- 채팅 메시지 목록 조회
- 커밋 후 Redis 발행이 실패했을 때 보낸 사람에게 알리기
