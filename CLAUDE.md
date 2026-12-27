# CLAUDE.md

블로그 백엔드 REST API. 프론트엔드는 Vue(브라우저 SPA)로 만든다.
- 배포 계획: Vue는 Cloudflare Workers(정적 파일), 백엔드는 Oracle Cloud(Docker Compose: Spring·MariaDB·Redis·Caddy), 같은 도메인에서 화면은 `terselog.com`, API는 `api.terselog.com`으로 분리한다(서버는 아직 미구축, 순서는 `docs/deploy.md`).
- 브라우저 클라이언트이므로 CORS(`app.cors.allowed-origin-patterns`), Refresh Token 쿠키(`SameSite=Strict`·`Secure`: 프론트와 API가 같은 사이트여야 전달됨)를 이 전제로 다룬다.
모든 답변과 보고는 **한국어**로 한다.

## 작업할 때 항상 할 것
메인 세션과 모든 에이전트가, 작은 수정이라도 사용자가 따로 말하지 않아도 한다.

**1. 스스로 확인하고 끝낸다.** "될 것이다"로 보고하지 않는다. 바꾼 것을 실제로 실행해 결과를 본 뒤 끝났다고 말한다.
| 바꾼 것 | 확인 |
|---|---|
| `*.md`만 | 적은 경로·명령·이름이 실제로 있는지 |
| 테스트만, 동작이 그대로인 코드 | `./gradlew test --rerun` |
| API 동작·보안·설정·DB·Redis·의존성·Docker | 위 + `/verify-app`(관련된 쪽만이면 `기능` 또는 `망가뜨리기`) + 바꾼 부분을 직접 망가뜨려 보기 |
- `/verify-app`은 포트와 서버를 하나만 쓰므로 메인 세션이 마지막에 한 번 돌린다(서브에이전트는 돌리지 않는다).
- 버그는 먼저 재현하고, 고친 뒤 같은 방법으로 다시 확인한다.
- 실패하면 원인을 찾아 고치고 다시 확인한다. 원인을 설명하지 못하면 "원인 미확인"으로 보고한다.
- 보고에는 무엇을 돌려 어떤 결과가 나왔는지와 **확인하지 못한 것**을 적는다.

**2. 실수는 규칙으로 남긴다.** 사용자가 지적했거나 스스로 발견한 실수(틀린 가정, 잘못된 보고, 빠뜨린 확인, 잘못 쓴 스크립트)는 **같은 변경에서** `.claude/analysis-procedure.md` 6장 "실수 기록"에 한 줄(상황·원인·규칙·확인 방법)을 추가하고, 무엇을 기록했는지 보고한다. 같은 원인이 두 번째면 아래 목록에 한 줄로 올린다(비슷한 줄이 있으면 합친다).

반복된 실수(시작 전과 보고 전에 지금 작업에 대입해 본다):
- 라이브러리·DB·프레임워크의 동작을 **추측하지 않는다**. 실제로 쓸 버전으로 실행해 확인한다.
- 코드의 동작·응답 코드·이름을 **기억으로 쓰지 않는다**. 그 파일을 열어 보고 쓴다.
- 동시에 돌리기 전에 **함께 쓰는 자원**(DB 연결, 포트, `build/`, 확인용 서버와 그 로그)을 확인한다.
- 요청을 보낸 것을 **끝난 것으로 보지 않는다**. 결과를 직접 확인한다.
- 인자 없는 `wait`를 쓰지 않는다. 같은 셸에서 띄운 **모든** 백그라운드 작업을 기다리므로 `wait <pid들>`로 대상만 기다린다.
- 오래 기다리는 명령(CI 감시, 백그라운드 대기)은 **처음 쓰는 부분을 먼저 단독 실행**한다(ID 찾기·출력 jq 등). 끝난 뒤에야 명령이 틀렸음을 알게 된다.
- 측정값의 **최대·최소·범위·비율은 전체 데이터에 집계 함수로** 구한다(일부만 출력해 눈으로 읽지 않는다, 비율은 이동 평균 지표 대신 누적값 차이로).

## 문서 구성
- **이 문서(`CLAUDE.md`)는 규칙**이다: 모든 작업에서 지킬 원칙·구조·코드 규칙.
- **판단 방법**은 `.claude/analysis-procedure.md`에 있다(원인 분석, 리뷰, 구조 판단).
- **기능별 상세 동작**(키 형식, 처리 순서, 응답 코드, 한계)은 `docs/`의 도메인 문서에 있다. 해당 도메인을 고치기 전에 읽고, 동작을 바꾸면 **같은 변경에서 문서도 고친다**.

| 문서 | 내용 |
|---|---|
| `docs/auth.md` | Refresh Token 로테이션·재사용 탐지, 모든 기기 로그아웃, 비밀번호 재설정, 가입 이메일 인증, 소셜 로그인, 로그인 잠금, 비밀번호·계정 변경 |
| `docs/user.md` | 가입 횟수 제한, 미인증 회원 정리, 회원 목록, 탈퇴, 역할 모델·역할 변경, 관리자 감소 작업의 락, 첫 관리자 부트스트랩 |
| `docs/post.md` | 게시판 글쓰기 권한, 게시글 조회·목록·미리보기, 조회수, 본문 형식과 XSS, 등록 횟수 제한, 게시글·댓글 삭제 |
| `docs/image.md` | 업로드·형식 판별·정화, 업로드 한도, 업로드 기록, 삭제, 고아 정리 |
| `docs/environment.md` | `.env`, 프로필(prod 환경변수), DB 접속 옵션, Redis 접속 옵션, 프록시와 실제 IP, CORS 허용 Origin, Actuator(관리 포트), 요청 추적 ID, 컨테이너 이미지, 운영 compose, 백업·복원, 이미지 배포(CD)(GHCR 태그·업데이트·롤백) |
| `docs/deploy.md` | 처음 배포하는 사람용 안내서(쉬운 말, 순서대로): 서버·DNS·메일 준비, 첫 실행, 백업, 업데이트·되돌리기, 문제 해결. 설정의 이유는 `docs/environment.md`에 쓴다 |

규칙과 명세가 겹치면 규칙(이 문서)이 원본이다. 이 문서에는 상세 명세를 다시 늘려 적지 않는다(새 기능의 상세는 도메인 문서에 쓴다).

## 기술 스택
- Spring Boot 4.2.1, Java 25(Gradle toolchain 고정. 기본 JDK가 달라도 25로 빌드·테스트), Gradle 9.9.4 wrapper
- Spring Security 7 + JWT(jjwt 0.13.0, 내부에서 Jackson 2 사용), STATELESS
- Spring Data JPA(Hibernate 7) + QueryDSL(OpenFeign 포크 `io.github.openfeign.querydsl` 7.8.x, 패키지는 `com.querydsl` 그대로), MariaDB, p6spy(2.1.0)
- Flyway(`spring-boot-starter-flyway` + `flyway-mysql`, Boot 관리 버전): 스키마 마이그레이션
- JSON은 Jackson 3(`tools.jackson.*`). main 코드는 Jackson 2(`com.fasterxml.jackson.databind`)를 주입받지 않는다(어노테이션 `com.fasterxml.jackson.annotation`은 공용). `@Jacksonized`는 루트 `lombok.config`(`lombok.jacksonized.jacksonVersion += 3`)로 Jackson 3 어노테이션을 만든다
- Redis(Jedis, Boot 관리 버전 + `spring.data.redis.client-type=jedis`): Refresh Token·일회용 토큰 저장, 횟수 제한·잠금, 조회수 버퍼
- springdoc-openapi 3.3.0(Swagger UI `/swagger-ui.html`, `/v3/api-docs`)

## 명령어
```bash
cp .env.example .env       # 처음 한 번: 로컬 설정 파일 생성(git 제외)
docker compose up -d       # MariaDB(localhost:3306/terselog)·Redis(localhost:6379)·Mailpit(SMTP 1025, 메일 확인 http://localhost:8025) 실행
docker compose ps          # 서비스가 healthy인지 확인
./gradlew compileJava      # 컴파일 + QueryDSL Q클래스 생성(build/generated/querydsl)
./gradlew test             # 테스트 (Docker 필요. 테스트 전용 MariaDB·Redis를 자동으로 띄운다, compose·.env 불필요)
./gradlew test --tests "com.devterse.terselog.api.post.*"   # 일부만 실행
./gradlew bootRun          # 실행 (프로젝트 루트에서 실행해야 .env를 읽는다)
./gradlew clean            # Q클래스 포함 정리
docker compose down        # 컨테이너 중지(데이터 유지). down -v는 DB·Redis 데이터까지 삭제
docker build -t terselog:dev .   # 운영용 앱 이미지 빌드(테스트 제외, docs/environment.md "컨테이너 이미지")
docker compose -p terselog-prodtest --env-file <임시 env> -f deploy/compose.prod.yml up -d   # 운영 compose 로컬 검증(docs/environment.md "운영 compose")
.claude/skills/verify-app/scripts/stack.sh build && .claude/skills/verify-app/scripts/stack.sh up   # 확인용 서버(운영 compose + 프론트). 확인·망가뜨리기·정리까지는 /verify-app
docker buildx build --platform linux/amd64,linux/arm64 -t terselog:multi .   # 운영과 같은 두 아키텍처 빌드 확인(CI image job이 하는 빌드, docs/environment.md "이미지 배포(CD)")
```

## 패키지 구조
```
com.devterse.terselog
└── api/
    ├── auth/     로그인·토큰 갱신·로그아웃, 비밀번호·계정 변경·탈퇴(현재 비밀번호 확인), 비밀번호 재설정·가입 이메일 인증(메일), JWT 필터
    ├── user/     회원 CRUD, 가입(UserJoinedEvent 발행)·탈퇴(UserWithdrawnEvent 발행)
    ├── board/    게시판 (등록/수정/삭제는 ADMIN, 목록은 id 오름차순, 게시판별 글쓰기 권한)
    ├── post/     게시글 CRUD, 검색·정렬·페이징(QueryDSL)
    ├── comment/  댓글·대댓글(parent 자기참조, 역방향 replies 컬렉션 없음)
    ├── image/    이미지 업로드·삭제·고아 정리(ImageStorage 인터페이스 + LocalImageStorage)
    ├── common/   ResponseDto, CodeData, CustomException, GlobalExceptionHandler, BaseEntity,
    │             security(SecurityUtil, CustomUserDetails, SecurityCode), ratelimit(RateLimiter), text(TextUtil),
    │             trace(TraceIdFilter, MdcTaskDecorator)
    └── config/   Security, QueryDsl, JpaAuditing, WebMvc(업로드 이미지 정적 제공), Async·Scheduling, ImageReference
```
도메인 패키지 내부:
`controller / service / repository / entity / dto/request / dto/response / constants / exception`, 필요하면 역할 이름의 하위 패키지(`event`, `bootstrap`, `jwt`, `security`, `redis`, `storage`, `preview`, `validation` 등)를 둔다. common만 `constant`(단수)를 쓴다(기존 이름 유지).

