package com.devterse.terselog.api.auth.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 추측할 수 없는 토큰 만들기와, Redis에 원문 대신 둘 해시(토큰·이메일) 계산.
 * 토큰 원문은 메일 링크·쿠키로만 보내고 Redis에는 SHA-256 해시만 둔다(Redis가 유출돼도 링크나 쿠키를 만들 수 없게).
 * 비밀번호 재설정·이메일 인증·Refresh Token·소셜 로그인 state가 함께 쓴다.
 */
public final class TokenHashUtil {

    private static final int TOKEN_BYTES = 32;   // 256비트
    private static final SecureRandom RANDOM = new SecureRandom();

    private TokenHashUtil() {
    }

    /** URL에 그대로 넣을 수 있는 Base64URL(패딩 없음, 43자) 토큰 */
    public static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return base64Url(bytes);
    }

    /**
     * 이메일의 해시(앞뒤 공백 제거 + 소문자 SHA-256). Redis에 이메일 원문을 남기지 않으려고 쓴다:
     * 재설정·인증 토큰에 묶어 발급 뒤 이메일이 바뀌었는지 확인하고, 이메일별 요청 횟수 제한 키로 쓴다.
     * 한계: 비밀 키 없는 해시라, 후보 이메일을 아는 사람은 해시를 계산해 맞춰 볼 수 있다.
     */
    public static String emailHash(String email) {
        return sha256Hex(email.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * 요청 제한 키와 같은 기준({@link #emailHash})으로 같은 이메일인지. 메일을 보내기 전에 입력과 조회한 회원의 이메일을 비교한다:
     * DB는 악센트 등을 무시하고 비교해(collation) 입력과 다른 주소의 회원도 찾는다. 그대로 보내면 글자만 바꾼 주소마다
     * 횟수 제한 키가 달라져 한 회원에게 한도보다 많이 보낼 수 있다.
     */
    public static boolean isSameEmail(String email, String other) {
        return emailHash(email).equals(emailHash(other));
    }

    public static String sha256Hex(String value) {
        return HexFormat.of().formatHex(sha256(value));
    }

    /** 소셜 로그인 PKCE(S256)의 code_challenge 형식 */
    public static String sha256Base64Url(String value) {
        return base64Url(sha256(value));
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 쓸 수 없습니다", e);   // 모든 JDK가 지원하므로 도달하지 않는다
        }
    }
}
