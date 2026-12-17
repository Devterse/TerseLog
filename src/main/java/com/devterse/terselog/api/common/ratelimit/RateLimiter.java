package com.devterse.terselog.api.common.ratelimit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 고정 창(fixed window) 요청 횟수 제한. Redis {@code rate:{key}}를 Lua 하나로 INCR하고, 창의 첫 요청에서만 TTL을 건다.
 * 여러 도메인(게시글·댓글 등록 등)이 같은 방식으로 쓰는 도구라 common에 둔다. 한도·창은 호출하는 도메인이 설정값으로 정한다.
 * <p>
 * Redis 오류 시에는 요청을 허용한다(fail-open). 제한은 도배 방지용이라, Redis 장애로 글·댓글 등록 전체가 막히는 것보다 낫다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiter {

    public static final String KEY_PREFIX = "rate:";

    // TTL이 없는 키(새 키 또는 비정상 상태)에만 TTL을 건다. 요청마다 늘리지 않으므로 창이 끝나면 한도가 풀린다
    private static final RedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /**
     * 요청 하나를 센다. 창(window) 안에서 limit번째 요청까지 true, 넘으면 false를 반환한다. Redis 오류 시 true.
     *
     * @param key {@link #KEY_PREFIX} 뒤에 붙일 키(예: {@code post:create:user:1})
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        try {
            Long count = redisTemplate.execute(INCREMENT_SCRIPT, List.of(KEY_PREFIX + key), String.valueOf(window.toMillis()));
            return count == null || count <= limit;
        } catch (DataAccessException e) {
            log.warn("요청 횟수 제한 확인 실패로 요청을 허용함", e);
            return true;
        }
    }
}
