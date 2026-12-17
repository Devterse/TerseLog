package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.user.exception.UserException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * IP별 회원가입 횟수 제한(봇의 대량 가입·중복 확인으로 아이디·이메일 대량 조회 방지).
 * 창 {@code app.user.join-rate-window} 안에서 {@code app.user.join-rate-limit}번까지 허용하고, 넘으면 429(u017)다.
 * 실패한 가입(중복·검증 통과 후 오류)도 센다. Redis 오류면 허용한다(RateLimiter fail-open).
 * 한계: 여러 IP로 나눈 가입은 막지 못한다(인증 메일 확인 전에는 로그인할 수 없어 피해는 빈 계정에 그친다).
 */
@Component
public class UserJoinRateLimiter {

    private static final String KEY_PREFIX = "user:join:ip:";
    private static final String UNKNOWN_IP = "unknown";

    private final RateLimiter rateLimiter;
    private final int limit;
    private final Duration window;

    public UserJoinRateLimiter(RateLimiter rateLimiter,
                               @Value("${app.user.join-rate-limit}") int limit,
                               @Value("${app.user.join-rate-window}") Duration window) {
        this.rateLimiter = rateLimiter;
        this.limit = limit;
        this.window = window;
    }

    public void check(String clientIp) {
        String ip = StringUtils.hasText(clientIp) ? clientIp.strip() : UNKNOWN_IP;
        if (!rateLimiter.tryAcquire(KEY_PREFIX + ip, limit, window)) {
            throw UserException.joinRateLimited();
        }
    }
}
