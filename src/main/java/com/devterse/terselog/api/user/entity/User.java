package com.devterse.terselog.api.user.entity;

import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;

import java.util.HashSet;
import java.util.Set;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_user",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_nickname", columnNames = "nickname"))
public class User extends BaseEntity {

    public static final int USERNAME_MAX_LENGTH = 255;   // 컬럼 길이. 가입·수정 규칙은 USERNAME_PATTERN
    // 로그인 아이디: 영문 소문자·숫자·밑줄 4~20자. DB 정렬 규칙이 대소문자를 구분하지 않으므로 소문자만 허용해 혼동을 막는다
    public static final String USERNAME_PATTERN = "^[a-z0-9_]{4,20}$";
    // 공개 이름(작성자 표시): 한글·영문·숫자 2~20자. 로그인 아이디는 공개 응답에 내보내지 않는다
    public static final int NICKNAME_MAX_LENGTH = 20;
    public static final String NICKNAME_PATTERN = "^[가-힣a-zA-Z0-9]{2,20}$";
    // 탈퇴 회원 표시 이름과 익명화 값. 익명화 값의 '-'는 아이디·닉네임 규칙에 없어 새 가입과 겹치지 않는다
    public static final String WITHDRAWN_DISPLAY_NAME = "탈퇴한 회원";
    private static final String WITHDRAWN_PREFIX = "deleted-";
    private static final String WITHDRAWN_EMAIL_DOMAIN = "@deleted.invalid";
    public static final int EMAIL_MAX_LENGTH = 255;
    // 평문 비밀번호 정책. 길이(문자 수)는 MIN~MAX_LENGTH, 바이트 수는 bcrypt 입력 한도인 MAX_BYTES(UTF-8 기준) 이하로 제한한다.
    // bcrypt는 72바이트까지만 해시에 반영하므로 문자 수 제한만으로는 부족하다(예: 한글 1자 = 3바이트).
    // 가입·변경은 @BcryptMaxBytes 검증(400)으로, 로그인은 SecurityConfig.passwordEncoder()가 초과 입력을 불일치로 처리해 막는다.
    public static final int PASSWORD_MIN_LENGTH = 8;
    public static final int PASSWORD_MAX_LENGTH = 64;
    public static final int PASSWORD_MAX_BYTES = 72;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = USERNAME_MAX_LENGTH)
    private String username;

    @Column(nullable = false, unique = true, length = EMAIL_MAX_LENGTH)
    private String email;

    @Column(nullable = false, length = NICKNAME_MAX_LENGTH)
    private String nickname;

    @Column(nullable = false)
    private String password;

    // 탈퇴 여부. 탈퇴 회원은 행을 남기고(작성한 글·댓글 유지) 개인정보를 익명화한다
    @ColumnDefault("false")
    @Column(nullable = false)
    private boolean deleted;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    private Set<Role> roles = new HashSet<>();

    // Access Token에 담기는 버전. 비밀번호 변경 시 증가시켜 이미 발급된 Access Token을 무효화한다.
    // DB 기본값은 ddl-auto=update가 기존 행이 있는 테이블에 NOT NULL 컬럼을 추가할 수 있도록 둔다.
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
    public User(String username, String email, String nickname, String password, Set<Role> roles) {
        this.username = username;
        this.email = email;
        this.nickname = nickname;
        this.password = password;
        this.roles = roles;
    }

    //사용자 정보 수정 메서드
    public void edit(UserEdit userEdit) {
        this.username = userEdit.getUsername();
        this.email = userEdit.getEmail();
        this.nickname = userEdit.getNickname();
    }

    public void changePassword(String password) {
        this.password = password;
    }

    public void increaseTokenVersion() {
        this.tokenVersion++;
    }

    /**
     * 회원 탈퇴. 작성한 글·댓글을 남기기 위해 행은 지우지 않고, 아이디·이메일·닉네임·비밀번호를 익명화한다.
     * 아이디·이메일·닉네임은 다시 가입할 수 있도록 비우고, 토큰 버전을 올려 발급된 Access Token을 무효화한다.
     */
    public void withdraw() {
        this.username = WITHDRAWN_PREFIX + id;
        this.email = WITHDRAWN_PREFIX + id + WITHDRAWN_EMAIL_DOMAIN;
        this.nickname = WITHDRAWN_PREFIX + id;
        this.password = "";
        this.deleted = true;
        this.tokenVersion++;
    }

    /** 공개 응답에 쓰는 이름. 탈퇴 회원은 익명화된 값 대신 고정 문구로 보인다 */
    public String getDisplayName() {
        return deleted ? WITHDRAWN_DISPLAY_NAME : nickname;
    }

}
