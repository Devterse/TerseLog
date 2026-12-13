package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.common.security.CustomUserDetails;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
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
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * 클라이언트 인바운드 STOMP 메시지의 <b>인증</b>을 확인한다. 채팅 규칙(명령 화이트리스트·목적지·방 멤버)은 chat의
 * {@code ChatChannelInterceptor}가 이 인터셉터 다음에 확인한다(WebSocketConfig 등록 순서). 인증은 채팅을 모른다
 * (CLAUDE.md 패키지 구조 규칙: 인프라는 인증만, 도메인 규칙은 그 도메인 컴포넌트에 둔다).
 * <ul>
 *   <li>CONNECT/STOMP: 프레임의 {@code Authorization: Bearer} 헤더(stompjs {@code connectHeaders})로 Access Token을 검증하고,
 *       userId·tokenVersion·만료 시각을 세션 속성에, 세션 사용자(Principal)를 설정한다. 이후 같은 세션의 모든 메시지는 이 Principal을 사용한다.
 *       토큰이 없거나 유효하지 않으면, 또는 이미 인증된 세션의 CONNECT이면 거부한다(ERROR 프레임 후 연결 종료).
 *       핸드셰이크는 토큰 없이 허용한다(브라우저는 핸드셰이크에 헤더를 못 붙이고, 쿼리 토큰은 프록시 접근 로그에 남는다).</li>
 *   <li>SUBSCRIBE·SEND: CONNECT로 인증된 세션이면 그때마다 CONNECT 토큰의 만료 시각이 지났는지와 회원의 현재
 *       tokenVersion이 CONNECT 때 저장한 값과 같은지 확인해 만료·무효화된 세션을 거부한다(a012). 클라이언트는 새 토큰으로 다시 연결한다.
 *       CONNECT로 인증되지 않은 세션이면 세션 사용자를 지워(핸드셰이크 요청의 Principal 등 CONNECT가 설정하지 않은 사용자는 믿지 않는다)
 *       채팅 인터셉터가 인증되지 않은 메시지로 거부하게 한다(ch003).
 *       거부 예외는 {@code StompErrorHandler}가 ERROR 프레임 message 헤더의 오류 코드로 바꾼다(a012: 토큰 갱신 후 재연결, ch003 등: 재연결하지 않음).
 *       한계: 이미 구독 중인 채팅방의 메시지 수신은 막지 못한다(서버가 세션을 끊지 않음).</li>
 *   <li>STOMP 헤더가 없는 메시지와 heartbeat는 그대로 넘긴다(헤더 없는 메시지는 채팅 인터셉터가 거부한다).</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    /** CONNECT 토큰의 만료 시각(epoch millis)을 담는 STOMP 세션 속성 키. userId·tokenVersion은 {@link AuthConstants}의 키를 쓴다 */
    public static final String SESSION_TOKEN_EXPIRES_AT = "tokenExpiresAt";

    private final CustomUserDetailsService customUserDetailsService;
    private final JwtUtil jwtUtil;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        // wrap()은 복사본을 만들어 setUser가 반영되지 않으므로 getAccessor()로 원본 헤더를 수정해야 한다
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || SimpMessageType.HEARTBEAT.equals(accessor.getMessageType())) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
            authenticateConnect(accessor);
        }
        if (StompCommand.SUBSCRIBE.equals(command) || StompCommand.SEND.equals(command)) {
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
     * CONNECT에서 저장한 세션 정보로 SUBSCRIBE·SEND를 다시 확인한다. 세션이 인증되지 않았으면 세션 사용자를 지우고 넘긴다
     * (채팅 인터셉터가 ch003으로 거부). CONNECT 토큰이 만료됐거나
     * 회원이 탈퇴했거나 회원의 현재 tokenVersion이 저장한 값과 다르면(비밀번호 변경 등) a012로 거부한다.
     * a012는 CONNECT 때 같은 사유(만료·탈퇴·버전 불일치)의 거부 코드와 같고, 클라이언트는 토큰을 갱신해 다시 연결한다(갱신도 401이면 재로그인).
     */
    private void verifySessionUser(StompHeaderAccessor accessor) {
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes == null || !(sessionAttributes.get(AuthConstants.USER_ID) instanceof Long userId)) {
            if (accessor.getUser() != null) {
                log.warn("CONNECT로 인증되지 않은 세션 사용자 제거: command={}", accessor.getCommand());
                accessor.setUser(null);
            }
            return;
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
}
