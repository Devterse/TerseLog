package com.devterse.terselog.api.user.entity;

import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.user.constants.Role;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_user",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_nickname", columnNames = "nickname"))
public class User extends BaseEntity {

    // 공개 이름(작성자 표시): 한글·영문·숫자 2~20자. 로그인에 쓰는 이메일은 공개 응답에 내보내지 않는다
    public static final int NICKNAME_MAX_LENGTH = 20;
    public static final String NICKNAME_PATTERN = "^[가-힣a-zA-Z0-9]{2,20}$";
    // 운영자로 오해할 수 있어 관리자만 쓸 수 있는 닉네임. 앞뒤에 다른 글자를 붙여도 막되 badminton은 허용한다
    private static final Pattern RESERVED_NICKNAME =
            Pattern.compile("관리자|운영자|운영진|운영팀|어드민|admin(?!ton)|terselog", Pattern.CASE_INSENSITIVE);
    // 탈퇴 회원 표시 이름과 익명화 값(이메일·닉네임 모두 deleted-{id}). 새 가입·수정과 겹치지 않아 탈퇴를 선점으로 막을 수 없다:
    // '-'는 닉네임 규칙에 없고, '@'가 없어 이메일 형식 검증(@Email)도 통과하지 못한다
    public static final String WITHDRAWN_DISPLAY_NAME = "탈퇴한 회원";
    private static final String WITHDRAWN_PREFIX = "deleted-";
    public static final int EMAIL_MAX_LENGTH = 255;
    public static final String NO_PASSWORD = "";
    // 평문 비밀번호 정책. 길이(문자 수)는 MIN~MAX_LENGTH, 바이트 수는 bcrypt 입력 한도인 MAX_BYTES(UTF-8 기준) 이하로 제한한다.
    // bcrypt는 72바이트까지만 해시에 반영하므로 문자 수 제한만으로는 부족하다(예: 한글 1자 = 3바이트).
    // 가입·변경은 @BcryptMaxBytes 검증(400)으로, 로그인은 SecurityConfig.passwordEncoder()가 초과 입력을 불일치로 처리해 막는다.
    public static final int PASSWORD_MIN_LENGTH = 8;
    public static final int PASSWORD_MAX_LENGTH = 64;
    public static final int PASSWORD_MAX_BYTES = 72;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 로그인에 쓰는 값. 대소문자는 구분하지 않는다(DB 정렬 규칙 utf8mb4_unicode_ci)
    @Column(nullable = false, unique = true, length = EMAIL_MAX_LENGTH)
    private String email;

    @Column(nullable = false, length = NICKNAME_MAX_LENGTH)
    private String nickname;

    // bcrypt 해시. 비밀번호가 없으면(소셜 로그인으로 가입, 탈퇴) 빈 문자열이다
    @Column(nullable = false)
    private String password;

    // 탈퇴 여부. 탈퇴 회원은 행을 남기고(작성한 글·댓글 유지) 개인정보를 익명화한다
    @ColumnDefault("false")
    @Column(nullable = false)
    private boolean deleted;

    // 이메일 소유 확인 여부. 인증하지 않은 회원은 로그인할 수 없다(auth AuthService.login, app.email-verification.required).
    // 가입 때는 false이고, 메일 링크 확인·비밀번호 재설정 메일 확인으로 true가 된다. 이메일을 바꾸면 다시 false다.
    // V6 이전 회원은 마이그레이션에서 true로 채웠다
    @ColumnDefault("false")
    @Column(nullable = false)
    private boolean emailVerified;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    private Set<Role> roles = new HashSet<>();

    // Access Token에 담기는 버전. 비밀번호 변경 시 증가시켜 이미 발급된 Access Token을 무효화한다.
    // DB 기본값(DEFAULT)은 Flyway 마이그레이션(V1__baseline.sql)과 맞춘다.
    @ColumnDefault("0")
    @Column(nullable = false)
    private int tokenVersion;

    // 낙관적 락. Hibernate는 UPDATE에 모든 컬럼을 넣으므로, 동시 수정(editUser·changePassword)이 서로의 변경을 덮어쓰지 않게 막는다.
    // 충돌 시 ObjectOptimisticLockingFailureException → GlobalExceptionHandler에서 409. User를 벌크 UPDATE하면 version도 함께 올려야 한다.
    @Version
    @ColumnDefault("0")
    @Column(nullable = false)
    private Long version;

