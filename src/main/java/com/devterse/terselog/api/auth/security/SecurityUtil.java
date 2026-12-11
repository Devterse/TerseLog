package com.devterse.terselog.api.auth.security;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.model.CustomUserDetails;
import com.devterse.terselog.api.user.constants.Role;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

public final class SecurityUtil {

    private SecurityUtil() {
    }

    /**
     * 현재 로그인한 사용자의 ID를 반환합니다.
     * 
     * @return 현재 로그인한 사용자의 ID
     * @throws AuthException 인증되지 않은 사용자인 경우
     */
    public static Long getLoginUserId() {
        return getLoginUserDetails().getUserId();
    }

    /**
     * 로그인했으면 사용자 ID를, 비로그인(공개 API의 익명 요청)이면 빈 값을 반환합니다.
     */
    public static Optional<Long> findLoginUserId() {
        Authentication authentication = getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof CustomUserDetails userDetails)) {
            return Optional.empty();
        }
        return Optional.of(userDetails.getUserId());
    }

    /**
     * 현재 로그인한 사용자의 전체 정보를 담은 CustomUserDetails 객체를 반환합니다.
     * 
     * <p>이 메서드는 다른 모든 사용자 정보 조회 메서드의 기반이 되는 핵심 메서드입니다.</p>
     * 
     * @return 현재 인증된 사용자의 CustomUserDetails 객체
     * @throws AuthException 인증되지 않은 사용자이거나 인증 정보가 없는 경우
     */
    public static CustomUserDetails getLoginUserDetails() {
        Authentication authentication = getAuthentication();
        
        if (authentication == null || !authentication.isAuthenticated()) {
            throw AuthException.unauthorizedAccess();
        }

        return (CustomUserDetails) authentication.getPrincipal();
    }

    /**
     * 현재 요청이 특정 사용자의 것인지 확인합니다.
     * 
     * <p>본인의 정보에만 접근할 수 있도록 제한할 때 유용합니다.</p>
     * 
     * @param userId 확인할 사용자 ID
     * @return 현재 사용자의 ID와 일치하면 true, 그렇지 않으면 false
     */
    public static boolean isCurrentUser(Long userId) {
        try {
            Long currentUserId = getLoginUserId();
            return currentUserId != null && currentUserId.equals(userId);
        } catch (AuthException e) {
            return false;
        }
    }

    /**
     * 현재 사용자가 특정 권한을 가지고 있는지 확인합니다.
     */
    public static boolean hasRole(Role role) {
        Authentication authentication = getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(AuthConstants.ROLE_PREFIX + role.name()));
    }

    /**
     * 현재 사용자가 리소스의 소유자이거나 ADMIN인지 확인합니다. (수정·삭제 권한 검사용)
     */
    public static boolean isOwnerOrAdmin(Long ownerId) {
        return isCurrentUser(ownerId) || hasRole(Role.ADMIN);
    }

    /**
     * SecurityContext에서 Authentication 객체를 가져옵니다.
     * 
     * <p>이 메서드는 내부적으로만 사용되며, null 체크를 위해 분리했습니다.</p>
     * 
     * @return 현재 SecurityContext의 Authentication 객체 (null 가능)
     */
    private static Authentication getAuthentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

}
