package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Locale;

/**
 * 로그인 연속 실패 횟수(무작위 대입 방지용).
 * <ul>
 *   <li>{@code login:fail:{소문자 username}} → 연속 실패 횟수 (마지막 실패부터 {@code app.login.lock-duration} 동안 유지)</li>
 * </ul>
 * 실패 횟수가 {@code app.login.max-failures} 이상이면 잠금 상태다. 로그인에 성공하면 초기화한다.
 * 계정 존재 여부와 관계없이 username 기준으로 센다(없는 계정도 같은 응답이 나가도록).
 * username은 소문자로 맞춘다. DB 정렬 규칙이 대소문자를 구분하지 않아 대소문자만 바꿔 제한을 우회하지 못하게 한다.
 */
@Repository
public class LoginAttemptRepository {

    public static final String MAX_FAILURES_KEY = "app.login.max-failures";
    public static final String LOCK_DURATION_KEY = "app.login.lock-duration";

    private final StringRedisTemplate redisTemplate;
    private final int maxFailures;
    private final Duration lockDuration;

    public LoginAttemptRepository(StringRedisTemplate redisTemplate,
                                  @Value("${" + MAX_FAILURES_KEY + "}") int maxFailures,
                                  @Value("${" + LOCK_DURATION_KEY + "}") Duration lockDuration) {
        this.redisTemplate = redisTemplate;
        this.maxFailures = maxFailures;
        this.lockDuration = lockDuration;
    }

    public boolean isLocked(String username) {
        String count = redisTemplate.opsForValue().get(key(username));
        return count != null && Long.parseLong(count) >= maxFailures;
    }

    // INCR은 원자적이라 동시 실패도 모두 센다. TTL은 실패할 때마다 다시 건다(마지막 실패 기준 잠금)
    public void recordFailure(String username) {
        String key = key(username);
        redisTemplate.opsForValue().increment(key);
        redisTemplate.expire(key, lockDuration);
    }

    public void reset(String username) {
        redisTemplate.delete(key(username));
    }

    private String key(String username) {
        return AuthConstants.REDIS_LOGIN_FAILURE_PREFIX + username.toLowerCase(Locale.ROOT);
    }
}
