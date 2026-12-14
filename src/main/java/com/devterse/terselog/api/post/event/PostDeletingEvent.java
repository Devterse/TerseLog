package com.devterse.terselog.api.post.event;

/**
 * 게시글을 지우기 직전 이벤트. 게시글 행 배타 락을 잡고 권한을 확인한 뒤, 게시글 행을 지우기 전에 같은 트랜잭션에서 발행한다.
 * <p>
 * 게시글에 딸린 다른 도메인의 행(댓글)은 그 도메인이 이 이벤트를 받아 스스로 지운다
 * (CLAUDE.md 패키지 구조 규칙: post는 comment를 모른다. A가 바뀌면 B가 리스너로 자기 정리).
 * 리스너는 같은 트랜잭션의 동기 {@code @EventListener}로 받으므로 실행 순서가 "게시글 행 락 → 댓글 삭제 → 좋아요 삭제 → 게시글 삭제"로
 * 유지되고(데드락 방지 락 순서, PostConcurrencyDbTest), 정리가 실패하면 게시글 삭제도 롤백된다.
 */
public record PostDeletingEvent(Long postId) {
}
