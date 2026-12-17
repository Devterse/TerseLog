package com.devterse.terselog.api.auth.repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 메일 링크용 일회용 토큰(비밀번호 재설정·이메일 인증). 원문은 메일로만 보내고 저장소에는 SHA-256 해시만 둔다
 * (Redis가 유출돼도 링크를 만들 수 없게).
 */
final class OneTimeTokens {

    private static final int TOKEN_BYTES = 32;   // 256비트
    private static final SecureRandom RANDOM = new SecureRandom();

    private OneTimeTokens() {
    }

    /** URL에 그대로 넣을 수 있는 Base64URL(패딩 없음, 43자) 토큰 */
    static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 쓸 수 없습니다", e);   // 모든 JDK가 지원하므로 도달하지 않는다
        }
    }
}
