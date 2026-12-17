# CLAUDE.md

블로그 백엔드 REST API(+ 실시간 채팅). 프론트엔드는 Vue(브라우저 SPA)로 만든다.
- 배포 계획: Vue는 Cloudflare Pages, 백엔드는 Oracle Cloud(Docker Compose: Spring·MariaDB·Redis·Caddy), 같은 도메인 아래 `blog.`/`api.`로 분리한다(아직 미구축).
- 브라우저 클라이언트이므로 CORS(`app.cors.allowed-origin-patterns`), Refresh Token 쿠키(`SameSite=Strict`·`Secure`: 프론트와 API가 같은 사이트여야 전달됨), WebSocket 토큰(STOMP CONNECT 프레임의 `Authorization` 헤더 — 핸드셰이크 쿼리는 프록시 로그에 남아 쓰지 않음)을 이 전제로 다룬다.
모든 답변과 보고는 **한국어**로 한다.

## 기술 스택
- Spring Boot 4.1.3, Java 17(Gradle toolchain 고정. 기본 JDK가 23이어도 17로 빌드·테스트), Gradle 8.14.9 wrapper
- Spring Security 7 + JWT(jjwt 0.12.6, 내부에서 Jackson 2 사용), STATELESS
- Spring Data JPA(Hibernate 7) + QueryDSL(OpenFeign 포크 `io.github.openfeign.querydsl` 7.8.x, 패키지는 `com.querydsl` 그대로), MariaDB, p6spy(2.1.0)
- Flyway(`spring-boot-starter-flyway` + `flyway-mysql`, Boot 관리 버전): 스키마 마이그레이션
- JSON은 Jackson 3(`tools.jackson.*`). main 코드는 Jackson 2(`com.fasterxml.jackson.databind`)를 주입받지 않는다(어노테이션 `com.fasterxml.jackson.annotation`은 공용). `@Jacksonized`는 루트 `lombok.config`(`lombok.jacksonized.jacksonVersion += 3`)로 Jackson 3 어노테이션을 만든다
- Redis(Jedis, Boot 관리 버전 + `spring.data.redis.client-type=jedis`): Refresh Token 저장, 채팅 Pub/Sub
- WebSocket(STOMP + SockJS)
- springdoc-openapi 3.2.0(Swagger UI `/swagger-ui.html`, `/v3/api-docs`)

## 명령어
```bash
cp .env.example .env       # 처음 한 번: 로컬 설정 파일 생성(git 제외)
docker compose up -d       # MariaDB(localhost:3306/terselog)·Redis(localhost:6379)·Mailpit(SMTP 1025, 메일 확인 http://localhost:8025) 실행
docker compose ps          # 두 서비스가 healthy인지 확인
./gradlew compileJava      # 컴파일 + QueryDSL Q클래스 생성(build/generated/querydsl)
./gradlew test             # 테스트 (contextLoads, *DbTest, *RedisTest는 컨테이너 실행 필요)
./gradlew test --tests "com.devterse.terselog.api.post.*"   # 일부만 실행
./gradlew bootRun          # 실행 (프로젝트 루트에서 실행해야 .env를 읽는다)
./gradlew clean            # Q클래스 포함 정리
docker compose down        # 컨테이너 중지(데이터 유지). down -v는 DB·Redis 데이터까지 삭제
```

## 패키지 구조
```
com.devterse.terselog
└── api/
    ├── auth/     로그인·토큰 갱신·로그아웃, 비밀번호·계정 변경, 비밀번호 재설정·가입 이메일 인증(메일), JWT 필터, WebSocket 인증
    ├── user/     회원 CRUD, 가입(UserJoinedEvent 발행)·탈퇴(UserWithdrawnEvent 발행)
    ├── board/    게시판 (등록/수정/삭제는 ADMIN, 목록은 id 오름차순, 게시판별 글쓰기 권한)
    ├── post/     게시글 CRUD, 검색·정렬·페이징(QueryDSL)
    ├── comment/  댓글·대댓글(parent 자기참조, 역방향 replies 컬렉션 없음)
    ├── image/    이미지 업로드·삭제·고아 정리(ImageStorage 인터페이스 + LocalImageStorage)
    ├── chat/     채팅방·메시지, Redis Pub/Sub (개발 중)
    ├── common/   ResponseDto, CodeData, CustomException, GlobalExceptionHandler, BaseEntity,
    │             security(SecurityUtil, CustomUserDetails, SecurityCode), ratelimit(RateLimiter)
    └── config/   Security, WebSocket, Redis, QueryDsl, JpaAuditing, WebMvc(업로드 이미지 정적 제공), Async·Scheduling, ImageReference
```
도메인 패키지 내부:
`controller / service(XxxService + XxxServiceImpl) / repository(XxxRepository + XxxRepositoryCustom + XxxRepositoryImpl) / entity / dto/request / dto/response / constants / exception`

### 패키지 구조 규칙 (모든 패키지에 적용)
규칙의 근거는 원칙이고, 계층표는 원칙을 이 프로젝트에 적용한 결과다. 표에 없는 상황은 원칙과 `.claude/analysis-procedure.md`로 판단한다.

**원칙 (왜)**
| 원칙 | 내용 |
|---|---|
| 안정된 쪽으로 의존(SDP) | 많이 기대지는 모듈일수록 다른 모듈을 적게 안다. 그래야 위층 변경이 바닥까지 퍼지지 않는다 |
| 순환 금지(ADP) | 서로 아는 모듈은 따로 이해·수정·분리할 수 없다 |
| 단일 책임(SRP) | 한 클래스는 한 도메인의 이유로만 바뀐다 |
| 개방-폐쇄(OCP) | 기능을 더할 때 기반 모듈을 고치지 않는다 |
| 코드 구조 6기준 | 간결함, 유지보수 용이, 가독성, 과한 추상화 금지, 과한 분산 금지, 직관성 |

**적용: 계층표 (위에서 아래로만 의존)**
| 층 | 패키지 | 의존해도 되는 대상 | 이유 |
|---|---|---|---|
| 조립 | `config` | 모든 패키지 | 빈 조립·설정의 시작점. 아무도 config를 의존하지 않는다 |
| 상위 도메인 | `comment` | post, board, user, common | 댓글은 글·작성자에 속한다 |
| | `post` | board, user, common | 글은 게시판·작성자에 속한다 |
| | `chat` | user, common | 멤버·보낸 사람이 회원이다 |
| | `image` | common | 업로드한 사람은 인증 정보로만 안다 |
| 중간 도메인 | `board` | common | 게시판은 글을 모른다 |
| 인증 | `auth` | user, common | 로그인·토큰은 회원을 알아야 한다 |
| 기반 도메인 | `user` | common | 거의 모든 도메인이 기대므로 가장 안정적이어야 한다 |
| 공통 | `common` | 없음 | 모든 도메인이 쓰는 도구 |

새 도메인을 추가하면 이 표에 층·의존 대상·이유를 넣고 ArchUnit 테스트(`ArchitectureTest`)의 계층 정의도 함께 고친다.

**패턴 (자주 생기는 상황의 정답)**
| 상황 | 패턴 | 예 |
|---|---|---|
| A의 자원을 B 기준으로 보여 줌("회원별 글") | 컨트롤러는 **자원(A)의 도메인**에 둔다. URL과 패키지 위치는 별개다 | (가상 예) `/users/{id}/posts`를 만든다면 → post 패키지 |
| A가 바뀌면 B·C도 정리해야 함(탈퇴·삭제) | A는 **도메인 이벤트만 발행**하고, B·C가 리스너로 자기 정리를 한다(같은 트랜잭션의 동기 `@EventListener`) | 탈퇴 → 채팅 퇴장, 토큰 삭제 |
| A의 흐름이 B의 정책·저장소를 씀 | 그 흐름이 **사실 B의 일인지** 먼저 의심하고, 맞으면 B로 옮긴다 | 비밀번호 변경의 시도 제한·세션 무효화 → auth |
| 상위가 하위 정보를 함께 보여 줌 | 상위가 하위를 조회해 붙인다(정방향) | 글 응답에 작성자 닉네임 |
| 하위가 상위 정보를 보여 줘야 함 | 하위가 상위를 부르지 않는다. 상위 도메인에 API를 두거나 상위가 값을 붙인다 | 회원 프로필의 글 수 → post 쪽 API |
| 여러 도메인이 쓰는 도구·DTO | `common`에 둔다. 한 도메인만 쓰면 그 도메인, 개념의 주인이 있으면 주인 도메인에 둔다 | `SecurityUtil` → common, 작성자 응답 → user |
| 필터·인터셉터가 도메인 규칙을 확인해야 함 | 인프라는 인증만 하고, 도메인 규칙은 그 도메인 컴포넌트에 둔다 | 채팅방 멤버 확인 → chat |
| 부모가 자식 존재만 확인 | 인정된 예외로 기록하거나 DB 제약으로 막는다 | 게시판 삭제 전 글 확인 |

