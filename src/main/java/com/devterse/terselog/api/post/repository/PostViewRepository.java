package com.devterse.terselog.api.post.repository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/**
 * 게시글 조회 기록(조회수 중복 방지용).
 * <ul>
 *   <li>{@code post:view:{postId}:{viewerKey}} → {@code "1"} (TTL = {@code app.post.view-dedup-ttl})</li>
 * </ul>
 * 같은 조회자가 TTL 안에 다시 조회하면 조회수를 올리지 않는다.
 */
@Slf4j
@Repository
public class PostViewRepository {

    public static final String VIEW_DEDUP_TTL_KEY = "app.post.view-dedup-ttl";
    private static final String KEY_PREFIX = "post:view:";
    private static final String VALUE = "1";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public PostViewRepository(StringRedisTemplate redisTemplate,
                              @Value("${" + VIEW_DEDUP_TTL_KEY + "}") Duration ttl) {
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
    }

    /**
     * 조회 기록을 남기고, TTL 안의 첫 조회면 true를 반환한다(SET NX EX로 원자적 처리).
     * Redis 오류 시에는 게시글 조회가 실패하지 않도록 false(조회수 미증가)를 반환한다.
     */
    public boolean markViewed(Long postId, String viewerKey) {
        try {
            return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key(postId, viewerKey), VALUE, ttl));
        } catch (DataAccessException e) {
            log.warn("게시글 조회 기록 저장 실패로 조회수를 올리지 않음 postId={}", postId, e);
            return false;
        }
    }

    private String key(Long postId, String viewerKey) {
        return KEY_PREFIX + postId + ":" + viewerKey;
    }
}