### 이름 규칙
| 대상 | 규칙 | 예 |
|---|---|---|
| 요청 DTO | `{대상}{행위}` 명사구. 대상이 그 자체로 행위 명사(로그인·비밀번호 재설정·이메일 인증)면 `Request`(요청)·`Confirm`(확인)을 붙인다 | `PostCreate`, `PostEdit`, `UserJoin`, `UserRoleUpdate`, `AccountChange`, `PasswordChange`, `LoginRequest`, `PasswordResetConfirm` |
| 조회 조건 DTO | `{대상}Search`(검색·정렬), 페이징은 공통 `PagingDto` | `PostSearch` |
| 응답 DTO | `{대상}Response`. 같은 대상의 다른 모양은 앞에 성격을 붙인다. 도메인 DTO에 적용하고, common의 공통 봉투(`ResponseDto`, `PageResponse`, `PagingDto`, `ValidationError`)는 예외다 | `PostResponse`, `PostSummaryResponse`, `AuthorResponse` |
| 서비스 | 구체 클래스 `XxxService` 하나로 둔다(도메인 CRUD·흐름 전용 모두). 인터페이스는 구현이 여러 개이거나, 교체가 확실하거나, 계층 방향을 지키려고 의존을 뒤집을 때만 둔다(과한 추상화 금지) | `PostService`, `PasswordResetService`, `SessionRevocationService`, 인터페이스: `ImageStorage` + `LocalImageStorage`(교체), `ImageReferenceChecker`(image가 post를 모르게 config가 구현을 조립) |
| 리포지토리 | JPA는 `XxxRepository` + (QueryDSL이 필요하면) `XxxRepositoryCustom` + `XxxRepositoryImpl`. Redis 저장소는 구체 클래스 `XxxRepository` | `PostRepositoryImpl`, `RefreshTokenRepository`, `PostViewRepository` |
| 응답 코드·예외 | 도메인별 `XxxCode`(enum), `XxxException`(정적 팩토리는 상황 이름: `notFound()`, `accessDenied()`) | `PostCode`, `PostException.notFound()` |
| 이벤트·리스너 | 이벤트는 일어난 일(과거형·진행형) `{대상}{사건}Event`. 리스너 메서드는 `on{사건}`(이벤트 이름에서 `Event`를 뺀 것)이고, 받는 쪽에 그 일을 맡을 서비스가 있으면 그 서비스의 메서드로, 없을 때만 전용 클래스 `{받는 쪽}{사건}Listener`를 둔다 | `UserWithdrawnEvent`, `PostDeletingEvent`, `SessionRevocationService.onUserWithdrawn`, `CommentPostDeletionListener` |
| 설정 클래스 | 조립은 `XxxConfig`(config 패키지), 설정값 묶음은 `XxxProperties`(`@ConfigurationProperties`) | `SecurityConfig`, `PasswordResetProperties` |
| 테스트 | `{대상}Test`, DB 필요 `{대상}DbTest`(전체 컨텍스트를 띄워 DB를 쓰면 Redis도 써도 `DbTest`), DB 없이 Redis만 `{대상}RedisTest` | `PostServiceTest`, `PostConcurrencyDbTest`, `RefreshTokenRepositoryRedisTest` |

- 기존 예외(새 코드의 선례로 삼지 않는다):
  - 테스트: `TerselogApplicationTests`(Boot 기본 이름, `contextLoads`).
- 클래스 이름을 바꿔도 JSON 필드명이 그대로면 API 계약은 바뀌지 않는다(springdoc 스키마 이름만 바뀐다).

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
| | `image` | common | 업로드한 사람은 인증 정보로만 안다 |
| 중간 도메인 | `board` | common | 게시판은 글을 모른다 |
| 인증 | `auth` | user, common | 로그인·토큰은 회원을 알아야 한다 |
| 기반 도메인 | `user` | common | 거의 모든 도메인이 기대므로 가장 안정적이어야 한다 |
| 공통 | `common` | 없음 | 모든 도메인이 쓰는 도구 |

새 도메인을 추가하면 이 표에 층·의존 대상·이유를 넣고 ArchUnit 테스트(`ArchitectureTest`)의 계층 정의도 함께 고친다.

**패턴 (자주 생기는 상황의 정답)**
| 상황 | 패턴 | 예 |
|---|---|---|
| A의 자원을 B 기준으로 보여 줌("게시판별 글") | 컨트롤러는 **자원(A)의 도메인**에 둔다. URL과 패키지 위치는 별개다 | `/boards/{boardId}/posts` → post 패키지의 `PostController` |
| A가 바뀌면 B·C도 정리해야 함(탈퇴·삭제) | A는 **도메인 이벤트만 발행**하고, B·C가 리스너로 자기 정리를 한다(같은 트랜잭션의 동기 `@EventListener`) | 탈퇴 → 토큰 삭제, 게시글 삭제 → 댓글 정리 |
| A의 흐름이 B의 정책·저장소를 씀 | 그 흐름이 **사실 B의 일인지** 먼저 의심하고, 맞으면 B로 옮긴다 | 비밀번호 변경의 시도 제한·세션 무효화 → auth |
| 상위가 하위 정보를 함께 보여 줌 | 상위가 하위를 조회해 붙인다(정방향) | 글 응답에 작성자 닉네임 |
| 하위가 상위 정보를 보여 줘야 함 | 하위가 상위를 부르지 않는다. 상위 도메인에 API를 두거나 상위가 값을 붙인다 | 회원 프로필의 글 수 → post 쪽 API |
| 여러 도메인이 쓰는 도구·DTO | `common`에 둔다. 한 도메인만 쓰면 그 도메인, 개념의 주인이 있으면 주인 도메인에 둔다 | `SecurityUtil` → common, 작성자 응답 → user |
| 필터·인터셉터가 도메인 규칙을 확인해야 함 | 인프라는 인증만 하고, 도메인 규칙은 그 도메인 컴포넌트에 둔다 | 게시판 글쓰기 권한 → post 서비스(필터는 인증만) |
| 부모가 자식 존재만 확인 | 인정된 예외로 기록하거나 DB 제약으로 막는다 | 게시판 삭제 전 글 확인 |

**자동 검사와 예외** (이 항목이 자동 검사 규칙의 원본이다. 다른 문서는 여기를 참조한다)
- `src/test/java/com/devterse/terselog/ArchitectureTest.java`(ArchUnit)가 검사한다. 어기면 테스트와 CI가 실패한다.
  - **계층 방향**: 계층표에 없는 방향의 의존을 금지한다. 계층표는 순환이 없으므로 새 패키지 순환도 이 규칙에 걸린다.
  - **패키지 소속**: `api` 아래 모든 클래스는 계층표의 패키지에 속해야 한다. 새 도메인 패키지는 계층표와 `ArchitectureTest`에 먼저 추가한다.
  - **패키지 순환**: 도메인 패키지(`api` 바로 아래) 사이의 순환을 따로 금지한다(`domainPackagesAreFreeOfCycles`, 동결 없음). 계층표나 계층 정의를 잘못 고쳐도 순환은 막는다. 인정된 예외는 계층 규칙과 같은 클래스 쌍만 뺀다.
  - **엔티티 → DTO 금지**: `*.entity` 패키지는 `*.dto` 패키지(요청·응답)를 의존하지 않는다(`entitiesDoNotDependOnDtos`, 동결 없음). 아래 "엔티티 / JPA"의 값 기반 상태 변경 규칙을 강제한다.
  - **코드 규칙**(모두 동결 없음, 아래 코드 규칙을 기계적으로 강제한다):
    - `noLocalDateTimeNow`: 인자 없는 `LocalDateTime.now()` 호출 금지(UTC 규칙, `UtcTime.now()`를 쓴다).
    - `noStandardStreams`: `System.out`/`System.err`·`printStackTrace()` 사용 금지(`@Slf4j` 로그 규칙).
    - `entitiesHaveNoPublicSetters`: `@Entity`에 `set`으로 시작하는 public 메서드 금지(Lombok `@Setter` 포함, 상태 변경은 의미 있는 엔티티 메서드로).
    - `controllersReturnResponseDto`: `@Controller`(`@RestController` 포함)의 요청 매핑 메서드(`@RequestMapping` 계열)는 `ResponseEntity<ResponseDto<...>>`를 반환한다.
    - `controllersUseResponseDtoStatus`: `@RestController`는 `ResponseEntity`의 메서드(`ok()`·`status()` 등)를 직접 호출하지 않는다(HTTP 상태는 `ResponseDto.toResponseEntity()`가 응답 코드에서 정한다).
    - `noStringQueries`: Spring Data `@Query`(JPQL·네이티브 문자열 쿼리) 금지(아래 "엔티티 / JPA"의 문자열 쿼리 금지 규칙).
    - `noLockAnnotation`: Spring Data `@Lock` 금지(락 쿼리는 QueryDSL `setLockMode`, 같은 규칙).
    - `noRedisCallsInTransactionalMethods`: Spring `@Transactional` 메서드(클래스 수준 포함)와 그 메서드가 부르는 같은 클래스의 private 메서드(람다 본문 포함)에서 Redis 접근 클래스(`org.springframework.data.redis`에 직접 의존하는 클래스, `*RateLimiter`) 호출 금지(규칙 원본은 "Redis 장애 정책"). 사각지대(메서드 참조, 익명 클래스·afterCommit, 이벤트 리스너·다른 빈을 거친 호출, 같은 클래스의 private이 아닌 메서드를 거친 호출(프록시를 거치지 않아 같은 트랜잭션에서 실행되지만 규칙은 private만 따라간다), `@Transactional`이 없는 메서드의 `TransactionOperations` 콜백, `jakarta.transaction.Transactional`·메타 어노테이션으로 건 트랜잭션)는 사람이 확인한다.
