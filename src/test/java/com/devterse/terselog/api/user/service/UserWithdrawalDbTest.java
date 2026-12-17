package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.repository.RefreshTokenRepository;
import com.devterse.terselog.support.TestAuth;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.chat.entity.ChatMember;
import com.devterse.terselog.api.chat.entity.ChatRoom;
import com.devterse.terselog.api.chat.service.ChatMemberWithdrawalListener;
import com.devterse.terselog.api.config.JpaAuditingConfig;
import com.devterse.terselog.api.config.QueryDslConfig;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.exception.UserException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * 회원 탈퇴(익명화)를 실제 JPA·DB 제약으로 확인한다.
 * 로컬 MariaDB(test DB)가 필요하다. @DataJpaTest 기본 트랜잭션으로 테스트 후 롤백된다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, JpaAuditingConfig.class, UserServiceImpl.class, CustomUserDetailsService.class,
        ChatMemberWithdrawalListener.class})
class UserWithdrawalDbTest {

    @Autowired EntityManager em;
    @Autowired UserService userService;
    @Autowired CustomUserDetailsService customUserDetailsService;
    @MockitoBean PasswordEncoder passwordEncoder;
    @MockitoBean UserJoinRateLimiter joinRateLimiter;
    @MockitoBean RefreshTokenRepository refreshTokenRepository;
    @MockitoBean com.devterse.terselog.api.auth.service.SessionRevocationService sessionRevocationService;

    String suffix;
    User user;
    Post post;
    ChatMember member;

    @BeforeEach
    void setUp() {
        suffix = UUID.randomUUID().toString().substring(0, 8);
        user = em.merge(User.builder().username("w" + suffix).email(suffix + "@t.com").nickname("n" + suffix)
                .password("enc").roles(Set.of(Role.USER)).build());
        Board board = Board.builder().name("b").description("d").build();
        em.persist(board);
        post = Post.builder().title("t").content("c").board(board).user(user).build();
        em.persist(post);
        ChatRoom room = ChatRoom.builder().name("room").build();
        em.persist(room);
        member = ChatMember.builder().chatRoom(room).user(user).build();
        em.persist(member);
        em.flush();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("글이 있어도 탈퇴되고, 회원 행은 익명화되며 글은 남아 작성자가 \"탈퇴한 회원\"으로 보인다")
    void withdraw_keepsPostsAndAnonymizes() {
        // when
        TestAuth.login(user.getId(), Role.USER);
        userService.deleteUser(user.getId());
        em.flush();
        em.clear();

        // then
        User withdrawn = em.find(User.class, user.getId());
        assertThat(withdrawn.isDeleted()).isTrue();
        assertThat(withdrawn.getUsername()).isEqualTo("deleted-" + user.getId());
        assertThat(withdrawn.getEmail()).doesNotContain(suffix);
        assertThat(withdrawn.getNickname()).doesNotContain(suffix);

        Post kept = em.find(Post.class, post.getId());
        assertThat(kept).isNotNull();
        assertThat(PostResponse.of(kept).getUser().getNickname()).isEqualTo(User.WITHDRAWN_DISPLAY_NAME);
    }

    @Test
    @DisplayName("탈퇴하면 참여 중인 채팅방에서 나가고 나간 시각이 기록된다")
    void withdraw_leavesChatRooms() {
        // when
        TestAuth.login(user.getId(), Role.USER);
        userService.deleteUser(user.getId());
        em.clear();

        // then
        ChatMember left = em.find(ChatMember.class, member.getId());
        assertThat(left.getIsActive()).isFalse();
        assertThat(left.getLeftAt()).isNotNull();
    }

    @Test
    @DisplayName("탈퇴 이벤트가 auth 리스너에 같은 트랜잭션 안에서 전달된다(커밋 후 Refresh Token 일괄 삭제 등록)")
    void withdraw_notifiesSessionRevocation() {
        // when
        TestAuth.login(user.getId(), Role.USER);
        userService.deleteUser(user.getId());

        // then
        org.mockito.Mockito.verify(sessionRevocationService).onUserWithdrawn(new UserWithdrawnEvent(user.getId()));
    }

    @Test
    @DisplayName("탈퇴한 회원은 로그인·토큰 인증 조회에서 없는 회원이 되고, 회원 조회·수정 대상에서도 빠진다")
    void withdrawnUser_isNotFound() {
        // given
        TestAuth.login(user.getId(), Role.USER);
        userService.deleteUser(user.getId());
        em.flush();
        em.clear();
        TestAuth.login(99L, Role.ADMIN);

        // when, then
        assertThatThrownBy(() -> customUserDetailsService.loadUserById(user.getId())).isInstanceOf(UserException.class);
        assertThatThrownBy(() -> customUserDetailsService.loadUserByUsername("deleted-" + user.getId())).isInstanceOf(UserException.class);
        assertThatThrownBy(() -> userService.getUserById(user.getId())).isInstanceOf(UserException.class);
        assertThat(userService.getAllUsers(PageRequest.of(0, 10000)).getContent()).noneMatch(u -> u.getId().equals(user.getId()));
    }

    @Test
    @DisplayName("탈퇴한 회원의 아이디·이메일·닉네임으로 다시 가입할 수 있다(유니크 제약 충돌 없음)")
    void rejoin_withSameIdentity() {
        // given
        String username = user.getUsername();
        String email = user.getEmail();
        String nickname = user.getNickname();
        TestAuth.login(user.getId(), Role.USER);
        userService.deleteUser(user.getId());
        em.flush();
        given(passwordEncoder.encode("password1")).willReturn("enc");

        // when
        Long joinedId = userService.join(UserJoin.builder().username(username).email(email).nickname(nickname).password("password1").build(), "203.0.113.1");
        em.flush();

        // then
        assertThat(joinedId).isNotEqualTo(user.getId());
        assertThat(em.find(User.class, joinedId).getNickname()).isEqualTo(nickname);
    }
}
