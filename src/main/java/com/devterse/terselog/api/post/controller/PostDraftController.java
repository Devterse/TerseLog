package com.devterse.terselog.api.post.controller;

import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.post.dto.request.PostDraftSave;
import com.devterse.terselog.api.post.dto.response.PostDraftResponse;
import com.devterse.terselog.api.post.dto.response.PostDraftSummaryResponse;
import com.devterse.terselog.api.post.service.PostDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.devterse.terselog.api.post.constants.PostCode.*;

@Tag(name = "임시저장", description = "쓰는 중인 새 글. 본인 것만 보고 바꿀 수 있다(남의 것은 404).")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/drafts")
public class PostDraftController {

    private final PostDraftService postDraftService;

    @GetMapping
    @Operation(summary = "내 임시저장 목록", description = "최근에 저장한 순서로 모두 준다(페이지 없음).")
    public ResponseEntity<ResponseDto<List<PostDraftSummaryResponse>>> getList() {
        return ResponseDto.of(POST_DRAFT_RETRIEVED, postDraftService.getList()).toResponseEntity();
    }

    @GetMapping("/{draftId}")
    @Operation(summary = "임시저장 조회")
    public ResponseEntity<ResponseDto<PostDraftResponse>> get(@PathVariable Long draftId) {
        return ResponseDto.of(POST_DRAFT_RETRIEVED, postDraftService.get(draftId)).toResponseEntity();
    }

    @PostMapping
    @Operation(summary = "임시저장 등록", description = "제목·본문은 빈 문자열이어도 되고 boardId는 생략할 수 있다. 한 회원이 50개까지 둘 수 있다. data는 새 임시저장 id.")
    public ResponseEntity<ResponseDto<Long>> save(@Valid @RequestBody PostDraftSave request) {
        return ResponseDto.of(POST_DRAFT_CREATED, postDraftService.save(request)).toResponseEntity();
    }

    @PutMapping("/{draftId}")
    @Operation(summary = "임시저장 수정", description = "boardId를 생략하면 게시판을 고르지 않은 것으로 저장한다.")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long draftId, @Valid @RequestBody PostDraftSave request) {
        postDraftService.edit(draftId, request);
        return ResponseDto.of(POST_DRAFT_UPDATED).toResponseEntity();
    }

    @DeleteMapping("/{draftId}")
    @Operation(summary = "임시저장 삭제")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long draftId) {
        postDraftService.delete(draftId);
        return ResponseDto.of(POST_DRAFT_DELETED).toResponseEntity();
    }
}
