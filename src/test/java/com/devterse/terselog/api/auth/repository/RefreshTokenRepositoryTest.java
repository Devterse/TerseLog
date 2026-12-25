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

    static final String TOK = OneTimeTokens.sha256Hex("tok");
    static final String H_A = OneTimeTokens.sha256Hex("a");
    static final String H_B = OneTimeTokens.sha256Hex("b");
    static final String H_C = OneTimeTokens.sha256Hex("c");
    static final String H_NONE = OneTimeTokens.sha256Hex("none");
    static final Instant START = Instant.ofEpochSecond(1_700_000_000L);

    RefreshTokenRepository repository;

    @BeforeEach
    void setUp() {
        repository = new RefreshTokenRepository(redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.opsForSet()).thenReturn(setOps);
    }

    @Test
    @DisplayName("issue는 새 토큰 원문을 돌려주고, 값 키와 회원 Set 멤버에는 SHA-256 해시만 쓴다(Set 추가·TTL은 Lua)")
    void issue() {
        Duration ttl = Duration.ofDays(7);

        String token = repository.issue(new RefreshTokenOwner(5L, 3, START), ttl);

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
        String hash = OneTimeTokens.sha256Hex(token);
        verify(valueOps).set("refresh:" + hash, "5:3:1700000000", ttl);
        verify(valueOps, never()).set(eq("refresh:" + token), anyString(), any(Duration.class));
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(java.util.List.of("refresh:user:5")), eq(hash), eq(String.valueOf(ttl.toMillis())));
        verify(setOps, never()).add(anyString(), any());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("deleteAndGetOwner는 GETDEL로 조회·삭제하고 회원 Set에서 제거한다")
    void deleteAndGetOwner_found() {
        given(valueOps.getAndDelete("refresh:" + TOK)).willReturn("5:3:1700000000");

        Optional<RefreshTokenOwner> result = repository.deleteAndGetOwner("tok");

        assertThat(result).contains(new RefreshTokenOwner(5L, 3, START));
        verify(setOps).remove("refresh:user:5", TOK);
        verify(valueOps, never()).get(any());
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("없는 토큰이면 빈 Optional이고 Set 정리를 하지 않는다")
    void deleteAndGetOwner_missing() {
        given(valueOps.getAndDelete("refresh:" + H_NONE)).willReturn(null);

        assertThat(repository.deleteAndGetOwner("none")).isEmpty();
        verifyNoInteractions(setOps);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5", "a:b", "5:3", "1:2:x", "1:x:3", "1:2:3:4", ""})
    @DisplayName("값 형식이 틀리면 빈 Optional이다")
    void deleteAndGetOwner_malformed(String value) {
        given(valueOps.getAndDelete("refresh:" + TOK)).willReturn(value);

        assertThat(repository.deleteAndGetOwner("tok")).isEmpty();
    }

    @Test
    @DisplayName("세션 시작 도입 전의 2칸 값(userId:tokenVersion)은 무효로 본다")
    void deleteAndGetOwner_legacyTwoPartValue() {
        given(valueOps.getAndDelete("refresh:" + TOK)).willReturn("5:3");

        assertThat(repository.deleteAndGetOwner("tok")).isEmpty();
        verifyNoInteractions(setOps);
    }

    @Test
    @DisplayName("rotateAndGetOwner는 Lua로 GETDEL과 폐기 표시를 한 번에 실행하고 회원 Set에서 토큰을 뺀다")
    void rotateAndGetOwner() {
        given(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willReturn("5:3:1700000000");

        Optional<RefreshTokenOwner> owner = repository.rotateAndGetOwner("tok", Instant.ofEpochMilli(1_700_000_123_456L), Duration.ofDays(7));

        assertThat(owner).contains(new RefreshTokenOwner(5L, 3, START));
        verify(redisTemplate).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                eq(java.util.List.of("refresh:" + TOK, "refresh:used:" + TOK)), eq("1700000123456"), eq(String.valueOf(Duration.ofDays(7).toMillis())));
        verify(setOps).remove("refresh:user:5", TOK);
    }

    @Test
    @DisplayName("rotateAndGetOwner는 값이 없으면 빈 값이고 Set·표시를 건드리지 않는다")
    void rotateAndGetOwner_absent() {
        given(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willReturn(null);

        assertThat(repository.rotateAndGetOwner("tok", Instant.now(), Duration.ofDays(7))).isEmpty();
        verifyNoInteractions(setOps);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("rotateAndGetOwner는 Lua가 형식 오류로 빈 문자열을 돌려주면(표시 없음) 빈 값이고 Set·delete를 호출하지 않는다")
    void rotateAndGetOwner_luaRejectedMalformed() {
        given(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willReturn("");

        assertThat(repository.rotateAndGetOwner("tok", Instant.now(), Duration.ofDays(7))).isEmpty();
        verifyNoInteractions(setOps);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("rotateAndGetOwner는 Lua는 통과했지만 Java 파싱이 실패하는 값(범위 초과)이면 표시를 지우고 빈 값이다")
    void rotateAndGetOwner_javaParseFails_deletesMark() {
        given(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willReturn("99999999999999999999:1:1");

        assertThat(repository.rotateAndGetOwner("tok", Instant.now(), Duration.ofDays(7))).isEmpty();
        verify(redisTemplate).delete("refresh:used:" + TOK);
        verifyNoInteractions(setOps);
    }

    @Test
    @DisplayName("rotateAndGetOwner는 표시 삭제가 DataAccessException을 던져도 예외 없이 빈 값이다")
    void rotateAndGetOwner_javaParseFails_deleteFails() {
        given(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willReturn("99999999999999999999:1:1");
        given(redisTemplate.delete("refresh:used:" + TOK)).willThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"));

        org.assertj.core.api.Assertions.assertThatCode(() -> assertThat(repository.rotateAndGetOwner("tok", Instant.now(), Duration.ofDays(7))).isEmpty())
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rotateAndGetOwner는 표시를 남긴 뒤 회원 Set 제거가 실패해도 owner를 돌려주고 표시를 지우지 않는다")
    void rotateAndGetOwner_sremFails_stillReturnsOwner() {
        given(redisTemplate.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any()))
                .willReturn("5:3:1700000000");
        given(setOps.remove("refresh:user:5", TOK)).willThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"));

        Optional<RefreshTokenOwner> owner = repository.rotateAndGetOwner("tok", Instant.now(), Duration.ofDays(7));

        assertThat(owner).contains(new RefreshTokenOwner(5L, 3, START));
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("findRotated는 표시를 읽고, 없거나 형식이 틀리면 빈 값이다")
    void findRotated() {
        given(valueOps.get("refresh:used:" + H_A)).willReturn("1700000123456:5:3:1700000000");
        given(valueOps.get("refresh:used:" + H_B)).willReturn(null);
        given(valueOps.get("refresh:used:" + H_C)).willReturn("garbage", "5:1700000123456");

        assertThat(repository.findRotated("a")).contains(new RotatedToken(new RefreshTokenOwner(5L, 3, START), Instant.ofEpochMilli(1_700_000_123_456L)));
        assertThat(repository.findRotated("b")).isEmpty();
        assertThat(repository.findRotated("c")).isEmpty();
        assertThat(repository.findRotated("c")).as("소유 정보가 없는 옛 형식").isEmpty();
    }

    @Test
    @DisplayName("deleteAllByUserId는 회원 Set과 Set의 모든 토큰 키를 삭제한다")
    @SuppressWarnings("unchecked")
    void deleteAllByUserId() {
        given(setOps.members("refresh:user:5")).willReturn(Set.of(H_A, H_B));

        repository.deleteAllByUserId(5L);

        var captor = forClass(Collection.class);
        verify(redisTemplate).delete(captor.capture());
        assertThat((Collection<String>) captor.getValue())
                .containsExactlyInAnyOrder("refresh:user:5", "refresh:" + H_A, "refresh:" + H_B);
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
