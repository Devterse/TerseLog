package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository.PendingViewCount;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;
import java.util.List;

/**
 * Redis에 쌓인 조회수 증가분({@link PostViewRepository})을 주기적으로 DB {@code tb_post.view_cnt}에 반영한다.
 * <ul>
 *   <li>증가분은 Lua로 원자적으로 꺼내므로(꺼낸 서버만 가진다) 여러 서버가 동시에 반영해도 같은 증가분을 두 번 더하지 않는다.</li>
 *   <li>꺼낸 뒤 DB 반영이 실패하면 Redis에 되돌린다(best effort). 되돌리기도 실패하면 그 증가분은 유실된다(warn 로그).</li>
 *   <li>지워진 글은 UPDATE 0행이라 증가분을 버린다.</li>
 *   <li>앱 종료 때 한 번 더 반영한다(best effort, {@link #stop()}).</li>
 * </ul>
 * 한계: Redis 재시작·데이터 유실 시 아직 반영하지 않은 증가분은 사라진다(조회수 정확도보다 조회 처리량을 택함).
 */
@Slf4j
@Component
public class PostViewCountFlusher implements SmartLifecycle {

    // 종료 시 멈추는 순서: phase가 큰 것부터 멈춘다. Redis 연결(JedisConnectionFactory, phase 0)이 멈추기 바로 전에 반영한다.
    // 웹 서버·STOMP 브로커 등은 phase가 더 커서 먼저 멈추므로, 새 조회가 더 들어오지 않은 뒤에 마지막 반영을 한다.
    // @PreDestroy는 쓰지 않는다: 소멸 콜백은 생명주기 stop 뒤라 Redis 연결이 이미 멈춰 있다
    private static final int SHUTDOWN_FLUSH_PHASE = 1;

    private final PostViewRepository postViewRepository;
    private final PostRepository postRepository;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;
    private volatile boolean running;

    public PostViewCountFlusher(PostViewRepository postViewRepository, PostRepository postRepository,
                                PlatformTransactionManager transactionManager,
                                @Value("${app.post.view-flush-batch-size}") int batchSize) {
        this.postViewRepository = postViewRepository;
        this.postRepository = postRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        // 0 이하면 아무것도 꺼내지 못해 증가분이 조용히 쌓이기만 하므로 기동 때 막는다
        if (batchSize <= 0) {
            throw new IllegalArgumentException("app.post.view-flush-batch-size는 1 이상이어야 한다");
        }
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.post.view-flush-interval}", initialDelayString = "${app.post.view-flush-interval}")
    public void scheduledFlush() {
        flushQuietly();
    }

    @Override
    public void start() {
        running = true;
    }

    /** 종료 직전 마지막 반영 */
    @Override
    public void stop() {
        flushQuietly();
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return SHUTDOWN_FLUSH_PHASE;
    }

    /**
     * 쌓인 증가분을 배치 크기씩 꺼내 반영하고, 반영한 글 수를 돌려준다.
     * 꺼낸 배치가 배치 크기보다 작으면 멈춘다(그동안 새로 쌓인 증가분은 다음 주기에 반영한다).
     * Redis 오류는 그대로 던진다(꺼내기 전이면 키가 남아 있어 다음 주기에 다시 시도한다).
     */
    public int flush() {
        int flushed = 0;
        List<PendingViewCount> batch;
        do {
            batch = postViewRepository.drainPending(batchSize);
            if (batch.isEmpty()) {
                break;
            }
            applyOrRestore(batch);
            flushed += batch.size();
        } while (batch.size() == batchSize);
        return flushed;
    }

    private void flushQuietly() {
        try {
            flush();
        } catch (RuntimeException e) {
            log.warn("조회수 반영 실패, 다음 주기에 다시 시도", e);
        }
    }

    // 한 트랜잭션에서 반영한다. id 오름차순으로 갱신해 여러 서버의 반영 트랜잭션끼리 행 락 순서를 맞춘다
    private void applyOrRestore(List<PendingViewCount> batch) {
        List<PendingViewCount> sorted = batch.stream().sorted(Comparator.comparing(PendingViewCount::postId)).toList();
        try {
            transactionTemplate.executeWithoutResult(status -> sorted.forEach(count -> {
                int delta = (int) Math.min(Integer.MAX_VALUE, count.delta());
                postRepository.addViewCount(count.postId(), delta);   // 지워진 글이면 0행: 증가분을 버린다
            }));
        } catch (RuntimeException e) {
            restore(sorted);
            throw e;   // 이번 주기는 멈추고 다음 주기에 되돌린 증가분부터 다시 시도한다
        }
    }

    private void restore(List<PendingViewCount> batch) {
        try {
            postViewRepository.restorePending(batch);
        } catch (DataAccessException e) {
            log.warn("조회수 증가분 되돌리기 실패로 {}개 글의 증가분 유실", batch.size(), e);
        }
    }
}
