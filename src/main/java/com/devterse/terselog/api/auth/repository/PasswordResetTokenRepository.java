package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;

/**
 * 비밀번호 재설정 토큰. 메일로 보낸 원문 토큰은 저장하지 않고 SHA-256 해시만 키로 둔다(Redis가 유출돼도 링크를 만들 수 없게).
 * <ul>
 *   <li>{@code pwreset:token:{hash}} → {@code "{userId}:{tokenVersion}"} (TTL = app.password-reset.token-ttl)</li>
 * </ul>
 * 한 번만 쓸 수 있다(GETDEL). 발급 때의 tokenVersion을 함께 저장해, 그 뒤 비밀번호가 바뀌었으면(다른 재설정 포함) 남은 토큰도 쓸 수 없다.
 */
@Repository
@RequiredArgsConstructor
public class PasswordResetTokenRepository {

    private static final String SEPARATOR = ":";

    public record ResetTokenOwner(Long userId, int tokenVersion) {
    }

    private final StringRedisTemplate redisTemplate;

    /** 새 토큰(URL에 그대로 넣을 수 있는 Base64URL, 256비트)을 만들어 저장하고 원문을 돌려준다 */
    public String issue(Long userId, int tokenVersion, Duration ttl) {
        String token = OneTimeTokens.newToken();
        redisTemplate.opsForValue().set(key(token), userId + SEPARATOR + tokenVersion, ttl);
        return token;
    }

    /** 토큰을 지우며 주인을 돌려준다. 없거나(만료·사용됨) 값이 깨졌으면 빈 값 */
    public Optional<ResetTokenOwner> consume(String token) {
        String value = redisTemplate.opsForValue().getAndDelete(key(token));
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(SEPARATOR);
        try {
            return parts.length == 2
                    ? Optional.of(new ResetTokenOwner(Long.parseLong(parts[0]), Integer.parseInt(parts[1])))
                    : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static String key(String token) {
        return AuthConstants.REDIS_PASSWORD_RESET_TOKEN_PREFIX + OneTimeTokens.sha256Hex(token);
    }
}
