package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Refresh Token 저장소.
 * <ul>
 *   <li>{@code refresh:{token}} → {@code "{userId}:{tokenVersion}"} (토큰별 TTL). 버전은 발급 시점의 회원 tokenVersion이다.</li>
 *   <li>{@code refresh:user:{userId}} → 그 회원의 토큰 집합. 비밀번호 변경·탈퇴 시 일괄 삭제용.
 *       TTL은 가장 최근에 저장한 토큰의 TTL로 갱신한다(모든 토큰 TTL이 같으므로 집합이 토큰보다 먼저 만료되지 않는다).</li>
 * </ul>
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class RefreshTokenRepository {
    private final StringRedisTemplate redisTemplate;

    /**
     * Refresh Token의 소유 회원과 발급 시점의 tokenVersion. Redis 값 형식({@code userId:tokenVersion})의 변환은 여기서만 한다.
     */
    public record RefreshTokenOwner(Long userId, int tokenVersion) {
        private static final String SEPARATOR = ":";

        private String toValue() {
            return userId + SEPARATOR + tokenVersion;
        }

        // 형식이 맞지 않는 값(버전 도입 전의 userId만 있는 값 등)은 무효로 본다
        private static Optional<RefreshTokenOwner> parse(String value) {
            String[] parts = value.split(SEPARATOR, -1);
            if (parts.length != 2) {
                return Optional.empty();
            }
            try {
                return Optional.of(new RefreshTokenOwner(Long.valueOf(parts[0]), Integer.parseInt(parts[1])));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }
    }

    /**
     * Refresh Token 저장 + 회원별 토큰 집합에 추가.
     * 로그아웃 없이 만료된 토큰은 집합에 남고, 집합 TTL은 저장할 때마다 갱신되어 자주 쓰는 회원은 집합이 계속 커진다.
     * 그래서 저장할 때 집합 멤버 중 토큰 키가 이미 없는(만료·폐기된) 것을 지운다.
     * 집합 크기는 유효 토큰 수(TTL 안의 로그인·갱신 횟수)로 제한되므로 한 번에 읽어도 비용이 작다.
     * 정리 도중 동시에 추가된 토큰은 읽은 멤버에 없으므로 지워지지 않는다.
     */
    public void save(String refreshToken, RefreshTokenOwner owner, Duration ttl) {
        String userKey = userKey(owner.userId());
        removeExpiredTokens(userKey);
        redisTemplate.opsForValue().set(tokenKey(refreshToken), owner.toValue(), ttl);
        redisTemplate.opsForSet().add(userKey, refreshToken);
        redisTemplate.expire(userKey, ttl);
    }

    /**
     * Refresh Token을 원자적으로 조회·삭제(GETDEL)하고 소유 정보를 반환한다.
     * 같은 토큰으로 동시에 요청해도 한 요청만 값을 받는다. 없거나 형식이 맞지 않으면 빈 값이다.
     * 형식이 맞지 않으면 userId를 알 수 없어 회원 Set에서 SREM하지 못한다. Set에 남은 토큰은 이미 값이 삭제됐으므로
     * 무효이고, Set 자체도 TTL로 사라진다.
     */
    public Optional<RefreshTokenOwner> deleteAndGetOwner(String refreshToken) {
        Optional<RefreshTokenOwner> owner = Optional.ofNullable(redisTemplate.opsForValue().getAndDelete(tokenKey(refreshToken)))
                .flatMap(value -> {
                    Optional<RefreshTokenOwner> parsed = RefreshTokenOwner.parse(value);
                    if (parsed.isEmpty()) {
                        log.warn("Refresh Token 값 형식 오류로 무효 처리");
                    }
                    return parsed;
                });
        owner.ifPresent(o -> redisTemplate.opsForSet().remove(userKey(o.userId()), refreshToken));
        return owner;
    }

    //회원의 모든 Refresh Token 삭제 (비밀번호 변경, 회원 삭제). DB 커밋 후(afterCommit)에 호출되며, 커밋과 삭제 사이에 발급된 토큰은 /refresh의 버전 비교로 막는다
    public void deleteAllByUserId(Long userId) {
        String userKey = userKey(userId);
        Set<String> tokens = redisTemplate.opsForSet().members(userKey);

        List<String> keys = new ArrayList<>();
        keys.add(userKey);
        if (tokens != null) {
            tokens.forEach(token -> keys.add(tokenKey(token)));
        }
        redisTemplate.delete(keys);
    }

    //집합 멤버 중 토큰 키가 없는 것을 SREM한다
    private void removeExpiredTokens(String userKey) {
        Set<String> members = redisTemplate.opsForSet().members(userKey);
        if (members == null || members.isEmpty()) {
            return;
        }
        List<String> tokens = new ArrayList<>(members);
        List<String> values = redisTemplate.opsForValue().multiGet(tokens.stream().map(this::tokenKey).toList());
        if (values == null) {
            return;
        }
        Object[] expired = IntStream.range(0, tokens.size())
                .filter(i -> values.get(i) == null)
                .mapToObj(tokens::get)
                .toArray();
        if (expired.length > 0) {
            redisTemplate.opsForSet().remove(userKey, expired);
        }
    }

    private String tokenKey(String refreshToken) {
        return AuthConstants.REDIS_REFRESH_TOKEN_PREFIX + refreshToken;
    }

    private String userKey(Long userId) {
        return AuthConstants.REDIS_USER_REFRESH_TOKENS_PREFIX + userId;
    }

}
