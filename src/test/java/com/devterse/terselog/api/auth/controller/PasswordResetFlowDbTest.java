package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 비밀번호 재설정 전체 흐름(HTTP → Redis 토큰 → 비동기 메일 → 확인). 실제 SMTP 대신 JavaMailSender를 목으로 바꿔 보낸 메일을 잡는다.
 * 요청 수 제한(IP 기준)이 테스트 실행 사이에 쌓이지 않게 요청마다 임의의 IP를 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PasswordResetFlowDbTest {

    private static final Pattern TOKEN_IN_LINK = Pattern.compile("\\?token=([A-Za-z0-9_-]+)");

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtUtil jwtUtil;
    @MockitoBean JavaMailSender mailSender;

    private User saveUser() {
        String s = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.saveAndFlush(User.builder().email(s + "@reset.test").nickname("r" + s)
                .password(passwordEncoder.encode("oldpassword1")).roles(Set.of(Role.USER)).build());
    }

    private static MockHttpServletRequestBuilder fromRandomIp(MockHttpServletRequestBuilder builder) {
        String ip = "10.250." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(256);
        return builder.with(request -> {
            request.setRemoteAddr(ip);
            return request;
        });
    }

    @Test
    @DisplayName("가입된 이메일로 요청하면 링크 메일이 가고, 링크의 토큰으로 비밀번호를 바꾸면 이전 토큰은 무효·같은 링크는 재사용 불가다")
    void fullFlow() throws Exception {
        User user = saveUser();
        String oldAccessToken = "Bearer " + jwtUtil.createAccessToken(user.getId(), Set.of("USER"), user.getTokenVersion());

        mockMvc.perform(fromRandomIp(post("/api/v1/auth/password-reset")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + user.getEmail() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("a017"));

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(5000)).send(mail.capture());
        assertThat(mail.getValue().getTo()).containsExactly(user.getEmail());
        Matcher matcher = TOKEN_IN_LINK.matcher(mail.getValue().getText());
        assertThat(matcher.find()).isTrue();
        String token = matcher.group(1);

        String confirmBody = "{\"token\":\"" + token + "\",\"newPassword\":\"newpassword1\"}";
        mockMvc.perform(post("/api/v1/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON).content(confirmBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("a019"));

        User changed = userRepository.findById(user.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("newpassword1", changed.getPassword())).isTrue();
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", oldAccessToken)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON).content(confirmBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("a018"));
    }

    @Test
    @DisplayName("악센트만 바꾼 주소로는 가입된 이메일과 같은 200이지만 메일이 가지 않는다(이메일별 한도 우회 방지)")
    void accentVariant_noMail() throws Exception {
        User user = saveUser();
        String variant = user.getEmail().replace("@reset", "@rését");
        assertThat(userRepository.findByEmailAndDeletedFalse(variant)).isPresent();   // DB는 같은 이메일로 본다

        mockMvc.perform(fromRandomIp(post("/api/v1/auth/password-reset")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + variant + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("a017"));

        verify(mailSender, org.mockito.Mockito.after(500).never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("재설정 요청 뒤 이메일을 바꾸면 옛 주소로 간 토큰은 400(a018)이고 비밀번호·인증 상태는 그대로다")
    void emailChangedAfterRequest_tokenRejected() throws Exception {
        User user = saveUser();
        String oldPasswordHash = user.getPassword();
        mockMvc.perform(fromRandomIp(post("/api/v1/auth/password-reset")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + user.getEmail() + "\"}"))
                .andExpect(status().isOk());
        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(5000)).send(mail.capture());
        Matcher matcher = TOKEN_IN_LINK.matcher(mail.getValue().getText());
        assertThat(matcher.find()).isTrue();
        String token = matcher.group(1);

        user.changeAccount("changed-" + user.getEmail());   // 계정 변경은 tokenVersion을 올리지 않는다
        userRepository.saveAndFlush(user);
        int versionBefore = user.getTokenVersion();

        mockMvc.perform(post("/api/v1/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"newPassword\":\"newpassword1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("a018"));

        User after = userRepository.findById(user.getId()).orElseThrow();
        assertThat(after.getPassword()).isEqualTo(oldPasswordHash);
        assertThat(after.isEmailVerified()).isFalse();
        assertThat(after.getTokenVersion()).isEqualTo(versionBefore);
    }

    @Test
    @DisplayName("없는 이메일도 같은 200(a017)이고 메일은 보내지 않는다(로그인 없이 호출 가능)")
    void unknownEmail_sameResponse() throws Exception {
        mockMvc.perform(fromRandomIp(post("/api/v1/auth/password-reset")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody-" + UUID.randomUUID() + "@reset.test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("a017"));

        Thread.sleep(300);   // 비동기 발송이 있었다면 끝날 시간
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("이메일 형식이 아니면 400 검증 오류다")
    void invalidEmail_400() throws Exception {
        mockMvc.perform(fromRandomIp(post("/api/v1/auth/password-reset")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("프로필 수정(PUT /users/{id})은 nickname 하나만 담은 JSON을 받는다")
    void editNickname_json() throws Exception {
        User user = saveUser();
        String token = "Bearer " + jwtUtil.createAccessToken(user.getId(), Set.of("USER"), user.getTokenVersion());

        mockMvc.perform(put("/api/v1/users/" + user.getId()).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"새닉네임" + user.getId() % 1000 + "\"}"))
                .andExpect(status().isOk());

        assertThat(userRepository.findById(user.getId()).orElseThrow().getNickname()).startsWith("새닉네임");
    }
}
