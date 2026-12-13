package com.devterse.terselog.api.comment.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springdoc.core.annotations.ParameterObject;
import com.devterse.terselog.api.comment.dto.request.CommentCreate;
import com.devterse.terselog.api.comment.dto.request.CommentEdit;
import com.devterse.terselog.api.comment.dto.response.CommentResponse;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.common.dto.PageResponse;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static com.devterse.terselog.api.comment.constants.CommentCode.*;

@Tag(name = "댓글", description = "댓글·대댓글")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/posts/{postId}/comments")
public class CommentController {

    private final CommentService commentService;

    /*부모 댓글 조회*/
    @GetMapping
    @Operation(summary = "댓글 목록", description = "최신순. replyCount는 대댓글 수. 삭제 표시된 댓글은 deleted=true, user=null로 내려간다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PageResponse<CommentResponse>>> getParentComments(@PathVariable Long postId, @ParameterObject PagingDto pagingDto) {
        Pageable pageable = pagingDto.toPageable();
        Page<CommentResponse> parentComments = commentService.getParentComments(postId, pageable);
        return ResponseEntity.ok(ResponseDto.of(COMMENT_RETRIEVED, PageResponse.of(parentComments)));
    }

    /*부모 댓글의 대댓글*/
    @GetMapping("/{commentId}/replies")
    @Operation(summary = "대댓글 목록", description = "오래된 순.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PageResponse<CommentResponse>>> getReplies(@PathVariable Long postId, @PathVariable Long commentId, @ParameterObject PagingDto pagingDto) {
        Pageable pageable = pagingDto.toPageable();
        Page<CommentResponse> replies = commentService.getReplies(postId, commentId, pageable);
        return ResponseEntity.ok(ResponseDto.of(COMMENT_RETRIEVED, PageResponse.of(replies)));
    }

    //댓글 등록
    @PostMapping
    @Operation(summary = "댓글·대댓글 등록", description = "parentId를 주면 대댓글. 대댓글의 대댓글은 최상위 댓글에 붙는다. data는 새 댓글 id.")
    public ResponseEntity<ResponseDto<Long>> addComment(@PathVariable Long postId, @RequestBody @Valid CommentCreate request) {
        Long commentId = commentService.addComment(postId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(COMMENT_CREATED, commentId));
    }

    //댓글 수정
    @PutMapping("/{commentId}")
    @Operation(summary = "댓글 수정", description = "작성자 또는 ADMIN.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long postId, @PathVariable Long commentId, @RequestBody @Valid CommentEdit commentEdit) {
        commentService.edit(postId, commentId, commentEdit);
        return ResponseEntity.ok(ResponseDto.of(COMMENT_UPDATED));
    }

    //댓글 삭제
    @DeleteMapping("/{commentId}")
    @Operation(summary = "댓글 삭제", description = "작성자 또는 ADMIN. 대댓글이 있으면 삭제 표시만 하고 대댓글은 남긴다.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long postId, @PathVariable Long commentId) {
        commentService.delete(postId, commentId);
        return ResponseEntity.ok(ResponseDto.of(COMMENT_DELETED));
    }
}