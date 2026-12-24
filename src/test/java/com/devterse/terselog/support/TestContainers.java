package com.devterse.terselog.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;

import java.time.Duration;
import java.util.stream.Stream;

/**
 * 테스트 전용 MariaDB·Redis. 처음 필요할 때 한 번 띄워 테스트 실행(JVM) 전체가 함께 쓰고, 끝나면 Testcontainers(Ryuk)가 지운다.
 * 이미지·서버 옵션은 docker-compose.yml과 맞춘다. 임의 포트를 쓰므로 개발용 컨테이너(3306·6379)와 데이터·포트가 겹치지 않는다.
 */
public final class TestContainers {

    private static final int MARIADB_PORT = 3306;
    private static final int REDIS_PORT = 6379;
    private static final String DATABASE = "terselog";
    private static final String DB_USER = "test";
    private static final String DB_PASSWORD = "test-only";

    private static final GenericContainer<?> MARIADB = new GenericContainer<>("mariadb:11.4")
            .withEnv("MARIADB_DATABASE", DATABASE)
            .withEnv("MARIADB_USER", DB_USER)
            .withEnv("MARIADB_PASSWORD", DB_PASSWORD)
            .withEnv("MARIADB_RANDOM_ROOT_PASSWORD", "yes")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci")
            .withExposedPorts(MARIADB_PORT)
            // 초기화용 임시 서버는 TCP를 받지 않으므로 --connect가 성공하면 실제 서버가 뜬 것이다(compose healthcheck와 같음)
            .waitingFor(Wait.forSuccessfulCommand("healthcheck.sh --connect --innodb_initialized")
                    .withStartupTimeout(Duration.ofMinutes(2)));

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7")
            .withExposedPorts(REDIS_PORT);

    private TestContainers() {
    }

    /** 스프링 컨텍스트용. 둘을 동시에 띄워 기다리는 시간을 줄인다(이미 떠 있으면 바로 돌아온다) */
    static void startAll() {
        Startables.deepStart(Stream.of(MARIADB, REDIS)).join();
    }

    static void startRedis() {
        REDIS.start();
    }

    static String jdbcUrl() {
        return "jdbc:mariadb://" + MARIADB.getHost() + ":" + MARIADB.getMappedPort(MARIADB_PORT) + "/" + DATABASE;
    }

    static String dbUser() {
        return DB_USER;
    }

    static String dbPassword() {
        return DB_PASSWORD;
    }

    static String redisHost() {
        return REDIS.getHost();
    }

    static int redisPort() {
        return REDIS.getMappedPort(REDIS_PORT);
    }
}
