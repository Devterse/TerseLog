package com.devterse.terselog.api.chat.constants;

import lombok.RequiredArgsConstructor;

import java.util.Optional;

@RequiredArgsConstructor
public enum ChatChannelType {

    ROOM("chat:room:", "/sub/chat/room/");    //채팅방 ID 기준 실시간 구독

    public static final String APP_DESTINATION_PREFIX = "/pub";    // 클라이언트 → 서버 (@MessageMapping)
    public static final String BROKER_DESTINATION_PREFIX = "/sub"; // 서버 → 클라이언트 (SimpleBroker)

    // 사용자 개인 큐. 클라이언트는 USER_ERROR_DESTINATION을 구독하고, 서버는 세션별 큐(/queue/errors-user{sessionId})로 보낸다.
    // QUEUE_BROKER_PREFIX는 SimpleBroker 내부 경로이므로 클라이언트가 직접 구독하거나 보낼 수 없다(WebSocketAuthInterceptor).
    public static final String USER_DESTINATION_PREFIX = "/user";
    public static final String QUEUE_BROKER_PREFIX = "/queue";
    public static final String ERROR_QUEUE = QUEUE_BROKER_PREFIX + "/errors";                  // @SendToUser 대상
    public static final String USER_ERROR_DESTINATION = USER_DESTINATION_PREFIX + ERROR_QUEUE; // 클라이언트 구독 경로

    private final String redisPrefix; // Redis Pub/Sub 채널 prefix
    private final String wsPrefix;    // WebSocket 구독 경로 prefix

    // Redis 채널 이름 생성 (방 ID 기반)
    public String getRedisChannel(Long roomId) {
        return redisPrefix + roomId;
    }

    // WebSocket 구독 경로 생성 (방 ID 기반)
    public String getWebSocketPath(Long roomId) {
        return wsPrefix + roomId;
    }

    // 채널 이름에서 roomId 추출
    public Long extractRoomId(String channel) {
        return Long.parseLong(channel.substring(redisPrefix.length()));
    }

    // Redis 채널 패턴 생성 (구독용)
    public String getChannelPattern() {
        return redisPrefix + "*";
    }

    // WebSocket 구독 경로에서 roomId 추출. 정확히 "{wsPrefix}{roomId}" 형식이 아니면(와일드카드 등) empty
    public Optional<Long> extractRoomIdFromWebSocketPath(String path) {
        if (path == null || !path.startsWith(wsPrefix)) {
            return Optional.empty();
        }
        try {
            Long roomId = Long.parseLong(path.substring(wsPrefix.length()));
            return getWebSocketPath(roomId).equals(path) ? Optional.of(roomId) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

}
