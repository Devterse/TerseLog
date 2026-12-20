package com.devterse.terselog.api.post.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;

class PostRepositoryImplTest {

    @Test
    @DisplayName("두 단계 기준값이 음수면 생성에 실패한다")
    void negativeThreshold_fails() {
        assertThatThrownBy(() -> new PostRepositoryImpl(null, null, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("두 단계 기준값 0은 허용된다(모든 페이지 두 단계)")
    void zeroThreshold_allowed() {
        assertThatCode(() -> new PostRepositoryImpl(null, null, 0)).doesNotThrowAnyException();
    }
}
