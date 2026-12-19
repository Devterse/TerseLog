package com.devterse.terselog.api.post.repository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 게시글 조회 기록(조회수 중복 방지)과 아직 DB에 반영하지 않은 조회수 증가분(버퍼).
 * <ul>
 *   <li>{@code post:view:{postId}:{viewerKey}} → {@code "1"} (TTL = {@code app.post.view-dedup-ttl}): 조회 기록</li>
 *   <li>{@code post:view:pending:{postId}} → 증가분(정수, TTL 없음): DB에 아직 더하지 않은 조회수</li>
 *   <li>{@code post:view:dirty} → Set(postId): 증가분이 쌓인 글 목록(반영 대상)</li>
 * </ul>
 * postId는 숫자라 조회 기록 키와 {@code pending}·{@code dirty} 키가 겹치지 않는다.
 * <p>
 * 불변식: 증가분 키가 있으면 그 글은 dirty 목록에 있다. 쌓기·꺼내기·되돌리기를 모두 Lua 하나로 처리해 이 조건을 지킨다.
 * 여러 키를 한 스크립트에서 쓰므로 단일 Redis(비클러스터)를 전제로 한다.
 */
@Slf4j
@Repository
public class PostViewRepository {

    public static final String VIEW_DEDUP_TTL_KEY = "app.post.view-dedup-ttl";
    private static final String KEY_PREFIX = "post:view:";
    private static final String PENDING_PREFIX = KEY_PREFIX + "pending:";
    private static final String DIRTY_KEY = KEY_PREFIX + "dirty";
    private static final String VALUE = "1";

    // 첫 조회(SET NX 성공)면 증가분을 1 올리고 dirty에 넣는다. 반환값은 아직 DB에 반영되지 않은 증가분(첫 조회가 아니면 그 값을 읽기만 한다).
    // 한 스크립트라 꺼내기(DRAIN)와 섞이지 않는다: 꺼낸 뒤의 INCR은 새 키를 1부터 만들고 dirty에 다시 넣는다
    private static final RedisScript<Long> RECORD_VIEW_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', ARGV[2]) then
                local pending = redis.call('INCR', KEYS[2])
                redis.call('SADD', KEYS[3], ARGV[3])
                return pending
            end
            local pending = redis.call('GET', KEYS[2])
            if pending then
                return tonumber(pending)
            end
            return 0
            """, Long.class);

    // dirty에서 글을 최대 ARGV[2]개 꺼내고 각 글의 증가분을 읽고 지운다. 반환: {postId, delta, postId, delta, ...}(문자열).
    // 꺼낸 글과 증가분은 이 스크립트를 실행한 서버만 가지므로 여러 서버가 동시에 실행해도 같은 증가분을 두 번 반영하지 않는다
    private static final RedisScript<List> DRAIN_SCRIPT = new DefaultRedisScript<>("""
            local ids = redis.call('SPOP', KEYS[1], ARGV[2])
            local result = {}
            for _, id in ipairs(ids) do
                local key = ARGV[1] .. id
                local delta = redis.call('GET', key)
                if delta then
                    redis.call('DEL', key)
                    table.insert(result, id)
                    table.insert(result, delta)
                end
            end
            return result
            """, List.class);

    // 꺼낸 증가분을 되돌린다(DB 반영 실패 시). ARGV: {pendingPrefix, postId, delta, postId, delta, ...}
    private static final RedisScript<Long> RESTORE_SCRIPT = new DefaultRedisScript<>("""
            for i = 2, #ARGV, 2 do
                redis.call('INCRBY', ARGV[1] .. ARGV[i], ARGV[i + 1])
                redis.call('SADD', KEYS[1], ARGV[i])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public PostViewRepository(StringRedisTemplate redisTemplate,
                              @Value("${" + VIEW_DEDUP_TTL_KEY + "}") Duration ttl) {
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
    }

    /**
     * 조회를 기록하고, TTL 안의 첫 조회면 증가분 버퍼를 1 올린다(Lua 하나로 원자 처리).
     * 반환값은 이 글의 아직 DB에 반영되지 않은 증가분이다(첫 조회면 이번 조회 포함, 아니면 읽기만).
     * Redis 오류 시에는 게시글 조회가 실패하지 않도록 0(조회수 미증가)을 반환한다.
     */
    public long recordView(Long postId, String viewerKey) {
        try {
            Long pending = redisTemplate.execute(RECORD_VIEW_SCRIPT,
                    List.of(KEY_PREFIX + postId + ":" + viewerKey, PENDING_PREFIX + postId, DIRTY_KEY),
                    VALUE, String.valueOf(ttl.toMillis()), String.valueOf(postId));
            return pending == null ? 0 : pending;
        } catch (DataAccessException e) {
            log.warn("게시글 조회 기록 저장 실패로 조회수를 올리지 않음 postId={}", postId, e);
            return 0;
        }
    }

    /**
     * 증가분이 쌓인 글을 최대 {@code limit}개 꺼낸다. 꺼낸 증가분은 Redis에서 지워지므로 호출자가 DB에 반영하거나
     * 실패하면 {@link #restorePending}으로 되돌린다. Redis 오류는 그대로 던진다(호출자가 다음 주기에 다시 시도).
     */
    public List<PendingViewCount> drainPending(int limit) {
        List<?> raw = redisTemplate.execute(DRAIN_SCRIPT, List.of(DIRTY_KEY), PENDING_PREFIX, String.valueOf(limit));
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<PendingViewCount> drained = new ArrayList<>(raw.size() / 2);
        for (int i = 0; i + 1 < raw.size(); i += 2) {
            long delta = Long.parseLong(String.valueOf(raw.get(i + 1)));
            if (delta > 0) {
                drained.add(new PendingViewCount(Long.parseLong(String.valueOf(raw.get(i))), delta));
            }
        }
        return drained;
    }

    /** 꺼낸 증가분을 다시 쌓는다(DB 반영 실패 시). Redis 오류는 그대로 던진다 */
    public void restorePending(List<PendingViewCount> counts) {
        if (counts.isEmpty()) {
            return;
        }
        List<String> args = new ArrayList<>(counts.size() * 2 + 1);
        args.add(PENDING_PREFIX);
        for (PendingViewCount count : counts) {
            args.add(String.valueOf(count.postId()));
            args.add(String.valueOf(count.delta()));
        }
        redisTemplate.execute(RESTORE_SCRIPT, List.of(DIRTY_KEY), args.toArray());
    }

    /** 한 글의 아직 DB에 반영되지 않은 조회수 증가분 */
    public record PendingViewCount(Long postId, long delta) {
    }
}
