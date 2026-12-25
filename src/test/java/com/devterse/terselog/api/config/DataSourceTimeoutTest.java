package com.devterse.terselog.api.config;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** application.properties의 DB 연결 대기 시간이 Hikari에 반영되는지 확인한다(DB에 접속하지 않는다). */
class DataSourceTimeoutTest {

    private static final long FRONT_TIMEOUT_MS = 15_000;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class))
            .withPropertyValues("spring.datasource.url=jdbc:mariadb://localhost:1/none",
                    "spring.datasource.username=none", "spring.datasource.password=none");

    @Test
    @DisplayName("DB 연결 대기는 프론트 대기 시간(15초)보다 짧고, 연결 확인 시간은 연결 대기보다 짧다")
    void connectionTimeoutIsShorterThanFrontTimeout() {
        runner.run(context -> {
            HikariDataSource dataSource = context.getBean(HikariDataSource.class);

            assertThat(dataSource.getConnectionTimeout()).isLessThan(FRONT_TIMEOUT_MS);
            assertThat(dataSource.getValidationTimeout()).isLessThan(dataSource.getConnectionTimeout());
        });
    }

    @Test
    @DisplayName("socketTimeout은 프론트 대기 시간(15초)보다 짧고 락 대기(초)보다 길다")
    void socketTimeoutSitsBetweenLockWaitAndFrontTimeout() {
        runner.run(context -> {
            long[] values = socketTimeoutAndLockWait(context.getBean(HikariDataSource.class));

            assertThat(values[0]).isPositive().isLessThan(FRONT_TIMEOUT_MS);
            assertThat(values[1] * 1000).as("락 대기가 socketTimeout보다 짧아야 409로 끝난다").isLessThan(values[0]);
        });
    }

    @Test
    @DisplayName("prod 프로필에서도 socketTimeout·락 대기 속성이 남는다(공통 구역 배치)")
    void socketTimeoutSurvivesProdProfile() {
        runner.withPropertyValues("spring.profiles.active=prod").run(context -> {
            long[] values = socketTimeoutAndLockWait(context.getBean(HikariDataSource.class));

            assertThat(values[0]).isPositive().isLessThan(FRONT_TIMEOUT_MS);
            assertThat(values[1]).isPositive();
        });
    }

    private static long[] socketTimeoutAndLockWait(HikariDataSource ds) {
        java.util.Properties props = ds.getDataSourceProperties();
        String session = props.getProperty("sessionVariables");
        assertThat(session).as("sessionVariables").contains("innodb_lock_wait_timeout=");
        long lockWait = Long.parseLong(session.substring(session.indexOf("innodb_lock_wait_timeout=") + 25).split("[,;]")[0].trim());
        return new long[]{Long.parseLong(props.getProperty("socketTimeout")), lockWait};
    }
}
