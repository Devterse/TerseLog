package com.devterse.terselog.api.auth.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptRepositoryTest {

    @Test
    @DisplayName("회원이 있으면 입력값과 관계없이 id 키를 쓴다")
    void key_existingUser_usesId() {
        assertThat(LoginAttemptRepository.key(7L, "Alice")).isEqualTo("login:fail:user:7");
        assertThat(LoginAttemptRepository.key(7L, " ALICE ")).isEqualTo("login:fail:user:7");
    }

    @Test
    @DisplayName("회원이 없으면 앞뒤 공백을 제거하고 소문자로 만든 입력값 키를 쓴다")
    void key_unknownUser_normalizesName() {
        assertThat(LoginAttemptRepository.key(null, "  Ghost_User ")).isEqualTo("login:fail:name:ghost_user");
        assertThat(LoginAttemptRepository.key(null, "ghost_user")).isEqualTo("login:fail:name:ghost_user");
    }
}
