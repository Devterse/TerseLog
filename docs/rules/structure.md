# 구조·이름 규칙

`CLAUDE.md` "패키지 구조"의 상세다. 새 클래스·패키지를 만들거나, 다른 도메인을 의존하거나, `ArchitectureTest`가 실패했을 때 읽는다.

## 이름 규칙
| 대상 | 규칙 | 예 |
|---|---|---|
| 요청 DTO | `{대상}{행위}` 명사구. 대상이 그 자체로 행위 명사(로그인·비밀번호 재설정·이메일 인증)면 `Request`(요청)·`Confirm`(확인)을 붙인다 | `PostCreate`, `PostEdit`, `UserJoin`, `UserRoleUpdate`, `AccountChange`, `PasswordChange`, `LoginRequest`, `PasswordResetConfirm` |
| 조회 조건 DTO | `{대상}Search`(검색·정렬), 페이징은 공통 `PagingDto` | `PostSearch` |
| 응답 DTO | `{대상}Response`. 같은 대상의 다른 모양은 앞에 성격을 붙인다. 도메인 DTO에 적용하고, common의 공통 봉투(`ResponseDto`, `PageResponse`, `PagingDto`, `ValidationError`)는 예외다 | `PostResponse`, `PostSummaryResponse`, `AuthorResponse` |
| 서비스 | 구체 클래스 `XxxService` 하나로 둔다(도메인 CRUD·흐름 전용 모두). 인터페이스는 구현이 여러 개이거나, 교체가 확실하거나, 계층 방향을 지키려고 의존을 뒤집을 때만 둔다(과한 추상화 금지) | `PostService`, `PasswordResetService`, `SessionRevocationService`, 인터페이스: `ImageStorage` + `LocalImageStorage`(교체), `ImageReferenceChecker`(image가 post를 모르게 config가 구현을 조립) |
| 리포지토리 | JPA는 `XxxRepository` + (QueryDSL이 필요하면) `XxxRepositoryCustom` + `XxxRepositoryImpl`. Redis 저장소는 구체 클래스 `XxxRepository` | `PostRepositoryImpl`, `RefreshTokenRepository`, `PostViewRepository` |
| 응답 코드·예외 | 도메인별 `XxxCode`(enum), `XxxException`(정적 팩토리는 상황 이름: `notFound()`, `accessDenied()`) | `PostCode`, `PostException.notFound()` |
| 이벤트·리스너 | 이벤트는 일어난 일(과거형·진행형) `{대상}{사건}Event`. 리스너 메서드는 `on{사건}`(이벤트 이름에서 `Event`를 뺀 것)이고, 받는 쪽에 그 일을 맡을 서비스가 있으면 그 서비스의 메서드로, 없을 때만 전용 클래스 `{받는 쪽}{사건}Listener`를 둔다 | `UserWithdrawnEvent`, `PostDeletingEvent`, `SessionRevocationService.onUserWithdrawn`, `CommentService.onPostDeleting` |
| 설정 클래스 | 조립은 `XxxConfig`(config 패키지), 설정값 묶음은 `XxxProperties`(`@ConfigurationProperties`) | `SecurityConfig`, `PasswordResetProperties` |
| 테스트 | `{대상}Test`, DB 필요 `{대상}DbTest`(전체 컨텍스트를 띄워 DB를 쓰면 Redis도 써도 `DbTest`), DB 없이 Redis만 `{대상}RedisTest` | `PostServiceTest`, `PostConcurrencyDbTest`, `RefreshTokenRepositoryRedisTest` |

- 기존 예외(새 코드의 선례로 삼지 않는다):
  - 테스트: `TerselogApplicationTests`(Boot 기본 이름, `contextLoads`).
- 클래스 이름을 바꿔도 JSON 필드명이 그대로면 API 계약은 바뀌지 않는다(springdoc 스키마 이름만 바뀐다).

## 패키지 구조 규칙 (모든 패키지에 적용)
규칙의 근거는 원칙이고, 계층표는 원칙을 이 프로젝트에 적용한 결과다. 표에 없는 상황은 원칙과 `.claude/analysis-procedure.md`로 판단한다.

