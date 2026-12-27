package com.devterse.terselog.api.auth.constants;

import com.devterse.terselog.api.common.constant.ResponseCode;
import com.devterse.terselog.api.common.exception.CustomException;

import java.util.Arrays;
import java.util.Locale;

/** 소셜 로그인 제공자. API 경로와 프론트 콜백 경로에는 소문자({@link #path()})로 쓴다 */
public enum OAuthProvider {
    GOOGLE, GITHUB;

    public String path() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 경로 값으로 찾는다. 지원하지 않는 이름이면 404(1002) */
    public static OAuthProvider fromPath(String path) {
        return Arrays.stream(values()).filter(provider -> provider.path().equals(path)).findFirst()
                .orElseThrow(() -> CustomException.of(ResponseCode.NOT_FOUND));
    }
}
