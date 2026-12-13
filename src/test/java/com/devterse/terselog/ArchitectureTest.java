package com.devterse.terselog;

import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.Architectures.LayeredArchitecture;
import com.tngtech.archunit.library.freeze.ViolationLineMatcher;

import java.util.List;
import java.util.regex.Pattern;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.freeze.FreezingArchRule.freeze;

/**
 * 패키지 구조 규칙(CLAUDE.md "패키지 구조 규칙")을 테스트로 강제한다. 모든 도메인 패키지에 적용된다.
 * <p>
 * 계층표는 순환이 없는 방향 그래프이므로, 표에 있는 패키지끼리 새 순환이 생기려면 표에 없는(금지된) 의존이 반드시 생기고
 * 계층 규칙이 그것을 잡는다. 패키지 순환 전용 규칙(slices().beFreeOfCycles())은 기존 위반이 0이 되면 동결 없이 추가한다.
 * 순환 위반 문장에는 허용된 의존 목록까지 들어가 동결하면 허용 방향 변경에도 실패하므로 지금은 쓰지 않는다.
 * <p>
 * 동결 기록(src/test/resources/archunit_store) 관리 규칙은 CLAUDE.md "패키지 구조 규칙 - 자동 검사와 예외"를 따른다.
 * ArchUnit JUnit 5 엔진은 {@code @DisplayName}을 지원하지 않으므로 규칙 이름은 필드명(영문), 주석, {@code .as("한국어")}로 설명한다.
 */
@AnalyzeClasses(packages = "com.devterse.terselog", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String API = "com.devterse.terselog.api.";
    /** 계층표의 패키지(CLAUDE.md "패키지 구조 규칙"). 새 도메인은 여기와 아래 whereLayer 규칙에 함께 추가한다. */
    private static final List<String> LAYERS =
            List.of("config", "comment", "post", "chat", "image", "board", "auth", "user", "common");

    /**
     * 임시 허용: 여러 도메인이 쓰는 보안 도구. 목표상 common에 있어야 하며, common으로 옮기면 이 예외를 지운다.
     * common에서의 의존은 허용하지 않는다(바닥 층이 auth를 알면 common을 거치는 순환이 검사를 빠져나간다).
     */
    private static final DescribedPredicate<JavaClass> SHARED_SECURITY_TOOLS =
            belongToAnyOf(SecurityUtil.class, CustomUserDetails.class, AuthException.class);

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
                    .should().resideInAnyPackage(LAYERS.stream().map(layer -> API + layer + "..").toArray(String[]::new))
                    .as("api 아래 모든 클래스는 계층표의 패키지에 속한다(새 패키지는 CLAUDE.md 계층표와 이 테스트에 먼저 추가)");

    /**
     * 계층표 방향(위에서 아래로만 의존)을 지킨다(SDP, 결과적으로 ADP). 표는 CLAUDE.md "패키지 구조 규칙"과 같아야 한다.
     * 각 층을 "누가 의존해도 되는가"로 적는다. 기존 위반만 동결하고 새 위반은 실패한다.
     */
    @ArchTest
    static final ArchRule layersFollowDependencyTable = freeze(
            definedLayers()
                    .whereLayer("config").mayNotBeAccessedByAnyLayer()
                    .whereLayer("comment").mayOnlyBeAccessedByLayers("config")
                    .whereLayer("post").mayOnlyBeAccessedByLayers("comment", "config")
                    .whereLayer("chat").mayOnlyBeAccessedByLayers("config")
                    .whereLayer("image").mayOnlyBeAccessedByLayers("config")
                    .whereLayer("board").mayOnlyBeAccessedByLayers("post", "comment", "config")
                    .whereLayer("auth").mayOnlyBeAccessedByLayers("config")
                    .whereLayer("user").mayOnlyBeAccessedByLayers("auth", "post", "comment", "chat", "config")
                    .whereLayer("common").mayOnlyBeAccessedByLayers(
                            "config", "comment", "post", "chat", "image", "board", "auth", "user")

                    .ignoreDependency(resideOutsideOfPackage(API + "common.."), SHARED_SECURITY_TOOLS)
                    .as("패키지는 계층표 방향(위에서 아래)으로만 의존한다"))
            .associateViolationLinesVia(IGNORE_CONSTRUCTOR_ARGS_AND_LINE_NUMBERS);

    private static LayeredArchitecture definedLayers() {
        LayeredArchitecture architecture = layeredArchitecture().consideringOnlyDependenciesInLayers();
        for (String layer : LAYERS) {
            architecture = architecture.layer(layer).definedBy(API + layer + "..");
        }
        return architecture;
    }
}
