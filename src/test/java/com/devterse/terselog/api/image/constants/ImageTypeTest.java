package com.devterse.terselog.api.image.constants;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ImageTypeTest {

    static byte[] bytes(int... values) {
        byte[] b = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            b[i] = (byte) values[i];
        }
        return b;
    }

    @Test
    @DisplayName("시그니처로 JPEG·PNG를 판별하고 확장자·ImageIO 형식 이름을 돌려준다")
    void detect_supportedTypes() {
        assertThat(ImageType.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0))).contains(ImageType.JPEG);
        assertThat(ImageType.detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))).contains(ImageType.PNG);
        assertThat(ImageType.JPEG.getExtension()).isEqualTo("jpg");
        assertThat(ImageType.JPEG.getFormatName()).isEqualTo("jpeg");
        assertThat(ImageType.PNG.getExtension()).isEqualTo("png");
        assertThat(ImageType.PNG.getFormatName()).isEqualTo("png");
        assertThat(ImageType.values()).containsExactly(ImageType.JPEG, ImageType.PNG);
    }

    @Test
    @DisplayName("GIF·WEBP는 더 이상 허용하지 않아 빈 결과다")
    void detect_gifAndWebp_notSupported() {
        assertThat(ImageType.detect("GIF89a...".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageType.detect("GIF87a...".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageType.detect("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII))).isEmpty();
    }

    @Test
    @DisplayName("SVG·HTML·짧은 입력·PNG 시그니처가 잘린 입력·RIFF 다른 형식(WAV)은 판별하지 않는다")
    void detect_rejects() {
        assertThat(ImageType.detect("<svg xmlns=".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageType.detect("<html><script>".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageType.detect(bytes(0xFF, 0xD8))).isEmpty();
        assertThat(ImageType.detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A))).isEmpty();
        assertThat(ImageType.detect(new byte[0])).isEmpty();
        assertThat(ImageType.detect("RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.US_ASCII))).isEmpty();
    }

    @Test
    @DisplayName("SIGNATURE_LENGTH는 가장 긴 시그니처(PNG 8바이트)다")
    void signatureLength() {
        assertThat(ImageType.SIGNATURE_LENGTH).isEqualTo(8);
    }
}