- 기존 위반은 ArchUnit 동결(Freeze)로 `src/test/resources/archunit_store/`에 기록한다(2026-12-14 정리 후 계층 규칙의 기록은 비어 있다). 새 위반은 바로 실패하고, 기존 위반을 고치면 기록에서 자동으로 빠진다(빠진 기록 변경은 함께 커밋한다). 생성자 인자 목록과 줄 번호는 비교에서 무시하므로, 위반 클래스에 허용된 의존을 추가해도 실패하지 않는다.
- **위반을 숨기는 변경 금지**: 동결 기록의 **삭제 외 모든 추가·변경**, `archunit.properties`의 `allowStoreCreation`·`refreeze`를 켜는 변경, `build.gradle` 등에서 `archunit.` 시스템 속성으로 이 설정을 덮어쓰는 변경은 하지 않는다. 리뷰에서는 "반드시 수정"이다.
- 테스트가 실패하면 코드를 고친다. 원칙상 정당한 예외라고 판단되면(`.claude/analysis-procedure.md` 4-5) `ArchitectureTest`에 이유를 주석으로 단 명시적 예외로 넣고 이 절에도 적는다.
- 인정된 예외(`ArchitectureTest`의 `ignoreDependency`): `BoardService` → `PostRepository`(게시판 삭제 전 글 존재 확인, 패턴 "부모가 자식 존재만 확인"). 이벤트·인터페이스로 뒤집으면 확인 한 줄에 과한 추상화가 생기고, DB FK로만 막으면 응답이 `BOARD_HAS_POSTS` 대신 공통 1003이 된다. 이 클래스 쌍만 허용하고 다른 board → post 의존은 막는다.
- 보안 도구(`SecurityUtil`, `CustomUserDetails`, `SecurityCode`)는 `common.security`에 있다. common은 다른 도메인을 모르므로 `SecurityUtil`은 `Role`·`AuthConstants` 대신 `ADMIN_AUTHORITY`("ROLE_ADMIN") 상수를 쓰고, 값이 auth의 권한 형식과 같은지는 `SecurityUtilTest`가 확인한다. `AuthException.accessDenied()`는 `SecurityCode.ACCESS_DENIED`(a013)를 쓴다. auth 밖의 도메인은 `AuthException` 대신 `CustomException.of(SecurityCode.ACCESS_DENIED)`를 쓴다.
- 현재 위반 목록과 분석 방법은 `.claude/analysis-procedure.md` 4장에 있다. 정리 전까지 기존 위반을 새 코드의 선례로 삼지 않는다.

## 코드 규칙

### 응답
- 컨트롤러는 `ResponseEntity<ResponseDto<T>>`를 반환한다. 성공 응답은 `ResponseDto.of(XxxCode.YYY, data).toResponseEntity()` 또는 `ResponseDto.of(XxxCode.YYY).toResponseEntity()`로 만든다. HTTP 상태는 응답 코드의 httpStatus 한 곳에서만 나오게 하고, 컨트롤러가 `ResponseEntity.ok()`·`status()`로 직접 정하지 않는다(두 곳에서 정하면 본문 status와 어긋날 수 있다).
- 등록 API(회원가입·게시판·게시글·댓글)는 201에 새 id를 `data`로 준다. 서비스의 수정·삭제는 `void`를 반환한다(컨트롤러가 쓰지 않는 응답 DTO를 만들지 않음).
- 응답 코드는 도메인별 `XxxCode` enum(`CodeData` 구현: code, httpStatus, message)에 추가한다. 코드 접두사는 도메인별로 다르다(예: `p000`). `ch` 접두사(채팅, 2026-12-19 제거)는 재사용하지 않는다.
- 모든 `ResponseDto`에는 `traceId`(요청 추적 ID, 응답 헤더 `X-Trace-Id`와 같은 값)가 붙는다. 생성자가 MDC에서 읽으므로 따로 채우지 않는다(상세 `docs/environment.md` "요청 추적 ID").
- 페이지 응답은 `PageResponse<T>`(`content, page, size, totalElements, totalPages, first, last`, page는 요청 `PagingDto`와 같이 1부터)로 고정한다. 컨트롤러에서 `Page`를 그대로 반환하지 않는다(Spring Data가 PageImpl 직렬화 구조를 보장하지 않음).
- API 응답의 모든 문자열은 "신뢰할 수 없는 원문"이다. 서버는 HTML을 정화·이스케이프하지 않고, XSS는 프론트가 렌더링할 때 막는다(게시글 본문은 마크다운 원문, `docs/post.md` "본문 형식과 XSS").

### RESTful API 설계
**목표 수준**: Richardson 성숙도 2단계(자원별 URL + HTTP 메서드로 행위 구분 + 상태 코드로 결과 전달). 3단계(HATEOAS, 응답에 다음 행동 링크)는 쓰지 않는다. 프론트가 화면 흐름을 이미 알고 있어 얻는 이득보다 응답 크기와 구현 복잡도가 크다.

**URL**
- `/api/v1` + **복수형 명사** 자원: `/boards`, `/posts/{postId}`, `/users/{id}`. 경로는 소문자이고 여러 단어는 하이픈으로 잇는다(`/password-reset`, `/email-verification`, `/logout-all`). JSON 필드는 camelCase다.
- 경로는 **자원 식별**만 한다. 필터·검색·정렬·페이징은 쿼리 파라미터로 받는다(`?page=1&size=10`, page는 1부터).
- 부모에 속한 컬렉션은 **`/부모/{id}/자식`** 으로 표현한다(`/boards/{boardId}/posts`, `/posts/{postId}/comments`). 중첩은 **두 단계까지**(`/posts/{postId}/comments/{commentId}/replies`)로 하고, 더 깊어지면 중간 자원 기준 URL을 새로 만든다.
- 현재 로그인 사용자는 `/users/me`로 가리킨다.
- 경로에 동사를 쓰지 않는다. 예외: 자원으로 표현할 수 없는 **행위**(로그인·로그아웃·토큰 갱신·일회용 토큰 확인)는 `POST /{자원}/{동사}`로 둔다(`/auth/login`, `/auth/refresh`, `/auth/password-reset/confirm`).
- 예: 게시판별 글 목록·작성은 `GET/POST /api/v1/boards/{boardId}/posts`다(컨트롤러는 자원인 post 패키지의 `PostController`). `/api/v1/boards/**`는 ADMIN 전용 matcher가 있으므로 그 아래에 회원용 하위 자원을 추가하면 그 matcher보다 앞에 별도 matcher를 둔다.

**HTTP 메서드**
| 메서드 | 의미 | 성공 상태 | 이 프로젝트의 기준 |
|---|---|---|---|
| GET | 조회 | 200 | 상태를 바꾸지 않는다. 예외: 게시글 조회의 조회수 증가(중복 방지된 부수 효과로 허용) |
| POST | 생성(또는 위의 행위) | 201 + 새 자원 식별자(대부분 id, 이미지 업로드는 url), 200(행위) | 같은 요청을 반복하면 결과가 달라질 수 있다 |
| PUT | **수정 가능한 필드를 모두 보내는** 수정 | 200 | 빠진 필수 필드는 400이다(생략을 "그대로 둠"으로 해석하지 않는다). 멱등 |
| PATCH | 자원의 **일부 속성**이나 따로 관리하는 속성 변경 | 200 | 비밀번호(`/users/{id}/password`), 계정(`/account`), 역할(`/role`)처럼 권한·확인 절차가 다른 속성은 PUT에서 빼고 PATCH 하위 경로로 둔다 |
| DELETE | 삭제 | 200 | 서버 상태 기준으로 멱등(이미 지운 자원을 다시 지우면 404여도 된다). 응답 봉투를 유지하려고 204 대신 200 + `ResponseDto`를 쓴다 |

- 켜고 끄는 관계(예: 구독·북마크 같은 기능을 추가할 때)는 같은 URL의 `POST`(켜기)/`DELETE`(끄기) 쌍으로 두고, 둘 다 멱등하게 만든다(이미 눌렀으면 그대로 200).

**상태 코드** (본문 `ResponseDto`의 status와 HTTP 상태를 항상 같게 한다)
| 상태 | 쓰는 경우 |
|---|---|
| 200 / 201 | 성공 / 생성 |
| 400 | 요청 형식·검증 실패(`@Valid`, 타입 변환, 잘못된 토큰 확인 요청) |
| 401 | 인증 없음·실패(토큰 없음·만료·무효, 로그인 실패) |
| 403 | 인증은 됐지만 권한 없음(본인·ADMIN 아님, 글쓰기 권한 없음) |
| 404 | 자원 없음(탈퇴 회원·삭제 표시된 댓글 포함) |
| 405 / 415 | 지원하지 않는 메서드 / 미디어 타입 |
| 409 | 현재 상태와 충돌(하위 데이터가 있는 삭제, 중복, 동시 수정, 마지막 관리자) |
| 413 | 본문·파일·픽셀 크기 초과 |
| 429 | 횟수 제한 초과(로그인 잠금, 등록·가입·재설정 제한) |
| 503 | 서버가 지금 처리할 수 없음(메일 설정 없음, 이미지 디코드 대기 초과) |

### API 계약(호환성)
프론트(Vue)는 API를 계약으로 보고 만든다. 백엔드 변경 하나가 화면을 깨지 않게 다음을 지킨다.
- 계약의 범위: URL·HTTP 메서드, 요청 필드(이름·타입·필수 여부), 응답 필드(이름·타입·null 가능 여부), HTTP 상태, 응답 코드(`XxxCode`의 code)와 그 의미, 쿠키·헤더(`Authorization`, Refresh 쿠키).
- **추가는 호환된다**: 새 엔드포인트, 새 응답 필드, 선택(생략 가능) 요청 필드, 새 응답 코드.
- **깨는 변경은 하지 않는다**: 응답 필드 삭제·이름 변경·타입 변경, null이 아니던 응답 필드를 null 가능하게 바꾸기, 필수 요청 필드 추가, URL·메서드 변경, 기존 응답 코드의 HTTP 상태·의미 변경, 성공 응답의 HTTP 상태 변경.
- 꼭 바꿔야 하면 **병행 후 제거**한다: 새 필드·엔드포인트를 추가하고 프론트가 옮긴 뒤 다음 변경에서 옛 것을 지운다. 프론트 첫 배포 전이라도 깨는 변경은 PR 설명에 "API 변경" 절로 적고 프론트를 같은 시점에 고친다.
- 응답 코드 문자열은 재사용하지 않는다(지운 코드의 번호를 다른 의미로 다시 쓰지 않는다). 클라이언트는 코드로 분기한다(예: 보호 API가 401 `a009`면 `/auth/refresh`를 한 번 호출하고, 그것도 401이면 로그인으로, `docs/auth.md`).
- `ResponseDto.message`의 문구는 계약이 아니다. 클라이언트는 문구가 아니라 `code`로 판단한다.
- 계약 문서는 springdoc(`/v3/api-docs`)이다. 엔드포인트·필드를 바꾸면 `@Operation`·DTO 설명도 함께 맞춘다.

