package com.devterse.terselog.api.chat.constants;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ChatChannelTypeTest {

    @Test
    @DisplayName("정확한 채팅방 경로에서 roomId를 추출한다")
    void extract_valid() {
        assertThat(ChatChannelType.ROOM.extractRoomIdFromWebSocketPath("/sub/chat/room/5")).contains(5L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"/sub/chat/room/*", "/sub/**", "/sub/chat/room/abc", "/sub/chat/room/+5",
            "/sub/chat/room/05", "/sub/chat/room/", "/sub/chat/room/5/", "/sub/chat/room/-1x", "/pub/chat/room/5"})
    @DisplayName("패턴이거나 형식이 다른 경로는 empty를 반환한다")
    void extract_invalid(String path) {
        assertThat(ChatChannelType.ROOM.extractRoomIdFromWebSocketPath(path)).isEmpty();
    }
}
