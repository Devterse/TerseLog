# CLAUDE.md

블로그 백엔드 REST API. 프론트엔드는 Vue(브라우저 SPA)로 만든다.
- 배포 계획: 화면은 Cloudflare Workers(`terselog.com`), API는 Oracle Cloud의 Docker Compose(`api.terselog.com`). 서버는 아직 미구축이고 순서는 `docs/deploy.md`에 있다.
- 브라우저 클라이언트이므로 CORS(`app.cors.allowed-origin-patterns`)와 Refresh Token 쿠키(`SameSite=Strict`·`Secure`, 프론트와 API가 같은 사이트여야 전달됨)를 이 전제로 다룬다.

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

**3. 바꾼 것 때문에 낡거나 겹치게 된 것을 같은 변경에서 정리한다.** 기능·이름·조건을 바꾸면 그것을 말하는 주석·문서·설정 설명을 `git grep`으로 찾아 고치고, 새로 쓰는 계산·검사가 이미 있는지 먼저 찾아 그것을 쓴다. 코드 정리 분석은 `.claude/analysis-procedure.md` 8장 점검표로 하고, 알고도 미룬 것은 사용자에게 말하고 그 목록에 적는다.

반복된 실수(시작 전과 보고 전에 지금 작업에 대입해 본다):
- 라이브러리·DB·프레임워크의 동작을 **추측하지 않는다**. 실제로 쓸 버전으로 실행해 확인한다.
- 코드의 동작·응답 코드·이름을 **기억으로 쓰지 않는다**. 그 파일을 열어 보고 쓴다.
- 동시에 돌리기 전에 **함께 쓰는 자원**(DB 연결, 포트, `build/`, 확인용 서버와 그 로그)을 확인한다.
- 요청을 보낸 것을 **끝난 것으로 보지 않는다**. 결과를 직접 확인한다.
- 인자 없는 `wait`를 쓰지 않는다. 같은 셸에서 띄운 **모든** 백그라운드 작업을 기다리므로 `wait <pid들>`로 대상만 기다린다.
- 오래 기다리는 명령(CI 감시, 백그라운드 대기)은 **처음 쓰는 부분을 먼저 단독 실행**한다(ID 찾기·출력 jq 등). 끝난 뒤에야 명령이 틀렸음을 알게 된다.
- 측정값의 **최대·최소·범위·비율은 전체 데이터에 집계 함수로** 구한다(일부만 출력해 눈으로 읽지 않는다, 비율은 이동 평균 지표 대신 누적값 차이로).

## 문서 구성
이 문서에는 **모든 작업에 필요한 규칙만** 둔다. 아래 문서는 해당하는 것을 바꾸기 **전에** 읽는다(일부만 읽고 시작하지 않는다).

| 바꾸는 것 | 읽을 문서 |
|---|---|
| 새 클래스·패키지, 이름, 다른 도메인 의존, `ArchitectureTest` 실패 | `docs/rules/structure.md` |
| 엔드포인트, 요청·응답 DTO, 응답 코드, 예외 처리 | `docs/rules/api.md` |
| 엔티티, 쿼리, 트랜잭션, 락, 마이그레이션, 인덱스, Redis, 성능 측정 | `docs/rules/data.md` |
| 로그인·토큰·권한·개인정보, `SecurityConfig`, 로그 | `docs/rules/security.md` |
| 테스트 | `docs/rules/testing.md` |
| 로그인·소셜 로그인·로그아웃·재설정·이메일 인증·잠금·계정 변경의 동작 | `docs/auth.md` |
| 가입·탈퇴·역할·회원 목록·관리자의 동작 | `docs/user.md` |
| 게시판·게시글·댓글·조회수·본문 형식의 동작 | `docs/post.md` |
| 이미지 업로드·삭제·정리의 동작 | `docs/image.md` |
| 일정·반복·알릴 시각의 동작 | `docs/schedule.md` |
| 알림(사이트, 이메일)의 동작, 새 종류의 알림 | `docs/alert.md` |
| `.env`, 프로필, DB·Redis 접속 옵션, 프록시·CORS, Actuator, 컨테이너, 운영 compose, 백업, 이미지 배포·롤백 | `docs/environment.md` |
| 처음 배포하는 사람용 안내(쉬운 말, 순서대로) | `docs/deploy.md` |
| 원인 분석, "문제인가" 판단, 리뷰, 구조 판단 | `.claude/analysis-procedure.md` |

