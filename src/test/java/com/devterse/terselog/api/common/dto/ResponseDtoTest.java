package com.devterse.terselog.api.common.dto;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.constant.ResponseCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseDtoTest {

    @org.junit.jupiter.api.AfterEach
    void clearMdc() {
        org.slf4j.MDC.clear();
    }

    @Test
    @DisplayName("MDC에 traceId가 있으면 응답의 traceId가 그 값이다")
    void traceId_fromMdc() {
        org.slf4j.MDC.put("traceId", "t-1");

        assertThat(ResponseDto.of(OK).getTraceId()).isEqualTo("t-1");
    }

    @Test
    @DisplayName("MDC에 traceId가 없으면(필터를 거치지 않은 경로) null이다")
    void traceId_nullWithoutMdc() {
        assertThat(ResponseDto.of(OK).getTraceId()).isNull();
    }

    private static final CodeData OK = code("t200", HttpStatus.OK);
    private static final CodeData CREATED = code("t201", HttpStatus.CREATED);

    private static CodeData code(String code, HttpStatus status) {
        return new CodeData() {
            public String getCode() { return code; }
            public HttpStatus getHttpStatus() { return status; }
            public String getMessage() { return "m"; }
        };
    }

    @Test
    @DisplayName("200 코드면 HTTP 200, 본문 status 200, body는 같은 인스턴스다")
    void toResponseEntity_ok() {
        ResponseDto<String> dto = ResponseDto.of(OK, "x");
        ResponseEntity<ResponseDto<String>> entity = dto.toResponseEntity();

        assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(entity.getBody()).isSameAs(dto);
        assertThat(dto.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("201 코드면 HTTP 201, 본문 status 201이다")
    void toResponseEntity_created() {
        ResponseDto<Long> dto = ResponseDto.of(CREATED, 7L);
        ResponseEntity<ResponseDto<Long>> entity = dto.toResponseEntity();

        assertThat(entity.getStatusCode().value()).isEqualTo(201);
        assertThat(entity.getBody()).isSameAs(dto);
        assertThat(dto.getStatus()).isEqualTo(201);
        assertThat(dto.getData()).isEqualTo(7L);
    }

    @Test
    @DisplayName("4xx 코드면 HTTP 상태, 응답 코드 상태, 본문 status가 모두 같다")
    void toResponseEntity_clientError() {
        for (ResponseCode c : new ResponseCode[]{ResponseCode.NOT_FOUND, ResponseCode.DATA_CONFLICT, ResponseCode.VALIDATION_ERROR}) {
            ResponseDto<Void> dto = ResponseDto.of(c);
            ResponseEntity<ResponseDto<Void>> entity = dto.toResponseEntity();

            assertThat(entity.getStatusCode()).isEqualTo(c.getHttpStatus());
            assertThat(entity.getBody()).isSameAs(dto);
            assertThat(dto.getStatus()).isEqualTo(c.getHttpStatus().value());
            assertThat(dto.isSuccess()).isFalse();
        }
    }
}
