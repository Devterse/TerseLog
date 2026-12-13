package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RotatedToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RefreshTokenRepositoryTest {

    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOps;
    @Mock SetOperations<String, String> setOps;

    static final Instant START = Instant.ofEpochSecond(1_700_000_000L);

    RefreshTokenRepository repository;

    @BeforeEach
    void setUp() {
        repository = new RefreshTokenRepository(redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.opsForSet()).thenReturn(setOps);
    }

    @Test
    @DisplayName("save는 토큰 키를 저장하고 회원 Set 추가·TTL은 Lua 스크립트로 실행한다")
    void save() {
        Duration ttl = Duration.ofDays(7);

        repository.save("tok", new RefreshTokenOwner(5L, 3, START), ttl);

        verify(valueOps).set("refresh:tok", "5:3:1700000000", ttl);
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(java.util.List.of("refresh:user:5")), eq("tok"), eq(String.valueOf(ttl.toMillis())));
        verify(setOps, never()).add(anyString(), any());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("deleteAndGetOwner는 GETDEL로 조회·삭제하고 회원 Set에서 제거한다")
    void deleteAndGetOwner_found() {
        given(valueOps.getAndDelete("refresh:tok")).willReturn("5:3:1700000000");

        Optional<RefreshTokenOwner> result = repository.deleteAndGetOwner("tok");

        assertThat(result).contains(new RefreshTokenOwner(5L, 3, START));
        verify(setOps).remove("refresh:user:5", "tok");
        verify(valueOps, never()).get(any());
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("없는 토큰이면 빈 Optional이고 Set 정리를 하지 않는다")
    void deleteAndGetOwner_missing() {
        given(valueOps.getAndDelete("refresh:none")).willReturn(null);

        assertThat(repository.deleteAndGetOwner("none")).isEmpty();
        verifyNoInteractions(setOps);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5", "a:b", "5:3", "1:2:x", "1:x:3", "1:2:3:4", ""})
    @DisplayName("값 형식이 틀리면 빈 Optional이다")
    void deleteAndGetOwner_malformed(String value) {
        given(valueOps.getAndDelete("refresh:tok")).willReturn(value);

        assertThat(repository.deleteAndGetOwner("tok")).isEmpty();
    }

    @Test
    @DisplayName("세션 시작 도입 전의 2칸 값(userId:tokenVersion)은 무효로 본다")
    void deleteAndGetOwner_legacyTwoPartValue() {
        given(valueOps.getAndDelete("refresh:tok")).willReturn("5:3");

        assertThat(repository.deleteAndGetOwner("tok")).isEmpty();
        verifyNoInteractions(setOps);
    }

    @Test
    @DisplayName("markRotated는 refresh:used:{token}에 userId:폐기 epochms를 TTL과 함께 저장한다")
    void markRotated() {
        repository.markRotated("tok", new RotatedToken(5L, Instant.ofEpochMilli(1_700_000_123_456L)), Duration.ofDays(7));

        verify(valueOps).set("refresh:used:tok", "5:1700000123456", Duration.ofDays(7));
    }

    @Test
    @DisplayName("findRotated는 표시를 읽고, 없거나 형식이 틀리면 빈 값이다")
    void findRotated() {
        given(valueOps.get("refresh:used:a")).willReturn("5:1700000123456");
        given(valueOps.get("refresh:used:b")).willReturn(null);
        given(valueOps.get("refresh:used:c")).willReturn("garbage");

        assertThat(repository.findRotated("a")).contains(new RotatedToken(5L, Instant.ofEpochMilli(1_700_000_123_456L)));
        assertThat(repository.findRotated("b")).isEmpty();
        assertThat(repository.findRotated("c")).isEmpty();
    }

    @Test
    @DisplayName("deleteAllByUserId는 회원 Set과 Set의 모든 토큰 키를 삭제한다")
    @SuppressWarnings("unchecked")
    void deleteAllByUserId() {
        given(setOps.members("refresh:user:5")).willReturn(Set.of("a", "b"));

        repository.deleteAllByUserId(5L);

        var captor = forClass(Collection.class);
        verify(redisTemplate).delete(captor.capture());
        assertThat((Collection<String>) captor.getValue())
                .containsExactlyInAnyOrder("refresh:user:5", "refresh:a", "refresh:b");
    }

    @Test
    @DisplayName("토큰이 없는 회원도 Set 키만 삭제하고 예외가 없다")
    @SuppressWarnings("unchecked")
    void deleteAllByUserId_empty() {
        given(setOps.members("refresh:user:5")).willReturn(null);

        repository.deleteAllByUserId(5L);

        var captor = forClass(Collection.class);
        verify(redisTemplate).delete(captor.capture());
        assertThat((Collection<String>) captor.getValue()).containsExactly("refresh:user:5");
    }
}
