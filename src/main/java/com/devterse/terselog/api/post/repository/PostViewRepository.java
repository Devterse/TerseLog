package com.devterse.terselog.api.post.repository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/**
 * 게시글 조회 기록(조회수 중복 방지).
 * {@code post:view:{postId}:{viewerKey}} → {@code "1"} (TTL = {@code app.post.view-dedup-ttl})
 */
@Slf4j
@Repository
public class PostViewRepository {

    private static final String KEY_PREFIX = "post:view:";
    private static final String VALUE = "1";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public PostViewRepository(StringRedisTemplate redisTemplate,
                              @Value("${app.post.view-dedup-ttl}") Duration ttl) {
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
    }

    /**
     * 조회를 기록하고, TTL 안의 첫 조회면 true를 돌려준다(SET NX라 동시에 와도 한 번만 true).
     * Redis 오류 시에는 게시글 조회가 실패하지 않도록 false(조회수 미증가)를 반환한다.
     */
    public boolean recordFirstView(Long postId, String viewerKey) {
        try {
            return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(KEY_PREFIX + postId + ":" + viewerKey, VALUE, ttl));
        } catch (DataAccessException e) {
            log.warn("게시글 조회 기록 저장 실패로 조회수를 올리지 않음 postId={}", postId, e);
            return false;
        }
    }
}
