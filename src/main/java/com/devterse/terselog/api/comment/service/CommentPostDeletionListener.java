package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.event.PostDeletingEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 게시글을 지우기 전에 그 게시글의 댓글을 벌크 삭제한다(대댓글 → 부모 댓글 순서, FK 제약).
 * 게시글 삭제 트랜잭션 안에서 동기로 실행한다(MANDATORY: 트랜잭션 밖 호출은 실패). 게시글 행 락은 발행한 쪽이 이미 잡았다.
 * 댓글을 건별로 로드·삭제하지 않고, 벌크 삭제 전에 댓글 엔티티를 영속성 컨텍스트에 올리지 않는다
 * (올려 두면 삭제된 게시글을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 날 수 있다).
 */
@Component
@RequiredArgsConstructor
public class CommentPostDeletionListener {

    private final CommentRepository commentRepository;

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPostDeleting(PostDeletingEvent event) {
        commentRepository.deleteRepliesByPostId(event.postId());
        commentRepository.deleteAllByPostId(event.postId());
    }
}