- 동작을 바꾸면 **같은 변경에서** 그 도메인 문서를, 규칙을 바꾸면 규칙 문서를 고친다. 이 문서의 요약과 상세가 어긋나면 상세가 기준이고, 발견한 변경에서 맞춘다.
- **이 문서를 다시 늘리지 않는다.** 이유·예시·측정값·예외 목록은 `docs/`에 쓰고, 여기에는 모르고 지나치면 사고가 나는 규칙만 한 줄로 적는다.

## 기술 스택
- Spring Boot 4.2.1, Java 25(toolchain 고정), Gradle wrapper, Spring Security 7 + JWT(jjwt, STATELESS)
- Spring Data JPA(Hibernate 7) + QueryDSL(OpenFeign 포크, 패키지는 `com.querydsl` 그대로), MariaDB, Flyway, p6spy, Redis(Jedis), springdoc-openapi
- JSON은 **Jackson 3**(`tools.jackson.*`). main 코드에서 Jackson 2(`com.fasterxml.jackson.databind`)를 주입받지 않는다(어노테이션 `com.fasterxml.jackson.annotation`은 공용, jjwt만 내부에서 Jackson 2 사용). `@Jacksonized`는 루트 `lombok.config`가 Jackson 3용으로 만든다.

## 명령어
```bash
cp .env.example .env       # 처음 한 번: 로컬 설정 파일 생성(git 제외)
docker compose up -d       # MariaDB(3306)·Redis(6379)·Mailpit(메일 확인 http://localhost:8025) 실행
./gradlew compileJava      # 컴파일 + QueryDSL Q클래스 생성
./gradlew test --rerun     # 전체 테스트 (Docker 필요, compose·.env 불필요)
./gradlew test --tests "com.devterse.terselog.api.post.*"   # 일부만 실행
./gradlew bootRun          # 실행 (프로젝트 루트에서 실행해야 .env를 읽는다)
docker compose down        # 중지(데이터 유지). down -v는 DB·Redis 데이터까지 삭제
.claude/skills/verify-app/scripts/stack.sh build && .claude/skills/verify-app/scripts/stack.sh up   # 확인용 서버(운영 compose + 프론트), 나머지는 /verify-app
```
이미지 빌드와 운영 compose 로컬 검증 명령은 `docs/environment.md` "컨테이너 이미지"·"운영 compose"·"이미지 배포(CD)"에 있다.

## 패키지 구조
`com.devterse.terselog.api` 아래에 도메인별 패키지(`auth`, `user`, `board`, `post`, `comment`, `image`, `schedule`, `alert`)와 `common`, `config`가 있다.
도메인 안은 `controller / service / repository / entity / dto/request / dto/response / constants / exception`이고, 필요하면 역할 이름의 하위 패키지(`event`, `redis`, `storage` 등)를 둔다. common만 `constant`(단수)다.

### 이름 규칙
요청 DTO `PostCreate`·`PostEdit`, 조회 조건 `PostSearch`, 응답 `PostResponse`, 응답 코드 `PostCode`, 예외 `PostException.notFound()`, 이벤트 `UserWithdrawnEvent`, 설정 `XxxConfig`·`XxxProperties`, 테스트 `XxxTest`·`XxxDbTest`·`XxxRedisTest`. 서비스는 구체 클래스 하나로 두고, 인터페이스는 구현이 여러 개이거나 교체가 확실하거나 의존을 뒤집을 때만 둔다.

### 패키지 구조 규칙 (모든 패키지에 적용)
**적용: 계층표 (위에서 아래로만 의존)**
| 층 | 패키지 | 의존해도 되는 대상 | 이유 |
|---|---|---|---|
| 조립 | `config` | 모든 패키지 | 빈 조립·설정의 시작점. 아무도 config를 의존하지 않는다 |
| 상위 도메인 | `comment` | post, board, user, common | 댓글은 글·작성자에 속한다 |
| | `post` | board, user, common | 글은 게시판·작성자에 속한다 |
| | `image` | common | 업로드한 사람은 인증 정보로만 안다 |
| | `schedule` | alert, user, common | 일정은 회원에 속한다. 시간이 되면 알림을 보내 달라고 부탁한다 |
| 중간 도메인 | `board` | common | 게시판은 글을 모른다 |
| | `alert` | user, common | 알림은 무엇을 알리는지(일정, 댓글) 모른다. 메일을 보낼 주소를 회원에서 읽는다 |
| 인증 | `auth` | user, common | 로그인·토큰은 회원을 알아야 한다 |
| 기반 도메인 | `user` | common | 거의 모든 도메인이 기대므로 가장 안정적이어야 한다 |
| 공통 | `common` | 없음 | 모든 도메인이 쓰는 도구 |

