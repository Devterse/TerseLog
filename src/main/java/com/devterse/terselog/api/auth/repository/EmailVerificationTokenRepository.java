package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * 이메일 인증 토큰. 메일로 보낸 원문은 저장하지 않고 SHA-256 해시만 키로 둔다.
 * <ul>
 *   <li>{@code emailverify:token:{hash}} → {@code "{userId}:{이메일(소문자) SHA-256}"} (TTL = app.email-verification.token-ttl)</li>
 * </ul>
 * 한 번만 쓸 수 있다(GETDEL). 발급 때의 이메일 해시를 함께 저장해, 그 뒤 이메일을 바꿨으면 옛 주소로 간 링크로 새 주소를 인증하지 못하게 한다.
 * 이메일 원문은 저장하지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class EmailVerificationTokenRepository {

    private static final String SEPARATOR = ":";

    public record VerificationTokenOwner(Long userId, String emailHash) {

        /** 토큰을 발급한 이메일과 같은지(대소문자 무시) */
        public boolean issuedFor(String email) {
            return emailHash.equals(hashEmail(email));
        }
    }

    private final StringRedisTemplate redisTemplate;

    /** 새 토큰을 만들어 저장하고 원문을 돌려준다 */
    public String issue(Long userId, String email, Duration ttl) {
        String token = OneTimeTokens.newToken();
        redisTemplate.opsForValue().set(key(token), userId + SEPARATOR + hashEmail(email), ttl);
        return token;
    }

    /** 토큰을 지우며 주인을 돌려준다. 없거나(만료·사용됨) 값이 깨졌으면 빈 값 */
    public Optional<VerificationTokenOwner> consume(String token) {
        String value = redisTemplate.opsForValue().getAndDelete(key(token));
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(SEPARATOR);
        try {
            return parts.length == 2
                    ? Optional.of(new VerificationTokenOwner(Long.parseLong(parts[0]), parts[1]))
                    : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static String hashEmail(String email) {
        return OneTimeTokens.sha256Hex(email.strip().toLowerCase(Locale.ROOT));
    }

    private static String key(String token) {
        return AuthConstants.REDIS_EMAIL_VERIFICATION_TOKEN_PREFIX + OneTimeTokens.sha256Hex(token);
    }
}
