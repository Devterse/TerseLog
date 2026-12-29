package com.devterse.terselog.api.user.event;

/**
 * 회원 탈퇴(익명화) 이벤트. 회원 행을 익명화한 트랜잭션 안에서 발행한다.
 * <p>
 * user는 기반 도메인이라 다른 도메인을 모른다. 탈퇴에 따른 정리(auth의 Refresh Token·소셜 계정 연결, post의 임시저장)는
 * 각 도메인이 이 이벤트를 받아 스스로 한다(CLAUDE.md 패키지 구조 규칙: A가 바뀌면 B·C가 리스너로 자기 정리).
 * 리스너는 같은 트랜잭션의 동기 {@code @EventListener}로 받아, 정리가 실패하면 탈퇴도 함께 롤백되게 한다.
 */
public record UserWithdrawnEvent(Long userId) {
}
