package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * prod 필수 설정값이 비어 있거나 환경변수가 해석되지 않은 채(${...}) 남아 있으면 기동을 실패시킨다.
 * BeanFactoryPostProcessor로 일반 빈(DataSource, JwtProperties, Redis) 생성 전에 검사해 불명확한 오류보다 먼저 실패한다.
 * 값은 로그·예외에 넣지 않고 환경변수 이름만 알린다.
 */
@Component
@Profile("prod")
public class ProdEnvironmentValidator implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final String UNRESOLVED_PLACEHOLDER_PREFIX = "${";
    private static final String WILDCARD = "*";
    private static final String SCHEME_SEPARATOR = "://";
    // 와일드카드 라벨(맨 왼쪽) 오른쪽에 필요한 고정 라벨 수. *.example.com(example, com)은 허용하고 *, *.com은 거부한다
    private static final int MIN_FIXED_LABELS_WITH_WILDCARD = 2;
    // .env.example에 공개된 로컬 개발용 JWT secret. 운영에서 쓰면 누구나 토큰을 위조할 수 있다
    static final String JWT_SECRET_KEY = "app.jwt.secret";
    static final String LOCAL_EXAMPLE_JWT_SECRET = "dGVyc2Vsb2ctbG9jYWwtZGV2LW9ubHktand0LXNlY3JldC1kby1ub3QtdXNlLWluLXByb2Q=";
    // .env.example에 공개된 로컬 관리자 예시 비밀번호. 운영 첫 관리자가 이 값이면 누구나 로그인할 수 있다(ADMIN_PASSWORD는 선택 값이라 필수 목록에는 넣지 않는다)
    static final String ADMIN_PASSWORD_KEY = "app.admin.password";
    static final String LOCAL_EXAMPLE_ADMIN_PASSWORD = "terselog-local-admin";
    // SMTP를 줬는데 비밀번호 재설정 링크·보내는 사람이 없으면 재설정이 조용히 503이 되므로 기동을 막는다. 링크에는 토큰이 담기므로 https만 허용한다
    static final String MAIL_HOST_KEY = "spring.mail.host";
    static final String PASSWORD_RESET_LINK_BASE_KEY = "app.password-reset.link-base";
    static final String PASSWORD_RESET_MAIL_FROM_KEY = "app.password-reset.mail-from";
    static final String EMAIL_VERIFICATION_REQUIRED_KEY = "app.email-verification.required";
    static final String EMAIL_VERIFICATION_LINK_BASE_KEY = "app.email-verification.link-base";
    static final String EMAIL_VERIFICATION_MAIL_FROM_KEY = "app.email-verification.mail-from";
    static final String OAUTH_REDIRECT_BASE_KEY = "app.oauth.redirect-base";
    private static final String HTTPS_PREFIX = "https://";

    // 설정 키 → 주입할 환경변수 이름
    private static final List<Map.Entry<String, String>> REQUIRED_PROPERTIES = List.of(
            Map.entry("spring.datasource.url", "SPRING_DATASOURCE_URL"),
            Map.entry("spring.datasource.username", "SPRING_DATASOURCE_USERNAME"),
            Map.entry("spring.datasource.password", "SPRING_DATASOURCE_PASSWORD"),
            Map.entry("spring.data.redis.host", "SPRING_DATA_REDIS_HOST"),
            Map.entry(JWT_SECRET_KEY, "JWT_SECRET")
    );

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        // Binder는 해석되지 않은 ${...}를 예외 없이 문자열 그대로 돌려준다(Environment.getProperty는 예외를 던진다)
        Binder binder = Binder.get(environment);
        List<String> missing = REQUIRED_PROPERTIES.stream()
                .filter(entry -> isMissing(binder.bind(entry.getKey(), String.class).orElse(null)))
                .map(Map.Entry::getValue)
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("prod 필수 환경변수 누락: " + String.join(", ", missing));
        }
        validateJwtSecret(binder);
        validateAdminPassword(binder);
        validateCorsOriginPatterns(binder);
        validatePasswordResetMail(binder);
        validateEmailVerificationMail(binder);
        validateOAuth(binder);
        validateManagementPort(environment);
    }

    // 구글·GitHub 로그인은 선택이다(키가 둘 다 없으면 꺼진다). 하나만 있거나 돌아올 주소가 없으면 조용히 꺼지므로 기동을 막는다
    private static void validateOAuth(Binder binder) {
        boolean enabled = false;
        for (OAuthProvider provider : OAuthProvider.values()) {
            String key = "app.oauth.providers." + provider.path();
            boolean noId = isMissing(binder.bind(key + ".client-id", String.class).orElse(null));
            boolean noSecret = isMissing(binder.bind(key + ".client-secret", String.class).orElse(null));
            if (noId != noSecret) {
                throw new IllegalStateException(provider + "_CLIENT_ID와 " + provider + "_CLIENT_SECRET은 함께 넣거나 함께 비워야 합니다");
            }
            enabled |= !noId;
        }
        if (enabled && !binder.bind(OAUTH_REDIRECT_BASE_KEY, String.class).orElse("").trim().startsWith(HTTPS_PREFIX)) {
            throw new IllegalStateException("구글·GitHub 로그인을 켜려면 APP_OAUTH_REDIRECT_BASE에 https:// 주소가 필요합니다");
        }
    }

    // SecurityConfig는 Actuator(health·info·metrics)를 인증 없이 연다. 관리 포트가 앱 포트와 같으면(설정이 없을 때 포함)
    // 공개 경로(Caddy가 프록시하는 앱 포트)에서 metrics가 열리므로 기동을 막는다. 판정은 SecurityConfig의 EndpointRequest와 같은 Boot 기준을 쓴다
    // (DISABLED = 음수 포트는 Actuator HTTP가 꺼져 공개될 것이 없으므로 허용한다)
    private static void validateManagementPort(Environment environment) {
        if (ManagementPortType.get(environment) == ManagementPortType.SAME) {
            throw new IllegalStateException("MANAGEMENT_SERVER_PORT는 앱 포트(SERVER_PORT, 기본 8080)와 다른 값이어야 합니다(Actuator 비공개)");
        }
    }

    // 인증을 요구하는데 메일을 보낼 수 없으면 새 회원이 아무도 로그인할 수 없으므로 기동을 막는다
    private static void validateEmailVerificationMail(Binder binder) {
        if (!binder.bind(EMAIL_VERIFICATION_REQUIRED_KEY, Boolean.class).orElse(true)) {
            return;
        }
        String linkBase = binder.bind(EMAIL_VERIFICATION_LINK_BASE_KEY, String.class).orElse(null);
        List<String> missing = new ArrayList<>();
        if (isMissing(binder.bind(MAIL_HOST_KEY, String.class).orElse(null))) missing.add("SPRING_MAIL_HOST");
        if (isMissing(linkBase)) missing.add("APP_EMAIL_VERIFICATION_LINK_BASE");
        if (isMissing(binder.bind(EMAIL_VERIFICATION_MAIL_FROM_KEY, String.class).orElse(null))) missing.add("APP_MAIL_FROM");
        if (!missing.isEmpty()) {
            throw new IllegalStateException("이메일 인증(APP_EMAIL_VERIFICATION_REQUIRED, 기본 true)에 필요한 환경변수 누락: "
                    + String.join(", ", missing) + " (메일 없이 운영하려면 APP_EMAIL_VERIFICATION_REQUIRED=false)");
        }
        if (!linkBase.trim().startsWith(HTTPS_PREFIX)) {
            throw new IllegalStateException("APP_EMAIL_VERIFICATION_LINK_BASE는 https:// 주소여야 합니다");
        }
    }

    private static void validatePasswordResetMail(Binder binder) {
        if (isMissing(binder.bind(MAIL_HOST_KEY, String.class).orElse(null))) {
            return;
        }
        String linkBase = binder.bind(PASSWORD_RESET_LINK_BASE_KEY, String.class).orElse(null);
        List<String> missing = new ArrayList<>();
        if (isMissing(linkBase)) missing.add("APP_PASSWORD_RESET_LINK_BASE");
        if (isMissing(binder.bind(PASSWORD_RESET_MAIL_FROM_KEY, String.class).orElse(null))) missing.add("APP_MAIL_FROM");
        if (!missing.isEmpty()) {
            throw new IllegalStateException("SPRING_MAIL_HOST를 지정하면 함께 필요한 환경변수 누락: " + String.join(", ", missing));
        }
        if (!linkBase.trim().startsWith(HTTPS_PREFIX)) {
            throw new IllegalStateException("APP_PASSWORD_RESET_LINK_BASE는 https:// 주소여야 합니다");
        }
    }

    private static void validateJwtSecret(Binder binder) {
        String secret = binder.bind(JWT_SECRET_KEY, String.class).orElse("");
        if (LOCAL_EXAMPLE_JWT_SECRET.equals(secret.trim())) {
            throw new IllegalStateException("JWT_SECRET에 .env.example의 로컬 예시값은 사용할 수 없습니다");
        }
    }

    private static void validateAdminPassword(Binder binder) {
        String password = binder.bind(ADMIN_PASSWORD_KEY, String.class).orElse("");
        if (LOCAL_EXAMPLE_ADMIN_PASSWORD.equals(password.trim())) {
            throw new IllegalStateException("ADMIN_PASSWORD에 .env.example의 로컬 예시값은 사용할 수 없습니다");
        }
    }

    private static void validateCorsOriginPatterns(Binder binder) {
        String[] patterns = binder.bind(SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY, String[].class).orElse(new String[0]);
        if (Arrays.stream(patterns).anyMatch(ProdEnvironmentValidator::isTooBroadOriginPattern)) {
            throw new IllegalStateException("APP_CORS_ALLOWED_ORIGIN_PATTERNS의 호스트 와일드카드는 'https://*.example.com'처럼 맨 왼쪽 라벨에만, 오른쪽에 고정 라벨 2개 이상과 함께 쓸 수 있습니다");
        }
    }

    /**
     * credentials 허용 CORS에서 사실상 모든(또는 아무나 등록할 수 있는) Origin을 허용하게 되는 패턴인지.
     * 호스트의 와일드카드는 맨 왼쪽 라벨에만 허용하고, 그 오른쪽 라벨은 모두 와일드카드 없는(비어 있지 않은) 고정 라벨이 2개 이상이어야 한다.
     * 오른쪽이나 가운데 라벨의 와일드카드는 등록 가능 도메인 자체를 바꿀 수 있어(남이 등록한 도메인과 일치) 거부한다.
     * 거부: {@code *}, {@code https://*}, {@code *:*}, {@code https://*:*}, {@code https://*.com}, {@code https://*example.com},
     * {@code https://example.*}, {@code https://www.example.*}, {@code https://app.*.com}.
     * 허용: {@code https://*.example.com}, {@code https://*.app.example.com}, {@code http://localhost:*}(포트만 와일드카드).
     * 한계: {@code https://*.co.kr}처럼 공개 접미사 아래 와일드카드는 구분하지 않는다.
     */
    static boolean isTooBroadOriginPattern(String pattern) {
        String host = pattern.trim();
        int schemeEnd = host.indexOf(SCHEME_SEPARATOR);
        if (schemeEnd >= 0) {
            host = host.substring(schemeEnd + SCHEME_SEPARATOR.length());
        }
        // IPv6 리터럴([::1])은 와일드카드가 없으므로 포트 제거 대상에서 뺀다
        if (!host.startsWith("[")) {
            int portStart = host.indexOf(':');
            if (portStart >= 0) {
                host = host.substring(0, portStart);
            }
        }
        if (!host.contains(WILDCARD)) {
            return false;
        }
        // limit -1: 끝의 빈 라벨(example.com.)도 남겨 빈 라벨로 거부한다
        String[] labels = host.split("\\.", -1);
        long fixedLabelsRight = Arrays.stream(labels, 1, labels.length)
                .filter(label -> !label.isEmpty() && !label.contains(WILDCARD))
                .count();
        // 맨 왼쪽을 뺀 모든 라벨이 고정 라벨이어야 하고, 그 수가 최소 개수 이상이어야 한다
        return fixedLabelsRight != labels.length - 1 || fixedLabelsRight < MIN_FIXED_LABELS_WITH_WILDCARD;
    }

    private static boolean isMissing(String value) {
        return !StringUtils.hasText(value) || value.startsWith(UNRESOLVED_PLACEHOLDER_PREFIX);
    }
}
