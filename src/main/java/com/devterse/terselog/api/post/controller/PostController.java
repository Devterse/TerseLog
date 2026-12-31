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
import com.devterse.terselog.api.post.dto.request.PostSearchAll;
import com.devterse.terselog.api.post.dto.response.AdjacentPostsResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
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
    @Operation(summary = "게시글 목록", description = "검색(searchType: TITLE·CONTENT, 없으면 둘 다), 정렬(sortType, 기본 RECENT), 페이징(page는 1부터, size 최대 100). 본문 대신 마크다운 기호를 걷어낸 앞 100자 미리보기(preview, 일반 텍스트)를 준다. 나만 보기 글(visibility=PRIVATE)은 작성자에게만 보인다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PageResponse<PostSummaryResponse>>> getList(@PathVariable Long boardId, @ParameterObject @Valid @ModelAttribute PostSearch searchDto, @ParameterObject PagingDto pagingDto) {
        Page<PostSummaryResponse> list = postService.getList(boardId, searchDto, pagingDto.toPageable());
        return ResponseDto.of(POST_RETRIEVED, PageResponse.of(list)).toResponseEntity();
    }

    @GetMapping("/posts")
    @Operation(summary = "모든 게시판의 게시글 목록", description = "모든 게시판의 글을 최근순으로 준다(정렬은 고를 수 없다). keyValue를 주면 제목이나 본문에 그 말이 있는 글만 준다. 페이징과 미리보기, 나만 보기 글을 다루는 방식은 게시판 목록과 같다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PageResponse<PostSummaryResponse>>> getAll(@ParameterObject @Valid @ModelAttribute PostSearchAll searchDto, @ParameterObject PagingDto pagingDto) {
        Page<PostSummaryResponse> list = postService.getAll(searchDto, pagingDto.toPageable());
        return ResponseDto.of(POST_RETRIEVED, PageResponse.of(list)).toResponseEntity();
    }

    @GetMapping("/posts/{postId}")
    @Operation(summary = "게시글 조회", description = "같은 조회자(회원 ID, 비로그인은 IP)의 재조회는 24시간 동안 조회수를 올리지 않는다. countView=false면 조회수를 올리지 않는다(화면 서버가 공유 미리보기용으로 읽을 때, viewCnt는 저장된 값). 남의 나만 보기 글은 ADMIN이라도 404.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<PostResponse>> get(@PathVariable Long postId, @RequestParam(defaultValue = "true") boolean countView, HttpServletRequest request) {
        if (!countView) {
            return ResponseDto.of(POST_RETRIEVED, postService.getWithoutView(postId)).toResponseEntity();
        }
        // 비로그인 조회자 구분용. 프록시 뒤라면 server.request.header.forwarded.strategy 설정이 있어야 실제 클라이언트 IP가 된다
        return ResponseDto.of(POST_RETRIEVED, postService.get(postId, request.getRemoteAddr())).toResponseEntity();
    }

    @GetMapping("/posts/{postId}/adjacent")
    @Operation(summary = "이전 글·다음 글", description = "같은 게시판에서 바로 전에 쓴 글(previous)과 바로 뒤에 쓴 글(next)의 번호와 제목. 없으면 null. 볼 수 없는 글은 건너뛴다.")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<AdjacentPostsResponse>> getAdjacent(@PathVariable Long postId) {
        return ResponseDto.of(POST_RETRIEVED, postService.getAdjacent(postId)).toResponseEntity();
    }

    @PostMapping("/boards/{boardId}/posts")
    @Operation(summary = "게시글 등록", description = "본문은 마크다운 원문이다(서버는 HTML을 거르지 않으며, 화면에 그릴 때 프론트가 거른다). draftId(선택)를 주면 그 임시저장을 함께 지운다. visibility(선택)를 생략하면 PUBLIC. data는 새 게시글 id.")
    public ResponseEntity<ResponseDto<Long>> save(@PathVariable Long boardId, @Valid @RequestBody PostCreate postCreate) {
        Long postId = postService.save(boardId, postCreate);
        return ResponseDto.of(POST_CREATED, postId).toResponseEntity();
    }

    @PutMapping("/posts/{postId}")
    @Operation(summary = "게시글 수정", description = "작성자 또는 ADMIN. visibility를 생략하면 지금 값을 유지하고, 바꾸는 것은 작성자만 할 수 있다.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long postId, @Valid @RequestBody PostEdit postEdit) {
        postService.edit(postId, postEdit);
        return ResponseDto.of(POST_UPDATED).toResponseEntity();
    }

    @DeleteMapping("/posts/{postId}")
    @Operation(summary = "게시글 삭제", description = "작성자 또는 ADMIN. 댓글도 함께 삭제된다.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long postId) {
        postService.delete(postId);
        return ResponseDto.of(POST_DELETED).toResponseEntity();
    }
}
