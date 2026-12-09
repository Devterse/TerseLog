package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.chat.constants.ChatChannelType;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.service.ChatService;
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
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 클라이언트 인바운드 STOMP 메시지의 인증과 권한을 확인한다.
 * <ul>
 *   <li>명령: 클라이언트용 명령({@link #ALLOWED_CLIENT_COMMANDS})만 허용한다. MESSAGE·CONNECTED·RECEIPT·ERROR 같은 서버 전용
 *       명령은 거부한다. Spring은 클라이언트가 보낸 서버 전용 명령을 막지 않는다. MESSAGE 프레임은 SEND와 같은
 *       {@link SimpMessageType#MESSAGE}로 브로커에 전달되기 때문이다. heartbeat({@link SimpMessageType#HEARTBEAT}, 명령 없음)는 통과시킨다.</li>
 *   <li>CONNECT/STOMP: 핸드셰이크에서 검증된 userId로 세션 사용자(Principal)를 설정한다. 이후 같은 세션의 모든 메시지는 이 Principal을 사용한다.</li>
 *   <li>SUBSCRIBE: 채팅방 구독 경로는 그 방의 활성 멤버만, 오류 큐({@link ChatChannelType#USER_ERROR_DESTINATION})는 인증된 사용자만 허용한다.</li>
 *   <li>MESSAGE 타입(SEND): 애플리케이션 경로(/pub)만 허용한다. 브로커 경로(/sub)로 직접 보내면 멤버 확인과 저장을 건너뛰기 때문이다.</li>
 *   <li>CONNECT·SUBSCRIBE·SEND마다 회원의 현재 tokenVersion을 핸드셰이크 때 저장한 값과 비교해, 비밀번호 변경 등으로
 *       무효화된 세션을 거부한다. 한계: 이미 구독 중인 채팅방의 메시지 수신은 막지 못한다(서버가 세션을 끊지 않음).</li>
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

    private final CustomUserDetailsService customUserDetailsService;
    private final ChatService chatService;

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
            CustomUserDetails userDetails = loadVerifiedSessionUser(accessor);
            if (userDetails != null) {
                accessor.setUser(new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities()));
            }
        }

        if (SimpMessageType.SUBSCRIBE.equals(messageType)) {
            loadVerifiedSessionUser(accessor);
            validateSubscription(accessor);
        }

        if (SimpMessageType.MESSAGE.equals(messageType)) {
            validateSendDestination(accessor);
            loadVerifiedSessionUser(accessor);
        }
        return message;
    }

    /**
     * 핸드셰이크에서 저장한 세션 userId로 회원을 조회하고, 현재 tokenVersion이 세션에 저장한 값과 다르면 거부한다.
     * 세션에 userId가 없으면 null을 반환한다(이후 권한 확인에서 미인증으로 처리).
     */
    private CustomUserDetails loadVerifiedSessionUser(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || !(sessionAttributes.get(AuthConstants.USER_ID) instanceof Long userId)) {
            return null;
        }
        CustomUserDetails userDetails = customUserDetailsService.loadUserById(userId);
        if (!Integer.valueOf(userDetails.getTokenVersion()).equals(sessionAttributes.get(AuthConstants.TOKEN_VERSION))) {
            log.warn("토큰 버전 불일치로 STOMP 메시지 거부: userId={}", userId);
            throw ChatException.accessDenied();
        }
        return userDetails;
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
