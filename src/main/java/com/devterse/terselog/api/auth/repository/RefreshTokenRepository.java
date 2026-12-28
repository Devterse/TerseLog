package com.devterse.terselog.api.auth.repository;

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
 * Refresh Token 저장소. 토큰 원문은 쿠키로만 보내고 Redis에는 SHA-256 해시(hex)만 둔다({@link OneTimeTokens},
 * Redis가 유출돼도 Refresh 쿠키를 만들 수 없게). 공개 메서드는 원문을 받아 입구에서 한 번만 해시하고, 키·회원 집합 멤버는 모두 해시다.
 * <ul>
 *   <li>{@code refresh:{SHA-256(token) hex}} → {@code "{userId}:{tokenVersion}:{세션 시작 epoch초}"} (토큰별 TTL). 버전은 발급 시점의 회원 tokenVersion,
 *       세션 시작은 최초 로그인 시각이며 로테이션해도 유지한다(절대 만료 계산용).</li>
 *   <li>{@code refresh:user:{userId}} → 그 회원의 토큰 해시 집합. 비밀번호 변경·탈퇴 시 일괄 삭제용.
 *       TTL은 저장한 토큰의 TTL이 집합의 남은 TTL보다 길 때만 늘린다(줄이지 않는다). 절대 만료가 가까운 세션의 토큰은 TTL이 짧아
 *       최근 토큰이 가장 늦게 만료된다는 보장이 없으므로, 집합 TTL은 지금까지 저장한 토큰 중 가장 늦은 만료 이상으로 유지한다.</li>
 *   <li>{@code refresh:used:{SHA-256(token) hex}} → {@code "{폐기 epoch밀리초}:{폐기한 토큰의 값}"}. 로테이션으로 폐기한 토큰 표시
 *       (재사용 탐지와 grace 안 재발급용, TTL은 Refresh TTL). GETDEL과 같은 Lua 실행 안에서 남기고({@link #rotateAndGetOwner}), 이후 검증에 실패하면 지운다.</li>
 *   <li>{@code refresh:ended:{userId}:{세션 시작 epoch초}} → {@code "1"}. 로그아웃한 세션 표시(TTL은 grace). 로그아웃 직전에 폐기된 토큰으로
 *       grace 안에 다시 발급받아 로그아웃한 세션이 살아나지 않게 한다({@link #endSession}).</li>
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

    // 회원 Set에 토큰 해시를 넣고 TTL은 늘릴 때만 건다(SADD·PTTL·PEXPIRE를 원자 실행해 동시 저장끼리 TTL을 줄이지 않는다).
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

    // 로테이션: 토큰 값을 GETDEL하고, 값이 RefreshTokenOwner 형식("{userId}:{tokenVersion}:{세션 시작 epoch초}", 부호 허용 정수 셋)이면
    // 같은 실행 안에서 폐기 표시(refresh:used)를 남기고 값을 돌려준다. 표시 값은 RotatedToken 형식("{폐기 epoch밀리초}:{토큰 값}")이다.
    // 값이 없으면 nil, 형식이 깨졌으면 표시 없이 빈 문자열이다(Java에서 표시를 지우는 왕복과 그 실패 틈을 두지 않는다).
    // 두 명령 사이에 같은 토큰으로 온 동시 요청이 값도 표시도 못 보고 일반 401(쿠키 삭제)이 되는 틈을 없앤다
    private static final RedisScript<String> ROTATE_SCRIPT = new DefaultRedisScript<>("""
            local value = redis.call('GETDEL', KEYS[1])
            if not value then
                return nil
            end
            if not string.match(value, '^[+-]?%d+:[+-]?%d+:[+-]?%d+$') then
                return ''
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
     * 새 Refresh Token(URL에 그대로 넣을 수 있는 Base64URL, 256비트)을 만들어 저장하고 원문을 돌려준다. 회원별 토큰 집합에는 해시를 넣는다.
     * 로그아웃 없이 만료된 토큰은 집합에 남고, 집합 TTL은 저장할 때마다 늘어나 자주 쓰는 회원은 집합이 계속 커진다.
     * 그래서 저장할 때 집합 멤버 중 토큰 키가 이미 없는(만료·폐기된) 것을 지운다.
     * 집합 크기는 유효 토큰 수(TTL 안의 로그인·갱신 횟수)로 제한되므로 한 번에 읽어도 비용이 작다.
     * 정리 도중 동시에 추가된 토큰은 읽은 멤버에 없으므로 지워지지 않는다.
     */
    public String issue(RefreshTokenOwner owner, Duration ttl) {
        String refreshToken = OneTimeTokens.newToken();
        String tokenHash = OneTimeTokens.sha256Hex(refreshToken);
        String userKey = userKey(owner.userId());
        removeExpiredTokens(userKey);
        redisTemplate.opsForValue().set(tokenKey(tokenHash), owner.toValue(), ttl);
        redisTemplate.execute(ADD_TOKEN_SCRIPT, List.of(userKey), tokenHash, String.valueOf(ttl.toMillis()));
        return refreshToken;
    }

    /**
     * Refresh Token을 원자적으로 조회·삭제(GETDEL)하고 소유 정보를 반환한다.
     * 같은 토큰으로 동시에 요청해도 한 요청만 값을 받는다. 없거나 형식이 맞지 않으면 빈 값이다.
     * 형식이 맞지 않으면 userId를 알 수 없어 회원 Set에서 SREM하지 못한다. Set에 남은 토큰은 이미 값이 삭제됐으므로
     * 무효이고, Set 자체도 TTL로 사라진다.
     */
    public Optional<RefreshTokenOwner> deleteAndGetOwner(String refreshToken) {
        String tokenHash = OneTimeTokens.sha256Hex(refreshToken);
        Optional<RefreshTokenOwner> owner = Optional.ofNullable(redisTemplate.opsForValue().getAndDelete(tokenKey(tokenHash)))
                .flatMap(value -> {
                    Optional<RefreshTokenOwner> parsed = RefreshTokenOwner.parse(value);
                    if (parsed.isEmpty()) {
                        log.warn("Refresh Token 값 형식 오류로 무효 처리");
                    }
                    return parsed;
                });
        owner.ifPresent(o -> redisTemplate.opsForSet().remove(userKey(o.userId()), tokenHash));
        return owner;
    }

    /**
     * 로테이션용 조회·삭제. {@link #deleteAndGetOwner}처럼 GETDEL로 한 요청만 값을 받고, 값이 있으면 같은 Lua 실행 안에서
     * 폐기 표시({@code refresh:used:{토큰 해시}} → {@code "{rotatedAt epoch밀리초}:{토큰 값}"}, TTL {@code usedTtl})를 남긴다.
     * 같은 토큰이 grace 안에 다시 오면 재발급에, grace 뒤에 오면 탈취 징후로 보고 회원의 Refresh Token을 모두 끊는 데 쓴다. TTL은 Refresh TTL과 같게 둔다
     * (그 뒤에는 원래 토큰도 만료됐을 시점이라 표시가 필요 없다).
     * 값의 형식이 맞지 않으면 표시를 남기지 않고 빈 값을 돌려준다(표시 없이 무효 처리하던 동작과 같게).
     * <p>
     * 표시를 남긴 뒤에는 Redis 오류로 예외를 던지지 않는다. 호출한 쪽은 예외면 표시를 지우지 못하므로, 남은 표시 때문에
     * grace 뒤 재시도가 재사용으로 판정되어 모든 세션이 끊길 수 있다. 회원 Set의 SREM은 실패해도 해가 없다
     * (토큰 값은 이미 지웠고, Set 멤버는 다음 저장의 만료 멤버 정리와 Set TTL로 사라진다).
     */
    public Optional<RefreshTokenOwner> rotateAndGetOwner(String refreshToken, Instant rotatedAt, Duration usedTtl) {
        String tokenHash = OneTimeTokens.sha256Hex(refreshToken);
        String value = redisTemplate.execute(ROTATE_SCRIPT, List.of(tokenKey(tokenHash), usedKey(tokenHash)),
                String.valueOf(rotatedAt.toEpochMilli()), String.valueOf(usedTtl.toMillis()));
        if (value == null) {
            return Optional.empty();
        }
        if (value.isEmpty()) {
            log.warn("Refresh Token 값 형식 오류로 무효 처리");
            return Optional.empty();
        }
        Optional<RefreshTokenOwner> owner = RefreshTokenOwner.parse(value);
        if (owner.isEmpty()) {
            // Lua 형식 검사는 통과했지만 범위를 넘는 값(정수 범위 초과 등). 우리가 쓴 값에는 없으므로 표시만 지우고 무효로 본다
            log.warn("Refresh Token 값 형식 오류로 무효 처리");
            try {
                redisTemplate.delete(usedKey(tokenHash));
            } catch (DataAccessException e) {
                log.warn("Refresh Token 폐기 표시 삭제 실패: {}", e.getClass().getSimpleName());
            }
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
        redisTemplate.delete(usedKey(OneTimeTokens.sha256Hex(refreshToken)));
    }

    /** 로테이션으로 폐기된 토큰이면 소유 정보와 폐기 시각. 표시가 없거나 형식이 맞지 않으면 빈 값 */
    public Optional<RotatedToken> findRotated(String refreshToken) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(usedKey(OneTimeTokens.sha256Hex(refreshToken))))
                .flatMap(RotatedToken::parse);
    }

    /**
     * 로그아웃: 토큰을 지우고, 그 세션을 {@code markTtl}(grace) 동안 끝난 세션으로 표시한다. 재사용 표시(refresh:used)는 남기지 않는다.
     * 표시가 없으면 로그아웃 직전에 폐기된 토큰으로 grace 안에 다시 발급받을 수 있다.
     * 갱신 응답을 못 받아 이미 폐기된 토큰으로 로그아웃해도 폐기 표시에서 세션을 찾아 같은 표시를 남긴다.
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

    //회원의 모든 Refresh Token 삭제 (비밀번호 변경, 회원 삭제, 비밀번호 변경 잠금, Refresh Token 재사용 탐지). DB 커밋 후(afterCommit)에 호출되며, 커밋과 삭제 사이에 발급된 토큰은 /refresh의 버전 비교로 막는다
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

    //집합 멤버(토큰 해시) 중 토큰 키가 없는 것을 SREM한다. 멤버가 이미 해시이므로 다시 해시하지 않는다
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
