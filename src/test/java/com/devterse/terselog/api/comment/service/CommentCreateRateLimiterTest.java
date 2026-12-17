package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.comment.constants.CommentCode;
import com.devterse.terselog.api.comment.exception.CommentException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class CommentCreateRateLimiterTest {

    RateLimiter rateLimiter = mock(RateLimiter.class);
    CommentCreateRateLimiter limiter = new CommentCreateRateLimiter(rateLimiter, 10, Duration.ofMinutes(1));

    @Test
    @DisplayName("회원별 키·설정한 한도·창으로 세고, 한도 안이면 통과한다")
    void check_allowed() {
        given(rateLimiter.tryAcquire("comment:create:user:1", 10, Duration.ofMinutes(1))).willReturn(true);

        assertThatCode(() -> limiter.check(1L)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("한도를 넘으면 429(c010)")
    void check_limited() {
        given(rateLimiter.tryAcquire("comment:create:user:1", 10, Duration.ofMinutes(1))).willReturn(false);

        assertThatThrownBy(() -> limiter.check(1L)).isInstanceOfSatisfying(CommentException.class, e -> {
            assertThat(e.getCodeData()).isEqualTo(CommentCode.COMMENT_CREATE_RATE_LIMITED);
            assertThat(e.getCodeData().getHttpStatus().value()).isEqualTo(429);
        });
    }
}
