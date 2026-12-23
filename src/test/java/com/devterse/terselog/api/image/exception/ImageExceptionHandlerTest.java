package com.devterse.terselog.api.image.exception;

import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImageExceptionHandlerTest {

    @RestController
    static class DummyController {
        @PostMapping("/too-large")
        public void tooLarge() {
            throw new MaxUploadSizeExceededException(5 * 1024 * 1024);
        }
    }

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        // 공통 처리기를 먼저 등록해도 우선순위가 높은 이미지 처리기가 먼저 적용되는지 함께 확인한다
        mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
                .setControllerAdvice(new GlobalExceptionHandler(), new ImageExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("업로드 크기 초과면 공통 처리기(500)가 아니라 413, 코드 i012이다")
    void maxUploadSize_413() throws Exception {
        // when & then
        mockMvc.perform(post("/too-large"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.code").value("i012"));
    }
}
