package com.devterse.terselog.api.auth.repository;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.auth.entity.SocialAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SocialAccountRepository extends JpaRepository<SocialAccount, Long> {

    Optional<SocialAccount> findByProviderAndProviderUserId(OAuthProvider provider, String providerUserId);

    boolean existsByProviderAndProviderUserIdAndUserId(OAuthProvider provider, String providerUserId, Long userId);

    List<SocialAccount> findAllByUserIdOrderByIdAsc(Long userId);

    // 탈퇴와 비밀번호 재설정 때 쓴다. 회원 한 명의 연결은 몇 개뿐이라 하나씩 지워도 된다
    void deleteByUserId(Long userId);
}
