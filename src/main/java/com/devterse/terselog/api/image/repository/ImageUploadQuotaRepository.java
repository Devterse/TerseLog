package com.devterse.terselog.api.image.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.List;

/**
 * 회원별 이미지 업로드 한도.
 * <ul>
 *   <li>{@code image:upload:{userId}} → Hash {@code count}(개수), {@code bytes}(저장한 바이트) (TTL = {@code app.image.quota-window}, 첫 업로드부터)</li>
 * </ul>
 * 한도 확인과 증가를 Lua 스크립트 하나로 원자 실행해 동시 업로드도 한도를 넘지 못한다.
 */
@Repository
public class ImageUploadQuotaRepository {

    public static final String DAILY_MAX_COUNT_KEY = "app.image.daily-max-count";
    public static final String DAILY_MAX_BYTES_KEY = "app.image.daily-max-bytes";
    public static final String QUOTA_WINDOW_KEY = "app.image.quota-window";
    private static final String KEY_PREFIX = "image:upload:";
    private static final String FIELD_COUNT = "count";
    private static final String FIELD_BYTES = "bytes";

    // 더해도 한도 안이면 개수·바이트를 늘리고 1, 넘으면 늘리지 않고 0. TTL은 키가 처음 생길 때(또는 TTL이 없을 때)만 건다
    private static final RedisScript<Long> RESERVE_SCRIPT = new DefaultRedisScript<>("""
            local count = tonumber(redis.call('HGET', KEYS[1], ARGV[1]) or '0')
            local bytes = tonumber(redis.call('HGET', KEYS[1], ARGV[2]) or '0')
            local size = tonumber(ARGV[5])
            if count + 1 > tonumber(ARGV[3]) or bytes + size > tonumber(ARGV[4]) then
                return 0
            end
            redis.call('HINCRBY', KEYS[1], ARGV[1], 1)
            redis.call('HINCRBY', KEYS[1], ARGV[2], size)
            if redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[6])
            end
            return 1
            """, Long.class);

    // 저장 실패 시 예약을 되돌린다. 그 사이 키가 만료됐으면 음수 키를 만들지 않도록 아무것도 하지 않는다
    private static final RedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then
                return 0
            end
            redis.call('HINCRBY', KEYS[1], ARGV[1], -1)
            redis.call('HINCRBY', KEYS[1], ARGV[2], -tonumber(ARGV[3]))
            return 1
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final long maxCount;
    private final long maxBytes;
    private final Duration window;

    public ImageUploadQuotaRepository(StringRedisTemplate redisTemplate,
                                      @Value("${" + DAILY_MAX_COUNT_KEY + "}") long maxCount,
                                      @Value("${" + DAILY_MAX_BYTES_KEY + "}") DataSize maxBytes,
                                      @Value("${" + QUOTA_WINDOW_KEY + "}") Duration window) {
        this.redisTemplate = redisTemplate;
        this.maxCount = maxCount;
        this.maxBytes = maxBytes.toBytes();
        this.window = window;
    }

    /** 디코드 같은 비싼 작업 전에 이미 한도에 닿았는지 확인한다(최종 판정은 tryReserve) */
    public boolean isExhausted(Long userId) {
        List<Object> values = redisTemplate.opsForHash().multiGet(key(userId), List.of(FIELD_COUNT, FIELD_BYTES));
        return toLong(values.get(0)) >= maxCount || toLong(values.get(1)) >= maxBytes;
    }

    /** 한도 안이면 업로드 1개와 size 바이트를 예약하고 true, 넘으면 예약하지 않고 false */
    public boolean tryReserve(Long userId, long size) {
        Long result = redisTemplate.execute(RESERVE_SCRIPT, List.of(key(userId)),
                FIELD_COUNT, FIELD_BYTES, String.valueOf(maxCount), String.valueOf(maxBytes),
                String.valueOf(size), String.valueOf(window.toMillis()));
        return result != null && result == 1L;
    }

    public void release(Long userId, long size) {
        redisTemplate.execute(RELEASE_SCRIPT, List.of(key(userId)), FIELD_COUNT, FIELD_BYTES, String.valueOf(size));
    }

    private static String key(Long userId) {
        return KEY_PREFIX + userId;
    }

    private static long toLong(Object value) {
        return value == null ? 0L : Long.parseLong(value.toString());
    }
}