- 새 도메인을 추가하면 이 표와 `ArchitectureTest`를 함께 고친다.
- 컨트롤러는 URL이 아니라 **자원의 도메인**에 둔다(`/boards/{boardId}/posts` → post).
- A가 바뀔 때 B·C도 정리해야 하면 A는 도메인 이벤트만 발행하고 B·C가 같은 트랜잭션의 동기 `@EventListener`로 스스로 정리한다.
- 간결함, 유지보수 용이, 가독성, 직관성을 지키고 **과한 추상화와 과한 분산을 하지 않는다**.

**자동 검사와 예외**: `ArchitectureTest`(ArchUnit)가 계층 방향·순환·코드 규칙을 검사한다. `SourceConventionTest`는 소스에서 계층 방향(상수만 쓰는 의존), 메서드·주석 길이, 없는 이름을 가리키는 설명, 반복된 코드를 검사한다. 실패하면 코드를 고친다. **위반을 숨기는 변경은 금지**다: `SourceConventionTest`의 기준 완화, 동결 기록(`src/test/resources/archunit_store/`)의 삭제 외 추가·변경, `allowStoreCreation`·`refreeze` 켜기, `archunit.` 시스템 속성으로 덮어쓰기. 검사 목록과 인정된 예외는 `docs/rules/structure.md`에 있다.

## 코드 규칙
상세와 이유는 `docs/rules/`에 있다. 아래는 어기면 버그나 보안 문제가 되는 것만 모은 것이다.

### 응답
- 컨트롤러는 `ResponseEntity<ResponseDto<T>>`를 `ResponseDto.of(XxxCode.YYY, data).toResponseEntity()`로 만든다. HTTP 상태는 응답 코드에서만 정한다. 페이지는 `PageResponse<T>`(page는 1부터)로 준다.
- 등록은 201 + 새 id, 서비스의 수정·삭제는 `void`를 반환한다.
- 응답 문자열은 신뢰할 수 없는 원문이다. 서버는 HTML을 정화하지 않고 프론트가 렌더링할 때 XSS를 막는다.

### RESTful API 설계
- `/api/v1` + 복수형 명사, 하위 컬렉션은 `/부모/{id}/자식`(두 단계까지). 동사는 자원으로 표현할 수 없는 행위에만 쓴다.
- PUT은 수정 가능한 필드를 모두 받고(빠지면 400), 권한·확인 절차가 다른 속성은 PATCH 하위 경로로 둔다. DELETE도 200 + `ResponseDto`다.

### API 계약(호환성)
- 추가는 되지만 **깨는 변경은 하지 않는다**: 응답 필드 삭제·이름·타입·null 여부, 필수 요청 필드 추가, URL·메서드, 기존 코드의 상태·의미. 꼭 필요하면 병행 후 제거하고 PR에 "API 변경" 절을 둔다.
- 응답 코드 번호는 지운 것도 재사용하지 않는다(`ch` 접두사 포함). 클라이언트는 `message`가 아니라 `code`로 분기한다.

### 예외
- 비즈니스 오류는 `XxxException`의 정적 팩토리로 던진다. 없으면 `CustomException.of(...)`를 쓰고, 인자 없는 `orElseThrow()`는 쓰지 않는다.
- 요청 DTO에 Bean Validation을 걸고 컨트롤러에 `@Valid`를 붙인다. 길이는 엔티티 상수(비밀번호는 `PasswordPolicy`)를 쓴다. **필드가 하나인 요청 DTO**는 `@NoArgsConstructor(access = PROTECTED)` + 비final 필드로 둔다.

