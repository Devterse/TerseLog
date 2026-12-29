package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.auth.security.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;

/**
 * 구글·GitHub 화면으로 보낸 요청(state). 돌아온 요청이 우리가 시작한 것인지 확인하고, PKCE verifier를 서버에만 둔다.
 * <ul>
 *   <li>{@code oauth:state:{SHA-256(state) hex}} → {@code "{제공자}:{탈퇴를 요청한 회원 id, 로그인이면 0}:{PKCE verifier}"} (TTL = app.oauth.state-ttl)</li>
 * </ul>
 * 한 번만 쓸 수 있다(GETDEL). 로그인용 state로 탈퇴하거나 그 반대로 쓰지 못하게 용도를 함께 저장한다.
 */
@Repository
@RequiredArgsConstructor
public class OAuthStateRepository {

    private static final String KEY_PREFIX = "oauth:state:";
    private static final String SEPARATOR = ":";
    private static final long LOGIN = 0L;   // 회원 id는 1부터라 겹치지 않는다

    /** @param withdrawUserId 탈퇴 확인이면 요청한 회원 id, 로그인이면 null */
    public record OAuthState(OAuthProvider provider, Long withdrawUserId, String codeVerifier) {
    }

    /** @param state 브라우저로 보내는 값. codeVerifier는 서버만 알고 제공자에게는 해시만 먼저 보낸다 */
    public record IssuedState(String state, String codeVerifier) {
    }

    private final StringRedisTemplate redisTemplate;

    public IssuedState issue(OAuthProvider provider, Long withdrawUserId, Duration ttl) {
        IssuedState issued = new IssuedState(TokenHashUtil.newToken(), TokenHashUtil.newToken());
        String value = provider + SEPARATOR + (withdrawUserId == null ? LOGIN : withdrawUserId) + SEPARATOR + issued.codeVerifier();
        redisTemplate.opsForValue().set(key(issued.state()), value, ttl);
        return issued;
    }

    /** state를 지우며 내용을 돌려준다. 없으면(만료·사용됨·우리가 만들지 않음) 빈 값 */
    public Optional<OAuthState> consume(String state) {
        String value = redisTemplate.opsForValue().getAndDelete(key(state));
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(SEPARATOR, 3);
        long userId = Long.parseLong(parts[1]);
        return Optional.of(new OAuthState(OAuthProvider.valueOf(parts[0]), userId == LOGIN ? null : userId, parts[2]));
    }

    private static String key(String state) {
        return KEY_PREFIX + TokenHashUtil.sha256Hex(state);
    }
}
