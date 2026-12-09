package com.devterse.terselog.api.post.controller;

import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.service.PostService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static com.devterse.terselog.api.post.constant.PostCode.*;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/posts")
public class PostController {

    private final PostService postService;

    @GetMapping("/board/{boardId}")
    public ResponseEntity<ResponseDto<Page<PostResponse>>> getList(@PathVariable Long boardId, @ModelAttribute PostSearch searchDto, PagingDto pagingDto) {
        Page<PostResponse> list = postService.getList(boardId, searchDto, pagingDto.toPageable());
        return ResponseEntity.ok(ResponseDto.of(POST_RETRIEVED, list));
    }

    @GetMapping("/{postId}")
    public ResponseEntity<ResponseDto<PostResponse>> get(@PathVariable Long postId) {
        return ResponseEntity.ok(ResponseDto.of(POST_RETRIEVED, postService.get(postId)));
    }

    @PostMapping("/board/{boardId}")
    public ResponseEntity<ResponseDto<Void>> save(@PathVariable Long boardId, @Valid @RequestBody PostCreate postCreate) {
        postService.save(boardId, postCreate);
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(POST_CREATED));
    }

    @PutMapping("/{postId}")
    public ResponseEntity<ResponseDto<Void>> update(@PathVariable Long postId, @Valid @RequestBody PostEdit postEdit) {
        postService.edit(postId, postEdit);
        return ResponseEntity.ok(ResponseDto.of(POST_UPDATED));
    }

    @DeleteMapping("/{postId}")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable Long postId) {
        postService.delete(postId);
        return ResponseEntity.ok(ResponseDto.of(POST_DELETED));
    }
}