### 엔티티 / JPA
- 시각은 UTC다. `LocalDateTime.now()` 대신 `UtcTime.now()`를 쓰고 응답은 `Instant`로 준다.
- setter를 쓰지 않고 엔티티 메서드로 바꾼다. 엔티티는 DTO를 모른다(값을 받는다). `@ManyToOne(fetch = LAZY)`만 쓰고 역방향 `@OneToMany`는 두지 않는다.
- 문자열 쿼리(`@Query`)와 `@Lock`은 금지다. 메서드 이름 쿼리나 QueryDSL을 쓴다.
- 조회는 `@Transactional(readOnly = true)`(안에서 변경·쓰기 쿼리 금지), 변경은 `@Transactional`이다. **Redis·메일·bcrypt는 트랜잭션 밖에서** 하고 DB 작업만 `TransactionOperations`로 감싼다. 엔티티 → DTO 변환은 트랜잭션 안에서 끝낸다(`open-in-view=false`).
- 카운터(viewCnt, commentCnt)는 원자 UPDATE로 바꾼다. 게시글에 딸린 행을 바꾸는 작업은 **게시글 행 락을 먼저** 잡는다. 관리자 수를 줄이는 작업은 `UserService.lockAdminsAnd` 경로만 쓴다(데드락 방지).
- 작성자 등을 함께 보여 주는 목록은 프로젝션으로 읽고, N+1을 막는다.
- 스키마는 새 `V{n}` 마이그레이션으로만 바꾸고 **적용된 파일은 고치지 않는다**. ENUM 상수를 추가하면 `ALTER TABLE ... MODIFY`를 함께 넣는다(빠뜨려도 테스트가 통과한다). 새 목록 쿼리는 복합 인덱스와 `EXPLAIN`을 확인한다.

### 인증 / 권한
- 엔드포인트를 추가·변경하면 `SecurityConfig` matcher와 `EndpointAccessDbTest` 표를 함께 고친다. **`/api/v1/auth/**`는 통째로 공개**이므로 그 아래 로그인 필요 API는 앞에 `authenticated()` matcher를 따로 둔다.
- 수정·삭제는 본인 또는 ADMIN인지 확인한다(`SecurityUtil.isOwnerOrAdmin`). 요청 DTO에 roles·userId 같은 권한 필드를 넣지 않는다(예외: ADMIN 전용 `UserRoleUpdate`).
- 로그인은 이메일로 하지만 인증 주체는 토큰의 `userId`로 조회한다. 세션 무효화는 `tokenVersion` 증가로, Refresh 일괄 삭제는 커밋 후 `SessionRevocationService.deleteRefreshTokensAfterCommit`으로만 한다.
- **계정 존재를 드러내지 않는다**(로그인 실패·재설정·재발송은 항상 같은 응답). Refresh Token과 일회용 토큰은 해시만 저장한다. 공개 응답에는 이메일이 아니라 닉네임만 담는다.
- 비밀번호·이메일 변경과 탈퇴는 호출자의 현재 비밀번호를 확인한다.

### 로그
- `@Slf4j`만 쓴다. 요청 본문·사용자 입력·메일 주소·토큰·비밀번호를 남기지 않는다(id만). 비밀값을 담는 `@ConfigurationProperties`에 `@ToString`·`@Data`·`@Validated`를 쓰지 않는다.
- 실행기를 직접 만들면 `MdcTaskDecorator`를 붙인다.

### Redis 장애 정책
- 허용하면 보안이 뚫리거나 자원이 고갈되는 제어(로그인 잠금, 토큰, 업로드 한도)는 **실패**, 남용 방지·부가 기능(등록 횟수 제한, 조회수)은 **허용**한다. `RateLimiter`는 허용 쪽이므로 무차별 대입 방지에 쓰지 않는다.
- Redis 호출은 DB 트랜잭션 밖에서 한다. 새 기능은 `docs/rules/data.md`의 표에 분류해 넣는다.

### 성능 작업
- 측정 → 원인 확인 → 개선 → 같은 조건으로 재측정한다. 효과는 재측정값으로 말하고 추정은 "추정"이라고 쓴다.