**자동 검사와 예외** (이 항목이 자동 검사 규칙의 원본이다. 다른 문서는 여기를 참조한다)
- `src/test/java/com/devterse/terselog/ArchitectureTest.java`(ArchUnit)가 검사한다. 어기면 테스트와 CI가 실패한다.
  - **계층 방향**: 계층표에 없는 방향의 의존을 금지한다. 계층표는 순환이 없으므로 새 패키지 순환도 이 규칙에 걸린다.
  - **패키지 소속**: `api` 아래 모든 클래스는 계층표의 패키지에 속해야 한다. 새 도메인 패키지는 계층표와 `ArchitectureTest`에 먼저 추가한다.
  - **패키지 순환**: 도메인 패키지(`api` 바로 아래) 사이의 순환을 따로 금지한다(`domainPackagesAreFreeOfCycles`, 동결 없음). 계층표나 계층 정의를 잘못 고쳐도 순환은 막는다. 인정된 예외는 계층 규칙과 같은 클래스 쌍만 뺀다.
  - **엔티티 → DTO 금지**: `*.entity` 패키지는 `*.dto` 패키지(요청·응답)를 의존하지 않는다(`entitiesDoNotDependOnDtos`, 동결 없음). 아래 "엔티티 / JPA"의 값 기반 상태 변경 규칙을 강제한다.
- 기존 위반은 ArchUnit 동결(Freeze)로 `src/test/resources/archunit_store/`에 기록한다(2026-12-14 정리 후 계층 규칙의 기록은 비어 있다). 새 위반은 바로 실패하고, 기존 위반을 고치면 기록에서 자동으로 빠진다(빠진 기록 변경은 함께 커밋한다). 생성자 인자 목록과 줄 번호는 비교에서 무시하므로, 위반 클래스에 허용된 의존을 추가해도 실패하지 않는다.
- **위반을 숨기는 변경 금지**: 동결 기록의 **삭제 외 모든 추가·변경**, `archunit.properties`의 `allowStoreCreation`·`refreeze`를 켜는 변경, `build.gradle` 등에서 `archunit.` 시스템 속성으로 이 설정을 덮어쓰는 변경은 하지 않는다. 리뷰에서는 "반드시 수정"이다.
- 테스트가 실패하면 코드를 고친다. 원칙상 정당한 예외라고 판단되면(`.claude/analysis-procedure.md` 4-5) `ArchitectureTest`에 이유를 주석으로 단 명시적 예외로 넣고 이 절에도 적는다.
- 인정된 예외(`ArchitectureTest`의 `ignoreDependency`): `BoardServiceImpl` → `PostRepository`(게시판 삭제 전 글 존재 확인, 패턴 "부모가 자식 존재만 확인"). 이벤트·인터페이스로 뒤집으면 확인 한 줄에 과한 추상화가 생기고, DB FK로만 막으면 응답이 `BOARD_HAS_POSTS` 대신 공통 1003이 된다. 이 클래스 쌍만 허용하고 다른 board → post 의존은 막는다.
- 보안 도구(`SecurityUtil`, `CustomUserDetails`, `SecurityCode`)는 `common.security`에 있다. common은 다른 도메인을 모르므로 `SecurityUtil`은 `Role`·`AuthConstants` 대신 `ADMIN_AUTHORITY`("ROLE_ADMIN") 상수를 쓰고, 값이 auth의 권한 형식과 같은지는 `SecurityUtilTest`가 확인한다. `AuthException.unauthorizedAccess()/accessDenied()`는 `SecurityCode`(a012·a013)를 쓴다. auth 밖의 도메인은 `AuthException` 대신 `CustomException.of(SecurityCode.ACCESS_DENIED)`를 쓴다.
- 현재 위반 목록과 분석 방법은 `.claude/analysis-procedure.md` 4장에 있다. 정리 전까지 기존 위반을 새 코드의 선례로 삼지 않는다.

## 코드 규칙

### 응답
- 컨트롤러는 `ResponseEntity<ResponseDto<T>>`를 반환한다. 성공 응답은 `ResponseDto.of(XxxCode.YYY, data)` 또는 `ResponseDto.of(XxxCode.YYY)`를 쓴다.
- 등록 API(회원가입·게시판·게시글·댓글)는 201에 새 id를 `data`로 준다. 서비스의 수정·삭제는 `void`를 반환한다(컨트롤러가 쓰지 않는 응답 DTO를 만들지 않음).
- 응답 코드는 도메인별 `XxxCode` enum(`CodeData` 구현: code, httpStatus, message)에 추가한다. 코드 접두사는 도메인별로 다르다(예: `p000`).

### 예외
- 비즈니스 오류는 `CustomException`을 상속한 `XxxException`의 정적 팩토리로 던진다(`PostException.notFound()`, `AuthException.accessDenied()`).
- 도메인 예외가 없으면 `CustomException.of(ResponseCode.NOT_FOUND)`를 쓴다. 인자 없는 `orElseThrow()`는 쓰지 않는다.
- `GlobalExceptionHandler` 처리 방식:
  - `CustomException`은 warn 로그를 남기고 `CodeData`의 상태 코드로 응답한다.
  - `@Valid` 검증 실패는 400 + `ValidationError` 목록으로 응답한다. 타입 변환 실패(`?page=abc`)는 내부 클래스명 대신 고정 메시지를 쓴다.
  - DB 제약 위반·낙관적 락 충돌(MariaDB 1020 포함)·데드락/락 획득 실패(`PessimisticLockingFailureException`)는 409(`1003`)로 응답한다. 1020 판별(`JpaSystemException`)은 `DataConflictLogs.isRecordChanged`를 HTTP와 채팅(STOMP)이 함께 쓴다.
  - 업로드 크기 초과(`MaxUploadSizeExceededException`)는 413(`i012`, image의 `ImageExceptionHandler`), 로그인 실패(`BadCredentialsException`)는 401(`a001`, auth의 `AuthExceptionHandler`)이다. 두 핸들러는 `@Order(HIGHEST_PRECEDENCE)`로 전역 핸들러보다 먼저 선택된다(common이 도메인 코드를 모르게 하기 위함). multipart가 아닌 업로드 요청(`MultipartException`)은 400(`1000`)이다.
  - multipart가 아닌 요청 본문(JSON 등)은 `app.request.max-body-size`(기본 1MB)로 제한한다. common의 `RequestBodySizeLimitFilter`(config의 `WebMvcConfig`가 등록)가 요청을 감싸 **본문을 읽을 때** 넘으면 `RequestBodyTooLargeException`을 던지고, `GlobalExceptionHandler`가 `HttpMessageNotReadableException`의 원인에서 찾아 413(`1006`)으로 응답한다(필터에서 바로 거부하지 않아 공통 응답 형식·CORS 헤더 유지). Content-Length가 넘으면 첫 읽기에서, chunked는 읽은 양이 넘는 순간 거부한다. multipart는 `spring.servlet.multipart.*`가 제한한다.
  - Spring MVC 4xx는 본문 status와 HTTP 상태를 맞춘다(404→`1002`, 405→`1004`, 415→`1005`, 그 외 4xx→400 `1000`). `Allow` 등 예외가 붙인 헤더는 유지한다.
  - 그 외 예외는 500으로 응답한다. 로그는 예외 메시지 대신 고정 문구 `[2000] 처리되지 않은 예외: {예외 클래스명}` + 예외 객체(스택)로 남긴다(채팅도 같음). 단, 필터 단계(JWT 필터 등)에서 전파된 예외는 `GlobalExceptionHandler`를 거치지 않아 Boot 기본 오류 본문(500, 상세 미노출)으로 나간다(`SecurityConfig`가 ERROR 디스패치를 허용).
- 요청 DTO에는 Bean Validation을 걸고 컨트롤러 파라미터에 `@Valid`를 붙인다. 필드가 하나인 요청 DTO는 `@NoArgsConstructor(access = PROTECTED)` + 비final 필드로 둔다(인자 하나짜리 생성자만 있으면 Jackson이 본문 전체를 그 인자로 넘기는 위임 생성자로 볼 수 있다. 예: `UserEdit`, `UserRoleUpdate`, `PasswordResetRequest`).

