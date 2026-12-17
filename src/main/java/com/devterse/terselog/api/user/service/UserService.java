package com.devterse.terselog.api.user.service;

import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserEdit;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.dto.response.UserResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface UserService {

    Long join(UserJoin request, String clientIp);
    UserResponse getUserById(Long id);
    Page<UserResponse> getAllUsers(Pageable pageable);
    void deleteUser(Long id);
    void editUser(Long id, UserEdit request);
    UserResponse getCurrentUser();
    void changeRole(Long id, Role role);
}
