package com.devterse.terselog.api.post.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springdoc.core.annotations.ParameterObject;
import com.devterse.terselog.api.common.dto.PageResponse;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static com.devterse.terselog.api.post.constants.PostCode.*;

@Tag(name = "게시글", description = "게시글 CRUD, 검색·정렬·페이징")
@RestController
@RequiredArgsConstructor
// 게시판별 목록·등록(/boards/{boardId}/posts)도 자원이 게시글이라 이 컨트롤러에 둔다(URL과 패키지 위치는 별개)
@RequestMapping("/api/v1")
public class PostController {

    private final PostService postService;

    @GetMapping("/boards/{boardId}/posts")
    @Operation(summary = "게시글 목록", description = "검색(searchType: TITLE·CONTENT, 없으면 둘 다), 정렬(sortType, 기본 RECENT), 페이징(page는 1부터, size 최대 100). 본문 대신 마크다운 기호를 걷어낸 앞 100자 미리보기(preview, 일반 텍스트)를 준다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PageResponse<PostSummaryResponse>>> getList(@PathVariable Long boardId, @ParameterObject @Valid @ModelAttribute PostSearch searchDto, @ParameterObject PagingDto pagingDto) {
        Page<PostSummaryResponse> list = postService.getList(boardId, searchDto, pagingDto.toPageable());
        return ResponseEntity.ok(ResponseDto.of(POST_RETRIEVED, PageResponse.of(list)));
    }

    @GetMapping("/posts/{postId}")
    @Operation(summary = "게시글 조회", description = "같은 조회자(회원 ID, 비로그인은 IP)의 재조회는 24시간 동안 조회수를 올리지 않는다. liked는 로그인 사용자의 좋아요 여부(비로그인은 false).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PostResponse>> get(@PathVariable Long postId, HttpServletRequest request) {
        // 비로그인 조회자 구분용. 프록시 뒤라면 server.forward-headers-strategy 설정이 있어야 실제 클라이언트 IP가 된다
        return ResponseEntity.ok(ResponseDto.of(POST_RETRIEVED, postService.get(postId, request.getRemoteAddr())));
    }

    @PostMapping("/boards/{boardId}/posts")
    @Operation(summary = "게시글 등록", description = "본문은 마크다운 원문이다(서버는 HTML을 거르지 않으며, 화면에 그릴 때 프론트가 거른다). data는 새 게시글 id.")
    public ResponseEntity<ResponseDto<Long>> save(@PathVariable Long boardId, @Valid @RequestBody PostCreate postCreate) {
        Long postId = postService.save(boardId, postCreate);
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(POST_CREATED, postId));
    }

    @PutMapping("/posts/{postId}")
    @Operation(summary = "게시글 수정", description = "작성자 또는 ADMIN.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long postId, @Valid @RequestBody PostEdit postEdit) {
        postService.edit(postId, postEdit);
        return ResponseEntity.ok(ResponseDto.of(POST_UPDATED));
    }

    @DeleteMapping("/posts/{postId}")
    @Operation(summary = "게시글 삭제", description = "작성자 또는 ADMIN. 댓글·좋아요도 함께 삭제된다.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long postId) {
        postService.delete(postId);
        return ResponseEntity.ok(ResponseDto.of(POST_DELETED));
    }

    @PostMapping("/posts/{postId}/likes")
    @Operation(summary = "좋아요", description = "이미 눌렀으면 상태를 바꾸지 않는다. 좋아요 여부와 현재 좋아요 수를 돌려준다.")
    public ResponseEntity<ResponseDto<PostLikeResponse>> like(@PathVariable Long postId) {
        return ResponseEntity.ok(ResponseDto.of(POST_LIKED, postService.like(postId)));
    }

    @DeleteMapping("/posts/{postId}/likes")
    @Operation(summary = "좋아요 취소", description = "누르지 않은 상태면 상태를 바꾸지 않는다. 좋아요 여부와 현재 좋아요 수를 돌려준다.")
    public ResponseEntity<ResponseDto<PostLikeResponse>> unlike(@PathVariable Long postId) {
        return ResponseEntity.ok(ResponseDto.of(POST_UNLIKED, postService.unlike(postId)));
    }
}
