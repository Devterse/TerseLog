package com.devterse.terselog.api.common.util;

import org.springframework.http.ResponseCookie;

public final class CookieUtil {

    private CookieUtil() {
    }

    //쿠키 생성. path 아래 요청에만 전달된다
    public static ResponseCookie createCookie(String name, String value, String path, long maxAge, boolean httpOnly, boolean secure) {
        return ResponseCookie.from(name, value)
                .httpOnly(httpOnly)
                .secure(secure)
                .path(path)
                .maxAge(maxAge)
                .sameSite("Strict")
                .build();
    }

    //쿠키 삭제. 브라우저는 이름·Path(·Domain)가 같은 쿠키만 지우므로 만들 때와 같은 path를 준다
    public static ResponseCookie deleteCookie(String name, String path) {
        return ResponseCookie.from(name, "")
                .httpOnly(true)
                .secure(true)
                .path(path)
                .maxAge(0)
                .sameSite("Strict")
                .build();
    }
}