**원칙 (왜)**
| 원칙 | 내용 |
|---|---|
| 안정된 쪽으로 의존(SDP) | 많이 기대지는 모듈일수록 다른 모듈을 적게 안다. 그래야 위층 변경이 바닥까지 퍼지지 않는다 |
| 순환 금지(ADP) | 서로 아는 모듈은 따로 이해·수정·분리할 수 없다 |
| 단일 책임(SRP) | 한 클래스는 한 도메인의 이유로만 바뀐다 |
| 개방-폐쇄(OCP) | 기능을 더할 때 기반 모듈을 고치지 않는다 |
| 코드 구조 6기준 | 간결함, 유지보수 용이, 가독성, 과한 추상화 금지, 과한 분산 금지, 직관성 |

**적용: 계층표**는 `CLAUDE.md` "패키지 구조 규칙"에 있다(한 곳에만 둔다).

새 도메인을 추가하면 그 표에 층·의존 대상·이유를 넣고 `ArchitectureTest`의 `ALLOWED_DEPENDENCIES`(표와 같은 내용)도 함께 고친다.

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
  - **엔티티 → DTO 금지**: `*.entity` 패키지는 `*.dto` 패키지(요청·응답)를 의존하지 않는다(`entitiesDoNotDependOnDtos`, 동결 없음). `docs/rules/data.md` "엔티티 / JPA"의 값 기반 상태 변경 규칙을 강제한다.
  - **코드 규칙**(모두 동결 없음, `CLAUDE.md`와 `docs/rules/`의 코드 규칙을 기계적으로 강제한다):
    - `noLocalDateTimeNow`: 인자 없는 `LocalDateTime.now()` 호출 금지(UTC 규칙, `UtcTime.now()`를 쓴다).
    - `noStandardStreams`: `System.out`/`System.err`·`printStackTrace()` 사용 금지(`@Slf4j` 로그 규칙).
    - `entitiesHaveNoPublicSetters`: `@Entity`에 `set`으로 시작하는 public 메서드 금지(Lombok `@Setter` 포함, 상태 변경은 의미 있는 엔티티 메서드로).
    - `controllersReturnResponseDto`: `@Controller`(`@RestController` 포함)의 요청 매핑 메서드(`@RequestMapping` 계열)는 `ResponseEntity<ResponseDto<...>>`를 반환한다.
    - `controllersUseResponseDtoStatus`: `@RestController`는 `ResponseEntity`의 메서드(`ok()`·`status()` 등)를 직접 호출하지 않는다(HTTP 상태는 `ResponseDto.toResponseEntity()`가 응답 코드에서 정한다).
    - `noStringQueries`: Spring Data `@Query`(JPQL·네이티브 문자열 쿼리) 금지(`docs/rules/data.md` "엔티티 / JPA"의 문자열 쿼리 금지 규칙).
    - `noLockAnnotation`: Spring Data `@Lock` 금지(락 쿼리는 QueryDSL `setLockMode`, 같은 규칙).
    - `noRedisCallsInTransactionalMethods`: Spring `@Transactional` 메서드(클래스 수준 포함)와 그 메서드가 부르는 같은 클래스의 private 메서드(람다 본문 포함)에서 Redis 접근 클래스(`org.springframework.data.redis`에 직접 의존하는 클래스, `*RateLimiter`) 호출 금지(규칙 원본은 `docs/rules/data.md` "Redis 장애 정책"). 사각지대(메서드 참조, 익명 클래스·afterCommit, 이벤트 리스너·다른 빈을 거친 호출, 같은 클래스의 private이 아닌 메서드를 거친 호출(프록시를 거치지 않아 같은 트랜잭션에서 실행되지만 규칙은 private만 따라간다), `@Transactional`이 없는 메서드의 `TransactionOperations` 콜백, `jakarta.transaction.Transactional`·메타 어노테이션으로 건 트랜잭션)는 사람이 확인한다.
    - `hashingOnlyInTokenHashUtil`: `MessageDigest`는 `TokenHashUtil`만 쓴다(같은 해시 코드의 반복 금지).
