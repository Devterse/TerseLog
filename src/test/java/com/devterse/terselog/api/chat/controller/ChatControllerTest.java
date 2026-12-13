package com.devterse.terselog.api.chat.controller;

import com.devterse.terselog.api.auth.security.TestAuth;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.chat.dto.request.ChatMessageRequest;
import com.devterse.terselog.api.chat.dto.request.ChatRoomCreate;
import com.devterse.terselog.api.chat.exception.ChatException;
import com.devterse.terselog.api.chat.service.ChatService;
import com.devterse.terselog.api.user.constants.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.security.Principal;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ChatControllerTest {

    @Mock ChatService chatService;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ChatController(chatService))
                .setControllerAdvice(new com.devterse.terselog.api.common.exception.GlobalExceptionHandler()).build();
        TestAuth.login(1L, Role.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("채팅방 생성 성공 시 201과 ch001, roomId를 반환한다")
    void createRoom_201() throws Exception {
        when(chatService.createRoom(any(ChatRoomCreate.class), eq(1L))).thenReturn(10L);

        mockMvc.perform(post("/api/v1/rooms").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"방\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("ch001"))
                .andExpect(jsonPath("$.data").value(10));
    }

    @Test
    @DisplayName("채팅방 이름이 비어 있으면 4xx이고 서비스를 호출하지 않는다")
    void createRoom_blankName() throws Exception {
        mockMvc.perform(post("/api/v1/rooms").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().is4xxClientError());
        verify(chatService, never()).createRoom(any(), any());
    }

    @Test
    @DisplayName("채팅방 목록 엔드포인트는 없어 GET /rooms는 405(1004)다")
    void getChatRooms_405() throws Exception {
        mockMvc.perform(get("/api/v1/rooms"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("1004"));
    }

    private ChatMessageRequest request() {
        return ChatMessageRequest.builder().chatRoomId(5L).content("hi").build();
    }

    @Test
    @DisplayName("sendMessage: principal이 null이면 ChatException이고 서비스를 호출하지 않는다")
    void sendMessage_nullPrincipal() {
        ChatController controller = new ChatController(chatService);

        assertThatThrownBy(() -> controller.sendMessage(request(), null)).isInstanceOf(ChatException.class);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("sendMessage: Authentication이 아닌 Principal이면 ChatException이다")
    void sendMessage_notAuthentication() {
        ChatController controller = new ChatController(chatService);
        Principal principal = () -> "anon";

        assertThatThrownBy(() -> controller.sendMessage(request(), principal)).isInstanceOf(ChatException.class);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("sendMessage: principal이 CustomUserDetails가 아니면 ChatException이다")
    void sendMessage_notCustomUserDetails() {
        ChatController controller = new ChatController(chatService);
        Principal principal = new UsernamePasswordAuthenticationToken("str", null, List.of());

        assertThatThrownBy(() -> controller.sendMessage(request(), principal)).isInstanceOf(ChatException.class);
        verifyNoInteractions(chatService);
    }

    @Test
    @DisplayName("sendMessage: 정상 principal이면 chatService.sendMessage(message, userId)를 호출한다")
    void sendMessage_ok() {
        ChatController controller = new ChatController(chatService);
        CustomUserDetails details = CustomUserDetails.builder().userId(7L).username("u7")
                .password("pw").authorities(List.of(new SimpleGrantedAuthority("ROLE_USER"))).build();
        Principal principal = new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());
        ChatMessageRequest req = request();

        controller.sendMessage(req, principal);

        verify(chatService).sendMessage(req, 7L);
    }
}
