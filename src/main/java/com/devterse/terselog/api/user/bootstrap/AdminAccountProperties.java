package com.devterse.terselog.api.user.bootstrap;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 첫 관리자 계정 설정({@code app.admin.*}, 환경변수 ADMIN_USERNAME·ADMIN_EMAIL·ADMIN_NICKNAME·ADMIN_PASSWORD).
 * 활성 관리자가 없을 때만 {@link AdminAccountInitializer}가 이 값으로 관리자를 만든다. 빈 문자열은 값이 없는 것으로 본다.
 * <p>
 * 값 형식은 여기서 검증하지 않는다({@code @Validated} 금지: Boot가 검증 실패 시 입력값(rejected value)을 그대로 출력한다).
 * 검증은 Initializer가 회원가입 규칙(UserJoin)으로 하고, 실패하면 환경변수 이름만 알린다.
 * 비밀번호·이메일이 로그에 남지 않도록 toString을 재정의하지 않는다(Lombok @Data·@ToString 금지).
 */
@Getter
@ConfigurationProperties(prefix = "app.admin")
public class AdminAccountProperties {

    static final String USERNAME_ENV = "ADMIN_USERNAME";
    static final String EMAIL_ENV = "ADMIN_EMAIL";
    static final String NICKNAME_ENV = "ADMIN_NICKNAME";
    static final String PASSWORD_ENV = "ADMIN_PASSWORD";

    private final String username;
    private final String email;
    private final String nickname;
    private final String password;
    // true면 값 일부 누락·검증 실패·기존 회원과 충돌 시 기동을 실패시킨다(prod). false면 경고만 남기고 관리자 없이 기동한다
    private final boolean failOnInvalid;

    public AdminAccountProperties(String username, String email, String nickname, String password, boolean failOnInvalid) {
        this.username = emptyToNull(username);
        this.email = emptyToNull(email);
        this.nickname = emptyToNull(nickname);
        this.password = emptyToNull(password);
        this.failOnInvalid = failOnInvalid;
    }

    public boolean hasAnyValue() {
        return username != null || email != null || nickname != null || password != null;
    }

    public boolean hasAllValues() {
        return missingEnvNames().isEmpty();
    }

    /** 비어 있는 값의 환경변수 이름 */
    List<String> missingEnvNames() {
        Map<String, String> valuesByEnv = new LinkedHashMap<>();
        valuesByEnv.put(USERNAME_ENV, username);
        valuesByEnv.put(EMAIL_ENV, email);
        valuesByEnv.put(NICKNAME_ENV, nickname);
        valuesByEnv.put(PASSWORD_ENV, password);
        return valuesByEnv.entrySet().stream()
                .filter(entry -> entry.getValue() == null)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static String emptyToNull(String value) {
        return StringUtils.hasText(value) ? value : null;
    }
}
