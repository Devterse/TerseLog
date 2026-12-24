package com.devterse.terselog.support;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;

/** *RedisTest 공통 연결. 스프링 컨텍스트 없이 테스트 전용 Redis 컨테이너({@link TestContainers})에 연결한다. */
public final class RedisTestSupport {

    private RedisTestSupport() {
    }

    public static JedisConnectionFactory connect() {
        return connect(0);
    }

    /** 지정한 Redis DB 인덱스에 연결한다. 스프링 컨텍스트 테스트가 쓰는 DB 0과 키가 섞이지 않게 격리할 때 쓴다 */
    public static JedisConnectionFactory connect(int database) {
        TestContainers.startRedis();
        RedisStandaloneConfiguration config =
                new RedisStandaloneConfiguration(TestContainers.redisHost(), TestContainers.redisPort());
        config.setDatabase(database);
        JedisConnectionFactory factory = new JedisConnectionFactory(config);
        factory.afterPropertiesSet();
        return factory;
    }
}
