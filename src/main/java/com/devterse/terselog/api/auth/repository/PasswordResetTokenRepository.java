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
 *   <li>{@code pwreset:token:{hash}} → {@code "{userId}:{tokenVersion}:{이메일(앞뒤 공백 제거·소문자) SHA-256}"} (TTL = app.password-reset.token-ttl)</li>
 * </ul>
 * 한 번만 쓸 수 있다(GETDEL). 발급 때의 tokenVersion을 함께 저장해, 그 뒤 비밀번호가 바뀌었으면(다른 재설정 포함) 남은 토큰도 쓸 수 없다.
 * 발급 때의 이메일 해시도 함께 저장해, 그 뒤 이메일을 바꿨으면(계정 변경은 tokenVersion을 올리지 않는다) 옛 주소로 간 링크를 쓸 수 없게 한다
 * (이메일 인증 토큰과 같은 해시). 이메일 원문은 저장하지 않는다.
 * 이메일 해시가 없는 옛 형식 값({@code "{userId}:{tokenVersion}"})은 깨진 값으로 보고 무효 처리한다(배포 전 변경이라 남은 운영 토큰은 없다).
 */
@Repository
@RequiredArgsConstructor
public class PasswordResetTokenRepository {

    private static final String SEPARATOR = ":";

    public record ResetTokenOwner(Long userId, int tokenVersion, String emailHash) {

        /** 토큰을 발급한 이메일과 같은지(대소문자 무시) */
        public boolean issuedFor(String email) {
            return emailHash.equals(OneTimeTokens.emailHash(email));
        }
    }

    private final StringRedisTemplate redisTemplate;

    /** 새 토큰(URL에 그대로 넣을 수 있는 Base64URL, 256비트)을 만들어 저장하고 원문을 돌려준다 */
    public String issue(Long userId, int tokenVersion, String email, Duration ttl) {
        String token = OneTimeTokens.newToken();
        String value = userId + SEPARATOR + tokenVersion + SEPARATOR + OneTimeTokens.emailHash(email);
        redisTemplate.opsForValue().set(key(token), value, ttl);
        return token;
    }

    /** 토큰을 지우며 주인을 돌려준다. 없거나(만료·사용됨) 값이 깨졌으면(이메일 해시가 없는 옛 형식 포함) 빈 값 */
    public Optional<ResetTokenOwner> consume(String token) {
        String value = redisTemplate.opsForValue().getAndDelete(key(token));
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(SEPARATOR);
        try {
            return parts.length == 3
                    ? Optional.of(new ResetTokenOwner(Long.parseLong(parts[0]), Integer.parseInt(parts[1]), parts[2]))
                    : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static String key(String token) {
        return AuthConstants.REDIS_PASSWORD_RESET_TOKEN_PREFIX + OneTimeTokens.sha256Hex(token);
    }
}