### 엔티티 / JPA
- **시각은 UTC 기준**: DB(DATETIME)에는 JVM 시간대와 관계없이 UTC 시각을 저장하고(`JpaAuditingConfig`의 UTC `DateTimeProvider`, 직접 기록은 `UtcTime.now()`, `LocalDateTime.now()` 금지), 응답 DTO는 `UtcTime.toInstant()`로 `Instant`를 내려 JSON에 `Z`가 붙게 한다(예: `2026-12-14T10:00:00Z`). 한국 시간 표시는 클라이언트가 한다.
- `BaseEntity`(createAt, updateAt)를 상속한다. `@NoArgsConstructor(access = PROTECTED)`와 `@Builder` 생성자를 쓰고, 테이블명은 `tb_` 접두사를 붙인다.
- `@ManyToOne(fetch = LAZY)`만 쓴다. 상태 변경은 엔티티 메서드로 한다(`edit()`, `softDelete()`, `withdraw()`). setter는 쓰지 않는다. **엔티티는 DTO를 모른다**: 상태 변경 메서드는 요청 DTO 대신 값을 받고(`Post.edit(title, content, board)`, `Comment.edit(content)`), 서비스가 DTO에서 값을 꺼내 넘긴다. DTO는 API 형식이 바뀔 때, 엔티티는 도메인 규칙이 바뀔 때만 바뀌게 하기 위함이다. 반대 방향(`toEntity()`, 응답 DTO 생성자가 엔티티를 받음)은 허용한다. 단, 동시 갱신 카운터는 아래 원자 UPDATE 규칙을 따른다.
- 역방향 `@OneToMany`(Board.posts, User.posts/comments, Post.comments, Comment.replies)는 두지 않는다. 게시판은 게시글이 있으면 cascade 삭제 대신 409로 막는다(`BOARD_HAS_POSTS`). 회원은 지우지 않고 탈퇴(익명화) 처리한다(아래 인증/권한). 게시글 삭제 시 댓글은 벌크 DELETE(대댓글 → 부모 순)로 지운다. post는 `PostDeletingEvent`만 발행하고 comment의 `CommentPostDeletionListener`(동기, `MANDATORY`)가 지운다(post는 comment를 모른다).
- 게시판 글쓰기 권한: 게시판마다 `writePermission`(`BoardWritePermission`, 글쓰기 최소 역할: `USER` 로그인 회원 누구나 / `ADMIN` 관리자만, 컬럼 `tb_board.write_permission`)을 둔다. 등록 때 생략하면 `USER`, 수정 때는 필수(빠뜨려 공지 게시판이 열리지 않게). 값 이름은 회원 `Role`과 맞추되 board는 `Role`을 쓰지 않고 자기 enum을 두며(board → user 의존 없음), 관리자 여부는 post가 `SecurityUtil.isAdmin()`으로 넘겨 `Board.canWrite(admin)`로 확인한다. 게시글 등록과 **다른 게시판으로 옮기는 수정**에서 권한이 없으면 403(`p012`). 같은 게시판에 남는 수정은 다시 보지 않는다(권한이 바뀐 뒤에도 자기 글은 고칠 수 있게).
- 게시글 조회(`findDetailById`)와 목록, 댓글·대댓글 목록은 엔티티 대신 프로젝션(`QPostResponse`, `QPostSummaryResponse`, `QCommentResponse`)으로 게시판·작성자 컬럼만 읽는다(작성자 비밀번호 해시·roles 추가 조회 없음). 목록 뒤에 붙이는 값(좋아요 여부 `withLiked`, 대댓글 수 `withReplyCount`)은 서비스가 사본으로 채운다. 수정·삭제처럼 엔티티가 필요한 곳만 엔티티로 읽는다. 없는 게시판의 목록은 빈 목록이 아니라 404(`b003`)다.
- 동시 갱신되는 카운터(viewCnt, commentCnt, likeCnt)는 엔티티 변경이 아니라 `@Modifying` JPQL 원자 UPDATE로 바꾼다. `clearAutomatically` 사용 시 `flushAutomatically`도 함께 켠다.
- 조회수는 같은 조회자(로그인 `user:{id}`, 비로그인 `ip:{remoteAddr}`)의 첫 조회만 올린다. Redis `post:view:{postId}:{viewerKey}`를 SET NX로 남긴다(TTL `app.post.view-dedup-ttl`, `PostViewRepository`). Redis 오류 시 조회는 성공하고 조회수만 올리지 않는다.
- 댓글 삭제: 대댓글이 있는 부모(`existsByParentId`로 확인)는 `softDelete()`(deleted=true, 본문 비움)로 남기고, 응답은 `Comment.DELETED_CONTENT`·user null로 가린다. 대댓글·대댓글 없는 댓글은 `commentRepository.delete`로 직접 지우고, 삭제 표시된 부모의 마지막 대댓글이었으면(`existsByParentId`=false) 부모도 지운다. 삭제 표시된 댓글은 수정·삭제·답글 대상에서 404다. commentCnt는 삭제되지 않은 댓글 수다. 게시글 삭제의 벌크 DELETE 전에는 댓글·좋아요 엔티티를 영속성 컨텍스트에 올리지 않는다(Hibernate 7 flush 예외).
- **게시글 행 락 순서**: 게시글에 딸린 행(댓글·좋아요)을 넣거나 지우면서 게시글 카운터를 바꾸는 변경(댓글 등록·삭제, 좋아요·취소, 게시글 삭제)은 트랜잭션 처음에 `PostRepository.findByIdForUpdate`로 게시글 행을 배타 락으로 잡는다. 안 잡으면 자식 INSERT의 FK 검사(게시글 행 공유 락)와 카운터 UPDATE(배타 락)가 동시 요청끼리 데드락을 낸다(`PostConcurrencyDbTest`로 확인). 새 기능도 같은 순서를 따른다.
- **등록 횟수 제한**(도배 방지): 게시글·댓글(대댓글 포함) 등록은 회원별 고정 창으로 센다. 공통 도구 `common.ratelimit.RateLimiter`(Redis `rate:{key}`, Lua INCR + 첫 요청에만 PEXPIRE)를 각 도메인의 `PostCreateRateLimiter`·`CommentCreateRateLimiter`(설정 `app.post|comment.create-rate-limit`·`-rate-window`, 기본 1분 10개)가 감싸고, 서비스가 DB 작업·게시글 락 **전에** `check(userId)`를 부른다. 초과 시 429(`p013`·`c010`). 실패한 등록(없는 게시판 등)도 센다. Redis 오류 시에는 허용한다(fail-open, 이미지 업로드 한도는 실패). 새 등록 API에 제한이 필요하면 같은 방식으로 도메인 래퍼를 둔다.
- 좋아요(`PostLike`, `tb_post_like`, 유니크 `uk_post_like_post_user`): 좋아요·취소는 멱등이다. 게시글 삭제 시 좋아요도 벌크 DELETE한다(댓글 다음, 게시글 앞).
- **본문 형식과 XSS**: 게시글 본문은 **마크다운 원문**으로 저장하고 서버는 HTML을 거르지 않는다(저장 시 변환·정화 없음). XSS는 프론트(Vue)가 렌더링할 때 막는다: `markdown-it`(`html: false`, 원시 HTML은 글자로 표시) → `DOMPurify` → `v-html`. 본문 외 값(제목·댓글·닉네임·게시판 이름·미리보기)은 일반 텍스트라 `{{ }}`로만 출력하고 `v-html`을 쓰지 않는다. 그래서 API 응답의 모든 문자열은 "신뢰할 수 없는 원문"이다(서버가 이스케이프한 HTML을 내려주지 않는다). 댓글은 마크다운을 렌더링하지 않는다. CSP 헤더는 프론트 배포(Cloudflare Pages `_headers`) 때 붙인다.
- 게시글 목록(게시판 목록)은 엔티티 대신 `QPostSummaryResponse` 프로젝션으로 읽고, 본문은 DB에서 `PostSummaryResponse.CONTENT_HEAD_LENGTH`(1,000자)만 잘라 미리보기(100자)를 만든다. 미리보기는 `MarkdownPlainText`가 마크다운 기호(제목·인용·목록·강조·코드 블록·이미지·링크 주소·표)를 걷어낸 일반 텍스트다(렌더링이 아닌 근사치, 원시 HTML은 글자 그대로). 앞부분이 이미지·코드 블록뿐이면 빈 문자열일 수 있다. 본문 검색(`CONTENT`)은 원문 LIKE라 마크다운 기호·이미지 주소도 검색된다. 검색어는 `PostSearch.KEYWORD_MAX_LENGTH`(100자)로 제한한다.
- 목록에 하위 개수가 필요하면 항목마다 COUNT하지 말고 페이지의 ID로 GROUP BY 한 번에 센다(`CommentRepository.countRepliesByParentIds`).
- 검색·정렬 조건은 enum 상수가 QueryDSL 경로를 갖는다(`PostSortType.toOrder()`, `PostSearchType.contains()`). 새 기준은 상수만 추가한다.
- 등록·좋아요에서 로그인 회원 엔티티가 필요하면 `userRepository.getReferenceById(SecurityUtil.getLoginUserId())`로 참조만 쓴다(JWT 필터가 존재·탈퇴·tokenVersion을 이미 확인).
- 서비스: 조회는 `@Transactional(readOnly = true)`, 변경은 `@Transactional`을 쓴다. **readOnly 안에서 엔티티를 변경하면 반영되지 않는다.**
- 같은 클래스 안에서 호출하면 `@Transactional`/`@Async` 프록시가 적용되지 않는다.
- 응답 DTO가 LAZY 연관관계에 접근하면 조회 쿼리에서 fetch join 등으로 N+1을 막는다. 컬렉션 fetch join과 페이징은 함께 쓰지 않는다. `User.roles`(EAGER `@ElementCollection`)는 `hibernate.default_batch_fetch_size=100`으로 IN 쿼리 한 번에 읽는다.
- **스키마는 Flyway로만 바꾼다**(모든 프로필 `ddl-auto=validate`). 엔티티를 바꾸면 `src/main/resources/db/migration/V{n}__설명.sql`을 새로 추가한다. 적용된 파일(V1 포함)은 고치지 않는다(체크섬 실패). 빈 DB는 `V1__baseline.sql`부터 실행하고, Flyway 도입 전 테이블이 있던 DB는 `baseline-on-migrate`로 V1 기준점만 기록한다. `clean`은 막혀 있다(`clean-disabled=true`). 기존 행이 있는 테이블에 NOT NULL 컬럼을 추가할 때는 DEFAULT를 주거나 채운 뒤 바꾼다.
- **목록 인덱스**: 목록·페이징 쿼리는 `WHERE` 등치 컬럼 → `ORDER BY` 컬럼(+ 순서 고정용 `id`) 순서의 복합 인덱스를 둔다(`V2__list_indexes.sql`). 새 목록 쿼리·정렬 기준을 추가하면 `EXPLAIN`에 `Using filesort`·`type=ALL`이 없는지 확인하고, 필요하면 새 `V{n}`으로 추가한다(`CREATE INDEX IF NOT EXISTS`, 이름 `idx_{테이블}_{컬럼…}`). V1의 FK 단일 인덱스는 겹쳐도 이름으로 DROP하지 않는다. 목록 쿼리를 없애면 그 전용 인덱스는 새 `V{n}`에서 `DROP INDEX IF EXISTS`로 지운다(V2 이후 고정 이름으로 만든 인덱스만, 예: `V4__drop_my_list_indexes.sql`). 원자 UPDATE되는 카운터(`like_cnt`·`comment_cnt`·`view_cnt`) 정렬에는 쓰기 비용 때문에 인덱스를 두지 않는다.
- Flyway ENUM·제약 주의: `@Enumerated(STRING)` 필드는 MariaDB ENUM 컬럼으로 매핑되므로, 상수를 추가하면(`user_roles.roles`, `tb_board.write_permission` 포함) `ALTER TABLE ... MODIFY`를 함께 넣는다(Hibernate validate는 ENUM 값 목록을 비교하지 않아 누락해도 기동·CI가 통과하고, 새 값 저장 때 실패한다). 상수를 지우거나 이름을 바꿀 때는 기존 행을 먼저 정리한다. 기준점(baseline)으로 받은 Flyway 도입 전 DB는 제약 이름이 V1과 다르므로, 이름으로 DROP하는 마이그레이션은 쓰지 않거나 로컬 DB를 새로 만든다. 운영은 `baseline-on-migrate=false`.

