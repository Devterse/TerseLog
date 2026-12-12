package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.comment.exception.CommentException;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final UserRepository userRepository;

    /*부모 댓글 페이징 조회*/
    @Override
    @Transactional(readOnly = true)
    public Page<CommentResponse> getParentComments(Long postId, Pageable pageable) {

        if(!postRepository.existsById(postId)) {
            throw PostException.notFound();
        }

        Page<Comment> parentComments = commentRepository.findParentComments(postId, pageable);
        Map<Long, Long> replyCounts = commentRepository.countRepliesByParentIds(
                parentComments.map(Comment::getId).getContent());
        return parentComments.map(c -> CommentResponse.of(c, replyCounts.getOrDefault(c.getId(), 0L)));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CommentResponse> getReplies(Long postId, Long parentId, Pageable pageable) {

        if(!commentRepository.existsByIdAndPostId(parentId, postId)) {   //해당 게시글에 속한 댓글인지까지 확인
            throw CommentException.notFound();
        }

        Page<Comment> replies = commentRepository.findRepliesByParentId(parentId, pageable);
        return replies.map(CommentResponse::of);
    }

    /*댓글 등록*/
    @Override
    @Transactional
    public CommentResponse addComment(Long postId, CommentCreate request) {
        Long userId = SecurityUtil.getLoginUserId();
        // 게시글 행 락을 먼저 잡는다. 잡지 않으면 댓글 INSERT의 FK 검사(게시글 행 공유 락)와
        // commentCnt UPDATE(배타 락)가 같은 글의 동시 요청끼리 데드락을 낸다
        Post post = postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        User user = userRepository.findById(userId).orElseThrow(UserException::notFound);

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
        CommentResponse response = CommentResponse.of(commentRepository.save(comment));
        postRepository.incrementCommentCount(postId);   //댓글 수 원자적 증가(영속성 컨텍스트를 비우므로 응답을 먼저 만든다)
        return response;
    }

    /*댓글 수정*/
    @Override
    @Transactional
    public CommentResponse edit(Long postId, Long commentId, CommentEdit commentEdit) {
        // 삭제와 같은 순서(게시글 행 -> 댓글 행)로 락을 잡는다. 잡지 않으면 동시 소프트 삭제를 수정의 전체 컬럼 UPDATE가 되돌린다
        postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        Comment comment = findComment(postId, commentId);

        if (!SecurityUtil.isOwnerOrAdmin(comment.getUser().getId())) {
            throw CommentException.updateForbidden();
        }

        comment.edit(commentEdit);
        return CommentResponse.of(comment);
    }

    /*댓글 삭제*/
    @Override
    @Transactional
    public CommentResponse delete(Long postId, Long commentId) {
        // 등록과 같은 순서(게시글 행 -> 댓글 행)로 락을 잡아, 대댓글 등록과 부모 댓글 삭제가 엇갈려도 데드락이 나지 않게 한다
        postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        Comment comment = findComment(postId, commentId);

        if (!SecurityUtil.isOwnerOrAdmin(comment.getUser().getId())) {
            throw CommentException.deleteForbidden();
        }
        // 대댓글 유무는 부모의 대댓글 목록(replies)을 읽지 않고 EXISTS로 확인한다(대댓글이 많아도 비용이 일정하게).
        // 대댓글 등록·삭제는 모두 위 게시글 행 락 뒤에서 실행되므로 확인과 삭제 사이에 대댓글이 바뀌지 않는다
        Comment parent = comment.getParent();
        if (parent != null) {
            // 대댓글: 직접 지운다. 부모의 replies를 초기화하지 않았으므로 cascade가 삭제를 되살리지 않는다.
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

        CommentResponse response = CommentResponse.of(comment);
        postRepository.decrementCommentCount(postId, 1);   //댓글 수는 삭제되지 않은 댓글 수. 변경을 flush한 뒤 원자적으로 감소
        return response;
    }

    /*내가 쓴 댓글(삭제 표시된 댓글 제외)*/
    @Override
    @Transactional(readOnly = true)
    public Page<MyCommentResponse> getMyComments(Pageable pageable) {
        return commentRepository.findByUserId(SecurityUtil.getLoginUserId(), pageable);
    }

    //해당 게시글에 속한 댓글인지까지 확인. 삭제 표시된 댓글은 수정·삭제·답글 대상이 아니므로 없는 댓글로 본다
    private Comment findComment(Long postId, Long commentId) {
        return commentRepository.findCommentById(commentId)
                .filter(c -> c.getPost().getId().equals(postId))
                .filter(c -> !c.isDeleted())
                .orElseThrow(CommentException::notFound);
    }
}