### 예외
- 비즈니스 오류는 `CustomException`을 상속한 `XxxException`의 정적 팩토리로 던진다(`PostException.notFound()`, `AuthException.accessDenied()`).
- 도메인 예외가 없으면 `CustomException.of(ResponseCode.NOT_FOUND)`를 쓴다. 인자 없는 `orElseThrow()`는 쓰지 않는다.
- `GlobalExceptionHandler` 처리 방식:
  - `CustomException`은 warn 로그를 남기고 `CodeData`의 상태 코드로 응답한다.
  - `@Valid` 검증 실패는 400 + `ValidationError` 목록으로 응답한다. 타입 변환 실패(`?page=abc`)는 내부 클래스명 대신 고정 메시지를 쓴다.
  - DB 제약 위반·낙관적 락 충돌(MariaDB 1020 포함)·데드락/락 획득 실패(`PessimisticLockingFailureException`)는 409(`1003`)로 응답한다. 1020 판별(`JpaSystemException`)은 `DataConflictLogs.isRecordChanged`를 `GlobalExceptionHandler`가 쓴다.
  - 업로드 크기 초과(`MaxUploadSizeExceededException`)는 413(`i012`, image의 `ImageExceptionHandler`), 로그인 실패(`BadCredentialsException`)는 401(`a001`, auth의 `AuthExceptionHandler`)이다. 두 핸들러는 `@Order(HIGHEST_PRECEDENCE)`로 전역 핸들러보다 먼저 선택된다(common이 도메인 코드를 모르게 하기 위함). multipart가 아닌 업로드 요청(`MultipartException`)은 400(`1000`)이다.
  - 퍼센트 인코딩이 깨진 쿼리 문자열(`?keyValue=%zz`)은 400(`1000`)이다. Tomcat이 던지는 `InvalidParameterException`이라 MockMvc로는 재현되지 않고 실제 내장 서버로 확인한다(`MalformedQueryDbTest`).
  - multipart가 아닌 요청 본문(JSON 등)은 `app.request.max-body-size`(기본 1MB)로 제한한다. common의 `RequestBodySizeLimitFilter`(config의 `WebMvcConfig`가 등록)가 요청을 감싸 **본문을 읽을 때** 넘으면 `RequestBodyTooLargeException`을 던지고, `GlobalExceptionHandler`가 `HttpMessageNotReadableException`의 원인에서 찾아 413(`1006`)으로 응답한다(필터에서 바로 거부하지 않아 공통 응답 형식·CORS 헤더 유지). Content-Length가 넘으면 첫 읽기에서, chunked는 읽은 양이 넘는 순간 거부한다. multipart는 `spring.servlet.multipart.*`가 제한한다.
  - Spring MVC 4xx는 본문 status와 HTTP 상태를 맞춘다(404→`1002`, 405→`1004`, 415→`1005`, 그 외 4xx→400 `1000`). `Allow` 등 예외가 붙인 헤더는 유지한다.
  - 그 외 예외는 500으로 응답한다. 로그는 예외 메시지 대신 고정 문구 `[2000] 처리되지 않은 예외: {예외 클래스명}` + 예외 객체(스택)로 남긴다. 단, 필터 단계(JWT 필터 등)에서 전파된 예외는 `GlobalExceptionHandler`를 거치지 않는다. `TraceIdFilter`가 잡아 같은 고정 문구로 로그(traceId 포함)를 남기고 500을 보내며, 본문은 Boot 기본 오류 본문(상세 미노출, 헤더 `X-Trace-Id` 있음)이다(`SecurityConfig`가 ERROR 디스패치를 허용).
- 요청 DTO에는 Bean Validation을 걸고 컨트롤러 파라미터에 `@Valid`를 붙인다. 필드가 하나인 요청 DTO는 `@NoArgsConstructor(access = PROTECTED)` + 비final 필드로 둔다(인자 하나짜리 생성자만 있으면 Jackson이 본문 전체를 그 인자로 넘기는 위임 생성자로 볼 수 있다. 예: `UserEdit`, `UserRoleUpdate`, `PasswordResetRequest`).
- 요청 DTO의 `@Size`는 엔티티 컬럼 길이 상수(`Post.TITLE_MAX_LENGTH` 등)를 함께 쓴다. 이름·제목처럼 앞뒤 공백이 의미 없는 값은 DTO 생성자에서 `TextUtil.strip`(common.text, null 안전)으로 지운다(게시판 이름·설명, 게시글 제목). 도메인마다 private 헬퍼를 따로 만들지 않는다. 게시글 본문·댓글 내용은 들여쓰기가 의미 있을 수 있어 그대로 둔다.

