package com.devterse.terselog.api.common.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextUtilTest {

    @Test
    @DisplayName("앞뒤 공백(전각 공백 포함)만 지우고 가운데 공백은 남긴다")
    void stripsOnlySurroundingWhitespace() {
        assertThat(TextUtil.strip(" \t\u3000공지 사항\u3000\n ")).isEqualTo("공지 사항");
    }

    @Test
    @DisplayName("공백만 있으면 빈 문자열이 된다")
    void blankBecomesEmpty() {
        assertThat(TextUtil.strip("   ")).isEmpty();
    }

    @Test
    @DisplayName("null은 예외 없이 null로 돌려준다")
    void nullStaysNull() {
        assertThat(TextUtil.strip(null)).isNull();
    }
}
