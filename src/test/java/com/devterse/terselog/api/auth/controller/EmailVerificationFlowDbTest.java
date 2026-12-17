package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 가입 이메일 인증 전체 흐름(가입 → 커밋 후 비동기 메일 → 로그인 거부 → 링크 확인 → 로그인).
 * 인증 메일은 가입 트랜잭션이 커밋된 뒤 보내므로 이 테스트는 트랜잭션으로 감싸지 않고, 만든 회원을 끝에 지운다.
 * 요청 수 제한(IP 기준)이 실행 사이에 쌓이지 않게 요청마다 임의의 IP를 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EmailVerificationFlowDbTest {

    private static final Pattern TOKEN_IN_LINK = Pattern.compile("\\?token=([A-Za-z0-9_-]+)");
    private static final String PASSWORD = "password1";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> createdUsernames = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        createdUsernames.forEach(name -> userRepository.findByUsername(name).ifPresent(userRepository::delete));
    }

    private static MockHttpServletRequestBuilder fromRandomIp(MockHttpServletRequestBuilder builder) {
        String ip = "10.251." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(256);
        return builder.with(request -> {
            request.setRemoteAddr(ip);
            return request;
        });
    }

    private String join() throws Exception {
        String s = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String username = "v" + s;
        createdUsernames.add(username);
        mockMvc.perform(fromRandomIp(post("/api/v1/users")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"email\":\"" + s + "@verify.test\",\"nickname\":\"v" + s
                                + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated());
        return username;
    }

    private String tokenFromMail(String expectedTo) {
        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(5000)).send(mail.capture());
        assertThat(mail.getValue().getTo()).containsExactly(expectedTo);
        Matcher matcher = TOKEN_IN_LINK.matcher(mail.getValue().getText());
        assertThat(matcher.find()).isTrue();
        clearInvocations(mailSender);
        return matcher.group(1);
    }

    private org.springframework.test.web.servlet.ResultActions login(String username) throws Exception {
        return mockMvc.perform(fromRandomIp(post("/api/v1/auth/login")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions confirm(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/email-verification/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"));
    }

    @Test
    @DisplayName("가입하면 인증 메일이 가고, 인증 전 로그인은 403(a022), 링크로 인증하면 로그인되며 같은 링크는 다시 쓸 수 없다")
    void fullFlow() throws Exception {
        String username = join();
        User user = userRepository.findByUsername(username).orElseThrow();
        assertThat(user.isEmailVerified()).isFalse();
        String token = tokenFromMail(user.getEmail());

        login(username).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("a022"));

        confirm(token).andExpect(status().isOk()).andExpect(jsonPath("$.code").value("a024"));
        assertThat(userRepository.findByUsername(username).orElseThrow().isEmailVerified()).isTrue();
        login(username).andExpect(status().isOk()).andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        confirm(token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a025"));
    }

    @Test
    @DisplayName("재발송은 인증이 필요한 계정에 새 링크를 보내고, 없는 이메일도 같은 200(a023)이다")
    void resend() throws Exception {
        String username = join();
        String email = userRepository.findByUsername(username).orElseThrow().getEmail();
        tokenFromMail(email);   // 가입 메일

        mockMvc.perform(fromRandomIp(post("/api/v1/auth/email-verification")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("a023"));
        String token = tokenFromMail(email);
        confirm(token).andExpect(status().isOk());

        mockMvc.perform(fromRandomIp(post("/api/v1/auth/email-verification")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody-" + UUID.randomUUID() + "@verify.test\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("a023"));
    }

    @Test
    @DisplayName("깨진 토큰은 400(a025)이다")
    void invalidToken() throws Exception {
        confirm("not-a-real-token").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("a025"));
    }
}
