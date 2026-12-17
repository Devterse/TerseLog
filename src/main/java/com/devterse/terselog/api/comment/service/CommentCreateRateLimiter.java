package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.comment.exception.CommentException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 회원별 댓글(대댓글 포함) 등록 횟수 제한(도배 방지). 창 {@code app.comment.create-rate-window} 안에서 {@code app.comment.create-rate-limit}개까지 허용하고,
 * 넘으면 429(c010)다. 등록에 실패한 요청(없는 글·댓글 등)도 센다.
 */
@Component
public class CommentCreateRateLimiter {

    private static final String KEY_PREFIX = "comment:create:user:";

    private final RateLimiter rateLimiter;
    private final int limit;
    private final Duration window;

    public CommentCreateRateLimiter(RateLimiter rateLimiter,
                                 @Value("${app.comment.create-rate-limit}") int limit,
                                 @Value("${app.comment.create-rate-window}") Duration window) {
        this.rateLimiter = rateLimiter;
        this.limit = limit;
        this.window = window;
    }

    public void check(Long userId) {
        if (!rateLimiter.tryAcquire(KEY_PREFIX + userId, limit, window)) {
            throw CommentException.createRateLimited();
        }
    }
}
