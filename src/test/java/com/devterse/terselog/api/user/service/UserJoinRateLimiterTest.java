package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.user.constants.UserCode;
import com.devterse.terselog.api.user.exception.UserException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class UserJoinRateLimiterTest {

    private final RateLimiter rateLimiter = mock(RateLimiter.class);
    private final UserJoinRateLimiter limiter = new UserJoinRateLimiter(rateLimiter, 5, Duration.ofHours(1), 10);

    @Test
    @DisplayName("IP별 키로 세고 한도 안이면 통과한다")
    void allowed() {
        given(rateLimiter.tryAcquire("user:join:ip:203.0.113.1", 5, Duration.ofHours(1))).willReturn(true);
        given(rateLimiter.tryAcquire(startsWith("user:join:day:ip:"), eq(10), eq(Duration.ofDays(1)))).willReturn(true);

        assertThatCode(() -> limiter.check(" 203.0.113.1 ")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("한도를 넘으면 u017(429)이다")
    void exceeded() {
        given(rateLimiter.tryAcquire("user:join:ip:203.0.113.1", 5, Duration.ofHours(1))).willReturn(false);

        assertThatThrownBy(() -> limiter.check("203.0.113.1")).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_JOIN_RATE_LIMITED));
    }

    @Test
    @DisplayName("1시간 한도 안이어도 하루 한도를 넘으면 u017(429)이다")
    void dailyExceeded() {
        given(rateLimiter.tryAcquire("user:join:ip:203.0.113.1", 5, Duration.ofHours(1))).willReturn(true);
        given(rateLimiter.tryAcquire("user:join:day:ip:203.0.113.1", 10, Duration.ofDays(1))).willReturn(false);

        assertThatThrownBy(() -> limiter.check("203.0.113.1")).isInstanceOfSatisfying(UserException.class,
                e -> assertThat(e.getCodeData()).isEqualTo(UserCode.USER_JOIN_RATE_LIMITED));
    }

    @Test
    @DisplayName("IP가 비어 있으면 하나의 키(unknown)로 센다")
    void blankIp() {
        given(rateLimiter.tryAcquire("user:join:ip:unknown", 5, Duration.ofHours(1))).willReturn(true);
        given(rateLimiter.tryAcquire(startsWith("user:join:day:ip:"), eq(10), eq(Duration.ofDays(1)))).willReturn(true);

        assertThatCode(() -> limiter.check(null)).doesNotThrowAnyException();
    }
}
