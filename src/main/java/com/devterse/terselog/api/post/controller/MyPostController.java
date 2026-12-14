package com.devterse.terselog.api.post.controller;

import com.devterse.terselog.api.common.dto.PageResponse;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.service.PostService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.devterse.terselog.api.post.constants.PostCode.POST_RETRIEVED;

/**
 * 로그인 회원 기준의 게시글 조회. URL은 회원 아래(/users/me)지만 자원이 게시글이라 post 패키지에 둔다
 * (CLAUDE.md 패키지 구조 규칙: 컨트롤러는 자원의 도메인에 둔다).
 */
@Tag(name = "게시글")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users/me")
public class MyPostController {

    private final PostService postService;

    //내가 쓴 글
    @GetMapping("/posts")
    @Operation(summary = "내 글 목록", description = "최신순. 페이징(page는 1부터, size 최대 100).")
    public ResponseEntity<ResponseDto<PageResponse<PostSummaryResponse>>> getMyPosts(@ParameterObject PagingDto pagingDto) {
        return ResponseEntity.ok(ResponseDto.of(POST_RETRIEVED, PageResponse.of(postService.getMyPosts(pagingDto.toPageable()))));
    }
}
