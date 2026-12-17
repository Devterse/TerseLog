package com.devterse.terselog.api.user.controller;

import com.devterse.terselog.api.common.dto.PageResponse;
import com.devterse.terselog.api.common.dto.PagingDto;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.request.UserRoleUpdate;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static com.devterse.terselog.api.user.constants.UserCode.*;

@Tag(name = "회원", description = "회원가입, 회원 정보, 탈퇴, 권한 변경")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    //사용자 가입
    @PostMapping
    @Operation(summary = "회원가입", description = "가입한 이메일로 인증 메일을 보낸다. 인증 전에는 로그인할 수 없다(403 a022). "
            + "같은 IP의 가입 요청은 한도가 있다(429 u017).")
    @SecurityRequirements
    public ResponseEntity<ResponseDto<Long>> join(@Valid @RequestBody UserJoin request, HttpServletRequest httpRequest) {
        Long userId = userService.join(request, httpRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(USER_CREATED, userId));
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
    public ResponseEntity<ResponseDto<UserResponse>> getCurrentUser() {
        UserResponse currentUser = userService.getCurrentUser();
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, currentUser));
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
    @Operation(summary = "회원 탈퇴", description = "본인 또는 ADMIN. 회원 정보를 익명화하고 글·댓글은 \"탈퇴한 회원\" 이름으로 남긴다. "
            + "마지막 활성 관리자는 탈퇴할 수 없다(409 u016).")
    public ResponseEntity<ResponseDto<Void>> deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
        return ResponseEntity.ok(ResponseDto.of(USER_DELETED));
    }

    //사용자 수정
    @PutMapping("/{id}")
    @Operation(summary = "회원 프로필(닉네임) 수정", description = "본인 또는 ADMIN. 아이디·이메일은 계정 변경 API(PATCH /api/v1/users/{id}/account)로 바꾼다.")
    public ResponseEntity<ResponseDto<Void>> updateUser(@PathVariable Long id, @Valid @RequestBody UserEdit request) {
        userService.editUser(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_UPDATED));
    }

    //사용자 권한 변경
    @PatchMapping("/{id}/role")
    @Operation(summary = "회원 권한 변경", description = "ADMIN 전용. 역할을 USER 또는 ADMIN 하나로 바꾼다. 자신의 권한은 바꿀 수 없다(403 u015). "
            + "같은 역할이면 변경 없이 성공한다. 관리자 권한을 회수하면 대상의 기존 토큰(Access·Refresh)이 모두 무효화된다.")
    public ResponseEntity<ResponseDto<Void>> changeRole(@PathVariable Long id, @Valid @RequestBody UserRoleUpdate request) {
        userService.changeRole(id, request.getRole());
        return ResponseEntity.ok(ResponseDto.of(USER_ROLE_UPDATED));
    }
}
