package com.devterse.terselog.api.user.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class UserReservedNicknameTest {

    @ParameterizedTest
    @ValueSource(strings = {"관리자", "블로그관리자1", "운영자", "운영진", "운영팀", "어드민", "블로그어드민1", "admin", "ADMIN", "WebAdmin2", "Administrator", "TerseLog"})
    @DisplayName("운영자로 오해할 말이 들어간 닉네임은 관리자 전용이다")
    void reserved(String nickname) {
        assertThat(User.isReservedNickname(nickname)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"성욱", "badminton", "관리왕", "배드민턴", "운영체제", "terse"})
    @DisplayName("일반 닉네임은 막지 않는다")
    void allowed(String nickname) {
        assertThat(User.isReservedNickname(nickname)).isFalse();
    }
}
