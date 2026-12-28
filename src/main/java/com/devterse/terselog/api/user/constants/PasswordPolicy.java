package com.devterse.terselog.api.user.constants;

import java.nio.charset.StandardCharsets;

/**
 * 평문 비밀번호 규칙. 길이(문자 수)는 MIN~MAX_LENGTH, 바이트 수는 MAX_BYTES(UTF-8 기준) 이하다.
 * bcrypt는 72바이트까지만 해시에 반영하므로 문자 수 제한만으로는 부족하다(예: 한글 1자 = 3바이트).
 * 가입·변경은 {@code @BcryptMaxBytes} 검증(400)으로, 로그인은 SecurityConfig.passwordEncoder()가 초과 입력을 불일치로 처리해 막는다.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    /** bcrypt 한계를 넘는지. null은 넘지 않은 것으로 본다(필수 여부는 부르는 쪽이 확인) */
    public static boolean exceedsMaxBytes(CharSequence rawPassword) {
        return rawPassword != null && rawPassword.toString().getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }
}
