package com.devterse.terselog;

import com.devterse.terselog.api.auth.security.TokenHashUtil;
import com.devterse.terselog.api.board.service.BoardService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaParameterizedType;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import com.tngtech.archunit.library.freeze.ViolationLineMatcher;

import jakarta.persistence.Entity;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestMapping;

import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static com.tngtech.archunit.library.freeze.FreezingArchRule.freeze;

/**
 * CLAUDE.md "패키지 구조 규칙"과 "자동 검사와 예외"의 규칙을 테스트로 강제한다. 모든 도메인 패키지에 적용된다.
 * <ul>
 *   <li>패키지 구조: 소속, 계층 방향, 도메인 패키지 순환, 엔티티 → DTO 금지</li>
 *   <li>코드 규칙: {@code LocalDateTime.now()}·표준 출력 금지, 해시 계산은 한 곳에만, 엔티티 setter 금지, 컨트롤러 응답은 {@code ResponseEntity<ResponseDto<T>>}(상태는 {@code ResponseDto.toResponseEntity()}로만), 문자열 쿼리({@code @Query})·{@code @Lock} 금지(QueryDSL), 트랜잭션 안 Redis 호출 금지</li>
 * </ul>
 * <p>
 * 계층표는 순환이 없는 방향 그래프이므로, 표에 있는 패키지끼리 새 순환이 생기려면 표에 없는(금지된) 의존이 반드시 생기고
 * 계층 규칙이 그것을 잡는다. 그래도 계층표·계층 정의를 잘못 고쳐 순환이 허용되는 경우를 막기 위해 도메인 패키지 순환 규칙을
 * 따로 둔다(기존 위반 0건이 된 뒤 추가, 동결하지 않음).
 * <p>
 * 동결 기록(src/test/resources/archunit_store) 관리 규칙은 CLAUDE.md "패키지 구조 규칙 - 자동 검사와 예외"를 따른다.
 * ArchUnit JUnit 5 엔진은 {@code @DisplayName}을 지원하지 않으므로 규칙 이름은 필드명(영문), 주석, {@code .as("한국어")}로 설명한다.
 */
