package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.image.constants.ImageCode;
import com.devterse.terselog.api.image.constants.ImageType;
import com.devterse.terselog.api.image.exception.ImageException;
import org.junit.jupiter.api.DisplayName;
import org.springframework.core.io.ByteArrayResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;

import static com.devterse.terselog.api.image.service.ImageTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageSanitizerTest {

    static final long DEFAULT_MAX_PIXELS = 40_000_000L;
    static final int RED = 0xFF0000;
    static final int GREEN = 0x00FF00;
    static final int BLUE = 0x0000FF;

    ImageSanitizer sanitizer = new ImageSanitizer(DEFAULT_MAX_PIXELS, 2, Duration.ofSeconds(3));

    private static BufferedImage decode(byte[] data) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
        assertThat(image).as("디코드 가능해야 한다").isNotNull();
        return image;
    }

    private static void assertImageException(Throwable e, ImageCode code) {
        assertThat(e).isInstanceOfSatisfying(ImageException.class, ex -> {
            assertThat(ex.getCodeData()).isEqualTo(code);
            assertThat(ex.getCodeData().getHttpStatus()).isEqualTo(code.getHttpStatus());
        });
    }

    // ---------------------------------------------------------------- 메타데이터·덧붙은 데이터 제거

    @Test
    @DisplayName("JPEG의 EXIF·주석 세그먼트와 EOI 뒤에 덧붙은 데이터를 지우고 다시 인코딩한다")
    void jpeg_stripsExifCommentAndTrailer() throws Exception {
        byte[] original = append(jpegWithExif(rgb(32, 16, 0x3366CC), 1, true), TRAILING_SECRET);
        assertThat(contains(original, "Exif")).isTrue();
        assertThat(contains(original, EXIF_SECRET)).isTrue();
        assertThat(contains(original, COMMENT_SECRET)).isTrue();
        assertThat(contains(original, TRAILING_SECRET)).isTrue();

        byte[] result = sanitizer.sanitize(new ByteArrayResource(original), ImageType.JPEG);

        assertThat(ImageType.detect(result)).contains(ImageType.JPEG);
        assertThat(contains(result, "Exif")).isFalse();
        assertThat(contains(result, EXIF_SECRET)).isFalse();
        assertThat(contains(result, COMMENT_SECRET)).isFalse();
        assertThat(contains(result, TRAILING_SECRET)).isFalse();
        BufferedImage image = decode(result);
        assertThat(image.getWidth()).isEqualTo(32);
        assertThat(image.getHeight()).isEqualTo(16);
    }

    @Test
    @DisplayName("PNG의 텍스트 청크와 IEND 뒤에 덧붙은 데이터를 지우고 다시 인코딩한다")
    void png_stripsTextChunkAndTrailer() throws Exception {
        byte[] original = pngWithTextAndTrailer(png(20, 10));
        assertThat(contains(original, "tEXt")).isTrue();
        assertThat(contains(original, PNG_TEXT_SECRET)).isTrue();
        assertThat(contains(original, TRAILING_SECRET)).isTrue();
        assertThat(decode(original).getWidth()).as("주입한 원본도 디코드된다").isEqualTo(20);

        byte[] result = sanitizer.sanitize(new ByteArrayResource(original), ImageType.PNG);

        assertThat(ImageType.detect(result)).contains(ImageType.PNG);
        assertThat(contains(result, "tEXt")).isFalse();
        assertThat(contains(result, PNG_TEXT_SECRET)).isFalse();
        assertThat(contains(result, TRAILING_SECRET)).isFalse();
        BufferedImage image = decode(result);
        assertThat(image.getWidth()).isEqualTo(20);
        assertThat(image.getHeight()).isEqualTo(10);
    }

    @Test
    @DisplayName("PNG 알파(투명도)를 유지한다")
    void png_keepsAlpha() throws Exception {
        BufferedImage argb = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        argb.setRGB(1, 1, 0x80FF0000);   // 반투명 빨강
        argb.setRGB(2, 2, 0x00000000);   // 완전 투명
        argb.setRGB(3, 3, 0xFF00FF00);   // 불투명 초록

        BufferedImage result = decode(sanitizer.sanitize(new ByteArrayResource(write(argb, "png")), ImageType.PNG));

        assertThat(result.getColorModel().hasAlpha()).isTrue();
        assertThat(result.getRGB(1, 1)).isEqualTo(0x80FF0000);
        assertThat(result.getRGB(2, 2) >>> 24).isZero();
        assertThat(result.getRGB(3, 3)).isEqualTo(0xFF00FF00);
    }

    // ---------------------------------------------------------------- Orientation

    /** 왼쪽 위 빨강, 오른쪽 위 초록, 나머지 파랑인 40x20 이미지 */
    private static BufferedImage marked() {
        BufferedImage image = rgb(40, 20, BLUE);
        image.setRGB(0, 0, RED);
        image.setRGB(39, 0, GREEN);
        return image;
    }

    private static int rgbAt(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 9, -1, 100})
    @DisplayName("Orientation이 1 이하이거나 8 초과면 원본을 그대로 돌려준다")
    void applyOrientation_noop(int orientation) {
        BufferedImage src = marked();

        assertThat(ImageSanitizer.applyOrientation(src, orientation)).isSameAs(src);
    }

    @ParameterizedTest
    @ValueSource(ints = {2, 3, 4, 5, 6, 7, 8})
    @DisplayName("Orientation 2~8은 EXIF 규격대로 크기와 모서리 픽셀 위치가 바뀐다")
    void applyOrientation_allValues(int orientation) {
        BufferedImage result = ImageSanitizer.applyOrientation(marked(), orientation);

        // 40x20 원본의 왼쪽 위(빨강)·오른쪽 위(초록)가 옮겨지는 위치
        int[] expected = switch (orientation) {      // {너비, 높이, 빨강x, 빨강y, 초록x, 초록y}
            case 2 -> new int[]{40, 20, 39, 0, 0, 0};      // 좌우 반전
            case 3 -> new int[]{40, 20, 39, 19, 0, 19};    // 180도
            case 4 -> new int[]{40, 20, 0, 19, 39, 19};    // 상하 반전
            case 5 -> new int[]{20, 40, 0, 0, 0, 39};      // transpose
            case 6 -> new int[]{20, 40, 19, 0, 19, 39};    // 시계 방향 90도
            case 7 -> new int[]{20, 40, 19, 39, 19, 0};    // transverse
            default -> new int[]{20, 40, 0, 39, 0, 0};     // 8: 반시계 방향 90도
        };
        assertThat(result.getWidth()).as("너비").isEqualTo(expected[0]);
        assertThat(result.getHeight()).as("높이").isEqualTo(expected[1]);
        assertThat(rgbAt(result, expected[2], expected[3])).as("빨강 위치").isEqualTo(RED);
        assertThat(rgbAt(result, expected[4], expected[5])).as("초록 위치").isEqualTo(GREEN);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
    @DisplayName("EXIF Orientation이 있는 JPEG(리틀·빅 엔디안)는 방향이 픽셀에 반영되고 EXIF는 사라진다")
    void jpeg_orientationAppliedToPixels(int orientation) throws Exception {
        BufferedImage source = rgb(40, 20, BLUE);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                source.setRGB(x, y, RED);   // 왼쪽 위 8x8 빨강(JPEG 손실에도 남도록 크게)
            }
        }
        for (boolean little : new boolean[]{true, false}) {
            byte[] original = jpegWithExif(source, orientation, little);
            assertThat(ImageSanitizer.readJpegOrientation(original)).isEqualTo(orientation);

            byte[] result = sanitizer.sanitize(new ByteArrayResource(original), ImageType.JPEG);

            BufferedImage image = decode(result);
            boolean swapped = orientation >= 5;
            assertThat(image.getWidth()).isEqualTo(swapped ? 20 : 40);
            assertThat(image.getHeight()).isEqualTo(swapped ? 40 : 20);
            assertThat(contains(result, "Exif")).isFalse();
            // 원본 왼쪽 위 빨강 블록이 방향에 맞는 모서리로 옮겨졌는지(블록 안쪽 한 점으로 확인)
            int[] corner = switch (orientation) {
                case 2 -> new int[]{image.getWidth() - 4, 3};
                case 3 -> new int[]{image.getWidth() - 4, image.getHeight() - 4};
                case 4 -> new int[]{3, image.getHeight() - 4};
                case 6 -> new int[]{image.getWidth() - 4, 3};
                case 7 -> new int[]{image.getWidth() - 4, image.getHeight() - 4};
                case 8 -> new int[]{3, image.getHeight() - 4};
                default -> new int[]{3, 3};   // 1, 5
            };
            int pixel = image.getRGB(corner[0], corner[1]);
            assertThat((pixel >> 16) & 0xFF).as("orientation %d 빨강 채널", orientation).isGreaterThan(180);
            assertThat(pixel & 0xFF).as("orientation %d 파랑 채널", orientation).isLessThan(100);
        }
    }

    @Test
    @DisplayName("Orientation 6 JPEG는 가로세로가 바뀐다(20x40 입력 → 40x20 결과가 아니라 40x20 입력 → 20x40)")
    void jpeg_orientation6_swapsDimensions() throws Exception {
        byte[] original = jpegWithExif(rgb(40, 20, BLUE), 6, true);

        BufferedImage image = decode(sanitizer.sanitize(new ByteArrayResource(original), ImageType.JPEG));

        assertThat(image.getWidth()).isEqualTo(20);
        assertThat(image.getHeight()).isEqualTo(40);
    }

    @Test
    @DisplayName("EXIF가 없거나 Orientation 값이 범위 밖이면 1(회전 없음)이다")
    void readJpegOrientation_defaults() {
        assertThat(ImageSanitizer.readJpegOrientation(jpeg(16, 16))).isEqualTo(1);
        assertThat(ImageSanitizer.readJpegOrientation(jpegWithExif(rgb(16, 16, BLUE), 0, true))).isEqualTo(1);
        assertThat(ImageSanitizer.readJpegOrientation(jpegWithExif(rgb(16, 16, BLUE), 9, true))).isEqualTo(1);
        assertThat(ImageSanitizer.readJpegOrientation(jpegWithExif(rgb(16, 16, BLUE), 0xFFFF, false))).isEqualTo(1);
    }

    @Test
    @DisplayName("깨진 EXIF(바이트 순서 오류·IFD 오프셋 범위 밖·잘린 세그먼트·항목 수 과다)는 예외 없이 1이다")
    void readJpegOrientation_brokenExif() {
        byte[] base = jpeg(16, 16);
        byte[] valid = exifSegment(6, true, EXIF_SECRET);

        // 바이트 순서 표식이 II/MM이 아님
        byte[] badOrder = valid.clone();
        badOrder[4 + 6] = 'X';
        badOrder[4 + 7] = 'X';
        // IFD 오프셋이 세그먼트 밖(0xFFFFFFFF)
        byte[] badOffset = valid.clone();
        Arrays.fill(badOffset, 4 + 6 + 4, 4 + 6 + 8, (byte) 0xFF);
        // 항목 수가 65535인데 세그먼트는 짧다
        byte[] hugeCount = valid.clone();
        hugeCount[4 + 6 + 8] = (byte) 0xFF;
        hugeCount[4 + 6 + 9] = (byte) 0xFF;
        hugeCount[4 + 6 + 10] = 0x01;   // 첫 항목이 Orientation이 아니게 해서 끝까지 훑게 한다
        hugeCount[4 + 6 + 11] = 0x00;
        // 세그먼트 길이 필드가 파일 끝을 넘는다
        byte[] truncated = valid.clone();
        truncated[2] = (byte) 0xFF;
        truncated[3] = (byte) 0xFF;
        // Exif 헤더만 있고 TIFF 헤더가 없다
        byte[] headerOnly = segment(0xE1, "Exif\0\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII));

        for (byte[] broken : new byte[][]{badOrder, badOffset, hugeCount, truncated, headerOnly}) {
            byte[] jpeg = insertAfterApp0(base, broken);
            assertThat(ImageSanitizer.readJpegOrientation(jpeg)).isEqualTo(1);
        }
        // 파일이 EXIF 중간에서 끝나는 경우
        byte[] cut = insertAfterApp0(base, valid);
        byte[] cutShort = Arrays.copyOf(cut, 2 + 18 + 14);
        assertThat(ImageSanitizer.readJpegOrientation(cutShort)).isEqualTo(1);
        assertThat(ImageSanitizer.readJpegOrientation(new byte[]{(byte) 0xFF, (byte) 0xD8})).isEqualTo(1);
    }

    @Test
    @DisplayName("깨진 EXIF가 있어도 이미지는 정상 처리되고 회전하지 않는다")
    void jpeg_brokenExif_stillSanitized() throws Exception {
        byte[] valid = exifSegment(6, true, EXIF_SECRET);
        valid[4 + 6] = 'X';
        valid[4 + 7] = 'X';
        byte[] original = insertAfterApp0(write(rgb(40, 20, BLUE), "jpeg"), valid);

        BufferedImage image = decode(sanitizer.sanitize(new ByteArrayResource(original), ImageType.JPEG));

        assertThat(image.getWidth()).isEqualTo(40);
        assertThat(image.getHeight()).isEqualTo(20);
    }

    // ---------------------------------------------------------------- 픽셀 상한·깨진 파일

    @Test
    @DisplayName("헤더의 가로×세로가 픽셀 상한을 넘으면 디코드 없이 IMAGE_TOO_MANY_PIXELS(413, i015)다")
    void tooManyPixels_headerOnly() {
        // 실제 데이터는 8x8인 PNG의 헤더만 100000x100000으로 바꾼다. 상한 검사가 디코드보다 먼저라 i014가 아니라 i015여야 한다
        byte[] bomb = pngWithHeaderSize(png(8, 8), 100_000, 100_000);

        assertThatThrownBy(() -> sanitizer.sanitize(new ByteArrayResource(bomb), ImageType.PNG))
                .satisfies(e -> {
                    assertImageException(e, ImageCode.IMAGE_TOO_MANY_PIXELS);
                    assertThat(((ImageException) e).getCodeData().getCode()).isEqualTo("i015");
                    assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(413);
                });
    }

    @Test
    @DisplayName("픽셀 수가 상한과 같으면 통과하고 1 넘으면 거부한다")
    void maxPixels_boundary() {
        ImageSanitizer small = new ImageSanitizer(100, 2, Duration.ofSeconds(3));

        assertThat(small.sanitize(new ByteArrayResource(png(10, 10)), ImageType.PNG)).isNotEmpty();
        assertThat(small.sanitize(new ByteArrayResource(jpeg(10, 10)), ImageType.JPEG)).isNotEmpty();
        assertThatThrownBy(() -> small.sanitize(new ByteArrayResource(png(11, 10)), ImageType.PNG))
                .satisfies(e -> assertImageException(e, ImageCode.IMAGE_TOO_MANY_PIXELS));
        assertThatThrownBy(() -> small.sanitize(new ByteArrayResource(jpeg(10, 11)), ImageType.JPEG))
                .satisfies(e -> assertImageException(e, ImageCode.IMAGE_TOO_MANY_PIXELS));
    }

    @Test
    @DisplayName("시그니처만 맞고 내용이 깨진 PNG·JPEG는 IMAGE_INVALID(400, i014)다")
    void brokenFiles_invalid() {
        byte[] fakePng = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
        byte[] fakeJpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4, 5, 6, 7, 8};
        byte[] truncatedPng = Arrays.copyOf(png(64, 64), 60);

        for (byte[] data : new byte[][]{fakePng, truncatedPng}) {
            assertThatThrownBy(() -> sanitizer.sanitize(new ByteArrayResource(data), ImageType.PNG))
                    .satisfies(e -> {
                        assertImageException(e, ImageCode.IMAGE_INVALID);
                        assertThat(((ImageException) e).getCodeData().getCode()).isEqualTo("i014");
                        assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(400);
                    });
        }
        assertThatThrownBy(() -> sanitizer.sanitize(new ByteArrayResource(fakeJpeg), ImageType.JPEG))
                .satisfies(e -> assertImageException(e, ImageCode.IMAGE_INVALID));
    }

    @Test
    @DisplayName("본문이 잘려 디코드가 도중에 끝나는 PNG는 IMAGE_INVALID다")
    void truncatedPngBody_invalid() {
        byte[] png = png(200, 200);

        assertThatThrownBy(() -> sanitizer.sanitize(new ByteArrayResource(Arrays.copyOf(png, png.length / 2)), ImageType.PNG))
                .satisfies(e -> assertImageException(e, ImageCode.IMAGE_INVALID));
    }

    @Test
    @DisplayName("본문이 잘린 JPEG는 JDK 디코더가 오류 없이 읽으므로(알려진 관용 동작) 거부되지 않고, 정상 JPEG로 다시 인코딩된다")
    void truncatedJpegBody_decodedLeniently_andReencoded() throws Exception {
        byte[] jpeg = jpeg(200, 200);

        byte[] result = sanitizer.sanitize(new ByteArrayResource(Arrays.copyOf(jpeg, jpeg.length / 2)), ImageType.JPEG);

        assertThat(ImageType.detect(result)).contains(ImageType.JPEG);
        BufferedImage image = decode(result);
        assertThat(image.getWidth()).isEqualTo(200);
        assertThat(image.getHeight()).isEqualTo(200);
    }

    @Test
    @DisplayName("동시 디코드 자리가 없어 대기 시간 안에 차례가 오지 않으면 IMAGE_PROCESSING_BUSY(503, i017)다")
    void busy_whenNoPermit() {
        ImageSanitizer noPermit = new ImageSanitizer(DEFAULT_MAX_PIXELS, 0, Duration.ofMillis(50));

        assertThatThrownBy(() -> noPermit.sanitize(new ByteArrayResource(png(8, 8)), ImageType.PNG))
                .satisfies(e -> {
                    assertImageException(e, ImageCode.IMAGE_PROCESSING_BUSY);
                    assertThat(((ImageException) e).getCodeData().getCode()).isEqualTo("i017");
                    assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(503);
                });
    }

    @Test
    @DisplayName("실패한 처리(깨진 파일·픽셀 초과)도 자리를 반납해 이어지는 업로드가 막히지 않는다")
    void permitReleasedAfterFailures() {
        ImageSanitizer single = new ImageSanitizer(100, 1, Duration.ofMillis(200));

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> single.sanitize(new ByteArrayResource(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3}), ImageType.PNG))
                    .satisfies(e -> assertImageException(e, ImageCode.IMAGE_INVALID));
            assertThatThrownBy(() -> single.sanitize(new ByteArrayResource(png(20, 20)), ImageType.PNG))
                    .satisfies(e -> assertImageException(e, ImageCode.IMAGE_TOO_MANY_PIXELS));
        }

        assertThat(single.sanitize(new ByteArrayResource(png(10, 10)), ImageType.PNG)).isNotEmpty();
    }

    @Test
    @DisplayName("자리가 1개여도 여러 스레드가 차례로 처리하고 모두 성공한다")
    void singlePermit_serializesConcurrentRequests() throws Exception {
        ImageSanitizer single = new ImageSanitizer(DEFAULT_MAX_PIXELS, 1, Duration.ofSeconds(10));
        byte[] png = png(64, 64);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        try {
            java.util.List<java.util.concurrent.Future<byte[]>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 6; i++) {
                futures.add(pool.submit(() -> single.sanitize(new ByteArrayResource(png), ImageType.PNG)));
            }
            for (var f : futures) {
                assertThat(f.get(15, java.util.concurrent.TimeUnit.SECONDS)).isNotEmpty();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 원본 읽기는 permit 뒤

    @Test
    @DisplayName("다른 요청이 자리를 쥐고 있어 503(i017)이 된 요청은 원본을 한 번도 읽지 않는다")
    void waitingRequest_neverReadsSource() throws Exception {
        ImageSanitizer single = new ImageSanitizer(DEFAULT_MAX_PIXELS, 1, Duration.ofMillis(150));
        java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch letGo = new java.util.concurrent.CountDownLatch(1);
        byte[] png = png(8, 8);
        org.springframework.core.io.InputStreamSource holder = () -> {
            holding.countDown();
            try {
                letGo.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new ByteArrayInputStream(png);
        };
        java.util.concurrent.atomic.AtomicInteger waiterReads = new java.util.concurrent.atomic.AtomicInteger();
        org.springframework.core.io.InputStreamSource waiter = () -> {
            waiterReads.incrementAndGet();
            return new ByteArrayInputStream(png);
        };
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<byte[]> first = pool.submit(() -> single.sanitize(holder, ImageType.PNG));
            assertThat(holding.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> single.sanitize(waiter, ImageType.PNG))
                    .satisfies(e -> assertImageException(e, ImageCode.IMAGE_PROCESSING_BUSY));
            assertThat(waiterReads).hasValue(0);

            letGo.countDown();
            assertThat(first.get(10, java.util.concurrent.TimeUnit.SECONDS)).isNotEmpty();
        } finally {
            letGo.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("자리가 0개면 원본을 읽지 않고 503(i017)이다")
    void noPermit_neverReadsSource() {
        ImageSanitizer noPermit = new ImageSanitizer(DEFAULT_MAX_PIXELS, 0, Duration.ofMillis(50));
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();

        assertThatThrownBy(() -> noPermit.sanitize(() -> {
            reads.incrementAndGet();
            return new ByteArrayInputStream(png(8, 8));
        }, ImageType.PNG)).satisfies(e -> assertImageException(e, ImageCode.IMAGE_PROCESSING_BUSY));
        assertThat(reads).hasValue(0);
    }

    @Test
    @DisplayName("원본 읽기가 IOException으로 실패하면 i013(500)이고 자리를 반납해 다음 요청이 성공한다")
    void sourceReadFailure_releasesPermit() {
        ImageSanitizer single = new ImageSanitizer(DEFAULT_MAX_PIXELS, 1, Duration.ofMillis(200));

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> single.sanitize(() -> {
                throw new IOException("read failed");
            }, ImageType.PNG)).satisfies(e -> {
                assertImageException(e, ImageCode.IMAGE_UPLOAD_FAILED);
                assertThat(((ImageException) e).getCodeData().getCode()).isEqualTo("i013");
                assertThat(((ImageException) e).getCodeData().getHttpStatus().value()).isEqualTo(500);
            });
        }

        assertThat(single.sanitize(new ByteArrayResource(png(10, 10)), ImageType.PNG)).isNotEmpty();
    }
}
