package com.devterse.terselog.api.common.text;

/**
 * 요청 DTO가 함께 쓰는 문자열 도구.
 */
public final class TextUtil {

    private TextUtil() {
    }

    /**
     * 앞뒤 공백을 지운다. null은 그대로 돌려줘 필수 여부는 {@code @NotBlank}가 판단하게 한다.
     */
    public static String strip(String text) {
        return text == null ? null : text.strip();
    }
}
