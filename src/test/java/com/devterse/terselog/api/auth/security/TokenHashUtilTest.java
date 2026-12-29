package com.devterse.terselog.api.auth.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenHashUtilTest {

    @Test
    @DisplayName("sha256Base64Url은 PKCE 표준(RFC 7636 부록 B)의 예시와 같은 code_challenge를 만든다")
    void sha256Base64Url_matchesPkceExample() {
        assertThat(TokenHashUtil.sha256Base64Url("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
                .isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
    }

    @Test
    @DisplayName("sha256Hex는 SHA-256을 소문자 16진수로 돌려준다")
    void sha256Hex_knownValue() {
        assertThat(TokenHashUtil.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
