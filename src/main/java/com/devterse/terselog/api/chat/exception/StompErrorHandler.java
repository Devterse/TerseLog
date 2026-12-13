package com.devterse.terselog.api.chat.exception;

import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.common.exception.CustomException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;
import tools.jackson.databind.ObjectMapper;

/**
 * 인바운드 처리 중(주로 {@code WebSocketAuthInterceptor}) 던진 예외를 STOMP ERROR 프레임으로 바꾼다. ERROR를 보내면 Spring이 연결을 끊는다.
 * <ul>
 *   <li>원인이 {@link CustomException}이면 {@code message} 헤더에 오류 코드(예: {@code a012}, {@code ch003})를, 본문에 HTTP와 같은
 *       {@link ResponseDto} JSON을 넣는다.</li>
 *   <li>그 외 예외는 {@code message} 헤더에 고정 문구({@link #UNKNOWN_ERROR_MESSAGE})만 넣는다.</li>
 * </ul>
 * Spring 기본 구현은 {@code message} 헤더에 예외 메시지("Failed to send message to ExecutorSubscribableChannel[...]")를 그대로 넣어
 * 원인을 구분할 수 없고 내부 클래스명이 노출되므로 쓰지 않는다. 예외 메시지·클래스명·스택은 클라이언트에 보내지 않는다.
 * <p>
 * 클라이언트 처리 규칙: {@code a012}(인증 만료·무효)는 토큰을 갱신해 다시 연결하고(갱신이 401이면 재로그인), 그 외 코드는 다시 연결하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StompErrorHandler extends StompSubProtocolErrorHandler {

    /** CustomException이 아닌 예외의 ERROR 프레임 message 헤더 */
    public static final String UNKNOWN_ERROR_MESSAGE = "요청을 처리할 수 없습니다";

    private static final byte[] EMPTY_PAYLOAD = new byte[0];

    private final ObjectMapper objectMapper;

    @Override
    protected Message<byte[]> handleInternal(StompHeaderAccessor errorHeaderAccessor, byte[] errorPayload,
                                             Throwable cause, StompHeaderAccessor clientHeaderAccessor) {
        CustomException customException = findCustomException(cause);
        if (customException == null) {
            if (cause != null) {
                // 공격 트래픽(깨진 프레임 등)마다 ERROR 스택이 쌓이지 않게 원인 클래스명만 남긴다
                log.warn("STOMP 인바운드 처리 중 예상하지 못한 오류: {}", NestedExceptionUtils.getMostSpecificCause(cause).getClass().getSimpleName());
            }
            errorHeaderAccessor.setMessage(UNKNOWN_ERROR_MESSAGE);
            return MessageBuilder.createMessage(EMPTY_PAYLOAD, errorHeaderAccessor.getMessageHeaders());
        }

        errorHeaderAccessor.setMessage(customException.getCodeData().getCode());
        byte[] payload = EMPTY_PAYLOAD;
        try {
            payload = objectMapper.writeValueAsBytes(ResponseDto.of(customException.getCodeData()));
            errorHeaderAccessor.setContentType(MimeTypeUtils.APPLICATION_JSON);
        } catch (RuntimeException e) {
            // 직렬화에 실패해도 message 헤더의 코드는 보낸다
            log.error("STOMP ERROR 본문 직렬화 실패: {}", e.getClass().getSimpleName());
        }
        return MessageBuilder.createMessage(payload, errorHeaderAccessor.getMessageHeaders());
    }

    /** 인터셉터에서 던진 예외는 MessageDeliveryException 등으로 감싸여 오므로 원인 사슬에서 찾는다 */
    private static CustomException findCustomException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof CustomException customException) {
                return customException;
            }
            current = current.getCause();
        }
        return null;
    }
}
