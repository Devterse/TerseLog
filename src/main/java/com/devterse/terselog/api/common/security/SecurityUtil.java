package com.devterse.terselog.api.common.security;

import com.devterse.terselog.api.common.exception.CustomException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * SecurityContext의 로그인 사용자 조회·권한 확인. 모든 도메인이 쓰므로 common에 두고 다른 패키지를 의존하지 않는다.
 * 인증되지 않았으면 {@link SecurityCode#UNAUTHORIZED_ACCESS}(a012)로 거부한다.
 */
public final class SecurityUtil {

    /**
     * ADMIN 권한 이름. 권한은 auth가 {@code AuthConstants.ROLE_PREFIX + Role.name()}으로 만든다
     * (CustomUserDetailsService). common은 user·auth를 모르므로 값을 여기 두고, 둘이 같은지는 SecurityUtilTest가 확인한다.
     */
    public static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    private SecurityUtil() {
    }

    /** 로그인한 사용자 ID. 인증되지 않았으면 a012 */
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
        } catch (CustomException e) {
            return false;
        }
    }

    /** 리소스의 소유자이거나 ADMIN인지(수정·삭제 권한 검사용) */
    public static boolean isOwnerOrAdmin(Long ownerId) {
        return isCurrentUser(ownerId) || isAdmin();
    }

    private static CustomUserDetails getLoginUserDetails() {
        Authentication authentication = getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw CustomException.of(SecurityCode.UNAUTHORIZED_ACCESS);
        }
        return (CustomUserDetails) authentication.getPrincipal();
    }

    private static boolean isAdmin() {
        Authentication authentication = getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(ADMIN_AUTHORITY));
    }

    private static Authentication getAuthentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
