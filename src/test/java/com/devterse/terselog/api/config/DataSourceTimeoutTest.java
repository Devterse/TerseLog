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
}
