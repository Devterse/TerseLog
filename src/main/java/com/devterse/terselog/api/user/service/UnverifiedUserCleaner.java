package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 가입하고 이메일을 인증하지 않은 채 app.user.unverified-retention이 지난 회원을 지운다.
 * 남의 이메일·없는 이메일로 가입해 그 이메일·아이디·닉네임을 계속 선점하는 것을 막는다(가입 이메일 인증의 한계 보완).
 * <p>
 * 대상은 가입 뒤 한 번도 바뀌지 않은 미인증 회원뿐이다(조건은 UserRepositoryImpl.findAbandonedUnverifiedIds).
 * 미인증 회원은 로그인할 수 없어 글·댓글·이미지·Refresh Token이 없으므로 탈퇴(익명화) 대신 행을 지운다.
 * 삭제는 회원마다 따로 트랜잭션으로 하고, 엔티티 삭제는 {@code WHERE id = ? AND version = ?}라 확인과 삭제 사이에
 * 인증·수정되면 낙관적 락 충돌로 지우지 않는다. 한 회원의 실패는 건너뛰고 계속한다(다음 실행에서 다시 확인).
 * 서버 여러 대가 같은 시각에 실행해도 이미 지운 회원은 다시 읽히지 않아 결과는 같다.
 */
@Slf4j
@Component
public class UnverifiedUserCleaner {

    private final UserRepository userRepository;
    private final TransactionOperations transaction;
    private final Duration retention;
    private final int batchSize;

    public UnverifiedUserCleaner(UserRepository userRepository, TransactionOperations transaction,
                                 @Value("${app.user.unverified-retention}") Duration retention,
                                 @Value("${app.user.unverified-cleanup-batch-size}") int batchSize) {
        this.userRepository = userRepository;
        this.transaction = transaction;
        this.retention = retention;
        this.batchSize = batchSize;
    }

    @Scheduled(cron = "${app.user.unverified-cleanup-cron}", zone = "UTC")
    public void scheduledCleanUp() {
        try {
            int deleted = cleanUp();
            if (deleted > 0) {
                log.info("미인증 회원 정리: {}명 삭제", deleted);
            }
        } catch (RuntimeException e) {
            log.error("미인증 회원 정리 작업 실패", e);   // 다음 실행에서 다시 시도한다
        }
    }

    /** 정리 대상을 지우고 지운 회원 수를 돌려준다 */
    public int cleanUp() {
        LocalDateTime cutoff = UtcTime.now().minus(retention);
        long lastId = 0;
        int deleted = 0;
        List<Long> batch;
        do {
            batch = userRepository.findAbandonedUnverifiedIds(cutoff, lastId, batchSize);
            for (Long userId : batch) {
                lastId = userId;
                if (deleteQuietly(userId, cutoff)) {
                    deleted++;
                }
            }
        } while (batch.size() == batchSize);
        return deleted;
    }

    // 트랜잭션 안에서 다시 읽어 조건을 확인한다(목록을 읽은 뒤 인증·수정됐을 수 있다)
    private boolean deleteQuietly(Long userId, LocalDateTime cutoff) {
        try {
            Boolean deleted = transaction.execute(status -> userRepository.findById(userId)
                    .filter(user -> isAbandoned(user, cutoff))
                    .map(user -> {
                        userRepository.delete(user);
                        return true;
                    })
                    .orElse(false));
            if (Boolean.TRUE.equals(deleted)) {
                log.info("미인증 회원 삭제: userId={}", userId);
                return true;
            }
            return false;
        } catch (RuntimeException e) {   // 동시 인증(낙관적 락 충돌)·예상하지 못한 FK 등
            log.warn("미인증 회원 정리 중 삭제 실패 userId={}, 원인={}", userId, e.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean isAbandoned(User user, LocalDateTime cutoff) {
        return !user.isEmailVerified() && !user.isDeleted() && user.getVersion() == 0L && user.getCreateAt().isBefore(cutoff);
    }
}