### 엔티티 / JPA
- **시각은 UTC 기준**: DB(DATETIME)에는 JVM 시간대와 관계없이 UTC 시각을 저장하고(`JpaAuditingConfig`의 UTC `DateTimeProvider`, 직접 기록은 `UtcTime.now()`, `LocalDateTime.now()` 금지), 응답 DTO는 `UtcTime.toInstant()`로 `Instant`를 내려 JSON에 `Z`가 붙게 한다(예: `2026-12-14T10:00:00Z`). 한국 시간 표시는 클라이언트가 한다.
- `BaseEntity`(createAt, updateAt)를 상속한다. `@NoArgsConstructor(access = PROTECTED)`와 `@Builder` 생성자를 쓰고, 테이블명은 `tb_` 접두사를 붙인다.
- `@ManyToOne(fetch = LAZY)`만 쓴다. 상태 변경은 엔티티 메서드로 한다(`edit()`, `softDelete()`, `withdraw()`). setter는 쓰지 않는다. **엔티티는 DTO를 모른다**: 상태 변경 메서드는 요청 DTO 대신 값을 받고(`Post.edit(title, content, board)`, `Comment.edit(content)`), 서비스가 DTO에서 값을 꺼내 넘긴다. DTO는 API 형식이 바뀔 때, 엔티티는 도메인 규칙이 바뀔 때만 바뀌게 하기 위함이다. 반대 방향(`toEntity()`, 응답 DTO 생성자가 엔티티를 받음)은 허용한다. 단, 동시 갱신 카운터는 아래 원자 UPDATE 규칙을 따른다.
- 역방향 `@OneToMany`(Board.posts, User.posts/comments, Post.comments, Comment.replies)는 두지 않는다. 삭제 정책: 하위 데이터가 있는 부모는 cascade 삭제 대신 409로 막고(게시판 `BOARD_HAS_POSTS`), 회원은 지우지 않고 탈퇴(익명화)한다(`docs/user.md`). 부모 삭제가 허용된 경우(게시글 삭제처럼 딸린 행이 부모의 일부인 경우)에는 딸린 행을 벌크 DELETE로 지우고 다른 도메인 행은 이벤트로 지운다(`docs/post.md` "게시글 삭제"). 벌크 DELETE 전에는 지울 엔티티를 영속성 컨텍스트에 올리지 않는다(삭제된 행을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 난다).
- 작성자 등 연관을 함께 보여 주는 조회·목록(게시글 조회·목록, 댓글·대댓글 목록)은 엔티티 대신 **프로젝션**(`QPostResponse`, `QPostSummaryResponse`, `QCommentResponse`)으로 필요한 컬럼만 읽는다(작성자 비밀번호 해시·roles 추가 조회 없음). 목록 뒤에 붙이는 값은 서비스가 사본으로 채운다(`withReplyCount`). 수정·삭제처럼 엔티티가 필요한 곳만 엔티티로 읽는다.
- **문자열 쿼리(`@Query`) 금지**: 오타가 컴파일 때 잡히지 않으므로 JPQL·네이티브 문자열을 쓰지 않는다. 단순 조회는 메서드 이름 쿼리, 락·카운터·일괄 변경·복잡한 조회는 QueryDSL(`XxxRepositoryCustom` + `XxxRepositoryImpl`)로 쓴다. 메서드 이름 delete는 엔티티를 읽어 하나씩 지우므로(벌크 아님) 일괄 삭제는 QueryDSL `delete`로 쓴다(`ArchitectureTest.noStringQueries`, `@NativeQuery` 포함). 테스트 코드의 검증용 `em.createQuery`는 대상이 아니다. 락 쿼리는 모두 QueryDSL `setLockMode(PESSIMISTIC_WRITE)`로 쓴다(`@Lock` 메서드 이름 쿼리도 쓰지 않는다, `ArchitectureTest.noLockAnnotation`).
- 동시 갱신되는 카운터(viewCnt, commentCnt)는 엔티티 변경이 아니라 QueryDSL 원자 UPDATE로 바꾼다(`PostRepositoryImpl`). 대기 중인 자식 INSERT/DELETE가 있으면 실행 전 `em.flush()`, 실행 후 영속성 컨텍스트가 낡지 않게 `em.clear()`를 명시한다. 단, viewCnt는 조회마다 UPDATE하지 않고 Redis에 증가분을 모아 `PostViewCountFlusher`가 주기적으로 원자 UPDATE(`addViewCount`)로 반영한다(인기 글 행 락 경합 제거, `docs/post.md` "조회수").
- **게시글 행 락 순서**: 게시글에 딸린 행(댓글)을 넣거나 지우면서 게시글 카운터를 바꾸는 변경(댓글 등록·삭제, 게시글 삭제)과 같은 행을 다시 쓰는 수정(게시글·댓글 수정)은 트랜잭션 처음에 게시글 행을 배타 락으로 잡는다. 엔티티가 필요한 변경(게시글 수정·삭제)은 `PostRepository.findByIdForUpdate`, 락만 필요하면 본문을 읽지 않는 QueryDSL 스칼라 락 쿼리(`lockById`, `setLockMode(PESSIMISTIC_WRITE)` → `FOR UPDATE`)를 쓴다. 안 잡으면 자식 INSERT의 FK 검사(게시글 행 공유 락)와 카운터 UPDATE(배타 락)가 동시 요청끼리 데드락을 낸다(`PostConcurrencyDbTest`로 확인). 새 기능도 같은 순서를 따른다.
- **관리자 감소 작업의 락**: 관리자 수를 줄일 수 있는 작업은 `READ_COMMITTED` + `UserService.lockAdminsAnd`(활성 관리자 전체 + 관련 회원을 id 오름차순 한 문장으로 잠금) 경로만 쓴다. 락 순서가 달라지면 데드락이 난다(상세 `docs/user.md`).
- **등록 횟수 제한**: 등록 API에 도배 방지가 필요하면 `common.ratelimit.RateLimiter`를 감싼 도메인 래퍼(`PostCreateRateLimiter` 등)를 두고, 서비스가 **트랜잭션 밖에서 먼저** `check()`를 부른다(트랜잭션 밖 규칙은 "Redis 장애 정책", 상세 `docs/post.md`).
- 목록에 하위 개수가 필요하면 항목마다 COUNT하지 말고 페이지의 ID로 GROUP BY 한 번에 센다(`CommentRepository.countRepliesByParentIds`).
- 검색·정렬 조건은 enum 상수가 QueryDSL 경로를 갖는다(`PostSortType.toOrder()`, `PostSearchType.contains()`). 새 기준은 상수만 추가한다.
- 등록에서 로그인 회원 엔티티가 필요하면 `userRepository.getReferenceById(SecurityUtil.getLoginUserId())`로 참조만 쓴다(JWT 필터가 존재·탈퇴·tokenVersion을 이미 확인).
- 서비스: 조회는 `@Transactional(readOnly = true)`, 변경은 `@Transactional`을 쓴다. **readOnly 안에서 엔티티를 변경하면 반영되지 않는다.** readOnly 때문에 MariaDB 드라이버가 연결 읽기 전용 전환 SET을 보내는 비용은 드라이버 속성 `readOnlyPropagatesToServer=false`로 없앴으므로(대가: 서버 쪽 READ ONLY 강제 없음, `docs/environment.md` "DB 접속 옵션") 성능을 이유로 readOnly를 빼지 않는다. 대신 readOnly 트랜잭션 안에서 쓰기 쿼리(QueryDSL UPDATE/DELETE 등)를 부르지 않는다(DB가 거부하지 않는다).
- **외부 I/O(Redis·메일)와 bcrypt는 트랜잭션 밖에서** 한다(트랜잭션은 DB 연결을 쥐고 있으므로, Redis의 상세는 "Redis 장애 정책"). 이런 호출이 섞인 메서드는 `@Transactional`을 떼고 DB 작업만 `TransactionOperations`(Boot `transactionTemplate` 빈) 콜백으로 감싼다. 확인을 밖에서 하고 변경을 안에서 하면 안에서 다시 읽어 `@Version`을 비교한다(`CredentialService`, 다르면 409 `1003`). 조회 readOnly 규칙의 예외: DB 작업이 리포지토리 호출 한 번뿐이고(엔티티면 기본 컬럼만 읽는다. 트랜잭션 밖이라 LAZY 연관을 건드리면 예외) Redis를 함께 쓰는 메서드(`PostService.get`, `PasswordResetService.request`, `EmailVerificationService.resend`)는 트랜잭션을 걸지 않는다(리포지토리 호출이 연결을 잡았다 바로 돌려준다, `docs/post.md` "조회수", `docs/auth.md` 재설정·가입 이메일 인증).
- 같은 클래스 안에서 호출하면 `@Transactional`/`@Async` 프록시가 적용되지 않는다.
- `spring.jpa.open-in-view=false`: 엔티티 → DTO 변환은 반드시 서비스 트랜잭션 안에서 끝낸다.
- 응답 DTO가 LAZY 연관관계에 접근하면 조회 쿼리에서 fetch join 등으로 N+1을 막는다. 컬렉션 fetch join과 페이징은 함께 쓰지 않는다. `User.roles`(EAGER `@ElementCollection`)는 `hibernate.default_batch_fetch_size=100`으로 IN 쿼리 한 번에 읽는다.
- **스키마는 Flyway로만 바꾼다**(모든 프로필 `ddl-auto=validate`). 엔티티를 바꾸면 `src/main/resources/db/migration/V{n}__설명.sql`을 새로 추가한다. 적용된 파일(V1 포함)은 고치지 않는다(체크섬 실패). 빈 DB는 `V1__baseline.sql`부터 실행하고, Flyway 도입 전 테이블이 있던 DB는 `baseline-on-migrate`로 V1 기준점만 기록한다. `clean`은 막혀 있다(`clean-disabled=true`). 기존 행이 있는 테이블에 NOT NULL 컬럼을 추가할 때는 DEFAULT를 주거나 채운 뒤 바꾼다. Java로만 계산할 수 있는 값을 기존 행에 채울 때는 Flyway Java 마이그레이션(`src/main/java/db/migration/V{n}__설명.java`, `BaseJavaMigration`, id 순 배치)을 쓴다. 이 패키지는 `ArchitectureTest` 범위 밖이라 코드 규칙(표준 출력 금지 등)을 사람이 확인한다. 계산 규칙을 바꾸면 기존 행을 다시 계산하는 새 `V{n}`을 추가한다(`docs/post.md` "게시글 조회·목록").
- **목록 인덱스**: 목록·페이징 쿼리는 `WHERE` 등치 컬럼 → `ORDER BY` 컬럼(+ 순서 고정용 `id`) 순서의 복합 인덱스를 둔다(`V2__list_indexes.sql`). 새 목록 쿼리·정렬 기준을 추가하면 `EXPLAIN`에 `Using filesort`·`type=ALL`이 없는지 확인하고, 필요하면 새 `V{n}`으로 추가한다(`CREATE INDEX IF NOT EXISTS`, 이름 `idx_{테이블}_{컬럼…}`). V1의 FK 단일 인덱스는 같은 컬럼으로 시작하는 복합 인덱스가 덮으면 새 `V{n}`에서 `DROP INDEX IF EXISTS`로 지운다(`V11__drop_redundant_fk_indexes.sql`, baseline DB는 이름이 달라 남아도 무해). 덮는 복합 인덱스를 지울 때는 FK가 쓸 단일 인덱스를 먼저 만든다(`V4__drop_my_list_indexes.sql`). 목록 쿼리를 없애면 그 전용 인덱스는 새 `V{n}`에서 `DROP INDEX IF EXISTS`로 지운다(V2 이후 고정 이름으로 만든 인덱스만, 예: `V4__drop_my_list_indexes.sql`). 게시판 목록의 카운터 정렬(`comment_cnt`·`view_cnt`)에도 `(board_id, 카운터, id)` 인덱스를 둔다(`V10__post_counter_sort_indexes.sql`, 좋아요순 인덱스는 V12에서 기능과 함께 삭제). `view_cnt`는 주기적 반영이라 인덱스 갱신이 드물고, `comment_cnt`는 댓글마다 인덱스 항목이 옮겨지는 쓰기 비용을 목록 filesort 제거와 맞바꿔 감수한다(측정값은 `docs/post.md` "게시글 조회·목록"). 다른 테이블에 원자 UPDATE 카운터 정렬을 추가할 때는 쓰기 빈도와 목록 비용을 측정해 같은 방식으로 판단한다. 컬럼을 지울 때는 그 컬럼이 든 복합 인덱스를 먼저 `DROP INDEX`한다(MariaDB는 컬럼만 빼고 인덱스를 남긴다, V12).
- Flyway ENUM·제약 주의: `@Enumerated(STRING)` 필드는 MariaDB ENUM 컬럼으로 매핑되므로, 상수를 추가하면(`user_roles.roles`, `tb_board.write_permission` 포함) `ALTER TABLE ... MODIFY`를 함께 넣는다(Hibernate validate는 ENUM 값 목록을 비교하지 않아 누락해도 기동·CI가 통과하고, 새 값 저장 때 실패한다). 상수를 지우거나 이름을 바꿀 때는 기존 행을 먼저 정리한다. 기준점(baseline)으로 받은 Flyway 도입 전 DB는 제약 이름이 V1과 다르므로, 이름으로 DROP하는 마이그레이션은 쓰지 않거나 로컬 DB를 새로 만든다(예외: `DROP INDEX IF EXISTS`로 지우고 이름이 달라 남아도 무해한 경우, 위 "목록 인덱스"의 V11). 운영은 `baseline-on-migrate=false`.

### 인증 / 권한
- Access Token: JWT(subject=회원 id, claims: `userId`, `roles`, `tokenVersion`), `Authorization: Bearer` 헤더로 전달한다. **인증 주체는 `userId` 클레임으로 조회한다**(`loadUserByAccessToken`). JWT 필터는 요청마다 회원을 DB에서 읽어 `tokenVersion`을 비교하고, 다르면 인증하지 않는다. 이메일은 바뀔 수 있으므로 인증 조회에 쓰지 않고(로그인만 예외) 토큰에도 넣지 않는다(누구나 디코드할 수 있다). 권한 부여·회수도 다음 요청부터 반영된다.
- 세션 무효화는 `User.tokenVersion` 증가로 한다(비밀번호 변경·재설정, 관리자 권한 회수, 탈퇴, 모든 기기 로그아웃, Refresh 재사용 탐지). `User`는 `@Version`(낙관적 락)을 가지며, 동시 수정 충돌(MariaDB 1020 포함)은 409(`1003`)로 응답한다.
- Refresh Token 일괄 삭제는 **커밋 후**에만 한다: 등록은 `SessionRevocationService.deleteRefreshTokensAfterCommit` 하나만 쓴다(롤백 시 세션이 끊기지 않게). Refresh 로테이션·재사용 탐지의 상세는 `docs/auth.md`.
- 계정 존재를 드러내지 않는다: 로그인 실패·비밀번호 재설정·인증 메일 재발송은 가입 여부와 관계없이 같은 응답이고, 메일은 `@Async`로 보낸다(응답 시간으로도 드러나지 않게). 일회용 토큰·Refresh Token은 해시만 저장한다(`docs/auth.md`). 예외: 회원가입의 중복 응답(`u008`·`u012`)은 가입 폼에 필요해 그 값의 존재를 드러내며, 가입 횟수 제한으로 대량 조회를 막고 감수한다(`docs/user.md`).
- 비밀번호는 8~64자 + UTF-8 72바이트 이하(bcrypt 한계)로 검증한다. 비밀번호·계정(로그인에 쓰는 이메일) 변경과 탈퇴는 **호출자의 현재 비밀번호**를 확인한다(관리자가 타인을 대상으로 할 때는 관리자 자신의 비밀번호).
- 로그인은 이메일로 한다. 별도 로그인 아이디(username)는 없다(2026-12-26 제거, `V14__drop_username.sql`). 닉네임은 `User.NICKNAME_PATTERN`(한글·영문·숫자 2~20자, 유니크 `uk_user_nickname`)으로 검증한다. 로그인 요청(`LoginRequest`)에는 형식 검증을 걸지 않고 길이 상한만 둔다.
- 공개 응답(`AuthorResponse`)에는 이메일이 아니라 닉네임만 담고, 탈퇴 회원은 "탈퇴한 회원"(`User.WITHDRAWN_DISPLAY_NAME`)으로 바꾼다(이 규칙은 `AuthorResponse` 한 곳에 둔다).
- 로그인 사용자는 `SecurityUtil.getLoginUserId()`로 얻는다.
- 수정·삭제는 반드시 본인(또는 ADMIN)인지 확인한다: `SecurityUtil.isOwnerOrAdmin(ownerId)`(예: `post.getUser().getId()`), 본인만 허용할 때는 `SecurityUtil.isCurrentUser(id)`. 요청 DTO에 roles·userId 등 권한 관련 필드를 넣지 않는다(본인 정보 수정 DTO로 권한을 올리는 mass assignment 방지). 예외: ADMIN 전용 역할 변경 요청 `UserRoleUpdate.role`(대상 회원의 역할 지정이 목적이고, 권한·자기 변경 금지는 서버가 확인한다).
- 엔드포인트를 추가하거나 바꾸면 `SecurityConfig`의 matcher(HTTP 메서드별)도 함께 맞춘다. **`/api/v1/auth/**`는 통째로 공개(`permitAll`)** 이므로, 그 아래에 로그인이 필요한 엔드포인트를 추가하면 공개 matcher보다 앞에 `authenticated()` matcher를 따로 둔다(예: `logout-all`). 안 두면 인증 없이 열린다.
- Actuator는 `EndpointRequest`로 `health`·`info`·`metrics`의 GET만 `permitAll`한다. 이 matcher는 관리 포트가 앱 포트와 다를 때 관리 포트 요청에만 맞으므로, 관리 포트를 앱 포트와 같게 두지 않는다(prod는 `ProdEnvironmentValidator`가 막는다). 노출 엔드포인트를 늘릴 때는 공개해도 되는지 먼저 판단한다(`env`·`heapdump` 등 금지).
- API 문서(springdoc, `OpenApiConfig`): 전역 Bearer JWT가 기본이고, 공개 API는 `@SecurityRequirements`(빈 값)로 뺀다. 엔드포인트를 추가하면 `@Operation(summary)`를 붙이고 공개 여부를 `SecurityConfig`와 맞춘다. 문서 경로(`OpenApiConfig.DOC_PATHS`)는 GET만 공개, prod는 `SPRINGDOC_ENABLED`(기본 false)로 끈다.
- JWT 설정은 `app.jwt.*`(`secret`=`${JWT_SECRET}`, `access-ttl`, `refresh-ttl`, `refresh-absolute-max`, `refresh-reuse-grace`) 하나의 접두사로 두고 `JwtProperties`(`@ConfigurationProperties`)로만 읽는다.
- 상수는 `AuthConstants`에 둔다.

