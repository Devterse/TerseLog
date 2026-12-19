package com.devterse.terselog.api.common.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    @DisplayName("null·빈·공백 IP는 unknown으로 센다")
    void normalize_blank(String ip) {
        assertThat(ClientIp.normalize(ip)).isEqualTo("unknown").isEqualTo(ClientIp.UNKNOWN);
    }

    @Test
    @DisplayName("앞뒤 공백은 지우고 나머지는 그대로 둔다")
    void normalize_strips() {
        assertThat(ClientIp.normalize("  1.2.3.4 ")).isEqualTo("1.2.3.4");
        assertThat(ClientIp.normalize("2001:db8::1")).isEqualTo("2001:db8::1");
    }
}
