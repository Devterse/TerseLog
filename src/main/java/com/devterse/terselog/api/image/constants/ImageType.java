package com.devterse.terselog.api.image.constants;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * 업로드를 허용하는 이미지 형식. 클라이언트가 보낸 Content-Type이나 파일 이름은 믿지 않고
 * 파일 앞부분의 시그니처(매직 바이트)로 형식을 판별한다. 저장 확장자도 여기서 정한다.
 * SVG는 스크립트를 담을 수 있어(XSS) 허용하지 않는다.
 */
@Getter
@RequiredArgsConstructor
public enum ImageType {

    JPEG("jpg") {
        @Override
        boolean matches(byte[] h) {
            return startsWith(h, 0, (byte) 0xFF, (byte) 0xD8, (byte) 0xFF);
        }
    },
    PNG("png") {
        @Override
        boolean matches(byte[] h) {
            return startsWith(h, 0, (byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G', (byte) 0x0D, (byte) 0x0A, (byte) 0x1A, (byte) 0x0A);
        }
    },
    GIF("gif") {
        @Override
        boolean matches(byte[] h) {
            return startsWith(h, 0, ascii("GIF87a")) || startsWith(h, 0, ascii("GIF89a"));
        }
    },
    WEBP("webp") {
        @Override
        boolean matches(byte[] h) {
            return startsWith(h, 0, ascii("RIFF")) && startsWith(h, 8, ascii("WEBP"));
        }
    };

    /** 형식 판별에 필요한 앞부분 바이트 수(WEBP: RIFF + 크기 4바이트 + WEBP) */
    public static final int SIGNATURE_LENGTH = 12;

    private final String extension;

    abstract boolean matches(byte[] header);

    public static Optional<ImageType> detect(byte[] header) {
        return Arrays.stream(values()).filter(type -> type.matches(header)).findFirst();
    }

    private static boolean startsWith(byte[] data, int offset, byte... signature) {
        if (data.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (data[offset + i] != signature[i]) {
                return false;
            }
        }
        return true;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }
}