### 인증 / 권한
- Access Token: JWT(subject=username, claims: `userId`, `roles`, `tokenVersion`), `Authorization: Bearer` 헤더로 전달한다. **인증 주체는 `userId` 클레임으로 조회한다**(`loadUserByAccessToken`). JWT 필터는 요청마다 회원을 DB에서 읽어 `tokenVersion`을 비교하고, 다르면 인증하지 않는다. username은 바뀔 수 있으므로 인증 조회에 쓰지 않는다(로그인만 예외).
- 비밀번호 변경 시 `User.tokenVersion`을 올려 기존 Access/Refresh Token을 모두 무효화한다. `User`는 `@Version`(낙관적 락)을 가지며, 동시 수정 충돌(MariaDB 1020 포함)은 409(`1003`)로 응답한다.
- Refresh Token: UUID를 Redis `refresh:{token}` → `"{userId}:{tokenVersion}:{세션 시작 epoch초}"`로 저장하고(세션 시작은 최초 로그인 시각, 로테이션해도 유지), 회원별 Set `refresh:user:{id}`에도 넣는다. HttpOnly 쿠키(Path `/api/v1/auth` = `AuthConstants.AUTH_BASE_PATH`)로 전달하고, `/refresh` 때마다 GETDEL로 로테이션하며 저장된 버전과 현재 `tokenVersion`을 비교한다(다르거나 회원이 없으면 401). 로테이션 때 `refresh:used:{token}` → `"{userId}:{폐기 epochms}"`(TTL은 Refresh TTL)를 남기고, 폐기된 토큰이 `app.jwt.refresh-reuse-grace`(10s) 뒤에 다시 오면 탈취로 보고 `SessionRevocationService.revokeAllSessionsOrDeleteRefresh`(tokenVersion 증가 → 기존 Access Token도 즉시 무효, 커밋 후 Refresh 일괄 삭제. 무효화 실패 시 Refresh만 바로 삭제) 후 401(a015), grace 안이면 동시 갱신으로 보고 401(a007)만 주고 **쿠키는 지우지 않는다**(늦게 도착한 응답이 먼저 성공한 탭의 새 쿠키를 지우지 않게). 폐기 표시(`refresh:used`)는 GETDEL 바로 뒤에 남기고(검증 중 같은 쿠키로 온 동시 요청도 grace로 판정되게), 이후 회원·버전·절대 만료 검증이나 발급에 실패하면 지운다(이미 무효인 토큰이 grace 뒤에 다시 와도 전 세션을 끊지 않게). `/refresh`가 401이면(grace 안 동시 갱신 제외) Refresh 쿠키 삭제 Set-Cookie를 함께 보낸다. `app.jwt.refresh-absolute-max`(30d)가 지나면 401이고 새 토큰 TTL·쿠키 Max-Age는 절대 만료까지 남은 시간 이하로 줄인다. 비밀번호 변경·회원 삭제 시 `SessionRevocationService.deleteRefreshTokensAfterCommit`으로 일괄 무효화하되, **커밋 후**(`TransactionSynchronization.afterCommit`) 실행한다(롤백 시 세션이 끊기지 않게). 커밋 후 일괄 삭제 등록은 이 메서드 하나만 쓴다. 한계: `/refresh` 응답이 유실된 뒤 10초(grace) 넘게 지나 옛 쿠키로 갱신하면 재사용으로 판단해 모든 세션이 끊긴다(로테이션 재사용 탐지의 업계 공통 트레이드오프).
- 모든 기기 로그아웃(`POST /api/v1/auth/logout-all`, 로그인 필요): `AuthService.logoutAll`이 `SessionRevocationService.revokeAllSessions`(tokenVersion 증가 + 커밋 후 Refresh 일괄 삭제)를 부르고 이 기기의 Refresh 쿠키를 지운다(200 `a016`). `/api/v1/auth/**`는 공개라 `SecurityConfig`에서 이 경로만 먼저 `authenticated()`로 둔다.
- **비밀번호 재설정**(`PasswordResetController`·`PasswordResetService`, `/api/v1/auth/password-reset` 공개): 요청(`{email}`)은 가입 여부와 관계없이 같은 200(`a017`)이다(계정 존재 노출 방지). 같은 IP·같은 이메일(소문자) 요청을 `RateLimiter` 고정 창으로 세고(`app.password-reset.ip-request-limit`·`email-request-limit`·`request-window`, 초과 429 `a020`), 활성 회원이면 `PasswordResetTokenRepository`가 256비트 토큰을 만들어 **SHA-256 해시만** Redis `pwreset:token:{hash}` → `"{userId}:{tokenVersion}"`(TTL `token-ttl` 30m)로 저장하고 `PasswordResetMailer`가 `{link-base}?token=...` 메일을 **`@Async`로** 보낸다(동기로 보내면 응답 시간으로 가입 여부가 드러남, `AsyncConfig`). 메일 주소·토큰은 로그에 남기지 않는다. SMTP(`spring.mail.host`)·`link-base`·`mail-from` 중 하나라도 없으면 요청은 503(`a021`). 확인(`/confirm`, `{token, newPassword}`)은 GETDEL로 한 번만 쓰고, 회원이 없거나 탈퇴했거나 발급 때와 tokenVersion이 다르면 400(`a018`). 성공하면 비밀번호 변경과 같이 tokenVersion 증가 + 커밋 후 Refresh 일괄 삭제, 현재 비밀번호 확인 시도 기록(`pwchange:fail:user:{id}`)도 초기화한다. 로컬은 docker compose의 Mailpit(`spring.mail.host=localhost:1025`, 기본 프로필), prod는 `SPRING_MAIL_*`·`APP_PASSWORD_RESET_LINK_BASE`(https)·`APP_MAIL_FROM`이며 SMTP를 주고 나머지가 없으면 `ProdEnvironmentValidator`가 기동을 막는다.
- **가입 이메일 인증**(`EmailVerificationService`·`EmailVerificationController`, `/api/v1/auth/email-verification` 공개, `app.email-verification.*`): `User.emailVerified`(V6, 기존 회원은 true로 채움)가 false면 로그인은 비밀번호 확인 **뒤에** 403(`a022`)이다(인증 여부로 계정 존재가 드러나지 않게, 시도 기록은 성공처럼 정리). 가입은 미인증으로 저장하고 user가 `UserJoinedEvent`만 발행하면, auth가 같은 트랜잭션의 동기 리스너(`MANDATORY`)로 받아 **커밋 후**(`afterCommit`) 토큰 발급 + `@Async` 메일을 보낸다(롤백되면 안 보냄, 커밋 후 실패는 로그만). 토큰은 비밀번호 재설정과 같은 방식(`OneTimeTokens`: 256비트, SHA-256 해시만 Redis `emailverify:token:{hash}` → `"{userId}:{이메일(소문자) SHA-256}"`, TTL `token-ttl` 24h, GETDEL 1회용)이고, 발급 뒤 이메일을 바꿨으면 400(`a025`). 재발송(`{email}`)은 가입·인증 여부와 관계없이 같은 200(`a023`), IP·이메일 고정 창 제한(429 `a026`), 메일 설정이 없으면 503(`a027`). 이메일 변경(`User.changeAccount`가 대소문자 무시로 비교해 바뀌면 미인증으로 돌리고 true 반환)은 `onEmailChanged`로 새 주소에 커밋 후 메일을 보낸다(현재 세션 유지). 비밀번호 재설정 확인도 이메일 인증으로 본다(남이 내 이메일로 먼저 가입한 계정을 되찾는 경로). `required=false`면 가입·이메일 변경 즉시 인증 처리하고 메일을 보내지 않는다. 관리자 부트스트랩은 인증된 상태로 만든다. prod는 `required`(기본 true)면 SMTP·`APP_EMAIL_VERIFICATION_LINK_BASE`(https)·`APP_MAIL_FROM`이 없을 때 `ProdEnvironmentValidator`가 기동을 막는다. 한계: 미인증 계정을 자동으로 지우지 않는다(이메일 선점은 재설정으로 되찾음).
- **회원가입 횟수 제한**: `UserJoinRateLimiter`(user, `common.ratelimit.RateLimiter` 래퍼)가 IP별 고정 창(`app.user.join-rate-limit`·`join-rate-window`, 기본 1시간 5번)으로 센다. 서비스가 중복 확인 **전에** `check(clientIp)`를 부른다(중복 확인으로 아이디·이메일 대량 조회 방지). 초과 429(`u017`), Redis 오류 시 허용(fail-open).
- 비밀번호는 8~64자 + UTF-8 72바이트 이하(bcrypt 한계)로 검증한다.
- 로그인 잠금(`AttemptLimitRepository`, 비밀번호 변경 시도도 셈): 비밀번호 비교 **전에** Lua 스크립트로 INCR+PEXPIRE를 원자 실행해 시도를 센다(동시 요청 우회 방지). 키는 클라이언트 IP를 포함한다: 있는 회원 `login:fail:user:{userId}:ip:{ip}`(DB collation이 같다고 보는 아이디 변형을 한 키로 모음), 없는 회원 `login:fail:name:{strip+소문자 입력}:ip:{ip}`(한도 `app.login.max-failures`). 남의 아이디로 틀려도 공격자 IP에서만 잠긴다. 여러 아이디 대입은 IP 전체 키 `login:fail:ip:{ip}`(한도 `app.login.ip-max-failures`)로 막는다. 두 키 모두 비교 전에 세고(IP 먼저), 넘으면 429(`LOGIN_LOCKED`). 성공 시 회원 키는 초기화하고 IP 키는 이번 시도만 되돌린다(`undoIpAttempt`). 회원 키 잠금으로 비교 없이 거부한 시도도 IP 키에서 되돌린다. IP는 컨트롤러가 `getRemoteAddr()`로 넘긴다. TTL(`app.login.lock-duration`)은 회원 키는 허용된 시도마다 다시 걸고(잠긴 뒤 시도는 늘리지 않음), IP 키는 **고정 창**(키가 처음 생길 때 또는 TTL이 없을 때만)이다. IP 키를 시도마다 연장하면 NAT 뒤 사용자들의 시도가 이어지는 동안 합계가 만료되지 않아 그 IP 전체가 잠긴다. 로그인 요청(`AuthRequest`)은 길이 상한만 검증한다. 한계: 여러 IP(IPv6 대역·봇넷)로 나눠 시도하는 분산 대입은 막지 못한다.
- 오류 로그에 요청 본문·사용자 입력을 남기지 않는다. 깨진 JSON(HTTP·STOMP 모두)은 고정 문구 + 원인 예외 클래스명만, DB 제약 위반은 제약 이름·SQL 오류 코드만 남긴다. 입력값이 그대로 찍히는 `org.hibernate.orm.jdbc.error` 로거는 끄고(`OFF`), `spring.mvc.log-resolved-exception=false`로 "Resolved [예외 메시지]" 로그도 끈다.
- 아이디는 `User.USERNAME_PATTERN`(영문 소문자·숫자·밑줄 4~20자), 닉네임은 `User.NICKNAME_PATTERN`(한글·영문·숫자 2~20자, 유니크 `uk_user_nickname`)으로 검증한다. 로그인 요청(`AuthRequest`)에는 형식 검증을 걸지 않는다(규칙 도입 전 회원).
- 공개 응답(`AuthorResponse`, 채팅 `senderName`)에는 로그인 아이디가 아니라 `User.getDisplayName()`(닉네임, 탈퇴 회원은 "탈퇴한 회원")을 쓴다.
- 비밀번호 변경(`PATCH /api/v1/users/{id}/password`, 본인만)과 계정 변경(`PATCH /api/v1/users/{id}/account`, 로그인 아이디·이메일, 본인 또는 ADMIN)은 auth의 `CredentialController`·`CredentialService`가 맡는다(자격 증명 관리, 응답 코드는 u004·u008·u009·u010·u013 유지). 둘 다 **요청한 사람(호출자)의 현재 비밀번호**를 확인한다(탈취한 Access Token만으로 아이디·이메일을 바꿔 계정을 빼앗지 못하게. 관리자가 타인의 계정을 바꿀 때는 관리자 자신의 비밀번호). 닉네임은 공개 프로필이라 user의 `PUT /api/v1/users/{id}`(`UserEdit`)에서 확인 없이 바꾼다. 계정 변경은 세션을 끊지 않는다(인증은 userId로 한다). 현재 비밀번호 확인은 로그인 잠금과 같은 Lua 방식·같은 한도로 센다(`pwchange:fail:user:{호출자 id}`, 비밀번호 변경·계정 변경 공용, 초과 시 429 `u013`). 한도를 처음 넘으면(`AttemptResult.LOCKED_NOW`) `SessionRevocationService.revokeAllSessionsOrDeleteRefresh`가 새 트랜잭션(REQUIRES_NEW)으로 tokenVersion을 올려 커밋하고 커밋 후 Refresh Token을 일괄 삭제한다(무효화 실패 시 Refresh만 바로 삭제, Refresh 재사용 탐지와 같은 메서드). 토큰 탈취자도 쫓겨나고, 본인은 재로그인 후 잠금이 풀리면 변경할 수 있다. `u013` 문구는 처음 넘은 경우(무효화)와 그 뒤 재시도·무효화 실패를 구분하지 않는 중립 문구다("로그아웃되었을 수 있음").
- Refresh Token 저장 시 `refresh:user:{id}` Set에서 값 키가 사라진(만료된) 멤버를 정리한다. Set의 TTL은 Lua(SADD → PTTL → PEXPIRE)로 **늘릴 때만** 갱신한다(절대 만료가 가까운 세션이 갱신해도 다른 기기 토큰보다 Set이 먼저 사라지지 않게).
- `JwtAuthenticationFilter`는 `FilterRegistrationBean.setEnabled(false)`로 서블릿 자동 등록을 끄고 Security 체인(`addFilterBefore`)에서만 실행한다.
- 회원 목록(`GET /api/v1/users`)은 ADMIN 전용이고 `PagingDto`로 페이징(id 오름차순, 탈퇴 회원 제외)한다.
- 회원 탈퇴는 행을 지우지 않고 `User.withdraw()`로 익명화한다(아이디·이메일·닉네임 → `deleted-{id}`, 비밀번호 비움, deleted=true, tokenVersion 증가). 글·댓글은 남는다. user는 `UserWithdrawnEvent`만 발행하고, 같은 트랜잭션의 동기 `@EventListener`가 정리한다: chat의 `ChatMemberWithdrawalListener`(`deactivateAllByUserId`, `MANDATORY`), auth의 `SessionRevocationService.onUserWithdrawn`(Refresh Token 커밋 후 일괄 삭제). 탈퇴 회원은 `CustomUserDetailsService`에서 없는 회원으로 처리하고, 회원 조회·수정은 `findByIdAndDeletedFalse`로 제외한다. 탈퇴로 활성 관리자가 0명이 되면 409(`u016`)로 거부한다(본인 탈퇴·관리자의 타인 탈퇴 모두, info 로그는 id만). 관리자의 타인 탈퇴는 락 뒤 호출자가 비관리자·탈퇴면 403(`a013`)이다(관리자 감소 작업의 락 규칙, 본인 탈퇴는 확인하지 않음). 확인 순서: 호출자 재확인 → 대상 활성(404 `u003`) → 마지막 관리자(409 `u016`).
- **역할 모델**: 회원 역할은 `{USER}` 또는 `{ADMIN}` 하나다. 현재 역할은 `User.getRole()`(ADMIN이 있으면 ADMIN, 아니면 USER — 수동으로 넣은 `{USER, ADMIN}`·빈 집합도 처리), 바꿀 때는 `User.changeRole()`로 집합을 `{새 역할}`로 교체한다. 권한은 JWT 필터가 요청마다 DB에서 읽으므로 부여·회수 모두 다음 요청부터 반영된다.
- **역할 변경**(`PATCH /api/v1/users/{id}/role`, ADMIN, `UserRoleUpdate`): 자기 자신은 403(`u015`), 같은 역할이면 변경·이벤트·로그 없이 200(멱등), 대상 없음·탈퇴는 404(`u003`), 호출자가 락 뒤 DB상 비관리자·탈퇴면 403(`a013`). 회수(ADMIN → USER)는 엔티티 안에서 tokenVersion을 올리고 `UserAdminRevokedEvent`를 발행해 auth `SessionRevocationService.onUserAdminRevoked`가 Refresh Token을 커밋 후 일괄 삭제한다. 부여는 세션을 무효화하지 않는다. 감사 로그 `회원 권한 변경: actorId, targetId, 이전 -> 새 역할`은 flush 뒤에 남기고 아이디·이메일은 넣지 않는다.
- **관리자 감소 작업의 락 규칙**: 관리자 수를 줄일 수 있는 작업(역할 변경, 탈퇴)은 `@Transactional(isolation = READ_COMMITTED)`로 실행하고, 처음에 `UserServiceImpl.lockAdminsAnd`로 **활성 관리자 전체 + 관련 회원(대상·호출자)을 id 오름차순 한 문장**(`findAllByIdInOrderByIdAsc`, `SELECT ... FOR UPDATE`)으로 잠근 뒤, 잠근 행의 DB 값으로 판단한다(호출자가 여전히 활성 관리자인지, 변경 후 활성 관리자가 1명 이상인지). 관리자 id는 락 전에 id만 읽는다(엔티티를 먼저 올리면 락 조회가 락 전 상태의 인스턴스를 돌려준다). READ_COMMITTED가 필요한 이유: MariaDB 기본 REPEATABLE READ는 첫 SELECT의 스냅샷을 계속 써서 락을 기다린 뒤 읽는 roles가 다른 트랜잭션의 커밋을 못 본다. 새로 관리자 수에 영향을 주는 작업도 같은 경로를 쓴다(락 순서가 달라지면 데드락). 남는 드문 1213은 409(`1003`)다.
- **첫 관리자 부트스트랩**(`user.bootstrap.AdminAccountInitializer`, `app.admin.*` = `ADMIN_USERNAME/EMAIL/NICKNAME/PASSWORD`): 활성 관리자가 있으면 만들지 않는다(값이 있으면 무시하고 제거 권장 로그). 관리자가 없고 값이 모두 없으면 warn 후 기동한다(로컬·운영 모두). 값 일부만 있음·회원가입 규칙(`UserJoin`을 `jakarta.validation.Validator`로 검증) 위반·같은 아이디·이메일·닉네임 회원 존재는 `app.admin.fail-on-invalid`(기본 false = warn 후 건너뜀, prod true = 기동 실패)로 처리한다. 같은 아이디 회원을 관리자로 올리지 않는다. 여러 인스턴스 동시 기동의 유니크 충돌은 트랜잭션 밖에서 잡아 관리자가 생겼으면 넘어간다. 로그·예외에는 환경변수 이름과 새 관리자 id만 남긴다(`AdminAccountProperties`에 `@Validated`·Lombok `@ToString`/`@Data` 금지: 입력값이 출력된다). 관리자를 만든 뒤에는 `ADMIN_PASSWORD`를 환경에서 제거한다.
- 로그인 사용자는 `SecurityUtil.getLoginUserId()`로 얻는다.
- 페이지 응답은 `PageResponse<T>`(`content, page, size, totalElements, totalPages, first, last`, page는 요청 `PagingDto`와 같이 1부터)로 고정한다. 컨트롤러에서 `Page`를 그대로 반환하지 않는다(Spring Data가 PageImpl 직렬화 구조를 보장하지 않음).
- 수정·삭제는 반드시 본인(또는 ADMIN)인지 확인한다: `SecurityUtil.isOwnerOrAdmin(ownerId)`(예: `post.getUser().getId()`), 본인만 허용할 때는 `SecurityUtil.isCurrentUser(id)`. 요청 DTO에 roles·userId 등 권한 관련 필드를 넣지 않는다(본인 정보 수정 DTO로 권한을 올리는 mass assignment 방지). 예외: ADMIN 전용 역할 변경 요청 `UserRoleUpdate.role`(대상 회원의 역할 지정이 목적이고, 권한·자기 변경 금지는 서버가 확인한다).
- 엔드포인트를 추가하거나 바꾸면 `SecurityConfig`의 matcher(HTTP 메서드별)도 함께 맞춘다.
- API 문서(springdoc, `OpenApiConfig`): 전역 Bearer JWT가 기본이고, 공개 API는 `@SecurityRequirements`(빈 값)로 뺀다. 엔드포인트를 추가하면 `@Operation(summary)`를 붙이고 공개 여부를 `SecurityConfig`와 맞춘다. 문서 경로(`OpenApiConfig.DOC_PATHS`)는 GET만 공개, prod는 `SPRINGDOC_ENABLED`(기본 false)로 끈다.
- JWT 설정은 `app.jwt.*`(`secret`=`${JWT_SECRET}`, `access-ttl`, `refresh-ttl`, `refresh-absolute-max`, `refresh-reuse-grace`) 하나의 접두사로 두고 `JwtConfig`(`@ConfigurationProperties`)로만 읽는다.
- 상수는 `AuthConstants`에 둔다.

