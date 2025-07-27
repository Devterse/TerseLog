package com.miniware.blog.api.auth.repository;

import com.miniware.blog.api.auth.constants.AuthConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Repository
@RequiredArgsConstructor
public class RefreshTokenRepository {
    private final StringRedisTemplate redisTemplate;

    //Refresh Token 저장
    public void save(String refreshToken, Long userId, long ttl) {
        String key = AuthConstants.REDIS_REFRESH_TOKEN_PREFIX + refreshToken;   //"refresh:{refreshToken}" 형태의 키
        redisTemplate.opsForValue().set(key, String.valueOf(userId), ttl, TimeUnit.SECONDS); // TTL 설정
    }

    //userId 조회
    public Optional<Long> findUserIdByRefreshToken(String refreshToken) {
        String key = AuthConstants.REDIS_REFRESH_TOKEN_PREFIX + refreshToken;
        String userId = redisTemplate.opsForValue().get(key);
        return Optional.ofNullable(userId).map(Long::valueOf);
    }

    //Refresh Token 삭제
    public void delete(String refreshToken) {
        String key = AuthConstants.REDIS_REFRESH_TOKEN_PREFIX + refreshToken;
        redisTemplate.delete(key);
    }

}
