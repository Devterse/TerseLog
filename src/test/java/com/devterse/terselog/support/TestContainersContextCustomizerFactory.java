package com.devterse.terselog.support;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

import java.util.Base64;
import java.util.List;

/**
 * 모든 스프링 테스트 컨텍스트(@SpringBootTest, @DataJpaTest)를 {@link TestContainers}에 연결한다(META-INF/spring.factories로 등록).
 * 테스트 클래스마다 설정을 붙이지 않아도 되고, 컨텍스트를 띄우지 않는 단위 테스트는 컨테이너를 기다리지 않는다.
 * 로컬 .env가 테스트 결과를 바꾸지 않게 .env에서 오는 값(DB 접속, JWT 키, 첫 관리자, 소셜 로그인 키)도 모두 덮어쓴다.
 */
public class TestContainersContextCustomizerFactory implements ContextCustomizerFactory {

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        return new TestContainersContextCustomizer();
    }

    /** 컨텍스트 캐시 키에 들어가므로 값이 같으면 equals도 같은 record로 둔다(다르면 테스트 클래스마다 컨텍스트가 새로 뜬다) */
    private record TestContainersContextCustomizer() implements ContextCustomizer {

        // 테스트에서만 쓰는 고정 키(HS256 최소 32바이트)
        private static final String JWT_SECRET =
                Base64.getEncoder().encodeToString("test-only-jwt-secret-test-only-jwt-secret".getBytes());

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            TestContainers.startAll();
            TestPropertyValues.of(
                    "spring.datasource.url=" + TestContainers.jdbcUrl(),
                    "spring.datasource.username=" + TestContainers.dbUser(),
                    "spring.datasource.password=" + TestContainers.dbPassword(),
                    "spring.data.redis.host=" + TestContainers.redisHost(),
                    "spring.data.redis.port=" + TestContainers.redisPort(),
                    "app.jwt.secret=" + JWT_SECRET,
                    // 첫 관리자를 만들지 않는다('마지막 관리자' 테스트는 활성 관리자가 없는 DB에서 시작해야 한다)
                    "app.admin.email=", "app.admin.nickname=", "app.admin.password=",
                    // 소셜 로그인은 꺼 둔다(실제 구글·GitHub를 부르지 않는다). 켜서 보는 테스트는 가짜 제공자 주소와 함께 직접 켠다
                    "GOOGLE_CLIENT_ID=", "GOOGLE_CLIENT_SECRET=", "GITHUB_CLIENT_ID=", "GITHUB_CLIENT_SECRET="
            ).applyTo(context);
        }
    }
}
