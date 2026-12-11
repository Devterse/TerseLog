package com.devterse.terselog.api.comment.service;

import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CommentService {

    Page<CommentResponse> getParentComments(Long postId, Pageable pageable);

    Page<CommentResponse> getReplies(Long postId, Long parentId, Pageable pageable);

    CommentResponse addComment(Long postId, CommentCreate comment);

    CommentResponse edit(Long postId, Long commentId, CommentEdit request);

    CommentResponse delete(Long postId, Long commentId);

    Page<MyCommentResponse> getMyComments(Pageable pageable);
}
