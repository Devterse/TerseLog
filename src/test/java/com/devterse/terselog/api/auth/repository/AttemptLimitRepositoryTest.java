package com.devterse.terselog.api.auth.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptLimitRepositoryTest {

    @Test
    @DisplayName("회원이 있으면 입력값과 관계없이 id+IP 키를 쓴다")
    void key_existingUser_usesId() {
        assertThat(AttemptLimitRepository.key(7L, "Alice", "1.2.3.4")).isEqualTo("login:fail:user:7:ip:1.2.3.4");
        assertThat(AttemptLimitRepository.key(7L, " ALICE ", "1.2.3.4")).isEqualTo("login:fail:user:7:ip:1.2.3.4");
    }

    @Test
    @DisplayName("회원이 없으면 앞뒤 공백을 제거하고 소문자로 만든 입력값+IP 키를 쓴다")
    void key_unknownUser_normalizesName() {
        assertThat(AttemptLimitRepository.key(null, "  Ghost_User ", "1.2.3.4")).isEqualTo("login:fail:name:ghost_user:ip:1.2.3.4");
        assertThat(AttemptLimitRepository.key(null, "ghost_user", "1.2.3.4")).isEqualTo("login:fail:name:ghost_user:ip:1.2.3.4");
    }

    @Test
    @DisplayName("IP가 다르면 같은 회원이어도 키가 다르다(남의 아이디로 틀려도 공격자 IP에서만 잠긴다)")
    void key_differentIp_differentKey() {
        assertThat(AttemptLimitRepository.key(7L, "alice", "1.1.1.1"))
                .isNotEqualTo(AttemptLimitRepository.key(7L, "alice", "2.2.2.2"));
        assertThat(AttemptLimitRepository.key(null, "ghost", "1.1.1.1"))
                .isNotEqualTo(AttemptLimitRepository.key(null, "ghost", "2.2.2.2"));
    }

    @Test
    @DisplayName("IP가 null·공백이면 unknown으로 모으고, 앞뒤 공백은 제거한다")
    void key_blankIp_unknown() {
        assertThat(AttemptLimitRepository.key(7L, "alice", null)).isEqualTo("login:fail:user:7:ip:unknown");
        assertThat(AttemptLimitRepository.key(7L, "alice", "  ")).isEqualTo("login:fail:user:7:ip:unknown");
        assertThat(AttemptLimitRepository.ipKey(" 1.2.3.4 ")).isEqualTo("login:fail:ip:1.2.3.4");
        assertThat(AttemptLimitRepository.ipKey("")).isEqualTo("login:fail:ip:unknown");
    }

    @Test
    @DisplayName("비밀번호 변경 키는 회원 id만 쓴다")
    void passwordChangeKey() {
        assertThat(AttemptLimitRepository.passwordChangeKey(7L)).isEqualTo("pwchange:fail:user:7");
    }
}
