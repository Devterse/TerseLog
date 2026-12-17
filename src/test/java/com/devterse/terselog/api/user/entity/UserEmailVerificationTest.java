package com.devterse.terselog.api.user.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserEmailVerificationTest {

    private static User verifiedUser() {
        return User.builder().username("user1").email("u@t.com").nickname("nick").password("enc").emailVerified(true).build();
    }

    @Test
    @DisplayName("빌더 기본값은 미인증이다(가입 경로가 명시적으로 정한다)")
    void defaultUnverified() {
        assertThat(User.builder().username("user1").email("u@t.com").nickname("nick").password("enc").build().isEmailVerified()).isFalse();
    }

    @Test
    @DisplayName("이메일을 바꾸면 미인증이 되고 true를 돌려준다")
    void changeEmail_resetsVerification() {
        User user = verifiedUser();

        boolean changed = user.changeAccount("user2", "new@t.com");

        assertThat(changed).isTrue();
        assertThat(user.isEmailVerified()).isFalse();
    }

    @Test
    @DisplayName("이메일이 같거나 대소문자만 다르면 인증 상태를 유지한다")
    void sameEmail_keepsVerification() {
        User user = verifiedUser();

        assertThat(user.changeAccount("user2", "U@T.com")).isFalse();
        assertThat(user.isEmailVerified()).isTrue();
    }

    @Test
    @DisplayName("verifyEmail은 인증 상태로 만든다")
    void verify() {
        User user = User.builder().username("user1").email("u@t.com").nickname("nick").password("enc").build();
        user.verifyEmail();
        assertThat(user.isEmailVerified()).isTrue();
    }
}
