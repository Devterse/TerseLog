package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.chat.constants.ChatCode;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.security.ChatChannelInterceptor;
import com.devterse.terselog.api.chat.service.ChatService;
import com.devterse.terselog.api.user.exception.UserException;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * STOMP 인바운드 확인을 WebSocketConfig와 같은 순서(인증 {@link WebSocketAuthInterceptor} → 채팅 규칙 {@link ChatChannelInterceptor})로
 * 이어 실행해, 클라이언트가 받는 결과(통과·a012·ch003)를 함께 검증한다. 등록 순서 자체는 ChatMessageValidationWiringTest가 확인한다.
 */
@ExtendWith(MockitoExtension.class)
class WebSocketAuthInterceptorTest {

    static final String EXPIRES_AT = WebSocketAuthInterceptor.SESSION_TOKEN_EXPIRES_AT;

    @Mock CustomUserDetailsService customUserDetailsService;
    @Mock ChatService chatService;
    @Mock JwtUtil jwtUtil;
    @Mock MessageChannel channel;
    ChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        WebSocketAuthInterceptor auth = new WebSocketAuthInterceptor(customUserDetailsService, jwtUtil);
        ChatChannelInterceptor chat = new ChatChannelInterceptor(chatService);
        interceptor = new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                return chat.preSend(auth.preSend(message, channel), channel);
            }
        };
    }

    private CustomUserDetails details(long userId, int version) {
        return CustomUserDetails.builder().userId(userId).username("u" + userId).password("pw").tokenVersion(version)
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
    }

    /** CONNECT로 인증된 세션을 가정한 속성(tokenVersion 0, 만료는 1분 뒤) */
    private Map<String, Object> validSession(long userId) {
        Map<String, Object> attrs = new HashMap<>();
        attrs.put(AuthConstants.USER_ID, userId);
        attrs.put(AuthConstants.TOKEN_VERSION, 0);
        attrs.put(EXPIRES_AT, Instant.now().plusSeconds(60).toEpochMilli());
        return attrs;
    }

    private Message<byte[]> build(StompCommand command, String destination, Map<String, Object> attrs, Long principalUserId) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setLeaveMutable(true);
        if (destination != null) accessor.setDestination(destination);
        if (attrs != null) accessor.setSessionAttributes(attrs);
        if (principalUserId != null) {
            CustomUserDetails d = details(principalUserId, 0);
            accessor.setUser(new UsernamePasswordAuthenticationToken(d, null, d.getAuthorities()));
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    /** 인증된 세션(유효한 session 속성 + Principal)의 메시지. 회원의 현재 tokenVersion은 0이다 */
    private Message<byte[]> message(StompCommand command, String destination, Long userId) {
        if (userId == null) {
            return build(command, destination, new HashMap<>(), null);
        }
        lenient().when(customUserDetailsService.loadUserById(userId)).thenReturn(details(userId, 0));
        return build(command, destination, validSession(userId), userId);
    }

    private static void assertChatDenied(Throwable e) {
        assertThat(e).isInstanceOfSatisfying(ChatException.class,
                ex -> assertThat(ex.getCodeData()).isEqualTo(ChatCode.CHAT_ACCESS_DENIED));
    }

    private static void assertUnauthorized(Throwable e) {
        assertThat(e).isInstanceOfSatisfying(AuthException.class, ex -> {
            assertThat(ex.getCodeData()).isEqualTo(SecurityCode.UNAUTHORIZED_ACCESS);
            assertThat(ex.getCodeData().getCode()).isEqualTo("a012");
            assertThat(ex.getCodeData().getHttpStatus().value()).isEqualTo(401);
        });
    }

    // ---------------------------------------------------------------- SUBSCRIBE

    @ParameterizedTest
    @CsvSource({"SUBSCRIBE,/sub/chat/room/5", "SUBSCRIBE,/user/queue/errors", "SEND,/pub/chat/message"})
    @DisplayName("CONNECT로 인증되지 않은 세션에 Principal만 있으면(핸드셰이크 사용자 등) 믿지 않고 ch003으로 거부한다")
    void principalWithoutConnect_denied(StompCommand command, String destination) {
        // given: 세션 속성(userId)은 없고 Principal만 있다
        Message<byte[]> msg = build(command, destination, new HashMap<>(), 1L);

        // when, then
        assertThatThrownBy(() -> interceptor.preSend(msg, channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        verifyNoInteractions(chatService, customUserDetailsService);
    }

    @Test
    @DisplayName("방 멤버가 구독하면 통과한다")
    void subscribe_member() {
        when(chatService.isMember(5L, 1L)).thenReturn(true);
        Message<byte[]> msg = message(StompCommand.SUBSCRIBE, "/sub/chat/room/5", 1L);

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
    }

    @Test
    @DisplayName("비멤버가 구독하면 ChatException(ch003)이 발생한다")
    void subscribe_notMember() {
        when(chatService.isMember(5L, 1L)).thenReturn(false);

        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, "/sub/chat/room/5", 1L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
    }

    @Test
    @DisplayName("인증되지 않은 세션(userId 속성 없음)의 구독은 ch003이고 isMember는 호출되지 않는다")
    void subscribe_noSessionUser() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, "/sub/chat/room/5", null), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @Test
    @DisplayName("패턴 경로 구독은 ChatException이 발생하고 isMember는 호출되지 않는다")
    void subscribe_pattern() {
        for (String dest : List.of("/sub/**", "/sub/chat/room/*", "/sub/chat/room/abc")) {
            assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, dest, 1L), channel))
                    .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        }
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, null, 1L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @Test
    @DisplayName("인증 사용자가 /user/queue/errors를 구독하면 통과하고 멤버 확인은 하지 않는다")
    void subscribe_errorQueue_authenticated() {
        Message<byte[]> msg = message(StompCommand.SUBSCRIBE, "/user/queue/errors", 1L);

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("세션 사용자가 없으면 /user/queue/errors 구독은 ChatException(ch003)이 발생한다")
    void subscribe_errorQueue_noUser() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, "/user/queue/errors", null), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/user/user2/queue/errors", "/user/queue/errors/", "/queue/errors", "/queue/errors-user123",
            "/user/queue/*", "/user/queue/errors2", "/user/**", "/user/queue"})
    @DisplayName("오류 큐와 정확히 일치하지 않는 user/queue 계열 구독은 ChatException이 발생한다")
    void subscribe_errorQueueLookalike_denied(String dest) {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SUBSCRIBE, dest, 1L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    // ---------------------------------------------------------------- SEND

    @ParameterizedTest
    @ValueSource(strings = {"/user/queue/errors", "/queue/errors"})
    @DisplayName("오류 큐로 SEND하면 ChatException(ch003)이 발생한다")
    void send_errorQueue_denied(String dest) {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, dest, 1L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
    }

    @Test
    @DisplayName("SEND가 /pub/ 애플리케이션 경로면 통과한다")
    void send_appDestination_passes() {
        Message<byte[]> msg = message(StompCommand.SEND, "/pub/chat/message", 1L);

        assertThatCode(() -> assertThat(interceptor.preSend(msg, channel)).isSameAs(msg)).doesNotThrowAnyException();
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("SEND가 브로커 경로(/sub/...)면 ChatException(ch003)이 발생한다")
    void send_brokerDestination_denied() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, "/sub/chat/room/5", 1L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("SEND destination이 null이거나 /pubX/ 처럼 prefix만 비슷하면 ChatException이 발생한다")
    void send_badDestination_denied() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, null, 1L), channel))
                .isInstanceOf(ChatException.class);
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, "/pubX/chat", 1L), channel))
                .isInstanceOf(ChatException.class);
    }

    @Test
    @DisplayName("인증되지 않은 세션(userId 속성 없음)의 SEND는 ch003이다")
    void send_noSessionUser_denied() {
        assertThatThrownBy(() -> interceptor.preSend(message(StompCommand.SEND, "/pub/chat/message", null), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
    }

    // ---------------------------------------------------------------- 명령 화이트리스트

    @ParameterizedTest
    @EnumSource(value = StompCommand.class, names = {"MESSAGE", "CONNECTED", "RECEIPT", "ERROR"})
    @DisplayName("서버 전용 명령은 ChatException(ch003)이 발생하고 서비스·JWT 검증은 호출되지 않는다")
    void serverOnlyCommand_denied(StompCommand command) {
        Message<byte[]> msg = message(command, "/sub/chat/room/1", 1L);

        assertThatThrownBy(() -> interceptor.preSend(msg, channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
        verifyNoInteractions(chatService, jwtUtil);
        verify(customUserDetailsService, never()).loadUserById(anyLong());
    }

    @Test
    @DisplayName("heartbeat 메시지는 예외 없이 그대로 반환된다")
    void heartbeat_passes() {
        StompHeaderAccessor accessor = StompHeaderAccessor.createForHeartbeat();
        accessor.setLeaveMutable(true);
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThat(interceptor.preSend(msg, channel)).isSameAs(msg);
        verifyNoInteractions(chatService, customUserDetailsService, jwtUtil);
    }

    @Test
    @DisplayName("STOMP 헤더가 없는 메시지는 ChatException(ch003)이 발생한다")
    void noStompAccessor_denied() {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create();
        accessor.setDestination("/pub/chat/message");
        Message<byte[]> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(msg, channel))
                .satisfies(WebSocketAuthInterceptorTest::assertChatDenied);
    }

    @ParameterizedTest
    @EnumSource(value = StompCommand.class, names = {"UNSUBSCRIBE", "DISCONNECT", "ACK", "NACK"})
    @DisplayName("UNSUBSCRIBE, DISCONNECT, ACK, NACK는 세션이 없어도, 토큰이 만료돼도 통과한다")
    void allowedCommands_pass(StompCommand command) {
        Map<String, Object> expired = validSession(1L);
        expired.put(EXPIRES_AT, Instant.now().minusSeconds(60).toEpochMilli());
        Message<byte[]> noSession = message(command, null, null);
        Message<byte[]> expiredSession = build(command, null, expired, 1L);

        assertThat(interceptor.preSend(noSession, channel)).isSameAs(noSession);
        assertThat(interceptor.preSend(expiredSession, channel)).isSameAs(expiredSession);
        verifyNoInteractions(chatService, jwtUtil, customUserDetailsService);
    }

    // ---------------------------------------------------------------- CONNECT

    private Message<byte[]> connect(StompCommand command, String authorization, Map<String, Object> attrs) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setLeaveMutable(true);
        if (authorization != null) accessor.addNativeHeader(AuthConstants.AUTHORIZATION_HEADER, authorization);
        if (attrs != null) accessor.setSessionAttributes(attrs);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @ParameterizedTest
    @EnumSource(value = StompCommand.class, names = {"CONNECT", "STOMP"})
    @DisplayName("CONNECT/STOMP는 Bearer 토큰을 검증해 세션 속성 3개(userId·tokenVersion·exp)와 Principal을 설정한다")
    void connect_success(StompCommand command) {
        Instant exp = Instant.now().plusSeconds(300).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        JwtUtil.AccessTokenClaims claims = new JwtUtil.AccessTokenClaims(7L, 2);
        CustomUserDetails details = details(7L, 2);
        when(jwtUtil.parseAccessTokenWithExpiry("tok")).thenReturn(new JwtUtil.ExpiringAccessToken(claims, exp));
        when(customUserDetailsService.loadUserByAccessToken(claims)).thenReturn(details);
        Map<String, Object> attrs = new HashMap<>();
        Message<byte[]> msg = connect(command, "Bearer tok", attrs);

        Message<?> result = interceptor.preSend(msg, channel);

        assertThat(result).isSameAs(msg);
        assertThat(attrs).containsEntry(AuthConstants.USER_ID, 7L)
                .containsEntry(AuthConstants.TOKEN_VERSION, 2)
                .containsEntry(EXPIRES_AT, exp.toEpochMilli());
        StompHeaderAccessor accessor = org.springframework.messaging.support.MessageHeaderAccessor
                .getAccessor(msg, StompHeaderAccessor.class);
        assertThat(accessor.getUser()).isInstanceOf(Authentication.class);
        assertThat(((Authentication) accessor.getUser()).getPrincipal()).isSameAs(details);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer ", "Bearer    ", "Basic abc", "bearer tok", "tok"})
    @DisplayName("Authorization 헤더가 Bearer 형식이 아니면 a012이고 JWT 검증을 하지 않는다")
    void connect_notBearer(String header) {
        Map<String, Object> attrs = new HashMap<>();

        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, header, attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verifyNoInteractions(jwtUtil, customUserDetailsService);
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("Authorization 헤더가 없으면 a012이다")
    void connect_noHeader() {
        Map<String, Object> attrs = new HashMap<>();

        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, null, attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verifyNoInteractions(jwtUtil, customUserDetailsService);
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("세션 속성 맵이 없는 CONNECT는 a012이다")
    void connect_noSessionAttributes() {
        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, "Bearer tok", null), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("JwtException(서명 불일치·만료·형식 오류)이면 a012이고 세션 속성을 남기지 않는다")
    void connect_jwtException() {
        when(jwtUtil.parseAccessTokenWithExpiry("bad")).thenThrow(new JwtException("x"));
        when(jwtUtil.parseAccessTokenWithExpiry("old")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        Map<String, Object> attrs = new HashMap<>();

        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, "Bearer bad", attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, "Bearer old", attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("탈퇴·없는 회원(UserException)이면 a012이다")
    void connect_withdrawnUser() {
        JwtUtil.AccessTokenClaims claims = new JwtUtil.AccessTokenClaims(7L, 0);
        when(jwtUtil.parseAccessTokenWithExpiry("tok"))
                .thenReturn(new JwtUtil.ExpiringAccessToken(claims, Instant.now().plusSeconds(60)));
        when(customUserDetailsService.loadUserByAccessToken(claims)).thenThrow(UserException.notFound());
        Map<String, Object> attrs = new HashMap<>();

        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, "Bearer tok", attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("토큰 버전이 현재 회원과 다르면(BadCredentialsException) a012이다")
    void connect_versionMismatch() {
        JwtUtil.AccessTokenClaims claims = new JwtUtil.AccessTokenClaims(7L, 0);
        when(jwtUtil.parseAccessTokenWithExpiry("tok"))
                .thenReturn(new JwtUtil.ExpiringAccessToken(claims, Instant.now().plusSeconds(60)));
        when(customUserDetailsService.loadUserByAccessToken(claims)).thenThrow(new BadCredentialsException("v"));
        Map<String, Object> attrs = new HashMap<>();

        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, "Bearer tok", attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("이미 인증된 세션의 재CONNECT는 유효한 토큰이어도 a012로 거부하고 기존 세션 속성을 바꾸지 않는다")
    void connect_again_denied() {
        Map<String, Object> attrs = validSession(1L);

        assertThatThrownBy(() -> interceptor.preSend(connect(StompCommand.CONNECT, "Bearer other", attrs), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verifyNoInteractions(jwtUtil, customUserDetailsService);
        assertThat(attrs).containsEntry(AuthConstants.USER_ID, 1L);
    }

    // ---------------------------------------------------------------- SUBSCRIBE·SEND 세션 재검증

    @ParameterizedTest
    @CsvSource({"SUBSCRIBE,/sub/chat/room/5", "SEND,/pub/chat/message"})
    @DisplayName("CONNECT 토큰이 만료됐으면 SUBSCRIBE·SEND는 a012이고 회원 조회·멤버 확인을 하지 않는다")
    void expiredToken_denied(StompCommand command, String destination) {
        Map<String, Object> attrs = validSession(7L);
        attrs.put(EXPIRES_AT, Instant.now().minusMillis(1).toEpochMilli());

        assertThatThrownBy(() -> interceptor.preSend(build(command, destination, attrs, 7L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verify(customUserDetailsService, never()).loadUserById(anyLong());
        verifyNoInteractions(chatService);
    }

    @ParameterizedTest
    @CsvSource({"SUBSCRIBE,/sub/chat/room/5", "SEND,/pub/chat/message"})
    @DisplayName("세션에 만료 시각 속성이 없으면 a012이다")
    void expiryMissing_denied(StompCommand command, String destination) {
        Map<String, Object> attrs = validSession(7L);
        attrs.remove(EXPIRES_AT);

        assertThatThrownBy(() -> interceptor.preSend(build(command, destination, attrs, 7L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
    }

    @ParameterizedTest
    @CsvSource({"SUBSCRIBE,/sub/chat/room/5", "SEND,/pub/chat/message"})
    @DisplayName("세션 tokenVersion이 회원의 현재 값과 다르면 SUBSCRIBE·SEND는 a012이다")
    void tokenVersionMismatch_denied(StompCommand command, String destination) {
        when(customUserDetailsService.loadUserById(7L)).thenReturn(details(7L, 2));

        assertThatThrownBy(() -> interceptor.preSend(build(command, destination, validSession(7L), 7L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }

    @ParameterizedTest
    @CsvSource({"SUBSCRIBE,/sub/chat/room/5", "SEND,/pub/chat/message"})
    @DisplayName("세션에 tokenVersion 속성이 없으면 a012이다")
    void tokenVersionMissing_denied(StompCommand command, String destination) {
        Map<String, Object> attrs = validSession(7L);
        attrs.remove(AuthConstants.TOKEN_VERSION);
        when(customUserDetailsService.loadUserById(7L)).thenReturn(details(7L, 0));

        assertThatThrownBy(() -> interceptor.preSend(build(command, destination, attrs, 7L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
    }

    @Test
    @DisplayName("세션 회원이 탈퇴했으면(loadUserById가 UserException) SUBSCRIBE는 a012로 거부된다")
    void withdrawnAfterConnect_denied() {
        when(customUserDetailsService.loadUserById(7L)).thenThrow(UserException.notFound());

        assertThatThrownBy(() -> interceptor.preSend(build(StompCommand.SUBSCRIBE, "/sub/chat/room/5", validSession(7L), 7L), channel))
                .satisfies(WebSocketAuthInterceptorTest::assertUnauthorized);
        verify(chatService, never()).isMember(anyLong(), anyLong());
    }
}
