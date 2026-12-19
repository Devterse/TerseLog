package com.devterse.terselog.support;

import org.junit.jupiter.api.Assumptions;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;

/**
 * *RedisTest 공통 연결. 주소는 앱과 같은 환경변수(SPRING_DATA_REDIS_HOST/PORT, 기본 localhost:6379)를 쓴다.
 * Redis에 연결되지 않으면 로컬에서는 건너뛰고, CI(환경변수 CI=true)에서는 실패시킨다(조용한 skip 방지).
 */
public final class RedisTestSupport {

    private static final String DEFAULT_HOST = "localhost";
    private static final int DEFAULT_PORT = 6379;

    private RedisTestSupport() {
    }

    public static JedisConnectionFactory connectOrSkip() {
        return connectOrSkip(0);
    }

    /** 지정한 Redis DB 인덱스에 연결한다. 앱·측정 데이터가 있는 DB 0과 키가 섞이지 않게 격리할 때 쓴다 */
    public static JedisConnectionFactory connectOrSkip(int database) {
        String host = envOrDefault("SPRING_DATA_REDIS_HOST", DEFAULT_HOST);
        int port = Integer.parseInt(envOrDefault("SPRING_DATA_REDIS_PORT", String.valueOf(DEFAULT_PORT)));
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        config.setDatabase(database);
        JedisConnectionFactory factory = new JedisConnectionFactory(config);
        factory.afterPropertiesSet();
        Exception cause = null;
        try (var connection = factory.getConnection()) {
            if ("PONG".equalsIgnoreCase(connection.ping())) {
                return factory;
            }
        } catch (Exception e) {
            cause = e;
        }
        factory.destroy();
        String message = "Redis(" + host + ":" + port + ")에 연결할 수 없습니다.";
        if ("true".equalsIgnoreCase(System.getenv("CI"))) {
            throw new IllegalStateException(message + " CI에서는 Redis 테스트를 건너뛰지 않습니다.", cause);
        }
        Assumptions.abort(message + " 로컬이므로 건너뜁니다.");
        return null; // 도달하지 않음
    }

    private static String envOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
