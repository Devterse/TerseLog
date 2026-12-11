package com.devterse.terselog.api.auth.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LoginAttemptRepositoryTest {

    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOperations;

    LoginAttemptRepository repository;

    @BeforeEach
    void setUp() {
        repository = new LoginAttemptRepository(redisTemplate, 5, Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("실패 횟수가 최대치 이상이면 잠금 상태다")
    void isLocked_atMax() {
        // given
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get("login:fail:alice")).willReturn("5");

        // when, then
        assertThat(repository.isLocked("alice")).isTrue();
    }

    @Test
    @DisplayName("실패 기록이 없거나 최대치 미만이면 잠금 상태가 아니다")
    void isLocked_belowMax() {
        // given
        given(redisTemplate.opsForValue()).willReturn(valueOperations);
        given(valueOperations.get("login:fail:bob")).willReturn("4");

        // when, then
        assertThat(repository.isLocked("bob")).isFalse();
        assertThat(repository.isLocked("carol")).isFalse();
    }

    @Test
    @DisplayName("실패를 기록하면 소문자 username 키를 1 올리고 잠금 시간만큼 TTL을 건다")
    void recordFailure_lowercaseKeyAndTtl() {
        // given
        given(redisTemplate.opsForValue()).willReturn(valueOperations);

        // when
        repository.recordFailure("Alice");

        // then
        verify(valueOperations).increment("login:fail:alice");
        verify(redisTemplate).expire("login:fail:alice", Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("초기화하면 소문자 username 키를 지운다")
    void reset_deletesKey() {
        // when
        repository.reset("ALICE");

        // then
        verify(redisTemplate).delete("login:fail:alice");
    }
}