@AnalyzeClasses(packages = "com.devterse.terselog", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    static final String API = "com.devterse.terselog.api.";
    private static final String REDIS_PACKAGE = "org.springframework.data.redis";
    /**
     * 계층표(CLAUDE.md "패키지 구조 규칙"): 패키지 → 의존해도 되는 패키지. 새 도메인은 여기에 추가한다.
     * 바이트코드에 남지 않는 의존(상수)은 {@link SourceConventionTest}가 같은 표로 검사한다.
     */
    static final Map<String, Set<String>> ALLOWED_DEPENDENCIES = Map.of(
            "config", Set.of("comment", "post", "schedule", "alert", "image", "board", "auth", "user", "common"),
            "comment", Set.of("post", "board", "user", "common"),
            "post", Set.of("board", "user", "common"),
            "schedule", Set.of("alert", "user", "common"),
            "alert", Set.of("user", "common"),
            "image", Set.of("common"),
            "board", Set.of("common"),
            "auth", Set.of("user", "common"),
            "user", Set.of("common"),
            "common", Set.of());

    /**
     * 동결 기록과 현재 위반을 비교할 때 생성자 인자 목록과 줄 번호는 무시한다.
     * 위반 클래스에 허용된 생성자 인자(의존)를 하나 추가해도 기존 위반 줄이 "새 위반"으로 바뀌지 않게 하기 위해서다.
     * 위반 대상(어느 클래스가 무엇을 의존하는지)은 그대로 비교하므로 새 위반은 계속 잡힌다.
     */
    static final ViolationLineMatcher IGNORE_CONSTRUCTOR_ARGS_AND_LINE_NUMBERS = new ViolationLineMatcher() {
        private final Pattern constructorArgs = Pattern.compile("<init>\\([^)]*\\)");
        private final Pattern lineNumber = Pattern.compile("\\.java:\\d+\\)");
        private final Pattern lambdaName = Pattern.compile("lambda\\$[\\w$]*\\$\\d+");
        private final Pattern anonymousClassNumber = Pattern.compile("\\$\\d+");

        @Override
        public boolean matches(String stored, String actual) {
            return normalize(stored).equals(normalize(actual));
        }

        private String normalize(String line) {
            String result = constructorArgs.matcher(line).replaceAll("<init>(..)");
            result = lineNumber.matcher(result).replaceAll(".java:0)");
            result = lambdaName.matcher(result).replaceAll("lambda\\$");
            return anonymousClassNumber.matcher(result).replaceAll("\\$N");
        }
    };

    /** api 아래의 모든 클래스는 계층표의 패키지 중 하나에 속한다(표에 없는 새 패키지가 검사를 빠져나가지 않게). 동결하지 않는다. */
    @ArchTest
    static final ArchRule everyClassBelongsToLayer =
            classes().that().resideInAPackage("com.devterse.terselog.api..")
                    .should().resideInAnyPackage(ALLOWED_DEPENDENCIES.keySet().stream().map(layer -> API + layer + "..").toArray(String[]::new))
                    .as("api 아래 모든 클래스는 계층표의 패키지에 속한다(새 패키지는 CLAUDE.md 계층표와 이 테스트에 먼저 추가)");

    /**
     * 계층표 방향(위에서 아래로만 의존)을 지킨다(SDP, 결과적으로 ADP). 표는 CLAUDE.md "패키지 구조 규칙"과 같아야 한다.
     * 기존 위반만 동결하고 새 위반은 실패한다.
     */
    @ArchTest
    static final ArchRule layersFollowDependencyTable = freeze(
            layersOfDependencyTable()
                    // 인정된 예외(CLAUDE.md "자동 검사와 예외", 패턴 "부모가 자식 존재만 확인"): 게시판 삭제 전에 글이 있는지만 확인해
                    // 409(BOARD_HAS_POSTS)로 막는다. 이벤트·인터페이스로 뒤집으면 확인 한 줄에 과한 추상화가 생기고, DB FK로만 막으면
                    // 응답이 게시판 코드가 아닌 공통 1003이 된다. 이 클래스·대상 사이의 의존만 허용하고 다른 board → post 의존은 계속 막는다
                    .ignoreDependency(belongToAnyOf(BoardService.class), belongToAnyOf(PostRepository.class))
                    .as("패키지는 계층표 방향(위에서 아래)으로만 의존한다"))
            .associateViolationLinesVia(IGNORE_CONSTRUCTOR_ARGS_AND_LINE_NUMBERS);

    /**
     * 도메인 패키지(api 바로 아래) 사이에 순환이 없다(ADP). 계층 규칙과 별도로, 계층표를 잘못 고쳐도 순환은 막는다.
     * 동결하지 않으므로 순환이 생기면 바로 실패한다. 인정된 예외(board → post 존재 확인)는 계층 규칙과 같은 클래스 쌍만 뺀다.
     */
    @ArchTest
    static final ArchRule domainPackagesAreFreeOfCycles =
            slices().matching(API + "(*)..")
                    .should().beFreeOfCycles()
                    .ignoreDependency(belongToAnyOf(BoardService.class), belongToAnyOf(PostRepository.class))
                    .as("도메인 패키지 사이에 순환 의존이 없다");

    /**
     * 엔티티는 DTO(요청·응답)를 모른다. 상태 변경 메서드는 DTO 대신 값을 받는다(예: {@code Post.edit(title, content, board)}).
     * DTO는 API 형식이 바뀔 때 바뀌고 엔티티는 도메인 규칙이 바뀔 때만 바뀌어야 하므로, 웹 계층(DTO) 변경이 엔티티로 번지지 않게 한다.
     * 반대 방향(DTO가 엔티티를 앎: {@code toEntity()}, 응답 생성자)은 허용한다. 기존 위반 0건이 된 뒤 추가했으며 동결하지 않는다.
     */
    @ArchTest
    static final ArchRule entitiesDoNotDependOnDtos =
            noClasses().that().resideInAPackage(API + "*.entity..")
                    .should().dependOnClassesThat().resideInAPackage(API + "*.dto..")
                    .as("엔티티는 DTO(요청·응답)를 모르고 값만 받는다");

    /** 시각은 UTC 기준이다. JVM 시간대를 따르는 인자 없는 {@code LocalDateTime.now()} 대신 {@code UtcTime.now()}를 쓴다. */
    @ArchTest
    static final ArchRule noLocalDateTimeNow =
            noClasses().should().callMethod(LocalDateTime.class, "now")
                    .as("인자 없는 LocalDateTime.now()를 쓰지 않는다(UTC 기준: UtcTime.now() 사용)");

    /** 해시 계산을 여러 클래스에 되풀이하지 않는다. 필요한 형식은 {@code TokenHashUtil}에 추가한다. */
    @ArchTest
    static final ArchRule hashingOnlyInTokenHashUtil =
            noClasses().that().doNotBelongToAnyOf(TokenHashUtil.class)
                    .should().dependOnClassesThat().belongToAnyOf(MessageDigest.class)
                    .as("해시 계산(MessageDigest)은 TokenHashUtil 한 곳에만 둔다");

    /** 로그는 {@code @Slf4j}로 남긴다. */
    @ArchTest
    static final ArchRule noStandardStreams =
            NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
                    .as("System.out/System.err를 쓰지 않는다(@Slf4j 로그 사용)");

    /** 엔티티 상태 변경은 setter가 아니라 의미 있는 메서드({@code edit()} 등)로 한다. Lombok {@code @Setter}가 만든 메서드도 잡는다. */
    @ArchTest
    static final ArchRule entitiesHaveNoPublicSetters =
            methods().that().areDeclaredInClassesThat().areAnnotatedWith(Entity.class)
                    .and().arePublic()
                    .should().haveNameNotMatching("set[A-Z_0-9].*")
                    .as("엔티티에는 set으로 시작하는 public 메서드가 없다(상태 변경은 edit() 같은 의미 있는 메서드로)");

    /** 문자열 쿼리는 오타가 컴파일 때 안 잡힌다. 단순 조회는 메서드 이름 쿼리, 락·카운터·일괄 변경은 QueryDSL. */
    @ArchTest
    static final ArchRule noStringQueries =
            noMethods().should().beMetaAnnotatedWith(Query.class)   // meta: @Query를 덧붙인 @NativeQuery도 잡는다
                    .as("문자열 쿼리(@Query)를 쓰지 않는다(단순 조회는 메서드 이름 쿼리, 락·카운터·일괄 변경은 QueryDSL)");

    /** @Lock 메서드 이름 쿼리는 락이 어노테이션에 숨는다. 락 쿼리는 QueryDSL setLockMode로 통일한다. */
    @ArchTest
    static final ArchRule noLockAnnotation =
            noMethods().should().beMetaAnnotatedWith(Lock.class)
                    .as("@Lock 메서드 이름 쿼리 대신 QueryDSL setLockMode로 락을 건다");

    /**
     * 컨트롤러({@code @Controller}, {@code @RestController} 포함)의 HTTP 요청 매핑 메서드는 {@code ResponseEntity<ResponseDto<T>>}를 반환한다
     * (공통 응답 형식). 타입 인자까지 확인한다.
     * {@code @GetMapping} 등은 {@code @RequestMapping}의 메타 어노테이션이므로 직접 붙은 {@code @RequestMapping}과 함께 본다.
     */
    @ArchTest
    static final ArchRule controllersReturnResponseDto =
            methods().that().areDeclaredInClassesThat(isController())
                    .and(isRequestMapping())
                    .should(returnResponseEntityOfResponseDto())
                    .as("컨트롤러의 HTTP 요청 매핑 메서드는 ResponseEntity<ResponseDto<...>>를 반환한다");

    /**
     * {@code @RestController}는 {@code ResponseEntity}의 메서드({@code ok()}, {@code status()} 등)나 생성자를 직접 호출하지 않는다.
     * HTTP 상태를 {@code ResponseDto.toResponseEntity()}가 응답 코드에서만 정하게 해 본문 status와 어긋나지 않게 한다.
     */
    @ArchTest
    static final ArchRule controllersUseResponseDtoStatus =
            noClasses().that().areAnnotatedWith(RestController.class)
                    .should().callCodeUnitWhere(target(owner(
                            DescribedPredicate.describe("ResponseEntity", (JavaClass c) -> c.isEquivalentTo(ResponseEntity.class)))))
                    .as("컨트롤러는 ResponseEntity를 직접 만들지 않는다(HTTP 상태는 응답 코드에서, ResponseDto.toResponseEntity)");

    /**
     * DB 트랜잭션 안에서 Redis를 부르지 않는다(CLAUDE.md "Redis 장애 정책"). 트랜잭션은 시작할 때 DB 연결을 잡고 afterCommit까지 놓지 않으므로
     * (Hibernate 연결 해제 모드 HOLD), 안에서 Redis를 부르면 Redis가 응답하지 않을 때 타임아웃 동안 연결을 쥐어 Redis를 쓰지 않는 API까지
     * 연결 풀에서 기다린다. Redis 호출은 트랜잭션 밖에서 하고 DB 작업만 {@code TransactionOperations}로 감싼다. 동결하지 않는다.
     * <ul>
     *   <li>대상: Spring {@code @Transactional} 메서드(클래스에 붙은 경우 포함)와, 그 메서드가 부르는 같은 클래스의 private 메서드(이어서 부르는 private 메서드까지)</li>
     *   <li>Redis 접근 클래스: {@code org.springframework.data.redis}에 직접 의존하는 클래스(또는 그 패키지의 클래스 자체), 이름이 {@code *RateLimiter}인 클래스</li>
     *   <li>람다 본문의 호출은 람다를 선언한 메서드의 호출로 잡힌다(ArchUnit 1.5에서 확인). 메서드 참조({@code this::issueAndSend})는 따라가지 않는다</li>
     *   <li>사각지대(잡지 못함): 메서드 참조, 익명 클래스 본문(afterCommit의 {@code TransactionSynchronization} 포함), 이벤트 리스너를 거친 호출,
     *       다른 빈(서비스)의 public 메서드를 거친 호출, 같은 클래스의 private이 아닌 메서드를 거친 호출(프록시를 거치지 않아 같은 트랜잭션에서
     *       실행되지만 이 규칙은 private 메서드만 따라간다), {@code @Transactional}이 없는 메서드 안의 {@code TransactionOperations} 콜백,
     *       {@code jakarta.transaction.Transactional}이나 메타 어노테이션으로 건 트랜잭션(이 규칙은 Spring {@code @Transactional}이 직접 붙은 경우만 본다).
     *       이런 경로는 사람이 확인한다</li>
     * </ul>
     */
    @ArchTest
    static final ArchRule noRedisCallsInTransactionalMethods =
            methods().that(isTransactional())
                    .should(notCallRedisAccessClasses())
                    .as("DB 트랜잭션(@Transactional) 안에서 Redis 접근 클래스를 부르지 않는다(트랜잭션 밖에서 부르고 DB 작업만 TransactionOperations로 감싼다)");

    private static DescribedPredicate<JavaMethod> isTransactional() {
        return DescribedPredicate.describe("@Transactional 메서드(클래스 수준 포함)",
                method -> method.isAnnotatedWith(Transactional.class) || method.getOwner().isAnnotatedWith(Transactional.class));
    }

    private static ArchCondition<JavaMethod> notCallRedisAccessClasses() {
        return new ArchCondition<>("Redis 접근 클래스를 직접(같은 클래스의 private 메서드를 거쳐서도) 부르지 않는다") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                checkCalls(method, method, new HashSet<>(), events);
            }
        };
    }

    // method(트랜잭션 메서드 또는 그 메서드가 부르는 같은 클래스의 private 메서드)의 호출을 확인한다. visited로 재귀 호출 반복을 막는다
    private static void checkCalls(JavaMethod transactional, JavaMethod method, Set<JavaMethod> visited, ConditionEvents events) {
        if (!visited.add(method)) {
            return;
        }
        for (JavaMethodCall call : method.getMethodCallsFromSelf()) {
            JavaClass target = call.getTargetOwner();
            if (isRedisAccessClass(target)) {
                events.add(SimpleConditionEvent.violated(transactional, transactional.getFullName()
                        + " 트랜잭션 안에서 Redis 접근: " + call.getDescription()));
                continue;
            }
            if (target.equals(method.getOwner())) {
                call.getTarget().resolveMember()
                        .filter(callee -> callee.getModifiers().contains(JavaModifier.PRIVATE))
                        .ifPresent(callee -> checkCalls(transactional, callee, visited, events));
            }
        }
    }

    private static boolean isRedisAccessClass(JavaClass type) {
        return type.getPackageName().startsWith(REDIS_PACKAGE)
                || type.getSimpleName().endsWith("RateLimiter")
                || type.getDirectDependenciesFromSelf().stream()
                        .anyMatch(dependency -> dependency.getTargetClass().getPackageName().startsWith(REDIS_PACKAGE));
    }

    private static DescribedPredicate<JavaClass> isController() {
        return DescribedPredicate.describe("@Controller 클래스",
                type -> type.isAnnotatedWith(Controller.class) || type.isMetaAnnotatedWith(Controller.class));
    }

    private static DescribedPredicate<JavaMethod> isRequestMapping() {
        return DescribedPredicate.describe("HTTP 요청 매핑 메서드",
                method -> method.isAnnotatedWith(RequestMapping.class) || method.isMetaAnnotatedWith(RequestMapping.class));
    }

    private static ArchCondition<JavaMethod> returnResponseEntityOfResponseDto() {
        return new ArchCondition<>("ResponseEntity<ResponseDto<...>>를 반환한다") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                if (!isResponseEntityOfResponseDto(method.getReturnType())) {
                    events.add(SimpleConditionEvent.violated(method,
                            method.getFullName() + " 반환 타입이 ResponseEntity<ResponseDto<...>>가 아니다: "
                                    + method.getReturnType().getName() + " in " + method.getSourceCodeLocation()));
                }
            }
        };
    }

    private static boolean isResponseEntityOfResponseDto(JavaType returnType) {
        if (!(returnType instanceof JavaParameterizedType entity)
                || !entity.toErasure().isEquivalentTo(ResponseEntity.class)
                || entity.getActualTypeArguments().size() != 1) {
            return false;
        }
        return entity.getActualTypeArguments().get(0).toErasure().isEquivalentTo(ResponseDto.class);
    }

    // 계층표의 각 패키지를 층으로 두고, 표에 적힌 층만 의존하게 한다
    private static LayeredArchitecture layersOfDependencyTable() {
        LayeredArchitecture architecture = layeredArchitecture().consideringOnlyDependenciesInLayers();
        for (String layer : ALLOWED_DEPENDENCIES.keySet()) {
            architecture = architecture.layer(layer).definedBy(API + layer + "..");
        }
        for (Map.Entry<String, Set<String>> entry : ALLOWED_DEPENDENCIES.entrySet()) {
            LayeredArchitecture.LayerDependencySpecification layer = architecture.whereLayer(entry.getKey());
            architecture = entry.getValue().isEmpty()
                    ? layer.mayNotAccessAnyLayer()
                    : layer.mayOnlyAccessLayers(entry.getValue().toArray(String[]::new));
        }
        return architecture;
    }
}
