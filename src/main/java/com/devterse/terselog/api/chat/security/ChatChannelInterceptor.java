package com.devterse.terselog.api.chat.security;

import com.devterse.terselog.api.common.security.CustomUserDetails;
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
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.EnumSet;
import java.util.Set;

/**
 * 채팅 STOMP 인바운드 메시지의 채팅 규칙(명령·목적지·방 멤버)을 확인한다. 거부는 모두 ch003이다(재연결하지 않음).
 * 인증(CONNECT 토큰 검증, SUBSCRIBE·SEND마다 만료·tokenVersion 재확인)은 auth의 {@code WebSocketAuthInterceptor}가
 * 이 인터셉터보다 먼저 한다(WebSocketConfig 등록 순서). 여기서는 그 인증이 설정한 세션 사용자(Principal)만 쓴다
 * (CLAUDE.md 패키지 구조 규칙: 인프라는 인증만, 도메인 규칙은 그 도메인 컴포넌트에 둔다).
 * <ul>
 *   <li>명령: 클라이언트용 명령({@link #ALLOWED_CLIENT_COMMANDS})만 허용한다. MESSAGE·CONNECTED·RECEIPT·ERROR 같은 서버 전용
 *       명령은 거부한다. Spring은 클라이언트가 보낸 서버 전용 명령을 막지 않는다. MESSAGE 프레임은 SEND와 같은
 *       {@link SimpMessageType#MESSAGE}로 브로커에 전달되기 때문이다. heartbeat({@link SimpMessageType#HEARTBEAT}, 명령 없음)는 통과시킨다.</li>
 *   <li>SUBSCRIBE: 채팅방 구독 경로는 그 방의 활성 멤버만, 오류 큐({@link ChatChannelType#USER_ERROR_DESTINATION})는 인증된 사용자만 허용한다.</li>
 *   <li>MESSAGE 타입(SEND): 애플리케이션 경로(/pub)만 허용한다. 브로커 경로(/sub)로 직접 보내면 멤버 확인과 저장을 건너뛰기 때문이다.
 *       세션 사용자가 없으면(CONNECT 인증 전) 거부한다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatChannelInterceptor implements ChannelInterceptor {

    /** 클라이언트가 보낼 수 있는 STOMP 명령(STOMP 1.2 클라이언트 프레임) */
    private static final Set<StompCommand> ALLOWED_CLIENT_COMMANDS = EnumSet.of(
            StompCommand.CONNECT, StompCommand.STOMP, StompCommand.SUBSCRIBE, StompCommand.UNSUBSCRIBE,
            StompCommand.SEND, StompCommand.DISCONNECT, StompCommand.ACK, StompCommand.NACK);

    private final ChatService chatService;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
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
        Long userId = getUserId(accessor.getUser());
        if (command == null || !ALLOWED_CLIENT_COMMANDS.contains(command)) {
            log.warn("허용되지 않은 STOMP 명령 거부: command={}, userId={}", command, userId);
            throw ChatException.accessDenied();
        }

        if (SimpMessageType.SUBSCRIBE.equals(messageType)) {
            validateSubscription(accessor.getDestination(), userId);
        }
        if (SimpMessageType.MESSAGE.equals(messageType)) {
            validateSend(accessor.getDestination(), userId);
        }
        return message;
    }

    /**
     * 다음 두 구독만 허용하고 나머지는 모두 거부한다. SimpleBroker는 패턴 구독(/sub/** 등)을 지원하므로 정확히 일치하는 경로만 허용한다.
     * <ul>
     *   <li>정확한 채팅방 경로(/sub/chat/room/{id}): 그 방의 활성 멤버만</li>
     *   <li>정확히 /user/queue/errors: 인증된 사용자. UserDestinationMessageHandler가 구독 세션 ID로 /queue/errors-user{sessionId}로
     *       바꾸므로 자기 세션의 큐만 받는다. /user/{다른사람}/queue/errors나 /queue/... 직접 구독은 거부한다.</li>
     * </ul>
     */
    private void validateSubscription(String destination, Long userId) {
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
     * 브로커 경로(/sub/...)로 보내면 SimpleBroker가 구독자에게 바로 전달하므로 거부한다. 명령 화이트리스트와 함께 이중으로 막는다.
     */
    private void validateSend(String destination, Long userId) {
        if (destination == null || !destination.startsWith(ChatChannelType.APP_DESTINATION_PREFIX + "/")) {
            log.warn("메시지 전송 거부: userId={}, destination={}", userId, destination);
            throw ChatException.accessDenied();
        }
        if (userId == null) {
            log.warn("인증되지 않은 세션의 STOMP 메시지 거부: destination={}", destination);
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
