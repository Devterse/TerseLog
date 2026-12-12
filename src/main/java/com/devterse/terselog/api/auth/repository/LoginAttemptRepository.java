package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * 로그인 시도 횟수(무작위 대입 방지용).
 * <ul>
 *   <li>{@code login:fail:user:{userId}} → 있는 회원의 시도 횟수</li>
 *   <li>{@code login:fail:name:{정규화한 입력}} → 없는 회원의 시도 횟수(앞뒤 공백 제거 + 소문자)</li>
 * </ul>
 * 있는 회원은 id로 센다. DB 정렬 규칙(utf8mb4_unicode_ci)이 대소문자·뒤 공백·악센트를 무시하므로
 * 입력값으로 세면 같은 회원에 대해 키를 무한히 바꿔 제한을 우회할 수 있다.
 * 없는 회원도 같은 제한을 걸어, 같은 입력을 반복할 때 응답(429 여부)으로 계정 존재 여부가 드러나지 않게 한다.
 * 한계: 악센트 등 변형 입력을 바꿔 가며 보내면 있는 회원만 한 키로 모여 존재 여부를 추측할 수 있다
 * (회원가입의 아이디 중복 응답으로도 이미 알 수 있는 정보라 허용한다).
 * 비밀번호 비교 전에 시도를 먼저 세고({@link #tryAttempt}), 로그인에 성공하면 초기화한다.
 * <p>
 * 비밀번호 변경의 현재 비밀번호 확인도 같은 방식·같은 한도로 센다({@link #passwordChangeKey},
 * {@code pwchange:fail:user:{userId}}). 탈취한 Access Token으로 현재 비밀번호를 무작위 대입하는 것을 막는다.
 * 로그인 키와 분리해, 한쪽 잠금이 다른 쪽에 영향을 주지 않게 한다.
 */
@Repository
public class LoginAttemptRepository {

    public static final String MAX_FAILURES_KEY = "app.login.max-failures";
    public static final String LOCK_DURATION_KEY = "app.login.lock-duration";

    // INCR과 TTL 설정을 원자적으로 실행한다. TTL은 허용된 시도마다 다시 걸고(마지막 실패 기준 잠금),
    // 잠긴 뒤의 시도는 TTL을 늘리지 않는다. TTL이 없는 키(비정상 상태)는 영구 잠금이 되지 않게 TTL을 건다
    private static final RedisScript<Long> ATTEMPT_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count <= tonumber(ARGV[1]) or redis.call('PTTL', KEYS[1]) < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[2])
            end
            return count
            """, Long.class);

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

    /** 회원을 찾았으면 id, 없으면 정규화한 입력으로 잠금 키를 만든다 */
    public static String key(Long userId, String username) {
        if (userId != null) {
            return AuthConstants.REDIS_LOGIN_FAILURE_USER_PREFIX + userId;
        }
        return AuthConstants.REDIS_LOGIN_FAILURE_NAME_PREFIX + username.strip().toLowerCase(Locale.ROOT);
    }

    /** 비밀번호 변경(현재 비밀번호 확인)의 시도 키. 로그인한 본인만 호출하므로 회원 id로만 센다 */
    public static String passwordChangeKey(Long userId) {
        return AuthConstants.REDIS_PASSWORD_CHANGE_FAILURE_USER_PREFIX + userId;
    }

    /**
     * 비밀번호 비교 전에 시도를 하나 센다. 잠금 기간 안에서 max-failures번째 시도까지 허용하고,
     * 그 다음 시도부터 false(잠금)를 돌려준다. 동시 요청도 INCR 결과로 순서가 정해져 한도를 넘지 못한다.
     */
    public boolean tryAttempt(String key) {
        Long count = redisTemplate.execute(ATTEMPT_SCRIPT, List.of(key),
                String.valueOf(maxFailures), String.valueOf(lockDuration.toMillis()));
        return count != null && count <= maxFailures;
    }

    public void reset(String key) {
        redisTemplate.delete(key);
    }
}
