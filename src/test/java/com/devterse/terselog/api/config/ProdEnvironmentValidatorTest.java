package com.devterse.terselog.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProdEnvironmentValidatorTest {

    private static final String SECRET_VALUE = "super-secret-value-123";

    private MockEnvironment fullEnv() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mariadb://db:3306/x")
                .withProperty("spring.datasource.username", "user")
                .withProperty("spring.datasource.password", SECRET_VALUE)
                .withProperty("spring.data.redis.host", "redis")
                .withProperty("app.jwt.secret", SECRET_VALUE)
                .withProperty("management.server.port", "8081")
                .withProperty("app.email-verification.required", "false");   // 이메일 인증 검증은 아래 전용 테스트에서 본다
    }

    private void validate(MockEnvironment env) {
        ProdEnvironmentValidator validator = new ProdEnvironmentValidator();
        validator.setEnvironment(env);
        validator.postProcessBeanFactory(new DefaultListableBeanFactory());
    }

    @Test
    @DisplayName("필수 값이 모두 있으면 예외가 없다")
    void allSet() {
        assertThatCode(() -> validate(fullEnv())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("값이 없으면 해당 환경변수 이름만 담아 IllegalStateException이 발생한다")
    void missing() {
        MockEnvironment partial = new MockEnvironment()
                .withProperty("spring.datasource.password", SECRET_VALUE)
                .withProperty("spring.datasource.username", "user");

        assertThatThrownBy(() -> validate(partial)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_URL")
                .hasMessageContaining("SPRING_DATA_REDIS_HOST")
                .hasMessageContaining("JWT_SECRET")
                .hasMessageNotContaining("SPRING_DATASOURCE_USERNAME")
                .hasMessageNotContaining("SPRING_DATASOURCE_PASSWORD")
                .hasMessageNotContaining(SECRET_VALUE);
    }

    @Test
    @DisplayName("빈 문자열이거나 해석되지 않은 ${X}가 남아 있으면 실패하고 값은 메시지에 없다")
    void blankOrUnresolved() {
        MockEnvironment env = fullEnv()
                .withProperty("spring.datasource.password", "${SPRING_DATASOURCE_PASSWORD_RAW}")
                .withProperty("app.jwt.secret", "   ");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_DATASOURCE_PASSWORD")
                .hasMessageContaining("JWT_SECRET")
                .hasMessageNotContaining("SPRING_DATASOURCE_PASSWORD_RAW")
                .hasMessageNotContaining("jdbc:mariadb");
    }

    @Test
    @DisplayName("관리 포트 설정이 없으면 앱 포트와 같으므로 실패한다")
    void managementPortMissing_fails() {
        MockEnvironment noPort = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mariadb://db:3306/x")
                .withProperty("spring.datasource.username", "user")
                .withProperty("spring.datasource.password", SECRET_VALUE)
                .withProperty("spring.data.redis.host", "redis")
                .withProperty("app.jwt.secret", SECRET_VALUE)
                .withProperty("app.email-verification.required", "false");

        assertThatThrownBy(() -> validate(noPort)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MANAGEMENT_SERVER_PORT");
    }

    @Test
    @DisplayName("관리 포트가 8080이고 server.port 설정이 없으면(기본 8080) 실패한다")
    void managementPortEqualsDefaultAppPort_fails() {
        MockEnvironment env = fullEnv().withProperty("management.server.port", "8080");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MANAGEMENT_SERVER_PORT");
    }

    @Test
    @DisplayName("관리 포트와 앱 포트가 같으면 실패한다")
    void managementPortEqualsAppPort_fails() {
        MockEnvironment env = fullEnv()
                .withProperty("server.port", "9000")
                .withProperty("management.server.port", "9000");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MANAGEMENT_SERVER_PORT");
    }

    @Test
    @DisplayName("관리 포트가 -1(Actuator HTTP 끔)이면 통과한다")
    void managementPortDisabled_passes() {
        MockEnvironment env = fullEnv().withProperty("management.server.port", "-1");

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("관리 포트가 앱 포트와 다르면 통과한다")
    void managementPortDifferent_passes() {
        MockEnvironment env = fullEnv()
                .withProperty("server.port", "9000")
                .withProperty("management.server.port", "9001");

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://a.com,*", " * ", "https://a.com, * "})
    @DisplayName("CORS 패턴에 '*' 단독 패턴이 있으면 실패한다")
    void corsWildcard_fails(String patterns) {
        MockEnvironment env = fullEnv().withProperty(SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY, patterns);

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_CORS_ALLOWED_ORIGIN_PATTERNS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://*.a.com", "https://a.com,https://*.b.com", ""})
    @DisplayName("CORS 패턴이 서브도메인 와일드카드이거나 비어 있으면 통과한다")
    void corsAllowed_passes(String patterns) {
        MockEnvironment env = fullEnv().withProperty(SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY, patterns);

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("CORS 키가 없으면 통과한다")
    void corsKeyMissing_passes() {
        assertThatCode(() -> validate(fullEnv())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName(".env.example의 JWT 예시값은 앞뒤 공백이 있어도 prod에서 실패하고 값은 메시지에 없다")
    void exampleJwtSecret_fails(String padding) {
        String example = ProdEnvironmentValidator.LOCAL_EXAMPLE_JWT_SECRET;
        MockEnvironment env = fullEnv().withProperty("app.jwt.secret", padding + example + padding);

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(".env.example")
                .hasMessageNotContaining(example);
    }

    @Test
    @DisplayName("JWT 예시값과 다른 값이면 통과한다")
    void otherJwtSecret_passes() {
        MockEnvironment env = fullEnv().withProperty("app.jwt.secret",
                ProdEnvironmentValidator.LOCAL_EXAMPLE_JWT_SECRET + "x");

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://*", "http://*", "*:*", "https://*:*", "https://*.com", "https://*example.com",
            "https://example.*", "https://*.*", " https://* "})
    @DisplayName("isTooBroadOriginPattern: 호스트가 와일드카드뿐이거나 고정 라벨이 2개 미만인 패턴은 너무 넓다")
    void tooBroadOriginPattern_rejected(String pattern) {
        assertThat(ProdEnvironmentValidator.isTooBroadOriginPattern(pattern)).as(pattern).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://*.example.com", "http://localhost:*", "https://[::1]:8080", "https://blog.example.com",
            "https://a.com", "localhost", ""})
    @DisplayName("isTooBroadOriginPattern: 서브도메인 와일드카드·포트 와일드카드·와일드카드 없는 패턴·빈 값은 허용한다")
    void tooBroadOriginPattern_allowed(String pattern) {
        assertThat(ProdEnvironmentValidator.isTooBroadOriginPattern(pattern)).as(pattern).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://*", "https://a.com,https://*.com", "https://*.*"})
    @DisplayName("넓은 호스트 와일드카드 패턴이 하나라도 있으면 기동 검증이 실패한다")
    void corsTooBroad_fails(String patterns) {
        MockEnvironment env = fullEnv().withProperty(SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY, patterns);

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_CORS_ALLOWED_ORIGIN_PATTERNS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t", "\n"})
    @DisplayName(".env.example의 관리자 예시 비밀번호는 앞뒤 공백이 있어도 prod에서 실패하고 값은 메시지에 없다")
    void exampleAdminPassword_fails(String padding) {
        String example = ProdEnvironmentValidator.LOCAL_EXAMPLE_ADMIN_PASSWORD;
        MockEnvironment env = fullEnv().withProperty("app.admin.password", padding + example + padding);

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_PASSWORD")
                .hasMessageNotContaining(example);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "terselog-local-admin-x", "Terselog-Local-Admin", "another-strong-password"})
    @DisplayName("관리자 비밀번호가 비어 있거나 예시값과 다르면 통과한다(대소문자·접미사 차이는 다른 값)")
    void otherAdminPassword_passes(String password) {
        MockEnvironment env = fullEnv().withProperty("app.admin.password", password);

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("관리자 비밀번호 설정이 아예 없으면 통과한다(선택 값)")
    void adminPasswordMissing_passes() {
        assertThatCode(() -> validate(fullEnv())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SMTP가 없으면 비밀번호 재설정 링크·보내는 사람이 없어도 통과한다(재설정 요청은 503)")
    void passwordReset_noMail_ok() {
        assertThatCode(() -> validate(fullEnv())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SMTP를 주면 재설정 링크·보내는 사람이 함께 있어야 하고, 빠진 환경변수 이름만 알린다")
    void passwordReset_mailWithoutLink_fails() {
        MockEnvironment env = fullEnv().withProperty("spring.mail.host", "smtp.example.com")
                .withProperty("app.password-reset.link-base", "${APP_PASSWORD_RESET_LINK_BASE}");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_PASSWORD_RESET_LINK_BASE")
                .hasMessageContaining("APP_MAIL_FROM");
    }

    @Test
    @DisplayName("SMTP를 주면 재설정 링크는 https여야 한다")
    void passwordReset_httpLink_fails() {
        MockEnvironment env = fullEnv().withProperty("spring.mail.host", "smtp.example.com")
                .withProperty("app.password-reset.link-base", "http://blog.example.com/password-reset")
                .withProperty("app.password-reset.mail-from", "no-reply@example.com");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https");
    }

    @Test
    @DisplayName("SMTP·https 링크·보내는 사람이 모두 있으면 통과한다")
    void passwordReset_allSet_ok() {
        MockEnvironment env = fullEnv().withProperty("spring.mail.host", "smtp.example.com")
                .withProperty("app.password-reset.link-base", "https://blog.example.com/password-reset")
                .withProperty("app.password-reset.mail-from", "no-reply@example.com");

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    // ===== 이메일 인증 =====

    private MockEnvironment verificationEnv() {
        return fullEnv().withProperty("app.email-verification.required", "true")
                .withProperty("spring.mail.host", "smtp.example.com")
                .withProperty("app.password-reset.link-base", "https://blog.example.com/password-reset")
                .withProperty("app.password-reset.mail-from", "no-reply@example.com")
                .withProperty("app.email-verification.link-base", "https://blog.example.com/verify-email")
                .withProperty("app.email-verification.mail-from", "no-reply@example.com");
    }

    @Test
    @DisplayName("이메일 인증을 요구하면 SMTP·인증 링크·보내는 사람이 모두 있을 때 통과한다")
    void emailVerification_allSet_ok() {
        assertThatCode(() -> validate(verificationEnv())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("이메일 인증을 요구하는데 SMTP·링크가 없으면 빠진 환경변수 이름과 끄는 방법을 알린다")
    void emailVerification_missing_fails() {
        MockEnvironment env = fullEnv().withProperty("app.email-verification.required", "true")
                .withProperty("app.email-verification.link-base", "${APP_EMAIL_VERIFICATION_LINK_BASE}");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPRING_MAIL_HOST")
                .hasMessageContaining("APP_EMAIL_VERIFICATION_LINK_BASE")
                .hasMessageContaining("APP_MAIL_FROM")
                .hasMessageContaining("APP_EMAIL_VERIFICATION_REQUIRED=false");
    }

    @Test
    @DisplayName("이메일 인증 링크는 https여야 한다")
    void emailVerification_httpLink_fails() {
        MockEnvironment env = verificationEnv().withProperty("app.email-verification.link-base", "http://blog.example.com/verify-email");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_EMAIL_VERIFICATION_LINK_BASE");
    }

    @Test
    @DisplayName("이메일 인증 설정을 지정하지 않으면 기본값(요구함)으로 검사한다")
    void emailVerification_defaultRequired() {
        MockEnvironment withoutFlag = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mariadb://db:3306/x")
                .withProperty("spring.datasource.username", "user")
                .withProperty("spring.datasource.password", SECRET_VALUE)
                .withProperty("spring.data.redis.host", "redis")
                .withProperty("app.jwt.secret", SECRET_VALUE);

        assertThatThrownBy(() -> validate(withoutFlag)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_EMAIL_VERIFICATION_REQUIRED");
    }

    @Test
    @DisplayName("재설정 보내는 사람은 있어도 이메일 인증 보내는 사람이 없으면 기동을 막는다(인증 메일을 보낼 수 없다)")
    void emailVerification_mailFromMissing_fails() {
        MockEnvironment env = verificationEnv().withProperty("app.email-verification.mail-from", "${APP_MAIL_FROM}");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_MAIL_FROM")
                .hasMessageNotContaining("APP_EMAIL_VERIFICATION_LINK_BASE");
    }

    @Test
    @DisplayName("이메일 인증 보내는 사람만 있고 재설정 보내는 사람이 없으면(SMTP 있음) 재설정 검증에서 막는다")
    void passwordReset_mailFromMissing_whileVerificationHasIt_fails() {
        MockEnvironment env = verificationEnv().withProperty("app.password-reset.mail-from", "${APP_MAIL_FROM}");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_MAIL_FROM");
    }

    @Test
    @DisplayName("구글·GitHub 키가 없으면 돌아올 주소가 없어도 통과한다(소셜 로그인 꺼짐)")
    void oauthNotConfigured_passes() {
        MockEnvironment env = fullEnv()
                .withProperty("app.oauth.providers.google.client-id", "")
                .withProperty("app.oauth.providers.google.client-secret", "")
                .withProperty("app.oauth.redirect-base", "");

        assertThatCode(() -> validate(env)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("구글·GitHub 키를 하나만 넣으면 환경변수 이름만 담아 실패한다")
    void oauthHalfConfigured_fails() {
        MockEnvironment env = fullEnv()
                .withProperty("app.oauth.providers.github.client-secret", SECRET_VALUE)
                .withProperty("app.oauth.redirect-base", "https://example.com/oauth/callback");

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GITHUB_CLIENT_ID")
                .hasMessageNotContaining(SECRET_VALUE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "http://example.com/oauth/callback"})
    @DisplayName("키를 넣었는데 돌아올 주소가 없거나 https가 아니면 실패한다")
    void oauthWithoutHttpsRedirect_fails(String redirectBase) {
        MockEnvironment env = fullEnv()
                .withProperty("app.oauth.providers.google.client-id", "id")
                .withProperty("app.oauth.providers.google.client-secret", SECRET_VALUE)
                .withProperty("app.oauth.redirect-base", redirectBase);

        assertThatThrownBy(() -> validate(env)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_OAUTH_REDIRECT_BASE");
    }
}
