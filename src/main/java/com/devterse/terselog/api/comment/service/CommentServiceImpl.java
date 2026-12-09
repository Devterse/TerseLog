package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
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
        return parentComments.map(CommentResponse::of);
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
        User user = userRepository.findById(userId).orElseThrow(UserException::notFound);
        Post post = postRepository.findById(postId).orElseThrow(PostException::notFound);

        Comment parent = null;
        if (request.getParentId() != null) { //대댓글
            parent = findComment(postId, request.getParentId());
            if (parent.getParent() != null) {   //대댓글의 대댓글은 최상위 댓글에 연결 (1단계 깊이 유지)
                parent = parent.getParent();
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
        Comment comment = findComment(postId, commentId);

        if (!SecurityUtil.isOwnerOrAdmin(comment.getUser().getId())) {
            throw CommentException.deleteForbidden();
        }
        CommentResponse response = CommentResponse.of(comment);
        int deletedCount = 1 + comment.getReplies().size();   //대댓글도 cascade로 함께 삭제됨

        commentRepository.delete(comment);
        postRepository.decrementCommentCount(postId, deletedCount);   //삭제를 flush한 뒤 원자적으로 감소
        return response;
    }

    //해당 게시글에 속한 댓글인지까지 확인
    private Comment findComment(Long postId, Long commentId) {
        return commentRepository.findCommentById(commentId)
                .filter(c -> c.getPost().getId().equals(postId))
                .orElseThrow(CommentException::notFound);
    }
}
