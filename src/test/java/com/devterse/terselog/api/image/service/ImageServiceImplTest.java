package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.image.constants.ImageCode;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.exception.ImageException;
import com.devterse.terselog.api.image.repository.ImageUploadQuotaRepository;
import com.devterse.terselog.api.image.storage.ImageStorage;
import com.devterse.terselog.api.image.storage.LocalImageStorage;
import com.devterse.terselog.api.user.constants.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.devterse.terselog.api.image.service.ImageTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/** 실제 ImageSanitizer와 작은 실제 이미지로 업로드 흐름(미리 확인 → 판별 → 재인코딩 → 한도 예약 → 저장)을 확인한다. */
@ExtendWith(MockitoExtension.class)
class ImageServiceImplTest {

    static final Long USER_ID = 7L;

    @TempDir Path dir;
    @Mock ImageStorage storage;
    @Mock ImageUploadQuotaRepository quota;
    ImageServiceImpl imageService;

    @BeforeEach
    void setUp() {
        imageService = new ImageServiceImpl(storage, new ImageSanitizer(40_000_000L, 2, java.time.Duration.ofSeconds(3)), quota);
        TestAuth.login(USER_ID, Role.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void assertImageCode(Throwable e, ImageCode code) {
        assertThat(e).isInstanceOfSatisfying(ImageException.class,
                ex -> assertThat(ex.getCodeData()).isEqualTo(code));
    }

    private MockMultipartFile file(byte[] content) {
        return new MockMultipartFile("file", "../../evil.jsp", "image/png", content);
    }

    @Test
    @DisplayName("PNG를 올리면 재인코딩한 바이트를 UUID.png로 저장하고, 저장 크기로 한도를 예약한다(원래 파일 이름은 쓰지 않는다)")
    void upload_png() throws Exception {
        byte[] original = pngWithTextAndTrailer(png(20, 10));
        given(quota.isExhausted(USER_ID)).willReturn(false);
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        byte[][] stored = new byte[1][];
        given(storage.store(any(InputStream.class), anyString())).willAnswer(inv -> {
            stored[0] = ((InputStream) inv.getArgument(0)).readAllBytes();
            return "/images/" + inv.getArgument(1);
        });
        ArgumentCaptor<String> name = ArgumentCaptor.forClass(String.class);

        ImageResponse response = imageService.upload(file(original));

        verify(storage).store(any(InputStream.class), name.capture());
        assertThat(name.getValue()).matches("[0-9a-f-]{36}\\.png");
        assertThat(response.getUrl()).isEqualTo("/images/" + name.getValue());
        assertThat(contains(stored[0], PNG_TEXT_SECRET)).isFalse();
        verify(quota).tryReserve(USER_ID, stored[0].length);
    }

    @Test
    @DisplayName("저장소에 넘기는 내용에는 메타데이터와 덧붙은 데이터가 없다")
    void upload_storesSanitizedContent() throws Exception {
        byte[] original = append(jpegWithExif(rgb(16, 16, 0x3366CC), 1, true), TRAILING_SECRET);
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        byte[][] captured = new byte[1][];
        given(storage.store(any(InputStream.class), anyString())).willAnswer(inv -> {
            captured[0] = ((InputStream) inv.getArgument(0)).readAllBytes();
            return "/images/" + inv.getArgument(1);
        });

        ImageResponse response = imageService.upload(file(original));

        assertThat(response.getUrl()).matches("/images/[0-9a-f-]{36}\\.jpg");
        assertThat(contains(captured[0], "Exif")).isFalse();
        assertThat(contains(captured[0], TRAILING_SECRET)).isFalse();
        assertThat(ImageIO.read(new ByteArrayInputStream(captured[0]))).isNotNull();
        verify(quota).tryReserve(USER_ID, captured[0].length);
    }

    @Test
    @DisplayName("실제 로컬 저장소에 저장한 파일은 원본이 아니라 재인코딩된 이미지다")
    void upload_withLocalStorage() throws Exception {
        ImageServiceImpl real = new ImageServiceImpl(new LocalImageStorage(dir.resolve("images").toString(), "/images", ""),
                new ImageSanitizer(40_000_000L, 2, java.time.Duration.ofSeconds(3)), quota);
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        byte[] original = pngWithTextAndTrailer(png(12, 12));

        ImageResponse response = real.upload(file(original));

        assertThat(response.getUrl()).matches("/images/[0-9a-f-]{36}\\.png");
        Path saved = dir.resolve("images").resolve(response.getUrl().substring("/images/".length()));
        byte[] bytes = Files.readAllBytes(saved);
        assertThat(bytes).isNotEqualTo(original);
        assertThat(contains(bytes, TRAILING_SECRET)).isFalse();
        assertThat(ImageIO.read(saved.toFile()).getWidth()).isEqualTo(12);
    }

    @Test
    @DisplayName("Content-Type을 image/png로 속여도 내용이 이미지가 아니면 i011(415)이고 한도 예약·저장을 하지 않는다")
    void upload_disguisedHtml() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", "<html><script>alert(1)</script>".getBytes());

        assertThatThrownBy(() -> imageService.upload(file))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UNSUPPORTED_TYPE));
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("GIF·WEBP는 허용하지 않아 i011(415)이다")
    void upload_gifAndWebp_rejected() {
        byte[] gif = "GIF89a\1\0\1\0\0\0\0;".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] webp = "RIFF\0\0\0\0WEBPVP8 ".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

