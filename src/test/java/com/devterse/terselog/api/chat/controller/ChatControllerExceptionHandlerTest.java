package com.devterse.terselog.api.chat.controller;

import com.devterse.terselog.api.chat.constants.ChatCode;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.service.ChatService;
import com.devterse.terselog.api.common.constant.ResponseCode;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.common.dto.ValidationError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class ChatControllerExceptionHandlerTest {

    ChatController controller = new ChatController(mock(ChatService.class));

    private MethodParameter param() throws Exception {
        return new MethodParameter(ChatController.class.getMethod("sendMessage",
                com.devterse.terselog.api.chat.dto.request.ChatMessageRequest.class, java.security.Principal.class), 0);
    }

    @Test
    @DisplayName("CustomException은 그 CodeData로 실패 응답을 만든다")
    void handleCustomException() {
        ResponseDto<Void> res = controller.handleCustomException(ChatException.accessDenied());

        assertThat(res.isSuccess()).isFalse();
        assertThat(res.getCode()).isEqualTo(ChatCode.CHAT_ACCESS_DENIED.getCode());
        assertThat(res.getStatus()).isEqualTo(ChatCode.CHAT_ACCESS_DENIED.getHttpStatus().value());
        assertThat(res.getData()).isNull();
    }

    @Test
    @DisplayName("검증 실패는 VALIDATION_ERROR와 필드 오류 목록을 담는다")
    void handleValidation() throws Exception {
        BeanPropertyBindingResult br = new BeanPropertyBindingResult(new Object(), "message");
        br.addError(new FieldError("message", "content", "비어 있습니다"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                MessageBuilder.withPayload("x").build(), param(), br);

        ResponseDto<List<ValidationError>> res = controller.handleValidation(ex);

        assertThat(res.isSuccess()).isFalse();
        assertThat(res.getCode()).isEqualTo(ResponseCode.VALIDATION_ERROR.getCode());
        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getData()).hasSize(1);
    }

    @Test
    @DisplayName("bindingResult가 null이면 빈 목록으로 VALIDATION_ERROR를 응답한다")
    void handleValidation_nullBindingResult() throws Exception {
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                MessageBuilder.withPayload("x").build(), param());

        ResponseDto<List<ValidationError>> res = controller.handleValidation(ex);

        assertThat(res.isSuccess()).isFalse();
        assertThat(res.getCode()).isEqualTo(ResponseCode.VALIDATION_ERROR.getCode());
        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getData()).isEmpty();
    }

    @Test
    @DisplayName("메시지 변환 실패는 BAD_REQUEST를 응답한다")
    void handleBadRequest() {
        ResponseDto<Void> res = controller.handleBadRequest(new MessageConversionException("bad json"));

        assertThat(res.isSuccess()).isFalse();
        assertThat(res.getCode()).isEqualTo(ResponseCode.BAD_REQUEST.getCode());
        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getData()).isNull();
    }

    @Test
    @DisplayName("그 외 예외는 INTERNAL_ERROR를 응답하고 예외 메시지를 노출하지 않는다")
    void handleException_hidesDetail() {
        ResponseDto<Void> res = controller.handleException(new IllegalStateException("db password leaked"));

        assertThat(res.isSuccess()).isFalse();
        assertThat(res.getCode()).isEqualTo(ResponseCode.INTERNAL_ERROR.getCode());
        assertThat(res.getStatus()).isEqualTo(500);
        assertThat(res.toString()).doesNotContain("db password leaked");
        assertThat(res.getMessage()).doesNotContain("db password leaked");
        assertThat(res.getData()).isNull();
    }

    @Test
    @DisplayName("DB 충돌은 DATA_CONFLICT(1003, 409)를 응답하고 로그에 입력값이 담긴 원문을 남기지 않는다")
    void handleDataConflict_logsNoRawMessage(org.springframework.boot.test.system.CapturedOutput output) {
        var ex = new org.springframework.dao.DataIntegrityViolationException("Duplicate entry 'secret-input-xyz' for key 'uk_x'");

        ResponseDto<Void> res = controller.handleDataConflict(ex);

        assertThat(res.isSuccess()).isFalse();
        assertThat(res.getCode()).isEqualTo(ResponseCode.DATA_CONFLICT.getCode());
        assertThat(res.getStatus()).isEqualTo(409);
        assertThat(output.getAll()).doesNotContain("secret-input-xyz").contains("exception=");
    }
}
