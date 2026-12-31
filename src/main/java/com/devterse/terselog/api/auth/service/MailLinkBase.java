package com.devterse.terselog.api.auth.service;

import org.springframework.util.StringUtils;

import java.util.regex.Pattern;

/** 메일 링크의 프론트 페이지 주소 설정 검사(비밀번호 재설정·이메일 인증 공용) */
final class MailLinkBase {

    // scheme://host[:port]/경로. 쿼리·조각이 있으면 ?token= 을 붙일 수 없으므로 거부한다
    private static final Pattern FORMAT = Pattern.compile("^https?://[A-Za-z0-9.-]+(:\\d{1,5})?(/[^?#\\s]*)?$");

    private MailLinkBase() {
    }

    /** 앞뒤 공백을 뺀 주소. 값이 없으면 빈 문자열이고, 형식이 틀리면 설정 이름을 알리며 기동을 실패시킨다. */
    static String normalize(String linkBase, String propertyName) {
        String normalized = StringUtils.hasText(linkBase) ? linkBase.strip() : "";
        if (!normalized.isEmpty() && !FORMAT.matcher(normalized).matches()) {
            throw new IllegalStateException(propertyName + "는 http(s)://호스트[:포트]/경로 형식이어야 합니다(쿼리 없이).");
        }
        return normalized;
    }
}
