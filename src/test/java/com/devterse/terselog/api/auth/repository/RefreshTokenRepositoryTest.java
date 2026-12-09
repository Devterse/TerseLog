package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository.RefreshTokenOwner;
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

    RefreshTokenRepository repository;

    @BeforeEach
    void setUp() {
        repository = new RefreshTokenRepository(redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.opsForSet()).thenReturn(setOps);
    }

    @Test
    @DisplayName("save는 토큰 키, 회원 Set, Set TTL을 저장한다")
    void save() {
        Duration ttl = Duration.ofDays(7);

        repository.save("tok", new RefreshTokenOwner(5L, 3), ttl);

        verify(valueOps).set("refresh:tok", "5:3", ttl);
        verify(setOps).add("refresh:user:5", "tok");
        verify(redisTemplate).expire("refresh:user:5", ttl);
    }

    @Test
    @DisplayName("deleteAndGetOwner는 GETDEL로 조회·삭제하고 회원 Set에서 제거한다")
    void deleteAndGetOwner_found() {
        given(valueOps.getAndDelete("refresh:tok")).willReturn("5:3");

        Optional<RefreshTokenOwner> result = repository.deleteAndGetOwner("tok");

        assertThat(result).contains(new RefreshTokenOwner(5L, 3));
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
    @ValueSource(strings = {"5", "a:b", "1:2:3", ""})
    @DisplayName("값 형식이 틀리면 빈 Optional이다")
    void deleteAndGetOwner_malformed(String value) {
        given(valueOps.getAndDelete("refresh:tok")).willReturn(value);

        assertThat(repository.deleteAndGetOwner("tok")).isEmpty();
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
