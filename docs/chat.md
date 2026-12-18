# 채팅(chat) 동작 명세

규칙의 원본은 `CLAUDE.md`다. 이 문서는 채팅(WebSocket·STOMP·Redis Pub/Sub)의 상세 동작을 적는다.
chat을 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다.

## 흐름
- `/ws-chat`(SockJS) 연결(토큰 없음, Origin만 검사) → STOMP CONNECT(`Authorization: Bearer`, stompjs `connectHeaders`) 시 `WebSocketAuthInterceptor`가 JWT 검증 → `/pub/chat/message` → `ChatServiceImpl`(멤버 확인 → 저장 → 이벤트) → 커밋 후 `ChatRedisPublisher`(`@TransactionalEventListener(AFTER_COMMIT)`) → Redis `chat:room:{id}` → `ChatRedisSubscriber` → `/sub/chat/room/{id}`
- 채널과 경로 규칙(`/pub`, `/sub` prefix 포함)은 `ChatChannelType` enum에서만 관리한다.

## 인증
- `WebSocketAuthInterceptor`는 CONNECT에서 JWT(서명·만료·탈퇴·tokenVersion)를 검증하고 세션 속성에 `userId`·`tokenVersion`·`tokenExpiresAt`(exp)를 저장한다. 실패하거나 이미 인증된 세션의 재CONNECT면 ERROR 후 연결을 끊는다.
- SUBSCRIBE·SEND마다 exp가 지났는지와 회원의 현재 `tokenVersion`·탈퇴 여부를 다시 확인해 거부한다(토큰 문제는 모두 `a012`).
- 한계: 이미 구독 중인 방의 수신은 서버가 세션을 끊지 않아 계속된다.

## 오류 프레임
- STOMP ERROR 프레임은 `StompErrorHandler`(`WebSocketConfig.setErrorHandler`)가 만든다. 원인이 `CustomException`이면 `message` 헤더에 오류 코드, 본문에 `ResponseDto` JSON(`content-type:application/json`)을 담고, 그 외 예외는 고정 문구("요청을 처리할 수 없습니다")만 보낸다(클래스명·스택 미노출).
- 클라이언트 규칙: `a012`(토큰 없음·위조·만료·버전 불일치·탈퇴)면 토큰을 갱신해 다시 연결하고(갱신도 401이면 재로그인), `ch003`(방 권한 없음, `/sub` 직접 전송 등)과 그 밖의 코드는 재연결하지 않고 오류를 표시한다.
- 메시지 처리 오류는 `ChatController`의 `@MessageExceptionHandler` + `@SendToUser("/queue/errors", broadcast = false)`로 보낸 사람에게만 `ResponseDto`로 전달한다(클라이언트는 `/user/queue/errors`를 구독). 검증 실패 1001, DB 충돌 1003(HTTP와 같은 기준: 제약 위반·낙관적 락·데드락/락 실패·MariaDB 1020).

## 인터셉터
- 인바운드 인터셉터는 `WebSocketAuthInterceptor`(auth, 인증만) → `ChatChannelInterceptor`(chat, 경로·멤버 규칙) 순서다(`WebSocketConfig`, 순서 변경 금지, `ChatMessageValidationWiringTest`로 확인). CONNECT 없이 principal만 붙은 세션은 auth가 principal을 지워 chat이 `ch003`으로 거부한다.
- `ChatChannelInterceptor`: 클라이언트 명령은 화이트리스트(CONNECT, STOMP, SUBSCRIBE, UNSUBSCRIBE, SEND, DISCONNECT, ACK, NACK)만 허용하고, MESSAGE 타입은 `/pub/` 목적지만, SUBSCRIBE는 활성 멤버의 `/sub/chat/room/{id}`와 인증 사용자의 `/user/queue/errors`만 허용한다. 브로커(`/sub`)로 직접 보내는 경로를 열지 않는다.

## 방·REST
- 방을 만든 사람은 멤버로 등록된다. 채팅 REST API는 `ResponseDto` + `ChatCode`(`ch` 접두사)를 쓴다.

## Redis 직렬화
- Redis 값 직렬화는 Boot가 구성한 Jackson 3 `ObjectMapper`를 `GenericJacksonJsonRedisSerializer`에 넘겨 쓴다(`RedisConfig`, default typing 없음 → `@class` 없음). 자체 매퍼를 만들지 않는다(날짜 형식이 달라진다).

## 미완성
- 채팅방 목록 조회(엔드포인트 없음 — 항상 빈 목록을 주던 임시 API는 제거, `GET /api/v1/rooms`는 405), 개톡/단톡 생성, 나가기, 메시지 목록 조회, 커밋 후 Redis 발행 실패 시 보낸 사람 통지(지금은 메시지는 저장되고 실시간 전달만 빠진다).
