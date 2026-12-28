package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.image.entity.Image;
import com.devterse.terselog.api.image.repository.ImageRepository;
import com.devterse.terselog.api.image.storage.ImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImageOrphanCleanerTest {

    @Mock ImageRepository imageRepository;
    @Mock ImageStorage storage;
    @Mock ImageReferenceChecker referenceChecker;
    ImageOrphanCleaner cleaner;

    @BeforeEach
    void setUp() {
        cleaner = new ImageOrphanCleaner(imageRepository, storage, referenceChecker, Duration.ofHours(24), 2);
    }

    private static Image image(long id, String name) {
        Image image = Image.builder().storedName(name).userId(1L).build();
        ReflectionTestUtils.setField(image, "id", id);
        return image;
    }

    @Test
    @DisplayName("쓰이지 않는 이미지만 파일·기록을 지우고, 배치를 마지막 id부터 이어 읽는다")
    void cleanUp_deletesOnlyUnreferenced() throws Exception {
        Image a = image(1, "a.png"), b = image(2, "b.png"), c = image(5, "c.png");
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(0L), any(LocalDateTime.class), eq(Limit.of(2))))
                .willReturn(List.of(a, b));
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(2L), any(LocalDateTime.class), eq(Limit.of(2))))
                .willReturn(List.of(c));
        given(referenceChecker.isUsedInPost(anyString())).willAnswer(inv -> "b.png".equals(inv.getArgument(0)));

        int deleted = cleaner.cleanUp();

        assertThat(deleted).isEqualTo(2);
        verify(storage).delete("a.png");
        verify(storage).delete("c.png");
        verify(storage, never()).delete("b.png");
        verify(imageRepository).delete(a);
        verify(imageRepository).delete(c);
        verify(imageRepository, never()).delete(b);
    }

    @Test
    @DisplayName("확인하는 사이에 게시돼 임시저장에서 글로 옮겨진 이미지를 지우지 않는다(임시저장을 먼저 확인)")
    void cleanUp_keepsImagePublishedDuringCheck() throws Exception {
        // given: 첫 확인이 끝나는 순간 게시된다
        Image a = image(1, "a.png");
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(0L), any(LocalDateTime.class), eq(Limit.of(2))))
                .willReturn(List.of(a));
        AtomicBoolean published = new AtomicBoolean();
        lenient().when(referenceChecker.isUsedInDraft("a.png")).thenAnswer(inv -> !published.getAndSet(true));
        lenient().when(referenceChecker.isUsedInPost("a.png")).thenAnswer(inv -> published.getAndSet(true));

        // when, then
        assertThat(cleaner.cleanUp()).isZero();
        verify(storage, never()).delete(anyString());
    }

    @Test
    @DisplayName("유예 시간 전에 올린 이미지만 조회한다(기준 시각 = 지금 - orphan-grace)")
    void cleanUp_usesGraceCutoff() {
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(0L), any(LocalDateTime.class), any(Limit.class)))
                .willReturn(List.of());
        LocalDateTime before = LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(24);

        cleaner.cleanUp();

        verify(imageRepository).findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(0L),
                argThat(cutoff -> !cutoff.isBefore(before) && !cutoff.isAfter(before.plusMinutes(1))), eq(Limit.of(2)));
    }

    @Test
    @DisplayName("한 이미지의 파일 삭제가 실패하면 기록을 남기고 다음 이미지를 계속 지운다")
    void cleanUp_continuesAfterFailure() throws Exception {
        Image a = image(1, "a.png"), b = image(2, "b.png");
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(0L), any(LocalDateTime.class), any(Limit.class)))
                .willReturn(List.of(a, b));
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(eq(2L), any(LocalDateTime.class), any(Limit.class)))
                .willReturn(List.of());
        doThrow(new IOException("busy")).when(storage).delete("a.png");

        assertThat(cleaner.cleanUp()).isEqualTo(1);
        verify(imageRepository, never()).delete(a);
        verify(imageRepository).delete(b);
    }

    @Test
    @DisplayName("예약 실행은 조회 오류를 삼켜 스케줄러 스레드로 던지지 않는다")
    void scheduledCleanUp_swallowsFailure() {
        given(imageRepository.findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(any(), any(), any()))
                .willThrow(new IllegalStateException("db down"));

        cleaner.scheduledCleanUp();

        verifyNoInteractions(storage);
    }
}