### 로그
- 로그는 `@Slf4j`로 남긴다(`System.out` 금지).
- 로그 줄에는 요청 추적 ID(MDC `traceId`)가 찍힌다(`logging.pattern.correlation`). 비동기 작업은 `MdcTaskDecorator`(Boot 실행기·스케줄러에 자동 적용)로 ID가 이어지므로, 실행기를 직접 만들면 이 데코레이터를 붙인다.
- 오류 로그에 요청 본문·사용자 입력을 남기지 않는다. 깨진 JSON은 고정 문구 + 원인 예외 클래스명만, DB 제약 위반은 제약 이름·SQL 오류 코드만 남긴다. 입력값이 그대로 찍히는 `org.hibernate.orm.jdbc.error` 로거는 끄고(`OFF`), `spring.mvc.log-resolved-exception=false`로 "Resolved [예외 메시지]" 로그도 끈다.
- 메일 주소·토큰·비밀번호·관리자 설정값은 로그와 예외 메시지에 넣지 않는다(id만). 감사 로그도 이메일 대신 id를 쓴다. 비밀값을 담는 `@ConfigurationProperties`에는 Lombok `@ToString`·`@Data`와 `@Validated`를 쓰지 않는다(바인딩·검증 실패 메시지와 toString으로 값이 출력된다, 예: `AdminAccountProperties`).

### Redis 장애 정책
**원칙**: Redis 장애 때 요청을 허용하면 **보안이 뚫리거나 자원이 고갈되는 제어는 실패(fail-closed)**, 허용해도 피해가 짧고 제한적인 **남용 방지·부가 기능은 허용(fail-open)** 한다. Redis가 데이터의 원본인 기능은 선택 없이 실패한다.

| 기능 | 장애 시 | 이유 |
|---|---|---|
| Refresh Token·비밀번호 재설정·이메일 인증 토큰 | 실패 | Redis가 원본 저장소다 |
| 로그인 잠금·현재 비밀번호 확인 시도(`AttemptLimitRepository`) | 실패 | 허용하면 장애 동안 비밀번호를 무제한 대입할 수 있다 |
| 소셜 로그인 state(`OAuthStateRepository`) | 실패 | Redis가 원본 저장소다. 확인 없이 허용하면 남의 계정으로 로그인시킬 수 있다 |
| 이미지 업로드 한도(`ImageUploadQuotaRepository`) | 실패 | 디스크·CPU(디코드) 자원 보호 |
| 게시글·댓글 등록·회원가입·소셜 로그인 시작 횟수 제한, 이메일 변경의 하루 메일 한도(`RateLimiter`) | 허용 | 장애 동안 정상 사용자의 글쓰기·가입을 막는 피해가 짧은 도배 위험보다 크다 |
| 인증 메일 재발송(`RateLimiter` + 토큰 저장) | 허용(항상 같은 200) | 토큰 저장 실패를 잡아 같은 응답을 주므로 계정 존재가 드러나지 않고, 메일도 나가지 않아 남용할 수 없다 |
| 비밀번호 재설정 요청(`RateLimiter` + 토큰 저장) | 허용(항상 같은 200) | 토큰 저장 실패를 잡아 메일 없이 같은 200을 준다(응답 시간 한계는 `docs/auth.md`) |
| 조회수 중복 방지·증가분 버퍼(`PostViewRepository`) | 허용 | 조회는 성공하고 조회수만 올리지 않는다. 반영(flush) 실패는 다음 주기에 재시도하고, Redis 재시작·유실 시 반영 전 증가분(최대 반영 주기분)은 사라진다(조회수는 표시용 값이라 정확성보다 가용성) |

- 새 기능은 이 원칙으로 분류해 위 표에 넣는다. `RateLimiter`는 fail-open이므로, 실패해야 하는 보안 제한(무차별 대입 방지 등)에는 그대로 쓰지 않는다.
- **Redis 호출은 DB 트랜잭션 밖에서** 한다. 트랜잭션은 시작할 때 DB 연결을 잡고 afterCommit까지 놓지 않으므로(Hibernate 연결 해제 모드 HOLD), 안에서 Redis를 부르면 Redis가 응답하지 않을 때 타임아웃(`spring.data.redis.timeout`) 동안 연결을 쥐어 Redis를 쓰지 않는 API까지 연결 풀에서 기다린다. Redis 호출은 콜백 앞뒤에 두고 DB 작업만 `TransactionOperations`로 감싼다(`ArchitectureTest.noRedisCallsInTransactionalMethods`). afterCommit의 Redis 호출도 연결을 쥔 채 실행되므로, 공개 경로는 실행기로 넘긴다(인증 메일 발급). 남은 afterCommit 호출(Refresh 일괄 삭제, 시도 기록 초기화)의 한계는 `docs/auth.md`.
- 허용(fail-open)할 때는 예외를 삼키고 로그를 남긴다. 새 코드는 Redis 접근 실패(`DataAccessException`)만 잡고 warn으로 남긴다(`RateLimiter`, `PostViewRepository`). 넓게 잡으면 버그도 숨긴다(기존 `EmailVerificationService`는 커밋 후 처리라 `RuntimeException`을 잡고 error로 남긴다).
- 허용·실패와 관계없이 **응답으로 계정 존재를 드러내지 않는다**(장애 중에도 가입 여부와 무관하게 같은 응답).

### 성능 작업
- 성능 개선은 **측정 → 원인 확인 → 개선 → 같은 조건으로 재측정** 순서로 한다. 개선 효과는 추정이 아니라 재측정값으로 말하고, 추정은 "추정"이라고 표시한다.
- 측정 도구(k6 시나리오·실행 스크립트·결과)는 로컬 전용 `perf/`에 있고 저장소에 올리지 않는다(`.git/info/exclude`). 결과는 원본 파일과 대조한 값만 기준선 문서(`perf/BASELINE.md`)에 남긴다.
- 측정 조건: 같은 데이터(`perf/seed.sql`)·같은 시나리오, 워밍업 후 본측정, **3회 반복 중앙값**. 측정 중에는 빌드·테스트 등 무거운 작업을 하지 않고 `caffeinate`로 잠자기를 막는다(잠자기로 오염된 결과는 버린다). Mac 한 대에서 재므로 절대값이 아니라 시나리오 사이 비율로 해석한다.
- 측정이 의도대로 됐는지 확인한다(예: 반영(flush) 뒤 view_cnt 증가 = 첫 조회 수, 실패율 0%). 확인되지 않은 결과로 판정하지 않는다.
- 쿼리를 바꾸는 변경은 요청 1건의 SQL 수(p6spy)를 전후로 비교하고, 목록 쿼리는 `EXPLAIN`(필요하면 `ANALYZE`의 실제 읽은 행)을 확인한다.
- 코드 변경 없이 측정 조건만 바꿀 때는 실행 인자(`--app.…`, `--spring.…`)로 덮어쓰고 `src/`는 바꾸지 않는다.

### 기타
- 매직 넘버 대신 상수나 설정값을 쓴다.
- 요청 범위 밖의 코드는 수정하지 않는다. 발견한 문제는 보고만 한다.
- `application.properties`에 비밀값을 넣지 않는다. 로컬 비밀값은 `.env`(git 제외), prod는 환경변수로만 받고 필수 값이 없으면 `ProdEnvironmentValidator`가 기동을 막는다. 새 필수 설정을 추가하면 이 검증과 `docs/environment.md`를 함께 고친다.
- 예전 방식의 `src/main/resources/local-secrets.properties`는 더 이상 읽지 않는다. 남아 있어도 **열거나 출력하지 않는다**(비밀값이 들어 있을 수 있다).
- Redis 값은 `StringRedisTemplate`으로 문자열만 저장한다. 객체를 저장해야 하면 Boot가 구성한 Jackson 3 `ObjectMapper`를 주입받아 직렬화하고, 자체 `ObjectMapper`를 만들지 않는다(날짜 형식이 달라진다).
- 앱 포트를 외부에 직접 노출하지 않는다(실제 IP는 프록시 헤더로 읽으므로, `docs/environment.md` "프록시와 실제 IP").
- Actuator 관리 포트(`management.server.port`)도 외부에 노출하지 않는다(호스트 `127.0.0.1`에만 publish, Caddy가 프록시하지 않음, `docs/environment.md` "Actuator(관리 포트)").
- CORS 허용 Origin은 `app.cors.allowed-origin-patterns`로만 관리하고, credentials를 허용하므로 넓은 와일드카드는 쓰지 않는다(prod 검증 규칙은 `docs/environment.md`).
- 이미지 저장소를 바꿀 때는 `ImageStorage` 구현체만 바꾼다. 업로드 형식은 매직 바이트로 판별하고 다시 인코딩해 메타데이터를 지운다(`docs/image.md`).