### 기타
- 매직 넘버 대신 상수나 설정값을 쓴다. 요청 범위 밖의 코드는 고치지 않고 보고만 한다.
- 비밀값은 `application.properties`에 넣지 않는다(로컬 `.env`, prod 환경변수). 새 필수 설정은 `ProdEnvironmentValidator`와 `docs/environment.md`를 함께 고친다. `src/main/resources/local-secrets.properties`가 남아 있어도 **열거나 출력하지 않는다**.
- Redis에는 `StringRedisTemplate`으로 문자열만 저장한다. 객체는 주입받은 Jackson 3 `ObjectMapper`로 직렬화하고 직접 만들지 않는다.
- 앱 포트와 Actuator 관리 포트를 외부에 노출하지 않는다. CORS에 넓은 와일드카드를 쓰지 않는다.
- 이미지 저장소를 바꿀 때는 `ImageStorage` 구현체만 바꾼다. 업로드는 매직 바이트로 판별하고 다시 인코딩한다.

## 테스트
- **테스트 전략**: 분기는 Mockito 단위 테스트, 쿼리·제약·락·동시성은 `*DbTest`, Redis 동작은 `*RedisTest`, 권한은 실제 보안 필터 체인으로 확인한다. 상세 표는 `docs/rules/testing.md`에 있다.
- 버그 수정에는 재현 테스트를 남긴다. 실패하면 테스트를 약하게 만들지 말고 원인을 먼저 밝힌다.
- 모든 테스트가 한 DB를 나눠 쓰므로, 롤백되지 않는 데이터는 `@AfterEach`에서 지운다.
- 이름은 영문 메서드명 + `@DisplayName("한국어")`, 구조는 given/when/then이다.

## Git 규칙
- 커밋 메시지는 `{타입}: {한국어 요약}`이고 본문에 바꾼 것과 이유를 적는다. 타입: `feat`, `fix`, `refactor`(동작 그대로), `perf`(측정값 포함), `test`, `docs`(문서만), `chore`(빌드·설정·의존성), `ci`, `style`(서식만). 한 커밋은 한 가지 목적이다.
- 브랜치는 `{타입}/{kebab-case 요약}`이다(클라우드 세션의 `claude/...`는 허용). main에 직접 커밋하지 않는다.
- PR은 한 주제로 묶고 요약, 변경 내용, 테스트 결과를 적는다. CI가 통과해야 머지한다.
- `.env`, `local-secrets.properties`, 로컬 전용 `perf/`는 커밋하지 않는다.

## 완료 기준 (Definition of Done)
"끝났다"고 하기 전에 해당하는 항목을 모두 확인한다. reviewer는 이 목록으로 빠진 것을 찾는다.

| 바꾼 것 | 확인할 것 |
|---|---|
| 모든 변경 | 이번 변경으로 낡은 설명·중복 없음, 맨 앞 "작업할 때 항상 할 것" 1의 표(전체 테스트 등), CI 통과, 계층표에 맞는 위치, 범위 밖 코드 미수정, 확인하지 못한 것을 보고 |
| 엔드포인트 | 자원 URL·메서드·상태 코드, `SecurityConfig` matcher와 `EndpointAccessDbTest`, 본인·ADMIN 확인, 권한 필드 없음, `@Valid`, `@Operation`(공개면 `@SecurityRequirements`), 계약 호환성 |
| 응답 코드 | 도메인 `XxxCode`에 추가, 기존 코드 재사용·의미 변경 없음 |
| 엔티티·스키마 | 새 `V{n}`, ENUM이면 `MODIFY`, NOT NULL 추가 시 DEFAULT, 목록 쿼리면 인덱스와 `EXPLAIN` |
| 데이터 변경 로직 | 트랜잭션 구분, 카운터 원자 UPDATE, 게시글 행 락 먼저, 다른 도메인 정리는 이벤트 |
| Redis 사용 | 장애 정책 표에 분류, 트랜잭션 밖 호출(공개 경로의 afterCommit은 실행기로), 장애 중에도 계정 존재 비노출 |
| 설정 추가 | 기본값(비밀값 제외), prod 필수면 `ProdEnvironmentValidator`, `docs/environment.md` |
| 로그 | 요청 본문·사용자 입력·비밀값·메일 주소·토큰 없음 |
| 테스트 | `docs/rules/testing.md` 전략 표의 수준, 버그 수정은 재현 테스트 |
| 문서 | 동작은 `docs/{도메인}.md`, 규칙은 `docs/rules/`(핵심이면 이 문서도), `/verify-app` 스크립트의 기대값 |
| 쿼리·성능 | 요청 1건의 SQL 수 전후 비교, 필요하면 측정 |

