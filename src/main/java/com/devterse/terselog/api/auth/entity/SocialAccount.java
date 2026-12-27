package com.devterse.terselog.api.auth.entity;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.common.entity.BaseEntity;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원에 연결된 구글·GitHub 계정. 제공자가 주는 회원 번호(바뀌지 않는 값)로 로그인한다.
 * 이메일은 저장하지 않는다(연결할 때만 쓰고, 뒤에 어느 쪽 이메일이 바뀌어도 연결은 유지된다).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_social_account",
        uniqueConstraints = @UniqueConstraint(name = "uk_social_account_provider_user", columnNames = {"provider", "provider_user_id"}))
public class SocialAccount extends BaseEntity {

    public static final int PROVIDER_USER_ID_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OAuthProvider provider;

    @Column(nullable = false, length = PROVIDER_USER_ID_MAX_LENGTH)
    private String providerUserId;

    @Builder
    public SocialAccount(User user, OAuthProvider provider, String providerUserId) {
        this.user = user;
        this.provider = provider;
        this.providerUserId = providerUserId;
    }
}