### 이미지
- `POST /api/v1/images`(로그인, multipart `file`) → `ImageServiceImpl` → `ImageStorage.store()`. 응답 url은 `app.image.public-base-url`(prod `APP_IMAGE_PUBLIC_BASE_URL`, `scheme://host[:port]`만 허용·잘못되면 기동 실패)이 있으면 그 주소를 붙인 절대 주소, 비어 있으면 `app.image.url-path`(기본 `/images`) 기준 경로다(프론트 `blog.`와 API `api.`가 달라 운영은 절대 주소를 쓴다). `WebMvcConfig`가 `app.image.upload-dir`의 파일을 그 경로로 내려준다(GET 공개, `SecurityConfig`도 같은 설정값을 쓴다).
- 형식은 Content-Type·파일 이름이 아니라 매직 바이트로 판별한다(`ImageType`: JPEG·PNG). GIF(애니메이션)·WEBP는 JDK ImageIO로 안전하게 다시 쓸 수 없어 허용하지 않고(415 `i011`), SVG는 XSS 위험으로 허용하지 않는다. 저장 이름은 UUID + 판별한 확장자이고, 원래 파일 이름은 쓰지 않는다.
- `ImageSanitizer`가 디코드 후 같은 형식으로 다시 인코딩해 EXIF(GPS 등)·텍스트 청크·덧붙은 데이터를 지운다. JPEG는 품질 0.9로 다시 쓰고 EXIF Orientation을 픽셀에 반영하며, PNG는 투명도를 유지한다. 디코드 전에 헤더 크기로 `app.image.max-pixels`(기본 16,777,216 = 4096²)를 넘으면 413(`i015`), 디코드 실패는 400(`i014`, CMYK JPEG 포함). 디코드·인코딩은 `Semaphore`로 동시 `app.image.max-concurrent-decodes`(기본 2)개까지만 실행하고, `app.image.decode-wait-timeout`(3s) 안에 차례가 오지 않으면 503(`i017`, 서버 전체 처리 용량 부족이라 회원별 한도의 429와 구분). 이미지 설정의 기본값은 `@Value`가 아니라 `application.properties`에만 둔다.
- 회원별 업로드 한도(`ImageUploadQuotaRepository`): Redis Hash `image:upload:{userId}`(`count`, `bytes`)를 Lua 하나로 확인·증가하고, TTL `app.image.quota-window`는 첫 업로드부터 건다. 용량은 다시 인코딩한 저장 크기로 센다. 초과 시 429(`i016`). 저장 실패 시 되돌리고, Redis 장애 시 업로드는 실패한다.
- 크기 제한은 `spring.servlet.multipart.max-file-size`(5MB). 저장소를 S3 등으로 바꿀 때는 `ImageStorage` 구현체만 바꾼다.
- 업로드 기록(`Image`, `tb_image`, `V5__image.sql`): 저장 이름(유니크 `uk_image_stored_name`)과 업로더 `userId`를 남긴다. image는 user를 모르므로 연관관계 없이 id만 두고 무결성은 FK(`fk_image_user`)로 지킨다. 업로드는 **기록 → 파일** 순서로 저장하고(파일 저장 실패 시 기록 삭제 + 한도 되돌림), 삭제는 **파일 → 기록** 순서다(파일 삭제는 멱등이라 중간 실패는 재시도·정리 작업이 마무리한다). V5 전에 올린 파일은 기록이 없어 삭제·정리 대상이 아니다.
- 이미지 삭제(`DELETE /api/v1/images/{저장 이름}`, 로그인): 올린 본인 또는 ADMIN만(아니면 403 `a013`), 저장 이름 형식(UUID.jpg|png)이 아니거나 기록이 없으면 404(`i018`), 게시글 본문에서 쓰면 409(`i019`), 파일 삭제 실패는 500(`i020`). 성공 200(`i002`). 업로드 한도는 되돌리지 않는다(올렸다 지우기로 한도 우회 방지).
- 사용 여부 확인: image의 `ImageReferenceChecker` 인터페이스를 config의 `ImageReferenceConfig`가 `PostRepository.existsByContentContaining`(본문 LIKE, 전체 스캔)으로 조립한다(image ↔ post 의존 없음). 이미지를 쓰는 곳이 늘면 이 조립만 바꾼다.
- 고아 이미지 정리(`ImageOrphanCleaner`, `@Scheduled`, `SchedulingConfig`): `app.image.cleanup-cron`(UTC, 기본 매일 19:00 = 한국 04:00, `-`면 끔)마다 올린 지 `app.image.orphan-grace`(24h)가 지났고 어떤 본문에도 없는 이미지를 지운다. id 순서로 `app.image.cleanup-batch-size`(100)개씩 읽고, 한 건 실패는 건너뛴다. 여러 서버가 동시에 돌아도 멱등이다. 한계: 이미지 수 × 게시글 전체 LIKE 비용(야간 1회 전제), 확인과 삭제 사이에 그 이미지를 새로 넣은 글이 저장되면 깨진다(유예 시간이 지난 이미지를 다시 쓰는 드문 경우).
- 한계: 로컬 디스크라 서버 여러 대·컨테이너 재생성 시 볼륨이 필요하다(prod `APP_IMAGE_UPLOAD_DIR`).

