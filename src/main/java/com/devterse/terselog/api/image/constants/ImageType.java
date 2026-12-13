package com.devterse.terselog.api.image.constants;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.Optional;

/**
 * 업로드를 허용하는 이미지 형식. 클라이언트가 보낸 Content-Type이나 파일 이름은 믿지 않고
 * 파일 앞부분의 시그니처(매직 바이트)로 형식을 판별한다. 저장 확장자와 재인코딩에 쓸 ImageIO 형식 이름도 여기서 정한다.
 * 업로드 파일은 디코드 후 다시 인코딩해 메타데이터(EXIF 위치 등)와 덧붙은 데이터를 지우므로,
 * JDK ImageIO로 안전하게 다시 쓸 수 있는 JPEG·PNG만 허용한다(GIF 애니메이션·WEBP는 제외).
 * SVG는 스크립트를 담을 수 있어(XSS) 허용하지 않는다.
 */
@Getter
@RequiredArgsConstructor
public enum ImageType {

    JPEG("jpg", "jpeg") {
        @Override
        boolean matches(byte[] h) {
            return startsWith(h, (byte) 0xFF, (byte) 0xD8, (byte) 0xFF);
        }
    },
    PNG("png", "png") {
        @Override
        boolean matches(byte[] h) {
            return startsWith(h, (byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G', (byte) 0x0D, (byte) 0x0A, (byte) 0x1A, (byte) 0x0A);
        }
    };

    /** 형식 판별에 필요한 앞부분 바이트 수(PNG 시그니처 8바이트) */
    public static final int SIGNATURE_LENGTH = 8;

    private final String extension;
    /** ImageIO 리더·라이터 형식 이름 */
    private final String formatName;

    abstract boolean matches(byte[] header);

    public static Optional<ImageType> detect(byte[] header) {
        return Arrays.stream(values()).filter(type -> type.matches(header)).findFirst();
    }

    private static boolean startsWith(byte[] data, byte... signature) {
        if (data.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (data[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