    @Builder
    public User(String email, String nickname, String password, Set<Role> roles, boolean emailVerified) {
        this.email = email;
        this.nickname = nickname;
        this.password = password;
        this.emailVerified = emailVerified;
        // 가변 Set으로 복사한다. Set.of·Collections.singleton 같은 불변 Set을 그대로 두면 changeRole()의 clear()가 실패한다
        this.roles = roles == null ? new HashSet<>() : new HashSet<>(roles);
    }

    /** 관리자만 쓸 수 있는 닉네임인지(운영자 사칭 방지) */
    public static boolean isReservedNickname(String nickname) {
        return RESERVED_NICKNAME.matcher(nickname).find();
    }

    // 닉네임은 공개 프로필이라 본인 확인 없이 바꾼다(UserService.editUser)
    public void changeNickname(String nickname) {
        this.nickname = nickname;
    }

    /**
     * 이메일은 로그인에 쓰는 계정 식별 정보라 현재 비밀번호를 확인한 뒤에만 바꾼다(auth CredentialService.changeAccount).
     * 이메일이 바뀌면(대소문자만 다른 경우 제외) 새 주소는 확인하지 않았으므로 인증을 다시 받게 한다.
     *
     * @return 이메일이 바뀌어 다시 인증해야 하면 true
     */
    public boolean changeAccount(String email) {
        boolean emailChanged = !email.equalsIgnoreCase(this.email);
        this.email = email;
        if (emailChanged) {
            this.emailVerified = false;
        }
        return emailChanged;
    }

    /** 이메일 소유를 확인했다(인증 메일·비밀번호 재설정 메일의 링크). 이미 인증했으면 그대로다 */
    public void verifyEmail() {
        this.emailVerified = true;
    }

    /** 비밀번호로 로그인할 수 있는 회원인지. 소셜 로그인으로 가입하면 비밀번호 재설정 메일로 정하기 전까지 없다 */
    public boolean hasPassword() {
        return !NO_PASSWORD.equals(password);
    }

    public void changePassword(String password) {
        this.password = password;
    }

    public void increaseTokenVersion() {
        this.tokenVersion++;
    }

    /**
     * 회원 탈퇴. 작성한 글·댓글을 남기기 위해 행은 지우지 않고, 이메일·닉네임·비밀번호를 익명화한다.
     * 이메일·닉네임은 다시 가입할 수 있도록 비우고, 토큰 버전을 올려 발급된 Access Token을 무효화한다.
     */
    public void withdraw() {
        this.email = WITHDRAWN_PREFIX + id;
        this.nickname = WITHDRAWN_PREFIX + id;
        this.password = NO_PASSWORD;
        this.deleted = true;
        this.tokenVersion++;
    }

    /**
     * 현재 역할. 회원 역할은 {USER} 또는 {ADMIN} 하나로 둔다. 수동으로 넣은 {USER, ADMIN}은 ADMIN, 빈 집합은 USER로 본다.
     */
    public Role getRole() {
        return roles.contains(Role.ADMIN) ? Role.ADMIN : Role.USER;
    }

    /** ADMIN 역할인지(탈퇴 여부와 무관). 활성 관리자는 {@code isAdmin() && !isDeleted()} */
    public boolean isAdmin() {
        return getRole() == Role.ADMIN;
    }

    /**
     * 역할을 바꾼다(역할 집합을 {role} 하나로 교체). 관리자 권한을 회수하면 토큰 버전을 올려 발급된 Access Token을 무효화한다
     * (Refresh Token 삭제는 UserAdminRevokedEvent를 받은 auth가 커밋 후 처리). 부여는 다음 요청부터 반영되므로 무효화하지 않는다.
     */
    public void changeRole(Role role) {
        Objects.requireNonNull(role, "role");
        boolean revoked = isAdmin() && role != Role.ADMIN;
        this.roles.clear();
        this.roles.add(role);
        if (revoked) {
            this.tokenVersion++;
        }
    }

}
