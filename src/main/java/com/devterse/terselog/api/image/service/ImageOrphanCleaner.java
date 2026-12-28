package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.image.entity.Image;
import com.devterse.terselog.api.image.repository.ImageRepository;
import com.devterse.terselog.api.image.storage.ImageStorage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 글에 쓰이지 않는 이미지 정리. 올린 지 app.image.orphan-grace가 지났는데 어떤 게시글·임시저장 본문에도 없는 이미지의 파일과 기록을 지운다
 * (업로드 뒤 글을 저장하지 않았거나, 글을 고치거나 지워 더 쓰이지 않게 된 이미지).
 * 서버 여러 대가 같은 시각에 실행해도 삭제가 멱등이라 결과는 같다.
 * <p>
 * 한계: 사용 여부를 본문 LIKE로 확인하므로 이미지 수 × 게시글·임시저장 전체를 읽는다(야간 1회 전제).
 * 확인과 삭제 사이에 그 이미지를 넣은 글이 저장되면 그 글의 이미지가 깨진다(유예 시간이 지난 이미지를 새 글에 다시 쓰는 드문 경우).
 */
@Slf4j
@Component
public class ImageOrphanCleaner {

    private final ImageRepository imageRepository;
    private final ImageStorage imageStorage;
    private final ImageReferenceChecker referenceChecker;
    private final Duration orphanGrace;
    private final int batchSize;

    public ImageOrphanCleaner(ImageRepository imageRepository, ImageStorage imageStorage,
                              ImageReferenceChecker referenceChecker,
                              @Value("${app.image.orphan-grace}") Duration orphanGrace,
                              @Value("${app.image.cleanup-batch-size}") int batchSize) {
        this.imageRepository = imageRepository;
        this.imageStorage = imageStorage;
        this.referenceChecker = referenceChecker;
        this.orphanGrace = orphanGrace;
        this.batchSize = batchSize;
    }

    @Scheduled(cron = "${app.image.cleanup-cron}", zone = "UTC")
    public void scheduledCleanUp() {
        try {
            int deleted = cleanUp();
            if (deleted > 0) {
                log.info("글에 쓰이지 않는 이미지 정리: {}개 삭제", deleted);
            }
        } catch (RuntimeException e) {
            log.error("이미지 정리 작업 실패", e);   // 다음 실행에서 다시 시도한다
        }
    }

    /** 정리 대상을 지우고 지운 개수를 돌려준다. 한 이미지의 삭제 실패는 건너뛰고 계속한다 */
    public int cleanUp() {
        LocalDateTime cutoff = UtcTime.now().minus(orphanGrace);
        long lastId = 0;
        int deleted = 0;
        List<Image> batch;
        do {
            batch = imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(lastId, cutoff, Limit.of(batchSize));
            for (Image image : batch) {
                lastId = image.getId();
                if (!isUsed(image.getStoredName()) && deleteQuietly(image)) {
                    deleted++;
                }
            }
        } while (batch.size() == batchSize);
        return deleted;
    }

    // 임시저장을 먼저 본다. 게시는 글 등록과 임시저장 삭제를 함께 커밋하므로, 두 확인 사이에 게시돼도 글에서 찾는다.
    // 반대 순서면 "글에 아직 없음 → 게시 → 임시저장에 이미 없음"이 되어 방금 게시한 글의 이미지를 지운다
    private boolean isUsed(String storedName) {
        return referenceChecker.isUsedInDraft(storedName) || referenceChecker.isUsedInPost(storedName);
    }

    // 파일을 먼저 지운다: 기록 삭제가 실패해도 다음 실행에서 다시 지운다(파일 삭제는 멱등)
    private boolean deleteQuietly(Image image) {
        try {
            imageStorage.delete(image.getStoredName());
            imageRepository.delete(image);
            return true;
        } catch (IOException | RuntimeException e) {
            log.warn("이미지 정리 중 삭제 실패 imageId={}", image.getId(), e);
            return false;
        }
    }
}