        for (byte[] data : new byte[][]{gif, webp}) {
            assertThatThrownBy(() -> imageService.upload(file(data)))
                    .satisfies(e -> {
                        assertImageCode(e, ImageCode.IMAGE_UNSUPPORTED_TYPE);
                        assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(415);
                    });
        }
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("시그니처만 PNG이고 내용이 깨졌으면 i014(400)이고 한도 예약·저장을 하지 않는다")
    void upload_brokenPng() {
        byte[] fake = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};

        assertThatThrownBy(() -> imageService.upload(file(fake)))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_INVALID));
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("해상도가 너무 큰 이미지는 i015(413)이고 저장하지 않는다")
    void upload_tooManyPixels() {
        byte[] bomb = pngWithHeaderSize(png(8, 8), 100_000, 100_000);

        assertThatThrownBy(() -> imageService.upload(file(bomb)))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_TOO_MANY_PIXELS));
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("빈 파일은 IMAGE_EMPTY이고 한도·저장소를 건드리지 않는다")
    void upload_empty() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);

        assertThatThrownBy(() -> imageService.upload(file))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_EMPTY));
        verifyNoInteractions(quota, storage);
    }

    @Test
    @DisplayName("로그인하지 않았으면 a012이고 한도·저장소를 건드리지 않는다")
    void upload_notLoggedIn() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8))))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(SecurityCode.UNAUTHORIZED_ACCESS));
        verifyNoInteractions(quota, storage);
    }

    @Test
    @DisplayName("이미 한도에 닿았으면 디코드 전에 i016(429)이고 저장하지 않는다")
    void upload_exhaustedBeforeDecode() {
        given(quota.isExhausted(USER_ID)).willReturn(true);
        // 깨진 이미지여도 한도 검사가 먼저라 i014가 아니라 i016이어야 한다
        byte[] garbage = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

        assertThatThrownBy(() -> imageService.upload(file(garbage)))
                .satisfies(e -> {
                    assertImageCode(e, ImageCode.IMAGE_DAILY_LIMIT_EXCEEDED);
                    assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(429);
                });
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("동시 처리 자리가 없으면 i017(503)이고 한도 예약·저장을 하지 않는다")
    void upload_processingBusy() {
        ImageServiceImpl busy = new ImageServiceImpl(storage,
                new ImageSanitizer(40_000_000L, 0, java.time.Duration.ofMillis(50)), quota);

        assertThatThrownBy(() -> busy.upload(file(png(8, 8))))
                .satisfies(e -> {
                    assertImageCode(e, ImageCode.IMAGE_PROCESSING_BUSY);
                    assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(503);
                });
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("예약(tryReserve)이 거부되면 i016(429)이고 저장하지 않으며 release도 하지 않는다")
    void upload_reserveRejected() {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(false);

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8))))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_DAILY_LIMIT_EXCEEDED));
        verifyNoInteractions(storage);
        verify(quota, never()).release(any(), anyLong());
    }

    @Test
    @DisplayName("저장이 IOException으로 실패하면 i013(500)이고 예약한 크기만큼 release한다")
    void upload_storeIoFailure_releases() throws Exception {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willThrow(new IOException("disk full"));
        ArgumentCaptor<Long> reserved = ArgumentCaptor.forClass(Long.class);

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8))))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UPLOAD_FAILED));

        verify(quota).tryReserve(eq(USER_ID), reserved.capture());
        verify(quota).release(USER_ID, reserved.getValue());
    }

    @Test
    @DisplayName("저장이 런타임 예외로 실패해도 release하고 그 예외를 그대로 던진다")
    void upload_storeRuntimeFailure_releases() throws Exception {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        IllegalStateException failure = new IllegalStateException("boom");
        given(storage.store(any(InputStream.class), anyString())).willThrow(failure);

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8)))).isSameAs(failure);

        verify(quota).release(eq(USER_ID), anyLong());
    }

    @Test
    @DisplayName("release 자체가 Redis 오류로 실패해도 원래 오류(i013)를 그대로 응답한다")
    void upload_releaseFails_stillUploadFailed() throws Exception {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willThrow(new IOException("disk full"));
        doThrow(new RedisConnectionFailureException("down")).when(quota).release(eq(USER_ID), anyLong());

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8))))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UPLOAD_FAILED));
    }

    @Test
    @DisplayName("한도 확인 중 Redis 장애면 업로드는 실패하고 저장하지 않는다")
    void upload_redisDown_failsClosed() {
        given(quota.isExhausted(USER_ID)).willThrow(new QueryTimeoutException("redis timeout"));

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8))))
                .isInstanceOf(QueryTimeoutException.class);
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("저장소는 경로 구분자가 든 파일 이름으로 저장 폴더 밖에 쓰지 않는다")
    void storage_rejectsTraversal() {
        LocalImageStorage local = new LocalImageStorage(dir.resolve("images").toString(), "/images", "");

        assertThatThrownBy(() -> local.store(new ByteArrayInputStream(png(8, 8)), "../x.png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.exists(dir.resolve("x.png"))).isFalse();
    }
}
