package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.jwt.JwtHandshakeInterceptor;
import com.devterse.terselog.api.auth.security.WebSocketAuthInterceptor;
import com.devterse.terselog.api.chat.constants.ChatChannelType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtHandshakeInterceptor jwtHandshakeInterceptor;
    private final WebSocketAuthInterceptor webSocketAuthInterceptor;
    // HTTP CORS(SecurityConfig)와 같은 설정값을 쓴다. 비어 있으면 같은 Origin만 허용한다
    private final String[] allowedOriginPatterns;

    public WebSocketConfig(JwtHandshakeInterceptor jwtHandshakeInterceptor,
                           WebSocketAuthInterceptor webSocketAuthInterceptor,
                           @Value("${" + SecurityConfig.CORS_ALLOWED_ORIGIN_PATTERNS_KEY + ":}") String[] allowedOriginPatterns) {
        this.jwtHandshakeInterceptor = jwtHandshakeInterceptor;
        this.webSocketAuthInterceptor = webSocketAuthInterceptor;
        this.allowedOriginPatterns = allowedOriginPatterns;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws-chat")
                .addInterceptors(jwtHandshakeInterceptor)
                .setAllowedOriginPatterns(allowedOriginPatterns)
                .withSockJS();
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(webSocketAuthInterceptor);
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
