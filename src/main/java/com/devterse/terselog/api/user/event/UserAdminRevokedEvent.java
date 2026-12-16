package com.devterse.terselog.api.user.event;

/**
 * 관리자 권한 회수 이벤트. 역할을 바꾼 트랜잭션 안에서 발행한다.
 * <p>
 * Access Token은 회수 시 tokenVersion 증가로 이미 무효다. Refresh Token 정리는 auth가 이 이벤트를 받아 스스로 한다
 * (user는 auth를 모른다. CLAUDE.md 패키지 구조 규칙). 리스너는 같은 트랜잭션의 동기 {@code @EventListener}로 받는다.
 */
public record UserAdminRevokedEvent(Long userId) {
}
