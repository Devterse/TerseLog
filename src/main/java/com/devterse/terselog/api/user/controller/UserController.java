package com.devterse.terselog.api.user.controller;

import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.user.dto.request.ChangePassword;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;
import com.devterse.terselog.api.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.devterse.terselog.api.user.constants.UserCode.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    //사용자 가입
    @PostMapping
    public ResponseEntity<ResponseDto<Void>> join(@Valid @RequestBody UserJoin request) {
        userService.join(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(USER_CREATED));
    }

    //사용자 조회
    @GetMapping("/{id}")
    public ResponseEntity<ResponseDto<UserResponse>> getUserById(@PathVariable Long id) {
        UserResponse userInfo = userService.getUserById(id);
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, userInfo));
    }

    //로그인한 사용자 정보 조회
    @GetMapping("/me")
    public ResponseEntity<ResponseDto<UserResponse>> getCurrentUser(@AuthenticationPrincipal CustomUserDetails userDetail) {
        UserResponse currentUser = userService.getCurrentUser(userDetail);
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, currentUser));
    }

    //사용자 목록
    @GetMapping
    public ResponseEntity<ResponseDto<List<UserResponse>>> getAllUsers() {
        List<UserResponse> userList = userService.getAllUsers();
        return ResponseEntity.ok(ResponseDto.of(USER_RETRIEVED, userList));
    }

    //사용자 삭제
    @DeleteMapping("/{id}")
    public ResponseEntity<ResponseDto<Void>> deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
        return ResponseEntity.ok(ResponseDto.of(USER_DELETED));
    }

    //사용자 수정
    @PutMapping("/{id}")
    public ResponseEntity<ResponseDto<Void>> updateUser(@PathVariable Long id, @Valid @RequestBody UserEdit request) {
        userService.editUser(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_UPDATED));
    }

    // 비밀번호 변경
    @PatchMapping("/{id}/password")
    public ResponseEntity<ResponseDto<Void>> changePassword(@PathVariable Long id,@Valid @RequestBody ChangePassword request) {
        userService.changePassword(id, request);
        return ResponseEntity.ok(ResponseDto.of(USER_PW_UPDATED));
    }
}
