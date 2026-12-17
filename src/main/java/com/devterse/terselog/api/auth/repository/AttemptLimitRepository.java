package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * 로그인·비밀번호 변경의 비밀번호 확인 시도 횟수(무작위 대입 방지용).
 * <ul>
 *   <li>{@code login:fail:user:{userId}:ip:{ip}} → 있는 회원에 대한 그 IP의 시도 횟수(한도 {@code app.login.max-failures})</li>
 *   <li>{@code login:fail:name:{정규화한 입력}:ip:{ip}} → 없는 회원에 대한 그 IP의 시도 횟수(앞뒤 공백 제거 + 소문자, 같은 한도)</li>
 *   <li>{@code login:fail:ip:{ip}} → 그 IP의 모든 아이디 실패 합계(한도 {@code app.login.ip-max-failures})</li>
 * </ul>
 * 회원 키에 IP를 넣어, 남의 아이디로 일부러 틀려도 공격자의 IP에서만 잠기고 본인은 다른 IP에서 로그인할 수 있게 한다.
 * IP를 넣으면 여러 아이디를 돌아가며 대입하는 공격은 회원 키로 막을 수 없으므로 IP 전체 한도를 함께 건다.
 * IP 키는 비교 전에 세고({@link #tryIpAttempt}), 로그인에 성공하거나 회원 키 잠금으로 비교 없이 거부하면 그 시도만 되돌린다({@link #undoIpAttempt}).
 * 성공해도 초기화하지 않아, 자기 계정 로그인 성공으로 다른 아이디의 실패 합계를 지울 수 없다.
 * IP 키의 TTL은 고정 창이다(키가 처음 생길 때만 건다). 시도마다 TTL을 다시 걸면 NAT 뒤 여러 사용자의 성공·실패가
 * 이어지는 동안 실패 합계가 만료되지 않아 그 IP 전체가 잠긴다. 회원 키는 마지막 실패 기준(시도마다 다시 건다)이다.
 * 한계: 여러 IP(봇넷, IPv6 대역)를 쓰는 분산 대입은 막지 못한다.
 * <p>
 * 있는 회원은 id로 센다. DB 정렬 규칙(utf8mb4_unicode_ci)이 대소문자·뒤 공백·악센트를 무시하므로
 * 입력값으로 세면 같은 회원에 대해 키를 무한히 바꿔 제한을 우회할 수 있다.
 * 없는 회원도 같은 제한을 걸어, 같은 입력을 반복할 때 응답(429 여부)으로 계정 존재 여부가 드러나지 않게 한다.
 * 한계: 악센트 등 변형 입력을 바꿔 가며 보내면 있는 회원만 한 키로 모여 존재 여부를 추측할 수 있다
 * (회원가입의 아이디 중복 응답으로도 이미 알 수 있는 정보라 허용한다).
 * 비밀번호 비교 전에 시도를 먼저 세고({@link #tryAttempt}), 로그인에 성공하면 초기화한다.
 * <p>
 * 비밀번호 변경·계정 변경의 현재 비밀번호 확인도 같은 방식·같은 한도로 센다({@link #passwordChangeKey},
 * {@code pwchange:fail:user:{userId}}). 탈취한 Access Token으로 현재 비밀번호를 무작위 대입하는 것을 막는다.
 * 로그인 키와 분리해, 한쪽 잠금이 다른 쪽에 영향을 주지 않게 한다. 한도를 처음 넘으면 호출하는 쪽이
 * 그 회원의 모든 세션을 끊는다({@link AttemptResult#LOCKED_NOW}).
 */
@Repository
public class AttemptLimitRepository {

    public static final String MAX_FAILURES_KEY = "app.login.max-failures";
    public static final String LOCK_DURATION_KEY = "app.login.lock-duration";
    public static final String IP_MAX_FAILURES_KEY = "app.login.ip-max-failures";
    // getRemoteAddr()가 비어 있는 비정상 요청도 한 키로 센다
    private static final String UNKNOWN_IP = "unknown";

    // INCR과 TTL 설정을 원자적으로 실행한다. ARGV[3]이 SLIDING이면 허용된 시도마다 TTL을 다시 걸고(마지막 실패 기준 잠금),
    // 잠긴 뒤의 시도는 TTL을 늘리지 않는다. FIXED면 키가 처음 생길 때만 건다(고정 창).
    // 어느 쪽이든 TTL이 없는 키(새 키 또는 비정상 상태)는 영구 잠금이 되지 않게 TTL을 건다
    private static final RedisScript<Long> ATTEMPT_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if redis.call('PTTL', KEYS[1]) < 0
                    or (ARGV[3] == 'SLIDING' and count <= tonumber(ARGV[1])) then
                redis.call('PEXPIRE', KEYS[1], ARGV[2])
            end
            return count
            """, Long.class);
    private static final String WINDOW_SLIDING = "SLIDING";
    private static final String WINDOW_FIXED = "FIXED";

    // 키가 있을 때만 1 줄인다(만료된 키를 -1로 새로 만들지 않는다)
    private static final RedisScript<Long> UNDO_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
                return redis.call('DECR', KEYS[1])
            end
            return 0
            """, Long.class);

    /** 시도 결과. LOCKED_NOW는 이번 시도로 한도를 처음 넘은 경우(잠금 기간마다 한 번)다 */
    public enum AttemptResult {
        ALLOWED, LOCKED_NOW, LOCKED
    }

    private final StringRedisTemplate redisTemplate;
    private final int maxFailures;
    private final Duration lockDuration;
    private final int ipMaxFailures;

    public AttemptLimitRepository(StringRedisTemplate redisTemplate,
                                  @Value("${" + MAX_FAILURES_KEY + "}") int maxFailures,
                                  @Value("${" + LOCK_DURATION_KEY + "}") Duration lockDuration,
                                  @Value("${" + IP_MAX_FAILURES_KEY + "}") int ipMaxFailures) {
        this.redisTemplate = redisTemplate;
        this.maxFailures = maxFailures;
        this.lockDuration = lockDuration;
        this.ipMaxFailures = ipMaxFailures;
    }

    /** 회원을 찾았으면 id, 없으면 정규화한 입력에 클라이언트 IP를 붙여 잠금 키를 만든다 */
    public static String key(Long userId, String username, String clientIp) {
        String account = userId != null
                ? AuthConstants.REDIS_LOGIN_FAILURE_USER_PREFIX + userId
                : AuthConstants.REDIS_LOGIN_FAILURE_NAME_PREFIX + username.strip().toLowerCase(Locale.ROOT);
        return account + AuthConstants.REDIS_LOGIN_FAILURE_IP_SEGMENT + normalizeIp(clientIp);
    }

    /** 같은 IP의 모든 아이디 시도를 합쳐 세는 키 */
    public static String ipKey(String clientIp) {
        return AuthConstants.REDIS_LOGIN_FAILURE_IP_PREFIX + normalizeIp(clientIp);
    }

    private static String normalizeIp(String clientIp) {
        return StringUtils.hasText(clientIp) ? clientIp.strip() : UNKNOWN_IP;
    }

    /** 현재 비밀번호 확인(비밀번호 변경·계정 변경 공용)의 시도 키. 로그인한 본인의 비밀번호만 확인하므로 회원 id로만 센다 */
    public static String passwordChangeKey(Long userId) {
        return AuthConstants.REDIS_PASSWORD_CHANGE_FAILURE_USER_PREFIX + userId;
    }

    /**
     * 비밀번호 비교 전에 시도를 하나 센다. 잠금 기간 안에서 max-failures번째 시도까지 허용하고,
     * 그 다음 시도부터 false(잠금)를 돌려준다. 동시 요청도 INCR 결과로 순서가 정해져 한도를 넘지 못한다.
     */
    public boolean tryAttempt(String key) {
        return attempt(key) == AttemptResult.ALLOWED;
    }

    /** {@link #tryAttempt}와 같게 세고, 이번 시도로 한도를 처음 넘었는지도 구분해 돌려준다 */
    public AttemptResult attempt(String key) {
        return toResult(count(key, maxFailures, WINDOW_SLIDING), maxFailures);
    }

    /**
     * IP 전체 한도({@code app.login.ip-max-failures})로 시도를 하나 센다. 허용이면 true.
     * TTL은 그 IP의 첫 시도부터 lock-duration인 고정 창이라, 시도가 이어져도 창이 끝나면 합계가 사라진다
     */
    public boolean tryIpAttempt(String clientIp) {
        return toResult(count(ipKey(clientIp), ipMaxFailures, WINDOW_FIXED), ipMaxFailures) == AttemptResult.ALLOWED;
    }

    /** 실패로 세지 않을 시도(로그인 성공, 회원 키 잠금으로 비교 없이 거부)를 IP 합계에서 뺀다. TTL은 그대로 둔다 */
    public void undoIpAttempt(String clientIp) {
        redisTemplate.execute(UNDO_SCRIPT, List.of(ipKey(clientIp)));
    }

    private long count(String key, int max, String window) {
        Long count = redisTemplate.execute(ATTEMPT_SCRIPT, List.of(key),
                String.valueOf(max), String.valueOf(lockDuration.toMillis()), window);
        // 결과가 없으면(비정상) 잠금으로 본다
        return count != null ? count : Long.MAX_VALUE;
    }

    private static AttemptResult toResult(long count, int max) {
        if (count <= max) {
            return AttemptResult.ALLOWED;
        }
        return count == max + 1L ? AttemptResult.LOCKED_NOW : AttemptResult.LOCKED;
    }

    public void reset(String key) {
        redisTemplate.delete(key);
    }
}
