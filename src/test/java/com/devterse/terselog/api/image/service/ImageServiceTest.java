package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.image.constants.ImageCode;
import com.devterse.terselog.api.image.constants.ImageType;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.entity.Image;
import com.devterse.terselog.api.image.exception.ImageException;
import com.devterse.terselog.api.image.repository.ImageRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import java.util.Optional;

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
class ImageServiceTest {

    static final Long USER_ID = 7L;

    @TempDir Path dir;
    @Mock ImageStorage storage;
    @Mock ImageUploadQuotaRepository quota;
    @Mock ImageRepository imageRepository;
    @Mock ImageReferenceChecker referenceChecker;
    ImageService imageService;

    @BeforeEach
    void setUp() {
        imageService = newService(storage, 2, java.time.Duration.ofSeconds(3));
        lenient().when(imageRepository.save(any(Image.class))).thenAnswer(inv -> inv.getArgument(0));
        TestAuth.login(USER_ID, Role.USER);
    }

    private ImageService newService(ImageStorage imageStorage, int maxConcurrent, java.time.Duration wait) {
        return new ImageService(imageStorage, new ImageSanitizer(40_000_000L, maxConcurrent, wait), quota,
                imageRepository, referenceChecker);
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
        ImageService real = newService(new LocalImageStorage(dir.resolve("images").toString(), "/images", ""),
                2, java.time.Duration.ofSeconds(3));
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
        ImageService busy = newService(storage, 0, java.time.Duration.ofMillis(50));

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
    @DisplayName("저장이 런타임 예외로 실패해도 기록을 지우고 release하고 그 예외를 그대로 던진다")
    void upload_storeRuntimeFailure_releases() throws Exception {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        IllegalStateException failure = new IllegalStateException("boom");
        given(storage.store(any(InputStream.class), anyString())).willThrow(failure);

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8)))).isSameAs(failure);

        verify(imageRepository).delete(any(Image.class));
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

    // ---- 업로드 기록 ----

    @Test
    @DisplayName("업로드하면 저장 이름과 업로더 id를 기록한 뒤 파일을 저장한다")
    void upload_recordsImageBeforeStoring() throws Exception {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willAnswer(inv -> "/images/" + inv.getArgument(1));
        ArgumentCaptor<Image> saved = ArgumentCaptor.forClass(Image.class);

        ImageResponse response = imageService.upload(file(png(8, 8)));

        var order = inOrder(imageRepository, storage);
        order.verify(imageRepository).save(saved.capture());
        order.verify(storage).store(any(InputStream.class), eq(saved.getValue().getStoredName()));
        assertThat(saved.getValue().getUserId()).isEqualTo(USER_ID);
        assertThat(response.getUrl()).isEqualTo("/images/" + saved.getValue().getStoredName());
    }

    @Test
    @DisplayName("파일 저장이 실패하면 남긴 기록을 지우고 한도를 되돌린다")
    void upload_storeFailure_discardsRecord() throws Exception {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willThrow(new IOException("disk full"));

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8))))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UPLOAD_FAILED));

        verify(imageRepository).delete(any(Image.class));
        verify(quota).release(eq(USER_ID), anyLong());
    }

    @Test
    @DisplayName("기록 저장이 실패하면 파일을 저장하지 않고 한도를 되돌린다")
    void upload_recordFailure_doesNotStore() {
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        IllegalStateException failure = new IllegalStateException("db down");
        given(imageRepository.save(any(Image.class))).willThrow(failure);

        assertThatThrownBy(() -> imageService.upload(file(png(8, 8)))).isSameAs(failure);

        verifyNoInteractions(storage);
        verify(quota).release(eq(USER_ID), anyLong());
    }

    // ---- 삭제 ----

    static final String NAME = "0b6f4a8e-3c1d-4f2a-9e7b-123456789abc.png";

    private Image stubImage(Long ownerId) {
        Image image = Image.builder().storedName(NAME).userId(ownerId).build();
        given(imageRepository.findByStoredName(NAME)).willReturn(Optional.of(image));
        return image;
    }

    @Test
    @DisplayName("본인이 쓰이지 않는 이미지를 지우면 파일을 먼저 지우고 기록을 지운다(한도는 되돌리지 않는다)")
    void delete_owner() throws Exception {
        Image image = stubImage(USER_ID);

        imageService.delete(NAME);

        var order = inOrder(storage, imageRepository);
        order.verify(storage).delete(NAME);
        order.verify(imageRepository).delete(image);
        verifyNoInteractions(quota);
    }

    @Test
    @DisplayName("ADMIN은 남의 이미지도 지울 수 있다")
    void delete_admin() throws Exception {
        TestAuth.login(99L, Role.ADMIN);
        Image image = stubImage(USER_ID);

        imageService.delete(NAME);

        verify(storage).delete(NAME);
        verify(imageRepository).delete(image);
    }

    @Test
    @DisplayName("남의 이미지는 a013(403)이고 지우지 않는다")
    void delete_notOwner() throws Exception {
        TestAuth.login(99L, Role.USER);
        stubImage(USER_ID);

        assertThatThrownBy(() -> imageService.delete(NAME))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(SecurityCode.ACCESS_DENIED));
        verify(storage, never()).delete(anyString());
        verify(imageRepository, never()).delete(any(Image.class));
    }

    @Test
    @DisplayName("게시글에서 쓰는 이미지는 i019(409)이고 지우지 않는다")
    void delete_inUse() throws Exception {
        stubImage(USER_ID);
        given(referenceChecker.isUsedInPost(NAME)).willReturn(true);

        assertThatThrownBy(() -> imageService.delete(NAME))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_IN_USE));
        verify(storage, never()).delete(anyString());
        verify(imageRepository, never()).delete(any(Image.class));
    }

    @Test
    @DisplayName("기록이 없으면 i018(404)이다")
    void delete_notFound() {
        given(imageRepository.findByStoredName(NAME)).willReturn(Optional.empty());

        assertThatThrownBy(() -> imageService.delete(NAME))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_NOT_FOUND));
    }

    @Test
    @DisplayName("저장 이름 형식(UUID.jpg|png)이 아니면 조회 없이 i018(404)이다")
    void delete_invalidName() {
        for (String name : new String[]{"../x.png", "a.png", NAME.replace(".png", ".gif"), NAME.toUpperCase()}) {
            assertThatThrownBy(() -> imageService.delete(name))
                    .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_NOT_FOUND));
        }
        verifyNoInteractions(imageRepository, storage);
    }

    @ParameterizedTest
    @EnumSource(ImageType.class)
    @DisplayName("업로드할 수 있는 모든 형식의 저장 이름은 삭제에서도 형식 검사를 통과한다")
    void delete_acceptsEveryStoredExtension(ImageType type) {
        String name = NAME.replace(".png", "." + type.getExtension());

        assertThatThrownBy(() -> imageService.delete(name))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_NOT_FOUND));
        verify(imageRepository).findByStoredName(name);
    }

    @Test
    @DisplayName("파일 삭제가 실패하면 i020(500)이고 기록은 남긴다(다시 요청하면 지울 수 있게)")
    void delete_fileFailure_keepsRecord() throws Exception {
        stubImage(USER_ID);
        doThrow(new IOException("busy")).when(storage).delete(NAME);

        assertThatThrownBy(() -> imageService.delete(NAME))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_DELETE_FAILED));
        verify(imageRepository, never()).delete(any(Image.class));
    }

    // ---- 원본 읽기는 permit 뒤 ----

    /** getInputStream·getBytes 호출 수를 세는 파일 */
    static class CountingFile extends MockMultipartFile {
        final java.util.concurrent.atomic.AtomicInteger streams = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bytesCalls = new java.util.concurrent.atomic.AtomicInteger();
        final boolean failOnStream;
        final int failFrom;

        CountingFile(byte[] content, boolean failOnStream, int failFrom) {
            super("file", "a.png", "image/png", content);
            this.failOnStream = failOnStream;
            this.failFrom = failFrom;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            int n = streams.incrementAndGet();
            if (failOnStream && n >= failFrom) {
                throw new IOException("read failed");
            }
            return super.getInputStream();
        }

        @Override
        public byte[] getBytes() throws IOException {
            bytesCalls.incrementAndGet();
            return super.getBytes();
        }
    }

    @Test
    @DisplayName("자리가 꽉 차 503(i017)이면 헤더용 getInputStream 1번만 읽고 getBytes는 부르지 않는다")
    void upload_busy_readsOnlyHeader() {
        ImageService busy = newService(storage, 0, java.time.Duration.ofMillis(50));
        CountingFile file = new CountingFile(png(8, 8), false, 0);

        assertThatThrownBy(() -> busy.upload(file))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_PROCESSING_BUSY));
        assertThat(file.streams).hasValue(1);
        assertThat(file.bytesCalls).hasValue(0);
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("지원하지 않는 형식(GIF·HTML)은 자리가 0개여도 503이 아니라 415이고 헤더만 읽는다")
    void upload_unsupported_beforePermit() {
        ImageService busy = newService(storage, 0, java.time.Duration.ofMillis(50));
        byte[] gif = "GIF89a\1\0\1\0\0\0\0;".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] html = "<html><script>alert(1)</script>".getBytes();

        for (byte[] data : new byte[][]{gif, html}) {
            CountingFile file = new CountingFile(data, false, 0);
            assertThatThrownBy(() -> busy.upload(file))
                    .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UNSUPPORTED_TYPE));
            assertThat(file.streams).hasValue(1);
            assertThat(file.bytesCalls).hasValue(0);
        }
    }

    @Test
    @DisplayName("8바이트보다 짧은 파일은 415(i011)다")
    void upload_shorterThanSignature() {
        assertThatThrownBy(() -> imageService.upload(file(new byte[]{(byte) 0x89, 'P', 'N'})))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UNSUPPORTED_TYPE));
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("헤더 읽기가 IOException이면 i013(500)이고 한도 예약·저장을 하지 않는다")
    void upload_headerReadFailure() {
        CountingFile file = new CountingFile(png(8, 8), true, 1);

        assertThatThrownBy(() -> imageService.upload(file))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UPLOAD_FAILED));
        verify(quota, never()).tryReserve(any(), anyLong());
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("본문 읽기가 IOException(i013)으로 실패해도 자리를 반납해 같은 서비스의 다음 업로드가 성공한다")
    void upload_bodyReadFailure_releasesPermit() throws Exception {
        ImageService single = newService(storage, 1, java.time.Duration.ofMillis(200));
        CountingFile broken = new CountingFile(png(8, 8), true, 2);   // 헤더(1번)는 읽히고 본문(2번)에서 실패
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willAnswer(inv -> "/images/" + inv.getArgument(1));

        assertThatThrownBy(() -> single.upload(broken))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_UPLOAD_FAILED));
        verify(quota, never()).tryReserve(any(), anyLong());

        assertThat(single.upload(file(png(8, 8))).getUrl()).matches("/images/[0-9a-f-]{36}\\.png");
    }

    @Test
    @DisplayName("디코드 실패(i014) 뒤에도 자리를 반납해 다음 업로드가 성공한다")
    void upload_decodeFailure_releasesPermit() throws Exception {
        ImageService single = newService(storage, 1, java.time.Duration.ofMillis(200));
        byte[] fake = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willAnswer(inv -> "/images/" + inv.getArgument(1));

        assertThatThrownBy(() -> single.upload(file(fake)))
                .satisfies(e -> assertImageCode(e, ImageCode.IMAGE_INVALID));

        assertThat(single.upload(file(png(8, 8))).getUrl()).isNotBlank();
    }

    @Test
    @DisplayName("업로드는 파일 전체를 getBytes로 읽지 않는다(정상 업로드도 getBytes 0번)")
    void upload_neverCallsGetBytes() throws Exception {
        CountingFile file = new CountingFile(png(8, 8), false, 0);
        given(quota.tryReserve(eq(USER_ID), anyLong())).willReturn(true);
        given(storage.store(any(InputStream.class), anyString())).willAnswer(inv -> "/images/" + inv.getArgument(1));

        imageService.upload(file);

        assertThat(file.bytesCalls).hasValue(0);
        assertThat(file.streams).hasValue(2);   // 헤더 1번 + 본문 1번
    }

    @Test
    @DisplayName("공개된 글에 쓰인 이미지는 비로그인도 보고, 공개 이미지로 알려 준다")
    void checkViewable_publicPost() {
        SecurityContextHolder.clearContext();
        String name = givenImageOf(USER_ID);
        given(referenceChecker.isShownInPost(name, USER_ID, null)).willReturn(true);

        assertThat(imageService.checkViewable(name)).isTrue();
    }

    @Test
    @DisplayName("공개된 글에 쓰이지 않은 이미지는 올린 사람만 보고, 비로그인·다른 회원·관리자에게는 없는 이미지다")
    void checkViewable_notPublished() {
        String name = givenImageOf(USER_ID);

        assertThat(imageService.checkViewable(name)).isFalse();

        SecurityContextHolder.clearContext();
        assertThatThrownBy(() -> imageService.checkViewable(name)).satisfies(e -> assertImageCode(e, ImageCode.IMAGE_NOT_FOUND));
        for (Role role : Role.values()) {
            TestAuth.login(USER_ID + 1, role);
            assertThatThrownBy(() -> imageService.checkViewable(name)).satisfies(e -> assertImageCode(e, ImageCode.IMAGE_NOT_FOUND));
        }
    }

    @Test
    @DisplayName("관리자가 넣어 준 이미지는 글을 나만 보기로 바꿔도 그 글의 작성자가 본다")
    void checkViewable_authorOfPostWithAdminImage() {
        Long adminId = USER_ID + 1;
        String name = givenImageOf(adminId);
        given(referenceChecker.isShownInPost(name, adminId, null)).willReturn(false);
        given(referenceChecker.isShownInPost(name, adminId, USER_ID)).willReturn(true);

        assertThat(imageService.checkViewable(name)).isFalse();
    }

    private String givenImageOf(Long uploaderId) {
        String name = java.util.UUID.randomUUID() + ".png";
        given(storage.exists(name)).willReturn(true);
        given(imageRepository.findByStoredName(name))
                .willReturn(java.util.Optional.of(Image.builder().storedName(name).userId(uploaderId).build()));
        return name;
    }
}
