package com.devterse.terselog.api.chat.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.chat.constants.ChatChannelType;
import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.dto.request.ChatRoomCreate;
import com.devterse.terselog.api.chat.dto.response.ChatRoomResponse;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.service.ChatService;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.common.dto.ValidationError;
import com.devterse.terselog.api.common.exception.CustomException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.security.Principal;
import java.util.List;

import static com.devterse.terselog.api.chat.constants.ChatCode.*;
import static com.devterse.terselog.api.common.constant.ResponseCode.*;

@Slf4j
@Tag(name = "채팅", description = "채팅방 (개발 중). 메시지 송수신은 STOMP라 이 문서에 없다")
@Controller
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    //TODO 개톡방 생성 / 단톡방 생성 / 채팅방 상세 조회 / 메세지 목록 조회 / 채팅방 나가기

    @PostMapping("/api/v1/rooms")
    @Operation(summary = "채팅방 생성", description = "만든 사람은 멤버로 등록된다.")
    public ResponseEntity<ResponseDto<Long>> createRoom(@Valid @RequestBody ChatRoomCreate request) {
        Long roomId = chatService.createRoom(request, SecurityUtil.getLoginUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(CHAT_ROOM_CREATED, roomId));
    }

    /**
     * 현재 사용자의 채팅방 목록을 조회합니다.
     */
    @GetMapping("/api/v1/rooms")
    @Operation(summary = "내 채팅방 목록", description = "아직 구현되지 않았다.")
    public ResponseEntity<ResponseDto<List<ChatRoomResponse>>> getChatRooms() {
        List<ChatRoomResponse> list = chatService.getChatRooms(SecurityUtil.getLoginUserId());
        return ResponseEntity.ok(ResponseDto.of(CHAT_ROOMS_RETRIEVED, list));
    }

    /**
     * WebSocket(STOMP) 메시지 전송: 클라이언트가 /pub/chat/message 로 보내면 실행된다.
     * principal은 CONNECT 시 WebSocketAuthInterceptor에서 설정한 인증 정보
     */
    @MessageMapping("/chat/message")
    public void sendMessage(@Valid @Payload ChatMessageRequest message, Principal principal) {
        if (!(principal instanceof Authentication authentication
                && authentication.getPrincipal() instanceof CustomUserDetails userDetails)) {
            throw ChatException.accessDenied();
        }
        chatService.sendMessage(message, userDetails.getUserId());
    }

    /*
     * STOMP 메시지 처리 오류를 보낸 세션에만 전달한다(/user/queue/errors 구독 필요). 응답 형식은 HTTP와 같은 ResponseDto.
     * broadcast = false: 같은 사용자의 다른 세션(다른 기기·탭)에는 보내지 않는다. 대상은 Principal 이름이 아니라 세션 ID로 정해진다.
     * 인터셉터(WebSocketAuthInterceptor)에서 던진 예외는 여기로 오지 않고 STOMP ERROR 프레임으로 전달된다.
     */

    //비즈니스 예외 (ChatException 등)
    @MessageExceptionHandler(CustomException.class)
    @SendToUser(destinations = ChatChannelType.ERROR_QUEUE, broadcast = false)
    public ResponseDto<Void> handleCustomException(CustomException ex) {
        log.warn("[{}] {}", ex.getCodeData().getCode(), ex.getMessage());
        return ResponseDto.of(ex.getCodeData());
    }

    //@Valid 검증 실패, 빈 payload
    @MessageExceptionHandler(MethodArgumentNotValidException.class)
    @SendToUser(destinations = ChatChannelType.ERROR_QUEUE, broadcast = false)
    public ResponseDto<List<ValidationError>> handleValidation(MethodArgumentNotValidException ex) {
        List<ValidationError> errors = ex.getBindingResult() == null ? List.of()
                : ex.getBindingResult().getFieldErrors().stream().map(ValidationError::of).toList();
        return ResponseDto.of(VALIDATION_ERROR, errors);
    }

    //JSON 파싱·타입 변환 실패
    @MessageExceptionHandler(MessageConversionException.class)
    @SendToUser(destinations = ChatChannelType.ERROR_QUEUE, broadcast = false)
    public ResponseDto<Void> handleBadRequest(MessageConversionException ex) {
        log.warn(ex.getMessage());
        return ResponseDto.of(BAD_REQUEST);
    }

    //DB 제약 위반, @Version 낙관적 락 실패 (HTTP GlobalExceptionHandler와 같은 의미). DB 상세는 노출하지 않는다
    @MessageExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    @SendToUser(destinations = ChatChannelType.ERROR_QUEUE, broadcast = false)
    public ResponseDto<Void> handleDataConflict(DataAccessException ex) {
        log.warn("[{}] {}", DATA_CONFLICT.getCode(), ex.getMostSpecificCause().getMessage());
        return ResponseDto.of(DATA_CONFLICT);
    }

    //그 외 예외 (상세는 노출하지 않는다)
    @MessageExceptionHandler(Exception.class)
    @SendToUser(destinations = ChatChannelType.ERROR_QUEUE, broadcast = false)
    public ResponseDto<Void> handleException(Exception ex) {
        log.error(ex.getMessage(), ex);
        return ResponseDto.of(INTERNAL_ERROR);
    }
}
