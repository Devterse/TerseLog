package com.miniware.blog.api.auth.security;

import com.miniware.blog.api.auth.exception.AuthException;
import com.miniware.blog.api.auth.model.CustomUserDetails;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public class SecurityUtil {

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
     * 현재 로그인한 사용자의 사용자명을 반환합니다.
     * 
     * @return 현재 로그인한 사용자의 사용자명
     * @throws AuthException 인증되지 않은 사용자인 경우
     */
    public static String getLoginUsername() {
        return getLoginUserDetails().getUsername();
    }

    /**
     * 현재 로그인한 사용자의 이메일을 반환합니다.
     * 
     * @return 현재 로그인한 사용자의 이메일
     * @throws AuthException 인증되지 않은 사용자인 경우
     */
    public static String getLoginUserEmail() {
        return getLoginUserDetails().getEmail();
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
     * 현재 사용자가 인증되어 있는지 확인합니다.
     * 
     * <p>이 메서드는 예외를 발생시키지 않고 단순히 인증 상태만 확인합니다.</p>
     * 
     * @return 인증된 사용자면 true, 그렇지 않으면 false
     */
    public static boolean isAuthenticated() {
        try {
            Authentication authentication = getAuthentication();
            return authentication != null && 
                   authentication.isAuthenticated() && 
                   authentication.getPrincipal() instanceof CustomUserDetails;
        } catch (Exception e) {
            return false;
        }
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
     * SecurityContext에서 Authentication 객체를 가져옵니다.
     * 
     * <p>이 메서드는 내부적으로만 사용되며, null 체크를 위해 분리했습니다.</p>
     * 
     * @return 현재 SecurityContext의 Authentication 객체 (null 가능)
     */
    private static Authentication getAuthentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    /**
     * SecurityContext를 초기화합니다.
     * 
     * <p>주로 테스트 환경에서 사용되거나, 특별한 경우에 인증 정보를 초기화할 때 사용합니다.</p>
     * 
     * <p><b>주의:</b> 이 메서드는 신중하게 사용해야 합니다.</p>
     */
    public static void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }
}
