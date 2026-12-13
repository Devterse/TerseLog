package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.chat.constants.ChatChannelType;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.service.ChatService;
import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.user.exception.UserException;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 클라이언트 인바운드 STOMP 메시지의 인증과 권한을 확인한다.
 * <ul>
 *   <li>명령: 클라이언트용 명령({@link #ALLOWED_CLIENT_COMMANDS})만 허용한다. MESSAGE·CONNECTED·RECEIPT·ERROR 같은 서버 전용
 *       명령은 거부한다. Spring은 클라이언트가 보낸 서버 전용 명령을 막지 않는다. MESSAGE 프레임은 SEND와 같은
 *       {@link SimpMessageType#MESSAGE}로 브로커에 전달되기 때문이다. heartbeat({@link SimpMessageType#HEARTBEAT}, 명령 없음)는 통과시킨다.</li>
 *   <li>CONNECT/STOMP: 프레임의 {@code Authorization: Bearer} 헤더(stompjs {@code connectHeaders})로 Access Token을 검증하고,
 *       userId·tokenVersion·만료 시각을 세션 속성에, 세션 사용자(Principal)를 설정한다. 이후 같은 세션의 모든 메시지는 이 Principal을 사용한다.
 *       토큰이 없거나 유효하지 않으면, 또는 이미 인증된 세션의 CONNECT이면 거부한다(ERROR 프레임 후 연결 종료).
 *       핸드셰이크는 토큰 없이 허용한다(브라우저는 핸드셰이크에 헤더를 못 붙이고, 쿼리 토큰은 프록시 접근 로그에 남는다).</li>
 *   <li>SUBSCRIBE: 채팅방 구독 경로는 그 방의 활성 멤버만, 오류 큐({@link ChatChannelType#USER_ERROR_DESTINATION})는 인증된 사용자만 허용한다.</li>
 *   <li>MESSAGE 타입(SEND): 애플리케이션 경로(/pub)만 허용한다. 브로커 경로(/sub)로 직접 보내면 멤버 확인과 저장을 건너뛰기 때문이다.</li>
 *   <li>SUBSCRIBE·SEND는 CONNECT로 인증된 세션만 허용하고, 그때마다 CONNECT 토큰의 만료 시각이 지났는지와 회원의 현재
 *       tokenVersion이 CONNECT 때 저장한 값과 같은지 확인해 만료·무효화된 세션을 거부한다(a012). 클라이언트는 새 토큰으로 다시 연결한다.
 *       거부 예외는 {@code StompErrorHandler}가 ERROR 프레임 message 헤더의 오류 코드로 바꾼다(a012: 토큰 갱신 후 재연결, ch003 등: 재연결하지 않음).
 *       한계: 이미 구독 중인 채팅방의 메시지 수신은 막지 못한다(서버가 세션을 끊지 않음).</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    /** 클라이언트가 보낼 수 있는 STOMP 명령(STOMP 1.2 클라이언트 프레임) */
    private static final Set<StompCommand> ALLOWED_CLIENT_COMMANDS = EnumSet.of(
            StompCommand.CONNECT, StompCommand.STOMP, StompCommand.SUBSCRIBE, StompCommand.UNSUBSCRIBE,
            StompCommand.SEND, StompCommand.DISCONNECT, StompCommand.ACK, StompCommand.NACK);

    /** CONNECT 토큰의 만료 시각(epoch millis)을 담는 STOMP 세션 속성 키. userId·tokenVersion은 {@link AuthConstants}의 키를 쓴다 */
    public static final String SESSION_TOKEN_EXPIRES_AT = "tokenExpiresAt";

    private final CustomUserDetailsService customUserDetailsService;
    private final ChatService chatService;
    private final JwtUtil jwtUtil;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        // wrap()은 복사본을 만들어 setUser가 반영되지 않으므로 getAccessor()로 원본 헤더를 수정해야 한다
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            log.warn("STOMP 헤더가 없는 인바운드 메시지 거부");
            throw ChatException.accessDenied();
        }

        SimpMessageType messageType = accessor.getMessageType();
        if (SimpMessageType.HEARTBEAT.equals(messageType)) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (command == null || !ALLOWED_CLIENT_COMMANDS.contains(command)) {
            log.warn("허용되지 않은 STOMP 명령 거부: command={}, userId={}", command, getUserId(accessor.getUser()));
            throw ChatException.accessDenied();
        }

        if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
            authenticateConnect(accessor);
        }

        if (SimpMessageType.SUBSCRIBE.equals(messageType)) {
            verifySessionUser(accessor);
            validateSubscription(accessor);
        }

        if (SimpMessageType.MESSAGE.equals(messageType)) {
            validateSendDestination(accessor);
            verifySessionUser(accessor);
        }
        return message;
    }

    /**
     * CONNECT 프레임의 Authorization 헤더로 Access Token을 검증하고(서명·만료·탈퇴·tokenVersion), 세션 속성과 Principal을 설정한다.
     * 실패하면 {@link AuthException#unauthorizedAccess()}를 던진다. 토큰 값과 실패 상세는 로그에 남기지 않는다(debug에 원인 클래스명만).
     */
    private void authenticateConnect(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null) {
            log.warn("세션 속성이 없는 STOMP CONNECT 거부");
            throw AuthException.unauthorizedAccess();
        }
        // 인증된 세션에서 다른 토큰으로 다시 CONNECT해 사용자를 바꾸면 기존 구독(이전 사용자의 방)이 남으므로 거부한다
        if (sessionAttributes.containsKey(AuthConstants.USER_ID)) {
            log.warn("이미 인증된 세션의 STOMP CONNECT 거부: userId={}", sessionAttributes.get(AuthConstants.USER_ID));
            throw AuthException.unauthorizedAccess();
        }

        String token = JwtUtil.resolveBearer(accessor.getFirstNativeHeader(AuthConstants.AUTHORIZATION_HEADER));
        if (token == null) {
            log.debug("Authorization 헤더가 없는 STOMP CONNECT 거부");
            throw AuthException.unauthorizedAccess();
        }

        CustomUserDetails userDetails;
        Instant expiresAt;
        try {
            JwtUtil.ExpiringAccessToken accessToken = jwtUtil.parseAccessTokenWithExpiry(token);
            userDetails = customUserDetailsService.loadUserByAccessToken(accessToken.claims());
            expiresAt = accessToken.expiresAt();
        } catch (JwtException | CustomException | AuthenticationException e) {
            log.debug("STOMP CONNECT JWT 인증 실패: {}", e.getClass().getSimpleName());
            throw AuthException.unauthorizedAccess();
        }

        sessionAttributes.put(AuthConstants.USER_ID, userDetails.getUserId());
        sessionAttributes.put(AuthConstants.TOKEN_VERSION, userDetails.getTokenVersion());
        sessionAttributes.put(SESSION_TOKEN_EXPIRES_AT, expiresAt.toEpochMilli());
        accessor.setUser(new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities()));
    }

    /**
     * CONNECT에서 저장한 세션 정보로 SUBSCRIBE·SEND를 다시 확인한다. 세션이 인증되지 않았으면 ch003, CONNECT 토큰이 만료됐거나
     * 회원이 탈퇴했거나 회원의 현재 tokenVersion이 저장한 값과 다르면(비밀번호 변경 등) a012로 거부한다.
     * a012는 CONNECT 때 같은 사유(만료·탈퇴·버전 불일치)의 거부 코드와 같고, 클라이언트는 토큰을 갱신해 다시 연결한다(갱신도 401이면 재로그인).
     */
    private void verifySessionUser(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || !(sessionAttributes.get(AuthConstants.USER_ID) instanceof Long userId)) {
            log.warn("인증되지 않은 세션의 STOMP 메시지 거부: command={}", accessor.getCommand());
            throw ChatException.accessDenied();
        }
        if (!(sessionAttributes.get(SESSION_TOKEN_EXPIRES_AT) instanceof Long expiresAt)
                || Instant.now().toEpochMilli() >= expiresAt) {
            log.info("토큰 만료로 STOMP 메시지 거부: userId={}", userId);
            throw AuthException.unauthorizedAccess();
        }
        CustomUserDetails userDetails;
        try {
            userDetails = customUserDetailsService.loadUserById(userId);
        } catch (UserException e) {
            log.warn("CONNECT 후 탈퇴·삭제된 회원의 STOMP 메시지 거부: userId={}", userId);
            throw AuthException.unauthorizedAccess();
        }
        if (!Integer.valueOf(userDetails.getTokenVersion()).equals(sessionAttributes.get(AuthConstants.TOKEN_VERSION))) {
            log.warn("토큰 버전 불일치로 STOMP 메시지 거부: userId={}", userId);
            throw AuthException.unauthorizedAccess();
        }
    }

    /**
     * 다음 두 구독만 허용하고 나머지는 모두 거부한다. SimpleBroker는 패턴 구독(/sub/** 등)을 지원하므로 정확히 일치하는 경로만 허용한다.
     * <ul>
     *   <li>정확한 채팅방 경로(/sub/chat/room/{id}): 그 방의 활성 멤버만</li>
     *   <li>정확히 /user/queue/errors: 인증된 사용자. UserDestinationMessageHandler가 구독 세션 ID로 /queue/errors-user{sessionId}로
     *       바꾸므로 자기 세션의 큐만 받는다. /user/{다른사람}/queue/errors나 /queue/... 직접 구독은 거부한다.</li>
     * </ul>
     */
    private void validateSubscription(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        Long userId = getUserId(accessor.getUser());

        if (userId != null && ChatChannelType.USER_ERROR_DESTINATION.equals(destination)) {
            return;
        }

        Long roomId = ChatChannelType.ROOM.extractRoomIdFromWebSocketPath(destination).orElse(null);
        if (userId == null || roomId == null || !chatService.isMember(roomId, userId)) {
            log.warn("구독 거부: userId={}, destination={}", userId, destination);
            throw ChatException.accessDenied();
        }
    }

    /**
     * {@link SimpMessageType#MESSAGE} 타입 인바운드는 명령과 관계없이 {@code @MessageMapping}을 거치는 애플리케이션 경로(/pub/...)만 허용한다.
     * 브로커 경로(/sub/...)로 보내면 SimpleBroker가 구독자에게 바로 전달하므로 거부한다.
     * 명령 화이트리스트와 함께 이중으로 막는다.
     */
    private void validateSendDestination(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith(ChatChannelType.APP_DESTINATION_PREFIX + "/")) {
            log.warn("메시지 전송 거부: userId={}, destination={}", getUserId(accessor.getUser()), destination);
            throw ChatException.accessDenied();
        }
    }

    private Long getUserId(Principal principal) {
        if (principal instanceof Authentication authentication
                && authentication.getPrincipal() instanceof CustomUserDetails userDetails) {
            return userDetails.getUserId();
        }
        return null;
    }
}
