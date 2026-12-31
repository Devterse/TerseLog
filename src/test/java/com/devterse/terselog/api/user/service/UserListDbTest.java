package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 회원 목록 페이징. 테스트 전용 MariaDB 필요, 롤백된다. 기존 데이터가 있어도 증감·상대 순서로 검증한다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, UserService.class, CustomUserDetailsService.class})
class UserListDbTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean UserJoinRateLimiter joinRateLimiter;
    @Autowired EntityManager em;
    @Autowired UserService userService;
    @MockitoBean PasswordEncoder passwordEncoder;
    @MockitoBean RefreshTokenRepository refreshTokenRepository;

    private User newUser() {
        String s = UUID.randomUUID().toString().substring(0, 8);
        User u = em.merge(User.builder().email(s + "@t.com").nickname("n" + s).password("enc").roles(Set.of(Role.USER)).build());
        em.flush();
        return u;
    }

    @Test
    @DisplayName("회원 목록은 id 오름차순이고 page/size와 totalElements가 맞으며 탈퇴 회원은 제외된다")
    void paging_order_excludesWithdrawn() {
        long before = userService.getAllUsers(PageRequest.of(0, 1)).getTotalElements();
        User a = newUser();
        User b = newUser();
        User c = newUser();
        em.find(User.class, b.getId()).withdraw();
        em.flush();
        em.clear();

        Page<UserResponse> first = userService.getAllUsers(PageRequest.of(0, 1));
        assertThat(first.getTotalElements()).isEqualTo(before + 2);   // a, c만 추가
        assertThat(first.getContent()).hasSize(1);

        List<Long> ids = userService.getAllUsers(PageRequest.of(0, (int) first.getTotalElements())).getContent()
                .stream().map(UserResponse::getId).toList();
        assertThat(ids).doesNotContain(b.getId()).containsSubsequence(a.getId(), c.getId()).isSorted();

        // 2페이지(size 1)는 id 순으로 다음 회원
        assertThat(userService.getAllUsers(PageRequest.of(1, 1)).getContent().get(0).getId()).isEqualTo(ids.get(1));
    }

    @Test
    @DisplayName("page가 아주 커도 오류 없이 빈 목록이다")
    void hugePage_isEmpty() {
        assertThat(userService.getAllUsers(new PagingDto(Integer.MAX_VALUE, 100).toPageable()).getContent()).isEmpty();
    }

    @Test
    @DisplayName("size는 PagingDto에서 최대 100으로 제한된다")
    void sizeCap() {
        assertThat(PagingDto.builder().page(1).size(1000).build().toPageable().getPageSize()).isEqualTo(100);
        assertThat(userService.getAllUsers(PagingDto.builder().size(1000).build().toPageable()).getContent().size()).isLessThanOrEqualTo(100);
    }
}