## 테스트
### 테스트 전략 (변경 종류별로 필요한 검증 수준)
| 바꾼 것 | 필요한 테스트 | 이유 |
|---|---|---|
| 서비스 로직·분기·예외·응답 코드 | 서비스 단위 테스트(Mockito) | 빠르고 분기를 모두 덮을 수 있다 |
| 쿼리(QueryDSL·메서드 이름 쿼리)·제약·마이그레이션 | `*DbTest`(실제 MariaDB) | 목으로는 SQL 문법·방언·제약 위반을 잡지 못한다 |
| 락·동시성·카운터 | 동시 요청을 보내는 `*DbTest`(예: `PostConcurrencyDbTest`) | 데드락·갱신 유실은 실제 동시 실행에서만 드러난다 |
| Redis 키·TTL·Lua 스크립트 | `*RedisTest` | 원자성·만료 동작은 실제 Redis에서만 확인된다 |
| 권한·공개 여부(`SecurityConfig`) | 실제 보안 필터 체인을 거치는 테스트(예: `SecurityFilterChainDbTest`). API를 추가·변경하면 `EndpointAccessDbTest`의 공개 범위 표도 고친다(안 고치면 실패) | 필터를 끈 MockMvc나 서비스 테스트로는 matcher 누락을 잡지 못한다 |
| 요청 검증·HTTP 상태 | standalone MockMvc 컨트롤러 테스트 + `setControllerAdvice(GlobalExceptionHandler, 도메인 핸들러)` | `@Valid`·예외 → 상태 코드를 빠르게 확인한다(advice를 붙이지 않으면 핸들러가 연결되지 않는다) |
| 실제 직렬화(Jackson 설정)·핸들러 조립 | `@SpringBootTest` + `@AutoConfigureMockMvc`(예: `SecurityFilterChainDbTest`) | standalone MockMvc에는 Boot가 구성한 Jackson 설정이 적용되지 않는다 |
| 외부 장애 분기(Redis 장애 등) | 예외를 던지는 목으로 허용·실패 쪽을 모두 | "Redis 장애 정책" 표대로 동작하는지 고정한다 |
| `@ConfigurationProperties` | `ApplicationContextRunner` | 바인딩·기본값·검증 실패를 확인한다 |
| 구조·코드 규칙 | `ArchitectureTest`(자동) | 사람이 놓치는 기계적 규칙 |
| 빈 연결(리포지토리 조각·설정 클래스 주입·필터·보안 설정) | 실제 내장 서버로 기동하는 `TerselogApplicationTests`(`RANDOM_PORT`, 전체 테스트에 포함) | 기본 MOCK `@SpringBootTest`는 서블릿 컨테이너를 띄우지 않아, 필터 등록 빈(`ServletContextInitializer`)이 일반 빈보다 먼저 만들어지는 실제 기동 순서의 문제를 못 잡는다(#44 기동 실패) |

- **버그 수정에는 재현 테스트를 남긴다**: tester가 그 버그를 재현하는 테스트를 쓰고 수정 후 통과를 확인한다. 수정 전 코드에서 실패하는지는 병렬 작업이 끝난 뒤 메인 세션이 확인하거나(수정 부분을 잠시 되돌려 실행 후 원복), tester가 "실패해야 하는 이유"로 보고한다(같은 버그의 재발 방지, "실행 공통 규칙"의 병렬 중 임시 변경 금지).
- 한 테스트는 한 동작을 확인한다. 테스트 개수나 커버리지 수치를 목표로 삼지 않는다(의미 없는 테스트가 늘어난다).
- 테스트가 실패하면 테스트를 약하게 만들지 말고 원인(코드 또는 잘못된 기대)을 먼저 밝힌다.

### 도구와 이름 규칙
- JUnit5 + AssertJ + Mockito(`spring-boot-starter-test`), ArchUnit(`archunit-junit5`), Testcontainers(테스트 전용 MariaDB·Redis), `spring-security-test`를 쓴다.
- `spring-security-test`의 `with(user(...))`는 matcher만 볼 때(`EndpointAccessDbTest`) 쓴다. 토큰 검증까지 보는 테스트는 실제 JWT를 쓴다(`SecurityFilterChainDbTest`). 필터 없이 서비스를 부르는 테스트는 `TestAuth.login`을 쓴다.
- Boot 4는 테스트 슬라이스가 모듈별이다(`spring-boot-starter-data-jpa-test`, `-webmvc-test`). 패키지: `@DataJpaTest`는 `org.springframework.boot.data.jpa.test.autoconfigure`, `@AutoConfigureTestDatabase`는 `org.springframework.boot.jdbc.test.autoconfigure`, `@AutoConfigureMockMvc`는 `org.springframework.boot.webmvc.test.autoconfigure`. 목 빈은 `@MockitoBean`(`@MockBean` 없음).
- 여러 도메인이 쓰는 테스트 도우미(`TestContainers`, `RedisTestSupport`, `TestAuth`, `JwtTestSupport`)는 `src/test/java/com/devterse/terselog/support/`에 `public`으로 둔다. 한 도메인 전용 도우미(`ImageTestFixtures`)는 그 도메인 테스트 패키지에 둔다. Redis만 필요한 테스트는 `*RedisTest`, DB가 필요하면 `*DbTest`로 이름 짓는다. `@ConfigurationProperties` 바인딩은 `ApplicationContextRunner`로 검증한다(`JwtPropertiesBindingTest`).
- `*RedisTest`는 `RedisTestSupport.connect()`로 연결한다. `./gradlew test` 마지막 줄과 CI Step Summary에 테스트 집계(총·성공·실패·skip)가 남는다.
- **테스트 DB·Redis**: `contextLoads`, `*DbTest`, `*RedisTest`는 `support.TestContainers`가 띄우는 전용 컨테이너(`mariadb:11.4`, `redis:7`, 임의 포트, 실행마다 빈 DB)를 쓴다. `TestContainersContextCustomizerFactory`(`src/test/resources/META-INF/spring.factories`로 등록)가 모든 스프링 테스트 컨텍스트에 접속 정보를 넣으므로 테스트 클래스에 따로 붙일 설정이 없다. `.env`에서 오는 값(DB, JWT 키, 첫 관리자)도 덮어써 로컬과 CI의 결과가 같다. Docker가 없으면 건너뛰지 않고 실패한다. 이미지·서버 옵션을 바꾸면 `docker-compose.yml`·`deploy/compose.prod.yml`과 함께 맞춘다.
- 모든 테스트가 한 DB를 나눠 쓰므로, 롤백되지 않는 테스트는 만든 데이터를 `@AfterEach`에서 지운다(남은 활성 관리자는 '마지막 관리자' 테스트를 실패시킨다).
- CI(`.github/workflows/ci.yml`)의 서비스 컨테이너와 `MARIADB_*`·`JWT_SECRET` 환경변수는 테스트 뒤 실제 jar를 띄워 공개 API가 200인지 보는 스모크 단계만 쓴다(테스트 환경과 실제 실행의 차이를 메움).
- CI의 `image` job(`needs: test`)은 PR에서 두 아키텍처 이미지를 빌드만 하고, main push에서는 GHCR(`ghcr.io/devterse/terselog:sha-<커밋 7자>`·`main`)에 push한다. 운영 배포·롤백은 `docs/environment.md` "이미지 배포(CD)".
- 테스트 DB는 늘 빈 DB라 Flyway V1부터 적용되고 validate로 기동하므로 마이그레이션 누락을 로컬에서도 잡는다. 테이블 collation은 `V1__baseline.sql`이 `utf8mb4_unicode_ci`로 고정한다. 현재 코드는 DB 시간대에 의존하지 않는다.
- 테스트 위치는 `src/test/java/com/devterse/terselog/api/{domain}/...`로 main과 같은 구조로 둔다.
- 테스트 이름은 메서드명 영문 + `@DisplayName("한국어")`로 짓고, given/when/then 구조로 쓴다. 예외: ArchUnit 규칙(`ArchitectureTest`)은 엔진이 `@DisplayName`을 지원하지 않아 필드명(영문) + 주석 + `.as("한국어")`로 설명한다.
- 구조 검사: `ArchitectureTest`(ArchUnit)는 모든 테스트 실행에 포함된다. 동결 기록 관리는 "패키지 구조 규칙 - 자동 검사와 예외"를 따른다.
- `SecurityUtil`은 static이므로 테스트에서 `SecurityContextHolder`에 `CustomUserDetails` 인증을 세팅하고 `@AfterEach`에서 정리한다.

## Git 규칙
- **커밋 메시지**: `{타입}: {한국어 요약}`(Conventional Commits). 요약은 무엇을 바꿨는지 한 줄로 쓰고, 본문에는 바꾼 것과 이유를 목록으로 적는다.

  | 타입 | 쓰는 경우 |
  |---|---|
  | `feat` | 새 기능·엔드포인트 |
  | `fix` | 버그·보안 문제 수정 |
  | `refactor` | 동작을 바꾸지 않는 구조 개선 |
  | `perf` | 성능 개선(측정값을 본문에 적는다) |
  | `test` | 테스트만 추가·수정 |
  | `docs` | 문서(`CLAUDE.md`, `docs/`, README)만 |
  | `chore` | 빌드·설정·의존성 등 그 밖의 작업 |
  | `ci` | CI 설정 |
  | `style` | 동작·구조와 무관한 서식(공백·import 정리)만 |

- 한 커밋은 한 가지 목적이다. 규칙 정비·버그 수정·기능처럼 성격이 다른 변경은 커밋을 나눈다(같은 PR이어도 된다).
- **브랜치**: `{타입}/{kebab-case 요약}`(예: `feat/admin-account`, `docs/rules-cleanup`). main에 직접 커밋하지 않는다. 클라우드 세션이 자동으로 만든 `claude/...` 브랜치는 예외로 허용한다.
- **PR**: 한 주제로 묶는다. 설명에는 요약, 변경 내용, 테스트 결과를 적고, API 계약이 바뀌면 "API 변경" 절을 둔다("API 계약(호환성)"). CI(`./gradlew test`)가 통과해야 머지한다.
- 커밋하지 않는 파일: 비밀값이 들어갈 수 있는 `.env`·`local-secrets.properties`, 로컬 전용 `perf/` 전체(측정 도구·결과, "성능 작업" 참고). 클라우드 세션 커밋도 이 메시지 형식을 따른다(예외는 브랜치 이름뿐).

## 완료 기준 (Definition of Done)
기능·수정 하나를 "끝났다"고 하기 전에 해당하는 항목을 모두 확인한다. 해당하지 않는 항목은 건너뛴다. reviewer는 이 목록으로 빠진 것을 찾는다.

| 바꾼 것 | 확인할 것 |
|---|---|
| 모든 변경 | `./gradlew test` 전체 통과(`ArchitectureTest`, 실제 내장 서버 기동 `TerselogApplicationTests` 포함), CI 스모크(실제 jar 기동 후 `GET /api/v1/boards` 200) 통과, 계층표·패턴에 맞는 위치, 요청 범위 밖 코드 미수정 |
| 실행 중 동작이 바뀌는 변경 | 실제로 띄워 확인("작업할 때 항상 할 것" 1의 표), 확인하지 못한 것을 보고에 적음 |
| 엔드포인트 추가·변경 | "RESTful API 설계"(복수형 자원 URL, 하위 자원 경로, 메서드 의미, 상태 코드), `SecurityConfig` matcher(HTTP 메서드별, `/api/v1/auth/**` 아래면 `authenticated()` 별도)와 `EndpointAccessDbTest` 표, 본인·ADMIN 확인, 요청 DTO에 권한 필드(roles·userId 등) 없음(mass assignment), `@Valid`, `@Operation(summary)`·공개 API의 `@SecurityRequirements`, `ResponseDto`+`XxxCode`, API 계약 호환성 |
| 응답 코드 | 도메인 `XxxCode`에 추가, 기존 코드 재사용·의미 변경 없음 |
| 엔티티·스키마 | 새 `V{n}` 마이그레이션(적용된 파일 수정 금지), ENUM 상수면 `ALTER ... MODIFY`, NOT NULL 추가 시 DEFAULT, 목록 쿼리면 인덱스와 `EXPLAIN` |
| 데이터 변경 로직 | 트랜잭션(`readOnly` 구분), 카운터는 원자 UPDATE, 게시글에 딸린 행은 게시글 행 락 먼저, 다른 도메인 정리는 이벤트 |
| Redis 사용 | "Redis 장애 정책" 표에 분류해 추가, DB 트랜잭션 밖에서 호출(afterCommit 안의 호출은 공개 경로면 실행기로 넘긴다, "Redis 장애 정책"), 장애 중에도 계정 존재 비노출 |
| 설정 추가 | `application.properties`에 기본값(비밀값 제외), prod 필수면 `ProdEnvironmentValidator`, `docs/environment.md` |
| 로그 | 요청 본문·사용자 입력·비밀값·메일 주소·토큰 없음(id만) |
| 테스트 | 위 "테스트 전략"의 수준, 버그 수정은 재현 테스트 |
| 문서 | 동작이 바뀌면 `docs/{도메인}.md`, 규칙이 바뀌면 이 문서 |
| 쿼리·성능에 영향 | 요청 1건의 SQL 수 전후 비교, 필요하면 "성능 작업" 절차로 측정 |

## 에이전트 팀 (`.claude/agents/`)
| 에이전트 | 역할 | 코드 수정 |
|---|---|---|
| `analyst` | 요구사항·버그 원인 분석, 작업 계획 작성 | X |
| `developer` | 구현·버그 수정·리팩터링 | O (main 코드) |
| `tester` | 테스트 작성·실행 (sonnet) | O (test 코드) |
| `reviewer` | 변경 리뷰(정확성·보안·성능·규칙), 승인 판정 | X |

- 흐름: `analyst → developer → (tester ∥ reviewer 병렬) → 수정 필요 시 developer로 돌아감(최대 2회)`
- `/team-flow <요청>`으로 전체 흐름을 한 번에 실행한다(`.claude/skills/team-flow/SKILL.md`).
- `/verify-app [기능 | 망가뜨리기 | e2e]`로 백엔드와 프론트를 실제로 띄워 기능을 확인하고 일부러 망가뜨려 본다(`.claude/skills/verify-app/SKILL.md`). API·화면 이름·응답 코드·횟수 제한을 바꾸면 그 스크립트의 기대값도 같은 변경에서 고친다.
- **판단 절차**: 원인 분석, "문제인가" 판단, 리뷰, 구조·의존 판단은 메인 세션과 모든 에이전트가 `.claude/analysis-procedure.md`를 따른다(규칙은 이 문서, 판단 방법은 그 문서). 결론(문제 있음/없음/조건부)을 먼저 말하고, "동작한다·흔하다·고치기 번거롭다"를 문제가 아니라는 근거로 쓰지 않는다.
- **계획 전 전제 확인**: 작업 계획을 사용자에게 내거나 developer에게 넘기기 전에, 틀리면 계획이 바뀌는 전제(특히 라이브러리·프레임워크·DB가 실제로 어떻게 동작하는지)를 실행해서 확인하고 계획에 "전제와 확인 결과" 표를 넣는다. 계획을 바꾸는 전제가 미확인이면 계획을 내지 않는다(확인 불가·고비용만 이유와 대안을 적고 예외). 방법은 `.claude/analysis-procedure.md` P10, 3장 2.5단계.
- **실수 기록·스스로 확인**: 맨 앞 "작업할 때 항상 할 것"을 따른다. 서브에이전트가 발견한 실수는 보고에 적고, 기록은 메인 세션이 한다.
- 모든 에이전트는 이 문서와 함께 **작업 대상 도메인의 `docs/*.md`** 를 읽는다. developer는 동작을 바꾸면 같은 변경에서 그 문서를 고치고, reviewer는 문서와 코드가 어긋나면 지적한다.
- developer는 보고 전에 "완료 기준" 표를 스스로 확인하고, reviewer는 그 표로 빠진 항목을 찾는다. tester는 "테스트 전략" 표의 수준으로 테스트를 쓰고, 마지막에 전체 테스트를 한 번 돌려 "완료 기준"의 전체 통과를 확인한다.
- 서브에이전트는 이전 대화를 보지 못하므로, 메인 세션이 요구사항·계획·변경 파일 목록을 프롬프트에 명시해 넘긴다. 넘기는 양식은 `.claude/skills/team-flow/SKILL.md` "넘겨주기 양식"을 따른다. 아래 "실행 공통 규칙"은 프롬프트에 다시 쓰지 않는다.
- 리뷰 수준: **`*.md` 문서만** 바뀌면 **가벼운 리뷰**, 그 밖의 파일(`src/`, `build.gradle`, CI, compose, `*.properties`, `.claude/settings.json`, 에이전트 frontmatter의 `tools`·`model`)이 하나라도 바뀌면 **전체 리뷰**다(`.claude/agents/reviewer.md` "리뷰 수준"). 메인 세션이 프롬프트에 수준을 적는다. `*.md`만 바뀐 작업은 테스트에 영향이 없으므로 tester를 띄우지 않는다.
- 작업 트리에 미커밋 변경이 많으므로, reviewer와 tester의 범위는 `git diff` 전체가 아니라 **developer가 보고한 변경 파일**로 한다.
- 간단한 수정(한두 파일, 원인이 명확한 경우)은 analyst 단계를 생략한다.

### 실행 공통 규칙 (모든 에이전트)
- **프로세스**: 자기가 띄운 프로세스만 종료한다. `pkill`·`killall`·프로세스 이름으로 찾아 종료하기는 금지다(다른 에이전트의 앱이나 측정 중인 앱까지 죽인다). 앱을 띄울 때는 남과 겹치지 않는 포트를 앱 포트와 관리 포트(Actuator, 기본 고정 8081) 둘 다 직접 정하고(`./gradlew bootRun --args='--server.port=18081 --management.server.port=19081'`, jar면 `java -jar ... --server.port=18081 --management.server.port=19081`, Actuator가 필요 없으면 `--management.server.port=-1`로 끈다. 관리 포트를 안 바꾸면 앱 두 개가 모두 8081을 잡으려 해 두 번째가 기동하지 못한다), 종료는 **자기가 정한 포트를 듣는 프로세스**만 `lsof -ti tcp:<자기 포트>`로 찾아 끈다(`bootRun`으로 얻은 PID는 Gradle 클라이언트라 앱 JVM이 남을 수 있다). 포트가 이미 사용 중이면 남의 것이므로 끄지 말고 다른 포트를 쓴다.
- **전체 테스트**: `./gradlew test --rerun`으로 돌린다(그냥 `test`는 입력이 같으면 UP-TO-DATE로 건너뛰어 실제로 실행되지 않는다). `-q`는 붙이지 않는다(집계 줄과 BUILD 결과가 숨는다). 보고에는 마지막 집계 줄(`테스트 결과: ...`)과 BUILD 결과를 그대로 붙인다.
- **작업 트리**: 이번 작업 범위의 파일만 고친다(새 파일 추가 포함). 베이스라인(작업 전부터 있던 미커밋 변경)은 건드리지 않는다. 파일 이름 변경·이동은 `git mv`로 한다(이력 유지).
- **셸(macOS)**: BSD `sed`는 GNU와 다르다(`\b` 미지원, `-i ''` 필요). 여러 파일 치환은 `perl -pi -e` 또는 Edit 도구로 하고, 치환 뒤 `grep`으로 남은 것이 없는지 확인한다.
- **측정 중**: 메인 세션이 성능 측정 중이라고 알리면 빌드·테스트를 실행하지 않는다(측정값이 흔들린다).
- **임시 확인용 변경**(위반 샘플, 줄 주석 처리 등)은 확인 뒤 반드시 원복하고 `git diff`로 원상태를 확인해 보고한다. 단, **다른 에이전트가 병렬로 실행 중이면 같이 쓰는 파일(`src/main` 등)을 임시로라도 바꾸지 않는다**(병렬 reviewer가 바뀐 상태를 읽고 잘못 판정하거나, 중간에 끊기면 원복이 안 된다). 그런 확인이 필요하면 병렬 작업이 끝난 뒤 메인 세션에 요청한다.