### 채팅
- 흐름: `/ws-chat`(SockJS) 연결(토큰 없음, Origin만 검사) → STOMP CONNECT(`Authorization: Bearer`, stompjs `connectHeaders`) 시 `WebSocketAuthInterceptor`가 JWT 검증 → `/pub/chat/message` → `ChatServiceImpl`(멤버 확인 → 저장 → 이벤트) → 커밋 후 `ChatRedisPublisher`(`@TransactionalEventListener(AFTER_COMMIT)`) → Redis `chat:room:{id}` → `ChatRedisSubscriber` → `/sub/chat/room/{id}`
- 채널과 경로 규칙(`/pub`, `/sub` prefix 포함)은 `ChatChannelType` enum에서만 관리한다.
- `WebSocketAuthInterceptor`는 CONNECT에서 JWT(서명·만료·탈퇴·tokenVersion)를 검증하고 세션 속성에 `userId`·`tokenVersion`·`tokenExpiresAt`(exp)를 저장한다. 실패하거나 이미 인증된 세션의 재CONNECT면 ERROR 후 연결을 끊는다. SUBSCRIBE·SEND마다 exp가 지났는지와 회원의 현재 `tokenVersion`·탈퇴 여부를 다시 확인해 거부한다(토큰 문제는 모두 `a012`). 한계: 이미 구독 중인 방의 수신은 서버가 세션을 끊지 않아 계속된다.
- STOMP ERROR 프레임은 `StompErrorHandler`(`WebSocketConfig.setErrorHandler`)가 만든다. 원인이 `CustomException`이면 `message` 헤더에 오류 코드, 본문에 `ResponseDto` JSON(`content-type:application/json`)을 담고, 그 외 예외는 고정 문구("요청을 처리할 수 없습니다")만 보낸다(클래스명·스택 미노출). 클라이언트 규칙: `a012`(토큰 없음·위조·만료·버전 불일치·탈퇴)면 토큰을 갱신해 다시 연결하고(갱신도 401이면 재로그인), `ch003`(방 권한 없음, `/sub` 직접 전송 등)과 그 밖의 코드는 재연결하지 않고 오류를 표시한다.
- 인바운드 인터셉터는 `WebSocketAuthInterceptor`(auth, 인증만) → `ChatChannelInterceptor`(chat, 경로·멤버 규칙) 순서다(`WebSocketConfig`, 순서 변경 금지, `ChatMessageValidationWiringTest`로 확인). CONNECT 없이 principal만 붙은 세션은 auth가 principal을 지워 chat이 `ch003`으로 거부한다.
- `ChatChannelInterceptor`: 클라이언트 명령은 화이트리스트(CONNECT, STOMP, SUBSCRIBE, UNSUBSCRIBE, SEND, DISCONNECT, ACK, NACK)만 허용하고, MESSAGE 타입은 `/pub/` 목적지만, SUBSCRIBE는 활성 멤버의 `/sub/chat/room/{id}`와 인증 사용자의 `/user/queue/errors`만 허용한다. 브로커(`/sub`)로 직접 보내는 경로를 열지 않는다.
- 메시지 처리 오류는 `ChatController`의 `@MessageExceptionHandler` + `@SendToUser("/queue/errors", broadcast = false)`로 보낸 사람에게만 `ResponseDto`로 전달한다(클라이언트는 `/user/queue/errors`를 구독). 검증 실패 1001, DB 충돌 1003(HTTP와 같은 기준: 제약 위반·낙관적 락·데드락/락 실패·MariaDB 1020).
- 방을 만든 사람은 멤버로 등록된다. 채팅 REST API는 `ResponseDto` + `ChatCode`(`ch` 접두사)를 쓴다.
- Redis 값 직렬화는 Boot가 구성한 Jackson 3 `ObjectMapper`를 `GenericJacksonJsonRedisSerializer`에 넘겨 쓴다(`RedisConfig`, default typing 없음 → `@class` 없음). 자체 매퍼를 만들지 않는다(날짜 형식이 달라진다).
- 미완성: 채팅방 목록 조회(엔드포인트 없음 — 항상 빈 목록을 주던 임시 API는 제거, `GET /api/v1/rooms`는 405), 개톡/단톡 생성, 나가기, 메시지 목록 조회, 커밋 후 Redis 발행 실패 시 보낸 사람 통지.

