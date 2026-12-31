package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.exception.CommentException;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.event.PostDeletingEvent;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class CommentService {

    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final UserRepository userRepository;
    private final CommentCreateRateLimiter commentCreateRateLimiter;
    // Redis 호출이 있는 메서드에서 DB 작업만 감싼다(Boot가 구성한 transactionTemplate 빈, 기본 전파·격리)
    private final TransactionOperations transaction;

    /*부모 댓글 페이징 조회*/
    @Transactional(readOnly = true)
    public Page<CommentResponse> getParentComments(Long postId, Pageable pageable) {

        if(!postRepository.existsVisibleById(postId, viewerId())) {
            throw PostException.notFound();
        }

        Page<CommentResponse> parentComments = commentRepository.findParentComments(postId, pageable);
        Map<Long, Long> replyCounts = commentRepository.countRepliesByParentIds(
                parentComments.map(CommentResponse::getId).getContent());
        return parentComments.map(c -> c.withReplyCount(replyCounts.getOrDefault(c.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public Page<CommentResponse> getReplies(Long postId, Long parentId, Pageable pageable) {

        //해당 게시글에 속한 댓글인지까지 확인. 남의 나만 보기 글이면 없는 댓글과 같다
        if(!commentRepository.existsByIdAndPostId(parentId, postId) || !postRepository.existsVisibleById(postId, viewerId())) {
            throw CommentException.notFound();
        }

        return commentRepository.findRepliesByParentId(parentId, pageable);
    }

    /*댓글 등록*/
    //횟수 제한(Redis)은 트랜잭션 밖에서 먼저 센다(Redis 장애 때 DB 연결을 쥔 채 기다리지 않게). DB 작업만 트랜잭션으로 감싼다
    public Long addComment(Long postId, CommentCreate request) {
        Long userId = SecurityUtil.getLoginUserId();
        commentCreateRateLimiter.check(userId);
        return transaction.execute(status -> saveComment(postId, userId, request));
    }

    //addComment의 트랜잭션 안에서만 부른다
    private Long saveComment(Long postId, Long userId, CommentCreate request) {
        // 게시글 행 락을 먼저 잡는다. 잡지 않으면 댓글 INSERT의 FK 검사(게시글 행 공유 락)와
        // commentCnt UPDATE(배타 락)가 같은 글의 동시 요청끼리 데드락을 낸다. 엔티티는 필요 없으므로 락만 잡는다
        postRepository.lockVisibleById(postId, userId).orElseThrow(PostException::notFound);
        Post post = postRepository.getReferenceById(postId);   // 위에서 잠근 글이므로 조회 없이 참조만 쓴다
        User user = userRepository.getReferenceById(userId);   // 인증 필터에서 확인한 회원이므로 조회 없이 참조만 쓴다

        Comment parent = null;
        if (request.getParentId() != null) { //대댓글
            parent = findComment(postId, request.getParentId());
            if (parent.getParent() != null) {   //대댓글의 대댓글은 최상위 댓글에 연결 (1단계 깊이 유지)
                parent = parent.getParent();
                if (parent.isDeleted()) {   //삭제 표시된 부모는 대댓글을 거쳐서도 답글 대상이 아니다
                    throw CommentException.notFound();
                }
            }
        }

        Comment comment = Comment.builder()
                .post(post)
                .content(request.getContent())
                .user(user)
                .parent(parent)
                .build();
        Long commentId = commentRepository.save(comment).getId();
        postRepository.incrementCommentCount(postId);   //댓글 수 원자적 증가
        return commentId;
    }

    /*댓글 수정*/
    @Transactional
    public void edit(Long postId, Long commentId, CommentEdit commentEdit) {
        // 삭제와 같은 순서(게시글 행 -> 댓글 행)로 락을 잡는다. 잡지 않으면 동시 소프트 삭제를 수정의 전체 컬럼 UPDATE가 되돌린다
        postRepository.lockVisibleById(postId, viewerId()).orElseThrow(PostException::notFound);
        Comment comment = findComment(postId, commentId);

        if (!SecurityUtil.isOwnerOrAdmin(comment.getUser().getId())) {
            throw CommentException.updateForbidden();
        }

        comment.edit(commentEdit.getContent());
    }

    /*댓글 삭제*/
    @Transactional
    public void delete(Long postId, Long commentId) {
        // 등록과 같은 순서(게시글 행 -> 댓글 행)로 락을 잡아, 대댓글 등록과 부모 댓글 삭제가 엇갈려도 데드락이 나지 않게 한다
        postRepository.lockVisibleById(postId, viewerId()).orElseThrow(PostException::notFound);
        Comment comment = findComment(postId, commentId);

        if (!SecurityUtil.isOwnerOrAdmin(comment.getUser().getId())) {
            throw CommentException.deleteForbidden();
        }
        // 대댓글 유무는 EXISTS로 확인한다(대댓글이 많아도 비용이 일정하게).
        // 대댓글 등록·삭제는 모두 위 게시글 행 락 뒤에서 실행되므로 확인과 삭제 사이에 대댓글이 바뀌지 않는다
        Comment parent = comment.getParent();
        if (parent != null) {
            // 대댓글: 직접 지운다.
            // 부모가 이미 소프트 삭제됐고 마지막 대댓글이었다면 부모도 지운다(EXISTS 쿼리 전에 위 DELETE가 자동 flush된다)
            commentRepository.delete(comment);
            if (parent.isDeleted() && !commentRepository.existsByParentId(parent.getId())) {
                commentRepository.delete(parent);
            }
        } else if (!commentRepository.existsByParentId(comment.getId())) {
            commentRepository.delete(comment);
        } else {
            comment.softDelete();   //다른 사람의 대댓글이 함께 지워지지 않도록 삭제 표시만 한다
        }

        postRepository.decrementCommentCount(postId);   //댓글 수는 삭제되지 않은 댓글 수. 변경을 flush한 뒤 원자적으로 감소
    }

    /**
     * 게시글을 지우기 전에 그 게시글의 댓글을 벌크 삭제한다(대댓글 → 부모 댓글 순서, FK 제약).
     * 게시글 삭제 트랜잭션 안에서 동기로 실행한다(MANDATORY: 트랜잭션 밖 호출은 실패). 게시글 행 락은 발행한 쪽이 이미 잡았다.
     * 댓글을 건별로 로드·삭제하지 않고, 벌크 삭제 전에 댓글 엔티티를 영속성 컨텍스트에 올리지 않는다
     * (올려 두면 삭제된 게시글을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 날 수 있다).
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPostDeleting(PostDeletingEvent event) {
        commentRepository.deleteRepliesByPostId(event.postId());
        commentRepository.deleteAllByPostId(event.postId());
    }

    //보는 회원의 id. 비로그인이면 null(공개 글만 보인다)
    private static Long viewerId() {
        return SecurityUtil.findLoginUserId().orElse(null);
    }

    //해당 게시글에 속한 댓글인지까지 확인. 삭제 표시된 댓글은 수정·삭제·답글 대상이 아니므로 없는 댓글로 본다.
    //작성자는 권한 확인에 id만 쓰므로 조인하지 않는다(LAZY 프록시의 id는 조회 없이 읽힌다)
    private Comment findComment(Long postId, Long commentId) {
        return commentRepository.findById(commentId)
                .filter(c -> c.getPost().getId().equals(postId))
                .filter(c -> !c.isDeleted())
                .orElseThrow(CommentException::notFound);
    }
}
