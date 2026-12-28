package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.dto.request.UserWithdraw;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.exception.AuthExceptionHandler;
import com.devterse.terselog.api.auth.service.CredentialService;
import com.devterse.terselog.api.common.exception.GlobalExceptionHandler;
import com.devterse.terselog.api.user.constants.PasswordPolicy;
import com.devterse.terselog.api.user.exception.UserException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 회원 탈퇴 엔드포인트(DELETE /api/v1/users/{id})의 요청 검증·상태 코드. 서비스는 목이다
@ExtendWith(MockitoExtension.class)
class CredentialControllerTest {

    @Mock CredentialService credentialService;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new CredentialController(credentialService))
                .setControllerAdvice(new GlobalExceptionHandler(), new AuthExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("본문의 currentPassword로 서비스를 부르고 200과 u006을 돌려준다")
    void withdraw_ok() throws Exception {
        mockMvc.perform(delete("/api/v1/users/5").contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"password1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value("u006"));

        ArgumentCaptor<UserWithdraw> captor = ArgumentCaptor.forClass(UserWithdraw.class);
        verify(credentialService).withdraw(org.mockito.ArgumentMatchers.eq(5L), captor.capture());
        assertThat(captor.getValue().getCurrentPassword()).isEqualTo("password1");
    }

    @Test
    @DisplayName("본문이 없으면 400(1000)이고 서비스를 부르지 않는다")
    void withdraw_noBody() throws Exception {
        mockMvc.perform(delete("/api/v1/users/5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("1000"));

        verifyNoInteractions(credentialService);
    }

    @Test
    @DisplayName("currentPassword가 비었거나 공백이거나 없으면 400(1001)이다")
    void withdraw_blankPassword() throws Exception {
        for (String body : new String[]{"{\"currentPassword\":\"\"}", "{\"currentPassword\":\"   \"}", "{}"}) {
            mockMvc.perform(delete("/api/v1/users/5").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value("1001"));
        }
        verifyNoInteractions(credentialService);
    }

    @Test
    @DisplayName("currentPassword가 최대 길이를 넘으면 400(1001)이다")
    void withdraw_tooLongPassword() throws Exception {
        String longPw = "a".repeat(PasswordPolicy.MAX_LENGTH + 1);

        mockMvc.perform(delete("/api/v1/users/5").contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"" + longPw + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"));
        verifyNoInteractions(credentialService);
    }

    @Test
    @DisplayName("서비스의 예외는 코드·상태 그대로 응답한다(u009 400, u013 429, a013 403, u016 409)")
    void withdraw_serviceErrors() throws Exception {
        String body = "{\"currentPassword\":\"password1\"}";
        willThrow(UserException.passwordIncorrect()).given(credentialService).withdraw(org.mockito.ArgumentMatchers.eq(1L), any());
        willThrow(UserException.passwordChangeLocked()).given(credentialService).withdraw(org.mockito.ArgumentMatchers.eq(2L), any());
        willThrow(AuthException.accessDenied()).given(credentialService).withdraw(org.mockito.ArgumentMatchers.eq(3L), any());
        willThrow(UserException.lastAdmin()).given(credentialService).withdraw(org.mockito.ArgumentMatchers.eq(4L), any());

        expect(1, body, 400, "u009");
        expect(2, body, 429, "u013");
        expect(3, body, 403, "a013");
        expect(4, body, 409, "u016");
    }

    private void expect(long id, String body, int httpStatus, String code) throws Exception {
        mockMvc.perform(delete("/api/v1/users/" + id).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.status").value(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }
}