### 기타
- 로그는 `@Slf4j`로 남긴다(`System.out` 금지). 매직 넘버 대신 상수나 설정값을 쓴다.
- 요청 범위 밖의 코드는 수정하지 않는다. 발견한 문제는 보고만 한다.
- 로컬 설정(DB 이름·계정·비밀번호, JWT secret)은 프로젝트 루트의 `.env`(git 제외, `.env.example`을 복사)에 둔다. `docker compose`(`docker-compose.yml`, MariaDB 11.4·Redis 7, `127.0.0.1`에만 바인딩)와 앱이 같은 파일을 읽는다. 앱은 `application.properties`의 `!prod` 문서에서만 `spring.config.import=optional:file:.env[.properties]`로 읽고(실행 위치 기준), `MARIADB_DATABASE/USER/PASSWORD`, `JWT_SECRET`을 참조한다. `.env` 대신 같은 이름의 환경변수를 줘도 된다(CI). `JWT_SECRET`이 없으면 기동 시 `Could not resolve placeholder 'JWT_SECRET'`으로 실패한다. `.env.example`의 JWT secret과 관리자 예시 비밀번호(`ADMIN_PASSWORD`)는 공개된 로컬 전용 값이라 prod에서 쓰면 `ProdEnvironmentValidator`가 기동을 막는다(`ADMIN_PASSWORD`는 선택 값이라 필수 목록에는 없다). `.env`의 `ADMIN_*`(선택)는 첫 관리자 부트스트랩에 쓴다. `application.properties`에 비밀값을 넣지 않는다. 예전 방식의 `src/main/resources/local-secrets.properties`는 더 이상 읽지 않는다(남아 있어도 열거나 출력하지 않는다). 과거 커밋에는 옛 DB 비밀번호와 JWT secret이 남아 있다.
- 프로필: 기본 = 로컬 개발(p6spy). `prod` = p6spy 비활성, 접속 정보·비밀값은 환경변수(`SPRING_DATASOURCE_URL/USERNAME/PASSWORD`, `JWT_SECRET`, `SPRING_DATA_REDIS_HOST/PASSWORD`, 선택 `ADMIN_USERNAME/EMAIL/NICKNAME/PASSWORD`)로만 받고, 필수 값이 없으면 기동 시 바로 실패한다(`ProdEnvironmentValidator`). prod는 `app.admin.fail-on-invalid=true`라 관리자 설정이 잘못됐으면 기동하지 않는다. Redis 비밀번호는 비밀번호 없는 Redis를 고려해 선택 값이다. prod는 `server.forward-headers-strategy=native`로 프록시(Caddy)의 X-Forwarded-For에서 실제 IP를 읽는다(Tomcat 기본 신뢰 대역은 사설망 CIDR — 앱 포트를 외부에 직접 노출하지 않는다). `api.`에 Cloudflare 프록시(주황 구름)를 켜면 Caddy의 `trusted_proxies`에 Cloudflare 대역을 넣고 `CF-Connecting-IP`(또는 Cloudflare가 붙인 X-Forwarded-For)를 실제 IP로 쓰도록 설정해야 한다. 안 하면 모든 요청이 Cloudflare IP로 보여 IP 기반 로그인 잠금·조회수 중복 방지가 잘못 동작한다.
- CORS·WebSocket 허용 Origin은 설정값 `app.cors.allowed-origin-patterns`(쉼표 구분)로 관리한다. 기본 프로필은 `localhost`/`127.0.0.1`, prod는 환경변수 `APP_CORS_ALLOWED_ORIGIN_PATTERNS`(비우면 브라우저 교차 출처 요청 불허, 모바일 앱은 Origin이 없어 무관). credentials를 허용하므로 넓은 와일드카드는 쓰지 않는다. prod는 호스트 와일드카드를 **맨 왼쪽 라벨에만** 허용하고, 그 오른쪽은 모두 와일드카드 없는 고정 라벨이 2개 이상이어야 한다. 어기면 기동 시 거부한다(`*`, `https://*`, `*:*`, `https://*.com`, `https://example.*`, `https://www.example.*`, `https://app.*.com` 거부, `https://*.example.com` 허용).
- `spring.jpa.open-in-view=false`: 엔티티 → DTO 변환은 반드시 서비스 트랜잭션 안에서 끝낸다.
- 요청 DTO의 `@Size`는 엔티티 컬럼 길이 상수(`Post.TITLE_MAX_LENGTH` 등)를 함께 쓴다. 이름·제목처럼 앞뒤 공백이 의미 없는 값은 DTO 생성자에서 `StringUtils.trimWhitespace`(Spring, null 안전)로 지운다(게시판 이름·설명, 게시글 제목). 도메인마다 private 헬퍼를 따로 만들지 않는다. 게시글 본문·댓글 내용은 들여쓰기가 의미 있을 수 있어 그대로 둔다.