- **소스 검사**: 바이트코드에 남지 않는 것은 `src/test/java/com/devterse/terselog/SourceConventionTest.java`가 `src/main/java`의 소스로 검사한다(동결 없음).
  - 계층 방향(`sourceReferencesFollowDependencyTable`): `import`와 코드 안의 전체 이름도 계층표 방향이어야 한다. 다른 패키지의 상수(`PasswordPolicy.MAX_LENGTH` 등)는 컴파일하면 값만 남아 `ArchitectureTest`가 못 잡는다. 주석(`{@link}`)에만 쓰려고 넣은 `import`도 걸린다(그때는 `import` 대신 `{@code}`로 쓴다).
  - 메서드 본문은 코드 30줄 이하(빈 줄·주석 제외), 이어진 주석은 15줄 이하(긴 설명은 `docs/`에 쓰고 가리킨다).
  - 주석과 `docs/`·`CLAUDE.md`가 `클래스.멤버` 꼴로 가리키는 우리 메서드·필드는 실제로 있어야 한다(이름을 바꾸면 설명도 고친다).
  - 같은 코드가 6줄 이상 두 곳에 반복되지 않는다(`dto` 제외: 필드가 같아도 API마다 따로 바뀐다).
  - 문구는 "패스워드"가 아니라 "비밀번호"로 쓴다.
  - 걸리면 숫자를 늘리거나 줄을 합쳐 피하지 말고 코드를 나누거나 합친다. 못 잡는 것(이름은 맞지만 내용이 낡은 설명, 모양이 다른 중복, 짧은 반복, 어색한 흐름)은 `.claude/analysis-procedure.md` 8장 점검표로 사람이 본다.
- 기존 위반은 ArchUnit 동결(Freeze)로 `src/test/resources/archunit_store/`에 기록한다(2026-12-14 정리 후 계층 규칙의 기록은 비어 있다). 새 위반은 바로 실패하고, 기존 위반을 고치면 기록에서 자동으로 빠진다(빠진 기록 변경은 함께 커밋한다). 생성자 인자 목록과 줄 번호는 비교에서 무시하므로, 위반 클래스에 허용된 의존을 추가해도 실패하지 않는다.
- **위반을 숨기는 변경 금지**: 동결 기록의 **삭제 외 모든 추가·변경**, `archunit.properties`의 `allowStoreCreation`·`refreeze`를 켜는 변경, `build.gradle` 등에서 `archunit.` 시스템 속성으로 이 설정을 덮어쓰는 변경은 하지 않는다. 리뷰에서는 "반드시 수정"이다.
- 테스트가 실패하면 코드를 고친다. 원칙상 정당한 예외라고 판단되면(`.claude/analysis-procedure.md` 4-5) `ArchitectureTest`에 이유를 주석으로 단 명시적 예외로 넣고(`import`가 있으면 `SourceConventionTest`에도) 이 절에도 적는다.
- 인정된 예외(`ArchitectureTest`의 `ignoreDependency`와 `SourceConventionTest`의 `isAcceptedException`): `BoardService` → `PostRepository`(게시판 삭제 전 글 존재 확인, 패턴 "부모가 자식 존재만 확인"). 이벤트·인터페이스로 뒤집으면 확인 한 줄에 과한 추상화가 생기고, DB FK로만 막으면 응답이 `BOARD_HAS_POSTS` 대신 공통 1003이 된다. 이 클래스 쌍만 허용하고 다른 board → post 의존은 막는다.
- 보안 도구(`SecurityUtil`, `CustomUserDetails`, `SecurityCode`)는 `common.security`에 있다. common은 다른 도메인을 모르므로 `SecurityUtil`은 `Role`·`CustomUserDetailsService.ROLE_PREFIX` 대신 `ADMIN_AUTHORITY`("ROLE_ADMIN") 상수를 쓰고, 값이 auth의 권한 형식과 같은지는 `SecurityUtilTest`가 확인한다. `AuthException.accessDenied()`는 `SecurityCode.ACCESS_DENIED`(a013)를 쓴다. auth 밖의 도메인은 `AuthException` 대신 `CustomException.of(SecurityCode.ACCESS_DENIED)`를 쓴다.
- 현재 위반 목록과 분석 방법은 `.claude/analysis-procedure.md` 4장에 있다. 정리 전까지 기존 위반을 새 코드의 선례로 삼지 않는다.

