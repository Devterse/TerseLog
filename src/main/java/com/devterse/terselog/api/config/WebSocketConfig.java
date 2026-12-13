package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.security.WebSocketAuthInterceptor;
import com.devterse.terselog.api.chat.constants.ChatChannelType;
import com.devterse.terselog.api.chat.exception.StompErrorHandler;
import com.devterse.terselog.api.chat.security.ChatChannelInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final WebSocketAuthInterceptor webSocketAuthInterceptor;
    private final ChatChannelInterceptor chatChannelInterceptor;
    private final StompErrorHandler stompErrorHandler;
    // HTTP CORS(SecurityConfig)와 같은 설정값을 쓴다. 비어 있으면 같은 Origin만 허용한다
    private final String[] allowedOriginPatterns;

    public WebSocketConfig(WebSocketAuthInterceptor webSocketAuthInterceptor,
                           ChatChannelInterceptor chatChannelInterceptor,
                           StompErrorHandler stompErrorHandler,
                           @Value("${" + SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY + ":}") String[] allowedOriginPatterns) {
        this.webSocketAuthInterceptor = webSocketAuthInterceptor;
        this.chatChannelInterceptor = chatChannelInterceptor;
        this.stompErrorHandler = stompErrorHandler;
        this.allowedOriginPatterns = allowedOriginPatterns;
    }

    /**
     * 핸드셰이크는 토큰 없이 허용하고 Origin만 검사한다. 인증은 STOMP CONNECT 프레임의 Authorization 헤더로
     * {@link WebSocketAuthInterceptor}가 한다. 브라우저는 핸드셰이크에 헤더를 못 붙이고, 쿼리(?token=)는 SockJS가
     * 모든 전송 URL에 붙여 프록시 접근 로그에 남기 때문이다.
     * 인터셉터가 거부하면 {@link StompErrorHandler}가 ERROR 프레임 message 헤더에 오류 코드를 넣는다.
     */
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws-chat")
                .setAllowedOriginPatterns(allowedOriginPatterns)
                .withSockJS();
        registry.setErrorHandler(stompErrorHandler);
    }

    /**
     * 인증 → 채팅 규칙 순서로 확인한다. 순서를 바꾸지 않는다: 채팅 인터셉터는 인증 인터셉터가 확인·설정한 세션 사용자를 믿고 쓴다
     * (인증 인터셉터는 CONNECT로 인증되지 않은 세션 사용자를 지우고, 만료·무효화된 세션을 a012로 먼저 거부한다).
     */
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(webSocketAuthInterceptor, chatChannelInterceptor);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {

        // 클라이언트 → 서버로 메시지 보낼 때 사용되는 prefix
        config.setApplicationDestinationPrefixes(ChatChannelType.APP_DESTINATION_PREFIX);

        // 서버 → 클라이언트로 메시지 전달할 때 사용하는 prefix
        config.enableSimpleBroker(ChatChannelType.BROKER_DESTINATION_PREFIX, ChatChannelType.QUEUE_BROKER_PREFIX);

        // 사용자 개인 큐(@SendToUser) prefix. /user/queue/errors 구독은 세션별 큐로 변환된다
        config.setUserDestinationPrefix(ChatChannelType.USER_DESTINATION_PREFIX);

        // Redis 기반 브로커를 사용하는 경우엔 다른 설정 필요 (단, 단일 서버에서는 SimpleBroker로 충분)

    }
}
