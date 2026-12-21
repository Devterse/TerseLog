package com.devterse.terselog.api.image.controller;

import com.devterse.terselog.api.image.exception.ImageExceptionHandler;
import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import com.devterse.terselog.api.image.constants.ImageCode;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.service.ImageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ImageControllerTest {

    @Mock ImageService imageService;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ImageController(imageService))
                .setControllerAdvice(new GlobalExceptionHandler(), new ImageExceptionHandler()).build();
    }

    @Test
    @DisplayName("이미지 업로드 성공 시 HTTP 201과 본문 status 201, url을 반환한다")
    void upload_returns201() throws Exception {
        given(imageService.upload(any())).willReturn(ImageResponse.of("/images/a.jpg"));
        MockMultipartFile file = new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1});

        mockMvc.perform(multipart("/api/v1/images").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value(ImageCode.IMAGE_UPLOADED.getCode()))
                .andExpect(jsonPath("$.data.url").value("/images/a.jpg"));
    }
}
