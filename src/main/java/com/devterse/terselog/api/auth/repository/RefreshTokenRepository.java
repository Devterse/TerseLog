package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.security.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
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
 * Refresh Token 저장소(동작은 docs/auth.md "Refresh Token"). Redis에는 원문이 아니라 SHA-256 해시(hex)만 둔다.
 * 공개 메서드는 원문을 받아 입구에서 한 번만 해시하고, 키·회원 집합 멤버는 모두 해시다.
 * <ul>
 *   <li>{@code refresh:{해시}} → {@code "{userId}:{tokenVersion}:{세션 시작 epoch초}"}. 버전은 발급 시점, 세션 시작은 최초 로그인 시각(로테이션해도 유지).</li>
 *   <li>{@code refresh:user:{userId}} → 그 회원의 토큰 해시 집합(일괄 삭제용). TTL은 늘리기만 해, 가장 늦게 만료되는 토큰보다 먼저 사라지지 않는다.</li>
 *   <li>{@code refresh:used:{해시}} → {@code "{폐기 epoch밀리초}:{폐기한 토큰의 값}"}. 폐기 표시(재사용 탐지와 grace 안 재발급용, TTL은 Refresh TTL).</li>
 *   <li>{@code refresh:ended:{userId}:{세션 시작 epoch초}} → {@code "1"}. 로그아웃한 세션 표시(TTL은 grace).</li>
 * </ul>
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class RefreshTokenRepository {
    // 키와 값의 형식은 위 클래스 주석에 있다
    private static final String TOKEN_PREFIX = "refresh:";
    private static final String USED_PREFIX = "refresh:used:";
    private static final String ENDED_PREFIX = "refresh:ended:";
    private static final String USER_PREFIX = "refresh:user:";

    // SADD와 TTL 갱신(늘릴 때만)을 원자 실행한다. EXPIRE GT는 TTL 없는 키를 무한으로 보고 걸지 않아 쓰지 않는다
    private static final RedisScript<Long> ADD_TOKEN_SCRIPT = new DefaultRedisScript<>("""
            redis.call('SADD', KEYS[1], ARGV[1])
            local ttl = tonumber(ARGV[2])
            local current = redis.call('PTTL', KEYS[1])
            if current < 0 or current < ttl then
                redis.call('PEXPIRE', KEYS[1], ttl)
            end
            return current
            """, Long.class);

    // GETDEL과 폐기 표시를 한 번에 한다. 나누면 그 사이 같은 토큰으로 온 동시 요청이 값도 표시도 못 보고 일반 401(쿠키 삭제)이 된다.
    // 값의 형식은 확인하지 않는다: 깨진 값의 표시는 findRotated도 읽지 못해 없는 토큰으로 처리된다
    private static final RedisScript<String> ROTATE_SCRIPT = new DefaultRedisScript<>("""
            local value = redis.call('GETDEL', KEYS[1])
            if not value then
                return nil
            end
            redis.call('SET', KEYS[2], ARGV[1] .. ':' .. value, 'PX', ARGV[2])
            return value
            """, String.class);

    private static final String ENDED_VALUE = "1";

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

    /** 로테이션으로 폐기된 토큰의 소유 정보와 폐기 시각. 값({@code rotatedAtEpochMilli:토큰 값})은 ROTATE_SCRIPT가 만든다 */
    public record RotatedToken(RefreshTokenOwner owner, Instant rotatedAt) {
        private static final String SEPARATOR = ":";

        private static Optional<RotatedToken> parse(String value) {
            String[] parts = value.split(SEPARATOR, 2);
            if (parts.length != 2) {
                return Optional.empty();
            }
            try {
                Instant rotatedAt = Instant.ofEpochMilli(Long.parseLong(parts[0]));
                return RefreshTokenOwner.parse(parts[1]).map(owner -> new RotatedToken(owner, rotatedAt));
            } catch (NumberFormatException | DateTimeException e) {
                return Optional.empty();
            }
        }
    }

    /**
     * 새 Refresh Token을 만들어 저장하고 원문을 돌려준다.
     * 로그아웃 없이 만료된 토큰은 회원 집합에 남으므로, 집합이 계속 커지지 않게 저장할 때마다 정리한다.
     */
    public String issue(RefreshTokenOwner owner, Duration ttl) {
        String refreshToken = TokenHashUtil.newToken();
        String tokenHash = TokenHashUtil.sha256Hex(refreshToken);
        String userKey = userKey(owner.userId());
        removeExpiredTokens(userKey);
        redisTemplate.opsForValue().set(tokenKey(tokenHash), owner.toValue(), ttl);
        redisTemplate.execute(ADD_TOKEN_SCRIPT, List.of(userKey), tokenHash, String.valueOf(ttl.toMillis()));
        return refreshToken;
    }

    /**
     * 조회와 삭제를 한 번에(GETDEL) 하고 소유 정보를 돌려준다. 동시 요청 중 하나만 값을 받는다. 없거나 형식이 맞지 않으면 빈 값
     */
    public Optional<RefreshTokenOwner> deleteAndGetOwner(String refreshToken) {
        String tokenHash = TokenHashUtil.sha256Hex(refreshToken);
        Optional<RefreshTokenOwner> owner = Optional.ofNullable(redisTemplate.opsForValue().getAndDelete(tokenKey(tokenHash)))
                .flatMap(RefreshTokenRepository::parseOwner);
        owner.ifPresent(o -> redisTemplate.opsForSet().remove(userKey(o.userId()), tokenHash));
        return owner;
    }

    /**
     * 로테이션용 조회·삭제. {@link #deleteAndGetOwner}와 같되, 값이 있으면 폐기 표시(TTL {@code usedTtl})를 함께 남긴다.
     * <p>
     * 표시를 남긴 뒤에는 Redis 오류로 예외를 던지지 않는다. 회원 집합에서 빼지 못해도 토큰 값은 이미 지웠고,
     * 남은 멤버는 다음 저장 때 정리된다.
     */
    public Optional<RefreshTokenOwner> rotateAndGetOwner(String refreshToken, Instant rotatedAt, Duration usedTtl) {
        String tokenHash = TokenHashUtil.sha256Hex(refreshToken);
        String value = redisTemplate.execute(ROTATE_SCRIPT, List.of(tokenKey(tokenHash), usedKey(tokenHash)),
                String.valueOf(rotatedAt.toEpochMilli()), String.valueOf(usedTtl.toMillis()));
        if (value == null) {
            return Optional.empty();
        }
        Optional<RefreshTokenOwner> owner = parseOwner(value);
        if (owner.isEmpty()) {
            return owner;
        }
        try {
            redisTemplate.opsForSet().remove(userKey(owner.get().userId()), tokenHash);
        } catch (DataAccessException e) {
            log.warn("Refresh Token 회원 Set 제거 실패(로테이션은 계속): userId={}, 원인={}", owner.get().userId(), e.getClass().getSimpleName());
        }
        return owner;
    }

    /** 폐기 표시 삭제. 표시한 뒤 검증(회원·버전·절대 만료)에 실패해 로테이션하지 못한 토큰에 쓴다 */
    public void deleteRotated(String refreshToken) {
        redisTemplate.delete(usedKey(TokenHashUtil.sha256Hex(refreshToken)));
    }

    /** 로테이션으로 폐기된 토큰이면 소유 정보와 폐기 시각. 표시가 없거나 형식이 맞지 않으면 빈 값 */
    public Optional<RotatedToken> findRotated(String refreshToken) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(usedKey(TokenHashUtil.sha256Hex(refreshToken))))
                .flatMap(RotatedToken::parse);
    }

    /**
     * 로그아웃: 토큰을 지우고, 직전에 폐기된 토큰으로 다시 발급받지 못하게 그 세션을 {@code markTtl}(grace) 동안 끝난 것으로 표시한다.
     * 갱신 응답을 못 받아 이미 폐기된 토큰으로 로그아웃해도 폐기 표시에서 세션을 찾는다. 재사용 표시(refresh:used)는 남기지 않는다.
     */
    public void endSession(String refreshToken, Duration markTtl) {
        Optional<RefreshTokenOwner> owner = deleteAndGetOwner(refreshToken)
                .or(() -> findRotated(refreshToken).map(RotatedToken::owner));
        if (markTtl.isPositive()) {
            owner.ifPresent(o -> redisTemplate.opsForValue().set(endedKey(o), ENDED_VALUE, markTtl));
        }
    }

    /** 로그아웃한 지 얼마 안 된({@link #endSession}의 {@code markTtl} 안) 세션인지 */
    public boolean isSessionEnded(RefreshTokenOwner owner) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(endedKey(owner)));
    }

    /** 회원의 모든 Refresh Token 삭제. DB 커밋 후에 부른다(그 사이 발급된 토큰은 갱신 때 버전 비교로 막힌다) */
    public void deleteAllByUserId(Long userId) {
        String userKey = userKey(userId);
        // 집합 멤버는 이미 해시이므로 다시 해시하지 않는다
        Set<String> tokenHashes = redisTemplate.opsForSet().members(userKey);

        List<String> keys = new ArrayList<>();
        keys.add(userKey);
        if (tokenHashes != null) {
            tokenHashes.forEach(tokenHash -> keys.add(tokenKey(tokenHash)));
        }
        redisTemplate.delete(keys);
    }

    // 집합 멤버 중 토큰 키가 없는(만료·폐기된) 것을 뺀다. 도중에 추가된 토큰은 읽은 멤버에 없어 지워지지 않는다
    private void removeExpiredTokens(String userKey) {
        Set<String> members = redisTemplate.opsForSet().members(userKey);
        if (members == null || members.isEmpty()) {
            return;
        }
        List<String> tokenHashes = new ArrayList<>(members);
        List<String> values = redisTemplate.opsForValue().multiGet(tokenHashes.stream().map(this::tokenKey).toList());
        if (values == null) {
            return;
        }
        Object[] expired = IntStream.range(0, tokenHashes.size())
                .filter(i -> values.get(i) == null)
                .mapToObj(tokenHashes::get)
                .toArray();
        if (expired.length > 0) {
            redisTemplate.opsForSet().remove(userKey, expired);
        }
    }

    private static Optional<RefreshTokenOwner> parseOwner(String value) {
        Optional<RefreshTokenOwner> owner = RefreshTokenOwner.parse(value);
        if (owner.isEmpty()) {
            log.warn("Refresh Token 값 형식 오류로 무효 처리");
        }
        return owner;
    }

    // 인자는 토큰 원문이 아니라 해시다(공개 메서드 입구에서 한 번 계산한다)
    private String tokenKey(String tokenHash) {
        return TOKEN_PREFIX + tokenHash;
    }

    private String usedKey(String tokenHash) {
        return USED_PREFIX + tokenHash;
    }

    // 세션 시작은 로테이션해도 유지되므로 회원 + 세션 시작으로 세션을 구분한다. 같은 회원이 같은 초에 두 기기에서 로그인하면 겹치지만,
    // 한쪽 로그아웃 뒤 grace 동안 다른 쪽의 재발급만 거부되고 정상 갱신은 영향이 없다
    private String endedKey(RefreshTokenOwner owner) {
        return ENDED_PREFIX + owner.userId() + ":" + owner.sessionStartedAt().getEpochSecond();
    }

    private String userKey(Long userId) {
        return USER_PREFIX + userId;
    }

}
