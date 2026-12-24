package com.devterse.terselog.api.auth.controller;

import com.devterse.terselog.api.auth.repository.PasswordResetTokenRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Redis 장애 중 비밀번호 재설정 요청: 가입된 이메일과 없는 이메일의 응답이 같아야 한다(계정 존재 노출 방지).
 * 토큰 저장소가 예외를 던지게 목으로 바꾼다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PasswordResetRedisFailureDbTest {

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @MockitoBean PasswordResetTokenRepository tokenRepository;
    @MockitoBean JavaMailSender mailSender;

    private MvcResult requestReset(String email) throws Exception {
        String ip = "10.251." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(256);
        return mockMvc.perform(post("/api/v1/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}")
                        .with(request -> {
                            request.setRemoteAddr(ip);
                            return request;
                        }))
                .andReturn();
    }

    @Test
    @DisplayName("Redis 장애 중에도 가입된 이메일과 없는 이메일이 같은 200(a017)·같은 본문이고 메일은 가지 않는다")
    void redisDown_sameResponseForExistingAndUnknownEmail() throws Exception {
        // given
        String s = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.saveAndFlush(User.builder().username("f" + s).email(s + "@fail.test").nickname("f" + s)
                .password(passwordEncoder.encode("oldpassword1")).roles(Set.of(Role.USER)).build());
        given(tokenRepository.issue(anyLong(), anyInt(), anyString(), any(Duration.class))).willThrow(new RedisConnectionFailureException("down"));

        // when
        MvcResult existing = requestReset(user.getEmail());
        MvcResult unknown = requestReset("nobody-" + UUID.randomUUID() + "@fail.test");

        // then
        assertThat(existing.getResponse().getStatus()).isEqualTo(200);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(200);
        String existingBody = existing.getResponse().getContentAsString();
        assertThat(existingBody).contains("\"a017\"");
        // traceId는 요청마다 다르므로 빼고 비교한다(계정 존재 여부와 무관한 값)
        assertThat(withoutTraceId(existingBody)).isEqualTo(withoutTraceId(unknown.getResponse().getContentAsString()));
        verify(tokenRepository).issue(anyLong(), anyInt(), anyString(), any(Duration.class));
        verify(mailSender, never()).send(any(org.springframework.mail.SimpleMailMessage.class));
    }

    private static String withoutTraceId(String body) {
        return body.replaceAll(",?\"traceId\":\"[0-9a-f]{32}\"", "");
    }
}
