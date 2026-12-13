package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Refresh Token 저장소.
 * <ul>
 *   <li>{@code refresh:{token}} → {@code "{userId}:{tokenVersion}:{세션 시작 epoch초}"} (토큰별 TTL). 버전은 발급 시점의 회원 tokenVersion,
 *       세션 시작은 최초 로그인 시각이며 로테이션해도 유지한다(절대 만료 계산용).</li>
 *   <li>{@code refresh:user:{userId}} → 그 회원의 토큰 집합. 비밀번호 변경·탈퇴 시 일괄 삭제용.
 *       TTL은 저장한 토큰의 TTL이 집합의 남은 TTL보다 길 때만 늘린다(줄이지 않는다). 절대 만료가 가까운 세션의 토큰은 TTL이 짧아
 *       최근 토큰이 가장 늦게 만료된다는 보장이 없으므로, 집합 TTL은 지금까지 저장한 토큰 중 가장 늦은 만료 이상으로 유지한다.</li>
 *   <li>{@code refresh:used:{token}} → {@code "{userId}:{폐기 epoch밀리초}"}. 로테이션으로 폐기한 토큰 표시(재사용 탐지용, TTL은 Refresh TTL).
 *       GETDEL 직후에 남기고, 이후 검증에 실패하면 지운다.</li>
 * </ul>
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class RefreshTokenRepository {
    // 회원 Set에 토큰을 넣고 TTL은 늘릴 때만 건다(SADD·PTTL·PEXPIRE를 원자 실행해 동시 저장끼리 TTL을 줄이지 않는다).
    // TTL이 없으면(새로 만든 Set 등) 건다. EXPIRE GT는 TTL 없는 키를 무한으로 보고 걸지 않아 쓰지 않는다
    private static final RedisScript<Long> ADD_TOKEN_SCRIPT = new DefaultRedisScript<>("""
            redis.call('SADD', KEYS[1], ARGV[1])
            local ttl = tonumber(ARGV[2])
            local current = redis.call('PTTL', KEYS[1])
            if current < 0 or current < ttl then
                redis.call('PEXPIRE', KEYS[1], ttl)
            end
            return current
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /**
     * Refresh Token의 소유 회원, 발급 시점의 tokenVersion, 세션 시작 시각(최초 로그인).
     * Redis 값 형식({@code userId:tokenVersion:sessionStartEpochSecond})의 변환은 여기서만 한다.
     */
    public record RefreshTokenOwner(Long userId, int tokenVersion, Instant sessionStartedAt) {
        private static final String SEPARATOR = ":";
        private static final int PART_COUNT = 3;

        private String toValue() {
            return userId + SEPARATOR + tokenVersion + SEPARATOR + sessionStartedAt.getEpochSecond();
        }

        // 형식이 맞지 않는 값(세션 시작 도입 전의 userId:tokenVersion 값 등)은 무효로 본다(재로그인 유도)
        private static Optional<RefreshTokenOwner> parse(String value) {
            String[] parts = value.split(SEPARATOR, -1);
            if (parts.length != PART_COUNT) {
                return Optional.empty();
            }
            try {
                return Optional.of(new RefreshTokenOwner(Long.valueOf(parts[0]), Integer.parseInt(parts[1]),
                        Instant.ofEpochSecond(Long.parseLong(parts[2]))));
            } catch (NumberFormatException | DateTimeException e) {
                return Optional.empty();
            }
        }
    }

    /** 로테이션으로 폐기된 토큰의 소유 회원과 폐기 시각 */
    public record RotatedToken(Long userId, Instant rotatedAt) {
        private static final String SEPARATOR = ":";

        private String toValue() {
            return userId + SEPARATOR + rotatedAt.toEpochMilli();
        }

        private static Optional<RotatedToken> parse(String value) {
            String[] parts = value.split(SEPARATOR, -1);
            if (parts.length != 2) {
                return Optional.empty();
            }
            try {
                return Optional.of(new RotatedToken(Long.valueOf(parts[0]), Instant.ofEpochMilli(Long.parseLong(parts[1]))));
            } catch (NumberFormatException | DateTimeException e) {
                return Optional.empty();
            }
        }
    }

    /**
     * Refresh Token 저장 + 회원별 토큰 집합에 추가.
     * 로그아웃 없이 만료된 토큰은 집합에 남고, 집합 TTL은 저장할 때마다 늘어나 자주 쓰는 회원은 집합이 계속 커진다.
     * 그래서 저장할 때 집합 멤버 중 토큰 키가 이미 없는(만료·폐기된) 것을 지운다.
     * 집합 크기는 유효 토큰 수(TTL 안의 로그인·갱신 횟수)로 제한되므로 한 번에 읽어도 비용이 작다.
     * 정리 도중 동시에 추가된 토큰은 읽은 멤버에 없으므로 지워지지 않는다.
     */
    public void save(String refreshToken, RefreshTokenOwner owner, Duration ttl) {
        String userKey = userKey(owner.userId());
        removeExpiredTokens(userKey);
        redisTemplate.opsForValue().set(tokenKey(refreshToken), owner.toValue(), ttl);
        redisTemplate.execute(ADD_TOKEN_SCRIPT, List.of(userKey), refreshToken, String.valueOf(ttl.toMillis()));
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

    /**
     * 로테이션으로 폐기한 토큰을 표시한다. 같은 토큰이 다시 오면 탈취 징후로 보고 회원의 Refresh Token을 모두 끊는 데 쓴다.
     * TTL은 Refresh TTL과 같게 둔다(그 뒤에는 원래 토큰도 만료됐을 시점이라 표시가 필요 없다).
     */
    public void markRotated(String refreshToken, RotatedToken rotated, Duration ttl) {
        redisTemplate.opsForValue().set(usedKey(refreshToken), rotated.toValue(), ttl);
    }

    /** 폐기 표시 삭제. 표시한 뒤 검증(회원·버전·절대 만료)에 실패해 로테이션하지 못한 토큰에 쓴다 */
    public void deleteRotated(String refreshToken) {
        redisTemplate.delete(usedKey(refreshToken));
    }

    /** 로테이션으로 폐기된 토큰이면 소유 회원과 폐기 시각. 표시가 없거나 형식이 맞지 않으면 빈 값 */
    public Optional<RotatedToken> findRotated(String refreshToken) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(usedKey(refreshToken)))
                .flatMap(RotatedToken::parse);
    }

    //회원의 모든 Refresh Token 삭제 (비밀번호 변경, 회원 삭제, 비밀번호 변경 잠금, Refresh Token 재사용 탐지). DB 커밋 후(afterCommit)에 호출되며, 커밋과 삭제 사이에 발급된 토큰은 /refresh의 버전 비교로 막는다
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

    private String usedKey(String refreshToken) {
        return AuthConstants.REDIS_USED_REFRESH_TOKEN_PREFIX + refreshToken;
    }

    private String userKey(Long userId) {
        return AuthConstants.REDIS_USER_REFRESH_TOKENS_PREFIX + userId;
    }

}
