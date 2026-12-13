package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.user.constants.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** SecurityContext의 로그인 사용자 조회·권한 확인 */
public final class SecurityUtil {

    private SecurityUtil() {
    }

    /** 로그인한 사용자 ID. 인증되지 않았으면 AuthException */
    public static Long getLoginUserId() {
        return getLoginUserDetails().getUserId();
    }

    /** 로그인했으면 사용자 ID, 비로그인(공개 API의 익명 요청)이면 빈 값 */
    public static Optional<Long> findLoginUserId() {
        Authentication authentication = getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof CustomUserDetails userDetails)) {
            return Optional.empty();
        }
        return Optional.of(userDetails.getUserId());
    }

    /** 로그인한 사용자 본인인지(본인만 허용할 때) */
    public static boolean isCurrentUser(Long userId) {
        try {
            Long currentUserId = getLoginUserId();
            return currentUserId != null && currentUserId.equals(userId);
        } catch (AuthException e) {
            return false;
        }
    }

    /** 리소스의 소유자이거나 ADMIN인지(수정·삭제 권한 검사용) */
    public static boolean isOwnerOrAdmin(Long ownerId) {
        return isCurrentUser(ownerId) || hasRole(Role.ADMIN);
    }

    private static CustomUserDetails getLoginUserDetails() {
        Authentication authentication = getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw AuthException.unauthorizedAccess();
        }
        return (CustomUserDetails) authentication.getPrincipal();
    }

    private static boolean hasRole(Role role) {
        Authentication authentication = getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(AuthConstants.ROLE_PREFIX + role.name()));
    }

    private static Authentication getAuthentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
