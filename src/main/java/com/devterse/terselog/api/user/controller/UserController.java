package com.devterse.terselog.api.user.controller;

import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.comment.dto.response.MyCommentResponse;
import com.devterse.terselog.api.comment.service.CommentService;
import com.devterse.terselog.api.common.dto.PageResponse;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.service.PostService;
import com.devterse.terselog.api.user.dto.request.ChangePassword;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static com.devterse.terselog.api.comment.constants.CommentCode.COMMENT_RETRIEVED;
import static com.devterse.terselog.api.post.constants.PostCode.POST_RETRIEVED;
import static com.devterse.terselog.api.user.constants.UserCode.*;

@Tag(name = "회원", description = "회원가입, 회원 정보, 비밀번호 변경")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final PostService postService;
    private final CommentService commentService;

    //사용자 가입
    @PostMapping
    @Operation(summary = "회원가입")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Void>> join(@Valid @RequestBody UserJoin request) {
        userService.join(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(USER_CREATED));
    }

    //사용자 조회
    @GetMapping("/{id}")
    @Operation(summary = "회원 조회", description = "본인 또는 ADMIN만 조회할 수 있다.")
    public ResponseEntity<ResponseDto<UserResponse>> getUserById(@PathVariable Long id) {
        UserResponse userInfo = userService.getUserById(id);
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, userInfo));
    }

    //로그인한 사용자 정보 조회
    @GetMapping("/me")
    @Operation(summary = "내 정보 조회")
    public ResponseEntity<ResponseDto<UserResponse>> getCurrentUser(@AuthenticationPrincipal CustomUserDetails userDetail) {
        UserResponse currentUser = userService.getCurrentUser(userDetail);
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, currentUser));
    }

    //내가 쓴 글
    @GetMapping("/me/posts")
    @Operation(summary = "내 글 목록", description = "최신순. 페이징(page는 1부터, size 최대 100).")
    public ResponseEntity<ResponseDto<PageResponse<PostSummaryResponse>>> getMyPosts(@ParameterObject PagingDto pagingDto) {
        return ResponseEntity.ok(ResponseDto.of(POST_RETRIEVED, PageResponse.of(postService.getMyPosts(pagingDto.toPageable()))));
    }

    //내가 쓴 댓글
    @GetMapping("/me/comments")
    @Operation(summary = "내 댓글 목록", description = "최신순. 삭제 표시된 댓글은 빠진다. 페이징(page는 1부터, size 최대 100).")
    public ResponseEntity<ResponseDto<PageResponse<MyCommentResponse>>> getMyComments(@ParameterObject PagingDto pagingDto) {
        return ResponseEntity.ok(ResponseDto.of(COMMENT_RETRIEVED, PageResponse.of(commentService.getMyComments(pagingDto.toPageable()))));
    }

    //사용자 목록
    @GetMapping
    @Operation(summary = "전체 회원 목록", description = "ADMIN 전용. 탈퇴 회원 제외, 가입순(id). 페이징(page는 1부터, size 최대 100).")
    public ResponseEntity<ResponseDto<PageResponse<UserResponse>>> getAllUsers(@ParameterObject PagingDto pagingDto) {
        Page<UserResponse> userList = userService.getAllUsers(pagingDto.toPageable());
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, PageResponse.of(userList)));
    }

    //사용자 삭제
    @DeleteMapping("/{id}")
    @Operation(summary = "회원 탈퇴", description = "본인 또는 ADMIN. 회원 정보를 익명화하고 글·댓글은 \"탈퇴한 회원\" 이름으로 남긴다.")
    public ResponseEntity<ResponseDto<Void>> deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
        return ResponseEntity.ok(ResponseDto.of(USER_DELETED));
    }

    //사용자 수정
    @PutMapping("/{id}")
    @Operation(summary = "회원 정보 수정", description = "본인 또는 ADMIN.")
    public ResponseEntity<ResponseDto<Void>> updateUser(@PathVariable Long id, @Valid @RequestBody UserEdit request) {
        userService.editUser(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_UPDATED));
    }

    // 비밀번호 변경
    @PatchMapping("/{id}/password")
    @Operation(summary = "비밀번호 변경", description = "본인만. 변경하면 기존 Access/Refresh Token이 모두 무효가 된다.")
    public ResponseEntity<ResponseDto<Void>> changePassword(@PathVariable Long id,@Valid @RequestBody ChangePassword request) {
        userService.changePassword(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_PW_UPDATED));
    }
}