## 에이전트 팀 (`.claude/agents/`)
- `analyst`(분석·계획, 수정 안 함) → `developer`(main 코드) → `tester`(test 코드) ∥ `reviewer`(리뷰·승인, 수정 안 함) → 필요하면 developer로 돌아간다(최대 2회). `/team-flow <요청>`이 전체 흐름을 실행한다. 한두 파일이고 원인이 명확하면 analyst를 생략한다.
- `/verify-app [기능 | 망가뜨리기 | e2e]`는 앱을 실제로 띄워 확인한다. API·화면 이름·응답 코드·횟수 제한을 바꾸면 그 스크립트의 기대값도 고친다.
- 판단은 `.claude/analysis-procedure.md`를 따른다. 결론을 먼저 말하고, "동작한다·흔하다·고치기 번거롭다"를 문제가 아니라는 근거로 쓰지 않는다.
- **계획 전 전제 확인**: 틀리면 계획이 바뀌는 전제(라이브러리·DB 동작 등)는 먼저 실행해 확인하고, 계획에 "전제와 확인 결과" 표를 넣는다.
- 모든 에이전트는 이 문서와 함께 "문서 구성" 표에서 이번 작업에 해당하는 문서를 읽는다. 서브에이전트는 이전 대화를 보지 못하므로 요구사항·계획·변경 파일을 프롬프트에 넘긴다(양식은 `.claude/skills/team-flow/SKILL.md`).
- 리뷰와 테스트의 범위는 `git diff` 전체가 아니라 **developer가 보고한 변경 파일**이다. `*.md`만 바뀌면 가벼운 리뷰이고 tester를 띄우지 않는다. 그 밖은 전체 리뷰다.
- 서브에이전트가 발견한 실수는 보고에 적고, 기록은 메인 세션이 한다.

### 실행 공통 규칙 (모든 에이전트)
- **프로세스**: 자기가 띄운 프로세스만 종료한다. `pkill`·`killall`·이름으로 찾아 종료하기는 금지다. 앱을 띄울 때는 앱 포트와 관리 포트(기본 8081)를 **둘 다** 남과 겹치지 않게 정한다(`./gradlew bootRun --args='--server.port=18081 --management.server.port=19081'`). 포트가 사용 중이면 끄지 말고 다른 포트를 쓴다. 종료는 자기 포트를 듣는 프로세스만 `lsof -ti tcp:<자기 포트>`로 찾아 끈다(`bootRun`의 PID는 Gradle 클라이언트라 앱이 남을 수 있다).
- **전체 테스트**: `./gradlew test --rerun`으로 돌린다(그냥 `test`는 입력이 같으면 UP-TO-DATE로 건너뛰어 실제로 실행되지 않는다). `-q`는 붙이지 않는다(집계 줄과 BUILD 결과가 숨는다). 보고에는 마지막 집계 줄(`테스트 결과: ...`)과 BUILD 결과를 그대로 붙인다.
- **작업 트리**: 이번 작업 범위의 파일만 고친다(새 파일 추가 포함). 베이스라인(작업 전부터 있던 미커밋 변경)은 건드리지 않는다. 파일 이름 변경·이동은 `git mv`로 한다(이력 유지).
- **셸(macOS)**: BSD `sed`는 GNU와 다르다(`\b` 미지원, `-i ''` 필요). 여러 파일 치환은 `perl -pi -e` 또는 Edit 도구로 하고, 치환 뒤 `grep`으로 남은 것이 없는지 확인한다.
- **측정 중**: 메인 세션이 성능 측정 중이라고 알리면 빌드·테스트를 실행하지 않는다(측정값이 흔들린다).
- **임시 확인용 변경**(위반 샘플, 줄 주석 처리 등)은 확인 뒤 반드시 원복하고 `git diff`로 원상태를 확인해 보고한다. 단, **다른 에이전트가 병렬로 실행 중이면 같이 쓰는 파일(`src/main` 등)을 임시로라도 바꾸지 않는다**(병렬 reviewer가 바뀐 상태를 읽고 잘못 판정하거나, 중간에 끊기면 원복이 안 된다). 그런 확인이 필요하면 병렬 작업이 끝난 뒤 메인 세션에 요청한다.
