package com.devterse.terselog.api.comment.controller;

import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.common.dto.PageResponse;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.devterse.terselog.api.comment.constants.CommentCode.COMMENT_RETRIEVED;

/**
 * 로그인 회원 기준의 댓글 조회. URL은 회원 아래(/users/me)지만 자원이 댓글이라 comment 패키지에 둔다
 * (CLAUDE.md 패키지 구조 규칙: 컨트롤러는 자원의 도메인에 둔다).
 */
@Tag(name = "댓글")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users/me")
public class MyCommentController {

    private final CommentService commentService;

    //내가 쓴 댓글
    @GetMapping("/comments")
    @Operation(summary = "내 댓글 목록", description = "최신순. 삭제 표시된 댓글은 빠진다. 페이징(page는 1부터, size 최대 100).")
    public ResponseEntity<ResponseDto<PageResponse<MyCommentResponse>>> getMyComments(@ParameterObject PagingDto pagingDto) {
        return ResponseEntity.ok(ResponseDto.of(COMMENT_RETRIEVED, PageResponse.of(commentService.getMyComments(pagingDto.toPageable()))));
    }
}
