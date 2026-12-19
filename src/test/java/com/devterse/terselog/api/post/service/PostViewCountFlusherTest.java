package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository.PendingViewCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 반영 흐름(되돌리기·배치·종료 시 반영)을 목으로 확인한다. 실제 DB 반영은 PostViewCountFlusherDbTest. */
@ExtendWith(MockitoExtension.class)
class PostViewCountFlusherTest {

    static final int BATCH = 2;

    @Mock PostViewRepository postViewRepository;
    @Mock PostRepository postRepository;
    @Mock PlatformTransactionManager transactionManager;

    PostViewCountFlusher flusher;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        flusher = new PostViewCountFlusher(postViewRepository, postRepository, transactionManager, BATCH);
    }

    @Test
    @DisplayName("꺼낸 증가분을 id 오름차순으로 DB에 더하고 커밋한다")
    void flush_appliesInIdOrder() {
        given(postViewRepository.drainPending(BATCH))
                .willReturn(List.of(new PendingViewCount(9L, 3), new PendingViewCount(2L, 5)))
                .willReturn(List.of());   // 가득 찬 배치 뒤에는 이어서 꺼내므로 두 번째는 빈 결과
        given(postRepository.addViewCount(any(), anyInt())).willReturn(1);

        int flushed = flusher.flush();

        assertThat(flushed).isEqualTo(2);
        InOrder order = inOrder(postRepository);
        order.verify(postRepository).addViewCount(2L, 5);
        order.verify(postRepository).addViewCount(9L, 3);
        verify(transactionManager).commit(any());
        verify(postViewRepository, never()).restorePending(anyList());
    }

    @Test
    @DisplayName("지워진 글(UPDATE 0행)의 증가분은 예외 없이 버린다")
    void flush_deletedPostIsDiscarded() {
        given(postViewRepository.drainPending(BATCH)).willReturn(List.of(new PendingViewCount(9L, 3)));
        given(postRepository.addViewCount(9L, 3)).willReturn(0);

        assertThatCode(() -> flusher.flush()).doesNotThrowAnyException();

        verify(postViewRepository, never()).restorePending(anyList());
    }

    @Test
    @DisplayName("DB 반영이 실패하면 같은 목록을 restorePending으로 되돌리고 예외를 다시 던진다")
    void flush_dbFailure_restores() {
        List<PendingViewCount> batch = List.of(new PendingViewCount(2L, 5), new PendingViewCount(9L, 3));
        given(postViewRepository.drainPending(BATCH)).willReturn(batch);
        RuntimeException failure = new QueryTimeoutException("db down");
        given(postRepository.addViewCount(2L, 5)).willThrow(failure);

        assertThatThrownBy(() -> flusher.flush()).isSameAs(failure);

        verify(postViewRepository).restorePending(batch);
        verify(transactionManager).rollback(any());
        verify(postViewRepository, times(1)).drainPending(anyInt());   // 실패하면 이어서 꺼내지 않는다
    }

    @Test
    @DisplayName("되돌리기도 실패하면 warn만 남기고 원래 예외를 던진다")
    void flush_restoreAlsoFails_originalExceptionPropagates() {
        List<PendingViewCount> batch = List.of(new PendingViewCount(2L, 5));
        given(postViewRepository.drainPending(BATCH)).willReturn(batch);
        RuntimeException failure = new QueryTimeoutException("db down");
        given(postRepository.addViewCount(2L, 5)).willThrow(failure);
        org.mockito.Mockito.doThrow(new RedisConnectionFailureException("redis down"))
                .when(postViewRepository).restorePending(batch);

        assertThatThrownBy(() -> flusher.flush()).isSameAs(failure);
    }

    @Test
    @DisplayName("꺼낸 배치가 가득 차면 이어서 꺼내고, 배치보다 적으면 멈춘다")
    void flush_continuesWhileBatchIsFull() {
        given(postViewRepository.drainPending(BATCH))
                .willReturn(List.of(new PendingViewCount(1L, 1), new PendingViewCount(2L, 1)))
                .willReturn(List.of(new PendingViewCount(3L, 1)));
        given(postRepository.addViewCount(any(), anyInt())).willReturn(1);

        int flushed = flusher.flush();

        assertThat(flushed).isEqualTo(3);
        verify(postViewRepository, times(2)).drainPending(BATCH);
    }

    @Test
    @DisplayName("꺼낼 것이 없으면 DB를 건드리지 않는다")
    void flush_empty() {
        given(postViewRepository.drainPending(BATCH)).willReturn(List.of());

        assertThat(flusher.flush()).isZero();

        verify(postRepository, never()).addViewCount(any(), anyInt());
    }

    @Test
    @DisplayName("Redis 오류는 flush에서 그대로 던지고, 스케줄 진입점은 삼키고 warn만 남긴다")
    void redisFailure_flushThrows_scheduledSwallows() {
        given(postViewRepository.drainPending(BATCH)).willThrow(new RedisConnectionFailureException("down"));

        assertThatThrownBy(() -> flusher.flush()).isInstanceOf(RedisConnectionFailureException.class);
        assertThatCode(() -> flusher.scheduledFlush()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("stop()은 마지막으로 한 번 반영하고, Redis 연결보다 먼저 멈추도록 phase가 0보다 크다")
    void stop_flushes() {
        given(postViewRepository.drainPending(BATCH)).willReturn(List.of(new PendingViewCount(1L, 4)));
        given(postRepository.addViewCount(1L, 4)).willReturn(1);
        flusher.start();
        assertThat(flusher.isRunning()).isTrue();

        flusher.stop();

        verify(postRepository).addViewCount(1L, 4);
        assertThat(flusher.isRunning()).isFalse();
        assertThat(flusher.getPhase()).isPositive();
    }
}
