package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.user.dto.request.ChangePassword;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserService {

    UserResponse join(UserJoin request);
    UserResponse getUserById(Long id);
    Page<UserResponse> getAllUsers(Pageable pageable);
    void deleteUser(Long id);
    UserResponse editUser(Long id, UserEdit request);
    UserResponse changePassword(Long id, ChangePassword request);
    UserResponse getCurrentUser(CustomUserDetails userDetails);
}
