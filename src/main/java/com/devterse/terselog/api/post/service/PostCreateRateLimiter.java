package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.post.exception.PostException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 회원별 게시글 등록 횟수 제한(도배 방지). 창 {@code app.post.create-rate-window} 안에서 {@code app.post.create-rate-limit}개까지 허용하고,
 * 넘으면 429(p013)다. 등록에 실패한 요청(없는 게시판·권한 없음 등)도 센다.
 */
@Component
public class PostCreateRateLimiter {

    private static final String KEY_PREFIX = "post:create:user:";

    private final RateLimiter rateLimiter;
    private final int limit;
    private final Duration window;

    public PostCreateRateLimiter(RateLimiter rateLimiter,
                                 @Value("${app.post.create-rate-limit}") int limit,
                                 @Value("${app.post.create-rate-window}") Duration window) {
        this.rateLimiter = rateLimiter;
        this.limit = limit;
        this.window = window;
    }

    public void check(Long userId) {
        if (!rateLimiter.tryAcquire(KEY_PREFIX + userId, limit, window)) {
            throw PostException.createRateLimited();
        }
    }
}
