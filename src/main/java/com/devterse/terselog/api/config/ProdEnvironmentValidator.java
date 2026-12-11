package com.devterse.terselog.api.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * prod 필수 설정값이 비어 있거나 환경변수가 해석되지 않은 채(${...}) 남아 있으면 기동을 실패시킨다.
 * BeanFactoryPostProcessor로 일반 빈(DataSource, JwtConfig, Redis) 생성 전에 검사해 불명확한 오류보다 먼저 실패한다.
 * 값은 로그·예외에 넣지 않고 환경변수 이름만 알린다.
 */
@Component
@Profile("prod")
public class ProdEnvironmentValidator implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final String UNRESOLVED_PLACEHOLDER_PREFIX = "${";
    // credentials 허용 CORS에서 모든 Origin을 허용하게 되는 패턴
    private static final String WILDCARD_ORIGIN_PATTERN = "*";
    // .env.example에 공개된 로컬 개발용 JWT secret. 운영에서 쓰면 누구나 토큰을 위조할 수 있다
    static final String LOCAL_EXAMPLE_JWT_SECRET = "dGVyc2Vsb2ctbG9jYWwtZGV2LW9ubHktand0LXNlY3JldC1kby1ub3QtdXNlLWluLXByb2Q=";

    // 설정 키 → 주입할 환경변수 이름
    private static final List<Map.Entry<String, String>> REQUIRED_PROPERTIES = List.of(
            Map.entry("spring.datasource.url", "SPRING_DATASOURCE_URL"),
            Map.entry("spring.datasource.username", "SPRING_DATASOURCE_USERNAME"),
            Map.entry("spring.datasource.password", "SPRING_DATASOURCE_PASSWORD"),
            Map.entry("spring.data.redis.host", "SPRING_DATA_REDIS_HOST"),
            Map.entry("jwt.secret", "JWT_SECRET")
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
        validateCorsOriginPatterns(binder);
    }

    private static void validateJwtSecret(Binder binder) {
        String secret = binder.bind("jwt.secret", String.class).orElse("");
        if (LOCAL_EXAMPLE_JWT_SECRET.equals(secret.trim())) {
            throw new IllegalStateException("JWT_SECRET에 .env.example의 로컬 예시값은 사용할 수 없습니다");
        }
    }

    private static void validateCorsOriginPatterns(Binder binder) {
        String[] patterns = binder.bind(SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY, String[].class).orElse(new String[0]);
        if (Arrays.stream(patterns).anyMatch(pattern -> WILDCARD_ORIGIN_PATTERN.equals(pattern.trim()))) {
            throw new IllegalStateException("APP_CORS_ALLOWED_ORIGIN_PATTERNS에 '*'는 사용할 수 없습니다");
        }
    }

    private static boolean isMissing(String value) {
        return !StringUtils.hasText(value) || value.startsWith(UNRESOLVED_PLACEHOLDER_PREFIX);
    }
}