## 테스트
- JUnit5 + AssertJ + Mockito(`spring-boot-starter-test`), ArchUnit(`archunit-junit5`)을 쓴다. `spring-security-test`와 Testcontainers는 아직 의존성에 없다.
- Boot 4는 테스트 슬라이스가 모듈별이다(`spring-boot-starter-data-jpa-test`, `-webmvc-test`). 패키지: `@DataJpaTest`는 `org.springframework.boot.data.jpa.test.autoconfigure`, `@AutoConfigureTestDatabase`는 `org.springframework.boot.jdbc.test.autoconfigure`, `@AutoConfigureMockMvc`는 `org.springframework.boot.webmvc.test.autoconfigure`. 목 빈은 `@MockitoBean`(`@MockBean` 없음).
- 여러 도메인이 쓰는 테스트 도우미(`RedisTestSupport`, `TestAuth`, `JwtTestSupport`)는 `src/test/java/com/devterse/terselog/support/`에 `public`으로 둔다. 한 도메인 전용 도우미(`ImageTestFixtures`)는 그 도메인 테스트 패키지에 둔다. Redis만 필요한 테스트는 `*RedisTest`, DB가 필요하면 `*DbTest`로 이름 짓는다. `@ConfigurationProperties` 바인딩은 `ApplicationContextRunner`로 검증한다(`JwtConfigBindingTest`).
- `*RedisTest`는 `RedisTestSupport.connectOrSkip()`으로 연결한다. 로컬에서 Redis가 없으면 건너뛰지만 CI(`CI=true`)에서는 실패한다. `./gradlew test` 마지막 줄과 CI Step Summary에 테스트 집계(총·성공·실패·skip)가 남는다.
- `contextLoads`, `*DbTest`, `*RedisTest`는 `docker compose up -d`로 띄운 MariaDB(`terselog` DB)·Redis와 `.env`를 쓴다. CI(`.github/workflows/ci.yml`)는 `.env` 없이 같은 이름의 환경변수(`MARIADB_*`, `JWT_SECRET`)와 서비스 컨테이너(`mariadb:11.4`, `redis:7`)로 실행한다.
- CI 서비스 컨테이너는 command를 못 바꿔 서버 collation이 이미지 기본값이지만, 테이블은 `V1__baseline.sql`이 `utf8mb4_unicode_ci`로 고정해 만든다(로컬 compose와 같음). CI DB는 빈 DB라 Flyway V1부터 적용되고 validate로 기동하므로 마이그레이션 누락을 잡는다. 현재 코드는 DB 시간대에 의존하지 않는다.
- 테스트 위치는 `src/test/java/com/devterse/terselog/api/{domain}/...`로 main과 같은 구조로 둔다.
- 테스트 이름은 메서드명 영문 + `@DisplayName("한국어")`로 짓고, given/when/then 구조로 쓴다. 예외: ArchUnit 규칙(`ArchitectureTest`)은 엔진이 `@DisplayName`을 지원하지 않아 필드명(영문) + 주석 + `.as("한국어")`로 설명한다.
- 구조 검사: `ArchitectureTest`(ArchUnit)는 모든 테스트 실행에 포함된다. 동결 기록 관리는 "패키지 구조 규칙 - 자동 검사와 예외"를 따른다.
- `SecurityUtil`은 static이므로 테스트에서 `SecurityContextHolder`에 `CustomUserDetails` 인증을 세팅하고 `@AfterEach`에서 정리한다.

## 에이전트 팀 (`.claude/agents/`)
| 에이전트 | 역할 | 코드 수정 |
|---|---|---|
| `analyst` | 요구사항·버그 원인 분석, 작업 계획 작성 | X |
| `developer` | 구현·버그 수정·리팩터링 | O (main 코드) |
| `tester` | 테스트 작성·실행 (sonnet) | O (test 코드) |
| `reviewer` | 변경 리뷰(정확성·보안·성능·규칙), 승인 판정 | X |

- 흐름: `analyst → developer → (tester ∥ reviewer 병렬) → 수정 필요 시 developer로 돌아감(최대 2회)`
- `/team-flow <요청>`으로 전체 흐름을 한 번에 실행한다(`.claude/skills/team-flow/SKILL.md`).
- **판단 절차**: 원인 분석, "문제인가" 판단, 리뷰, 구조·의존 판단은 메인 세션과 모든 에이전트가 `.claude/analysis-procedure.md`를 따른다(규칙은 이 문서, 판단 방법은 그 문서). 결론(문제 있음/없음/조건부)을 먼저 말하고, "동작한다·흔하다·고치기 번거롭다"를 문제가 아니라는 근거로 쓰지 않는다.
- 서브에이전트는 이전 대화를 보지 못하므로, 메인 세션이 요구사항·계획·변경 파일 목록을 프롬프트에 명시해 넘긴다.
- 작업 트리에 미커밋 변경이 많으므로, reviewer와 tester의 범위는 `git diff` 전체가 아니라 **developer가 보고한 변경 파일**로 한다.
- 간단한 수정(한두 파일, 원인이 명확한 경우)은 analyst 단계를 생략한다.
