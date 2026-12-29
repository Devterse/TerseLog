package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.security.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;

/**
 * 메일 링크로 보내는 토큰(비밀번호 재설정, 이메일 인증). 원문은 메일로만 보내고 SHA-256 해시만 키로 둔다(Redis가 유출돼도 링크를 만들 수 없게).
 * <ul>
 *   <li>{@code pwreset:token:{hash}}, {@code emailverify:token:{hash}}
 *       → {@code "{userId}:{tokenVersion}:{이메일(앞뒤 공백 제거·소문자) SHA-256}"} (TTL은 발급하는 기능의 token-ttl)</li>
 * </ul>
 * 용도마다 키 접두사가 달라, 인증 링크로 비밀번호를 재설정하거나 그 반대로 쓸 수 없다. 한 번만 쓸 수 있다(GETDEL).
 * 발급 때의 이메일 해시를 함께 저장해, 그 뒤 이메일을 바꿨으면 옛 주소로 간 링크를 쓸 수 없게 한다(이메일 변경은 tokenVersion을 올리지 않는다).
 * tokenVersion은 재설정만 확인한다: 그 뒤 비밀번호가 바뀌었으면(다른 재설정 포함) 남은 재설정 링크도 쓸 수 없다.
 */
@Repository
@RequiredArgsConstructor
public class MailTokenRepository {

    static final String PASSWORD_RESET_PREFIX = "pwreset:token:";
    static final String EMAIL_VERIFICATION_PREFIX = "emailverify:token:";
    private static final String SEPARATOR = ":";
    private static final int VERSION_NOT_USED = 0;   // 이메일 인증은 비밀번호가 바뀌어도 링크를 쓸 수 있어 버전을 확인하지 않는다

    public record MailTokenOwner(Long userId, int tokenVersion, String emailHash) {

        /** 토큰을 발급한 이메일과 같은지(대소문자 무시) */
        public boolean issuedFor(String email) {
            return emailHash.equals(TokenHashUtil.emailHash(email));
        }
    }

    private final StringRedisTemplate redisTemplate;

    /** 재설정 토큰을 만들어 저장하고 원문을 돌려준다 */
    public String issuePasswordReset(Long userId, int tokenVersion, String email, Duration ttl) {
        return issue(PASSWORD_RESET_PREFIX, userId, tokenVersion, email, ttl);
    }

    /** 이메일 인증 토큰을 만들어 저장하고 원문을 돌려준다 */
    public String issueEmailVerification(Long userId, String email, Duration ttl) {
        return issue(EMAIL_VERIFICATION_PREFIX, userId, VERSION_NOT_USED, email, ttl);
    }

    /** 재설정 토큰을 지우며 주인을 돌려준다. 없거나(만료·사용됨) 값이 깨졌으면 빈 값 */
    public Optional<MailTokenOwner> consumePasswordReset(String token) {
        return consume(PASSWORD_RESET_PREFIX, token);
    }

    /** 이메일 인증 토큰을 지우며 주인을 돌려준다. 없거나(만료·사용됨) 값이 깨졌으면 빈 값 */
    public Optional<MailTokenOwner> consumeEmailVerification(String token) {
        return consume(EMAIL_VERIFICATION_PREFIX, token);
    }

    private String issue(String prefix, Long userId, int tokenVersion, String email, Duration ttl) {
        String token = TokenHashUtil.newToken();
        String value = userId + SEPARATOR + tokenVersion + SEPARATOR + TokenHashUtil.emailHash(email);
        redisTemplate.opsForValue().set(prefix + TokenHashUtil.sha256Hex(token), value, ttl);
        return token;
    }

    private Optional<MailTokenOwner> consume(String prefix, String token) {
        String value = redisTemplate.opsForValue().getAndDelete(prefix + TokenHashUtil.sha256Hex(token));
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(SEPARATOR);
        try {
            return parts.length == 3
                    ? Optional.of(new MailTokenOwner(Long.parseLong(parts[0]), Integer.parseInt(parts[1]), parts[2]))
                    : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
