# 테스트 규칙

`CLAUDE.md` "테스트"의 상세다. 테스트를 쓰거나 고칠 때 읽는다.

## 테스트 전략 (변경 종류별로 필요한 검증 수준)
| 바꾼 것 | 필요한 테스트 | 이유 |
|---|---|---|
| 서비스 로직·분기·예외·응답 코드 | 서비스 단위 테스트(Mockito) | 빠르고 분기를 모두 덮을 수 있다 |
| 쿼리(QueryDSL·메서드 이름 쿼리)·제약·마이그레이션 | `*DbTest`(실제 MariaDB) | 목으로는 SQL 문법·방언·제약 위반을 잡지 못한다 |
| 락·동시성·카운터 | 동시 요청을 보내는 `*DbTest`(예: `PostConcurrencyDbTest`) | 데드락·갱신 유실은 실제 동시 실행에서만 드러난다 |
| Redis 키·TTL·Lua 스크립트 | `*RedisTest` | 원자성·만료 동작은 실제 Redis에서만 확인된다 |
| 권한·공개 여부(`SecurityConfig`) | 실제 보안 필터 체인을 거치는 테스트(예: `SecurityFilterChainDbTest`). API를 추가·변경하면 `EndpointAccessDbTest`의 공개 범위 표도 고친다(안 고치면 실패) | 필터를 끈 MockMvc나 서비스 테스트로는 matcher 누락을 잡지 못한다 |
| 요청 검증·HTTP 상태 | standalone MockMvc 컨트롤러 테스트 + `setControllerAdvice(GlobalExceptionHandler, 도메인 핸들러)` | `@Valid`·예외 → 상태 코드를 빠르게 확인한다(advice를 붙이지 않으면 핸들러가 연결되지 않는다) |
| 실제 직렬화(Jackson 설정)·핸들러 조립 | `@SpringBootTest` + `@AutoConfigureMockMvc`(예: `SecurityFilterChainDbTest`) | standalone MockMvc에는 Boot가 구성한 Jackson 설정이 적용되지 않는다 |
| 외부 장애 분기(Redis 장애 등) | 예외를 던지는 목으로 허용·실패 쪽을 모두 | `docs/rules/data.md` "Redis 장애 정책" 표대로 동작하는지 고정한다 |
| `@ConfigurationProperties` | `ApplicationContextRunner` | 바인딩·기본값·검증 실패를 확인한다 |
| 구조·코드 규칙 | `ArchitectureTest`(자동) | 사람이 놓치는 기계적 규칙 |
| 빈 연결(리포지토리 조각·설정 클래스 주입·필터·보안 설정) | 실제 내장 서버로 기동하는 `TerselogApplicationTests`(`RANDOM_PORT`, 전체 테스트에 포함) | 기본 MOCK `@SpringBootTest`는 서블릿 컨테이너를 띄우지 않아, 필터 등록 빈(`ServletContextInitializer`)이 일반 빈보다 먼저 만들어지는 실제 기동 순서의 문제를 못 잡는다(#44 기동 실패) |

- **버그 수정에는 재현 테스트를 남긴다**: tester가 그 버그를 재현하는 테스트를 쓰고 수정 후 통과를 확인한다. 수정 전 코드에서 실패하는지는 병렬 작업이 끝난 뒤 메인 세션이 확인하거나(수정 부분을 잠시 되돌려 실행 후 원복), tester가 "실패해야 하는 이유"로 보고한다(같은 버그의 재발 방지, `CLAUDE.md` "실행 공통 규칙"의 병렬 중 임시 변경 금지).
- 한 테스트는 한 동작을 확인한다. 테스트 개수나 커버리지 수치를 목표로 삼지 않는다(의미 없는 테스트가 늘어난다).
- 테스트가 실패하면 테스트를 약하게 만들지 말고 원인(코드 또는 잘못된 기대)을 먼저 밝힌다.

## 도구와 이름 규칙
- JUnit5 + AssertJ + Mockito(`spring-boot-starter-test`), ArchUnit(`archunit-junit5`), Testcontainers(테스트 전용 MariaDB·Redis), `spring-security-test`를 쓴다.
- `spring-security-test`의 `with(user(...))`는 matcher만 볼 때(`EndpointAccessDbTest`) 쓴다. 토큰 검증까지 보는 테스트는 실제 JWT를 쓴다(`SecurityFilterChainDbTest`). 필터 없이 서비스를 부르는 테스트는 `TestAuth.login`을 쓴다.
- Boot 4는 테스트 슬라이스가 모듈별이다(`spring-boot-starter-data-jpa-test`, `-webmvc-test`). 패키지: `@DataJpaTest`는 `org.springframework.boot.data.jpa.test.autoconfigure`, `@AutoConfigureTestDatabase`는 `org.springframework.boot.jdbc.test.autoconfigure`, `@AutoConfigureMockMvc`는 `org.springframework.boot.webmvc.test.autoconfigure`. 목 빈은 `@MockitoBean`(`@MockBean` 없음).
- 여러 도메인이 쓰는 테스트 도우미(`TestContainers`, `RedisTestSupport`, `TestAuth`, `JwtTestSupport`, 동시 요청을 보내는 `ConcurrentCalls`)는 `src/test/java/com/devterse/terselog/support/`에 `public`으로 둔다. 한 도메인 전용 도우미(`ImageTestFixtures`)는 그 도메인 테스트 패키지에 둔다. Redis만 필요한 테스트는 `*RedisTest`, DB가 필요하면 `*DbTest`로 이름 짓는다. `@ConfigurationProperties` 바인딩은 `ApplicationContextRunner`로 검증한다(`JwtPropertiesBindingTest`).
- `*RedisTest`는 `RedisTestSupport.connect()`로 연결한다. `./gradlew test` 마지막 줄과 CI Step Summary에 테스트 집계(총·성공·실패·skip)가 남는다.
- **테스트 DB·Redis**: `contextLoads`, `*DbTest`, `*RedisTest`는 `support.TestContainers`가 띄우는 전용 컨테이너(`mariadb:11.4`, `redis:7`, 임의 포트, 실행마다 빈 DB)를 쓴다. `TestContainersContextCustomizerFactory`(`src/test/resources/META-INF/spring.factories`로 등록)가 모든 스프링 테스트 컨텍스트에 접속 정보를 넣으므로 테스트 클래스에 따로 붙일 설정이 없다. `.env`에서 오는 값(DB, JWT 키, 첫 관리자)도 덮어써 로컬과 CI의 결과가 같다. Docker가 없으면 건너뛰지 않고 실패한다. 이미지·서버 옵션을 바꾸면 `docker-compose.yml`·`deploy/compose.prod.yml`과 함께 맞춘다.
- 모든 테스트가 한 DB를 나눠 쓰므로, 롤백되지 않는 테스트는 만든 데이터를 `@AfterEach`에서 지운다(남은 활성 관리자는 '마지막 관리자' 테스트를 실패시킨다).
- CI(`.github/workflows/ci.yml`)의 서비스 컨테이너와 `MARIADB_*`·`JWT_SECRET` 환경변수는 테스트 뒤 실제 jar를 띄워 공개 API가 200인지 보는 스모크 단계만 쓴다(테스트 환경과 실제 실행의 차이를 메움).
- CI의 `image` job(`needs: test`)은 PR에서 두 아키텍처 이미지를 빌드만 하고, main push에서는 GHCR(`ghcr.io/devterse/terselog:sha-<커밋 7자>`·`main`)에 push한다. 운영 배포·롤백은 `docs/environment.md` "이미지 배포(CD)".
- 테스트 DB는 늘 빈 DB라 Flyway V1부터 적용되고 validate로 기동하므로 마이그레이션 누락을 로컬에서도 잡는다. 테이블 collation은 `V1__baseline.sql`이 `utf8mb4_unicode_ci`로 고정한다. 현재 코드는 DB 시간대에 의존하지 않는다.
- 테스트 위치는 `src/test/java/com/devterse/terselog/api/{domain}/...`로 main과 같은 구조로 둔다.
- 테스트 이름은 메서드명 영문 + `@DisplayName("한국어")`로 짓고, given/when/then 구조로 쓴다. 예외: ArchUnit 규칙(`ArchitectureTest`)은 엔진이 `@DisplayName`을 지원하지 않아 필드명(영문) + 주석 + `.as("한국어")`로 설명한다.
- 구조 검사: `ArchitectureTest`(ArchUnit)는 모든 테스트 실행에 포함된다. 동결 기록 관리는 `docs/rules/structure.md` "자동 검사와 예외"를 따른다.
- `SecurityUtil`은 static이므로 테스트에서 `SecurityContextHolder`에 `CustomUserDetails` 인증을 세팅하고 `@AfterEach`에서 정리한다.

