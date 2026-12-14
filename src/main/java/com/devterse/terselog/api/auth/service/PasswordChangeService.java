package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.dto.request.ChangePassword;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository;
import com.devterse.terselog.api.auth.repository.AttemptLimitRepository.AttemptResult;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 비밀번호 변경. 시도 제한·세션 무효화를 쓰는 자격 증명 관리라 auth에 둔다
 * (CLAUDE.md 패키지 구조 규칙: A의 흐름이 B의 정책·저장소를 쓰면 B로 옮긴다). URL은 회원 아래 그대로다.
 * 응답 코드(u009·u010·u013 등)는 API 계약이라 바꾸지 않고 user의 코드를 쓴다(auth → user는 허용 방향).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordChangeService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AttemptLimitRepository attemptLimitRepository;
    private final SessionRevocationService sessionRevocationService;

    //비밀번호 변경 (본인만)
    @Transactional
    public void changePassword(Long id, ChangePassword request) {
        if (!SecurityUtil.isCurrentUser(id)) {
            throw AuthException.accessDenied();
        }
        User user = userRepository.findByIdAndDeletedFalse(id).orElseThrow(UserException::notFound);

        // 탈취한 Access Token으로 현재 비밀번호를 무작위 대입하지 못하게, 비교 전에 시도를 먼저 센다(로그인 잠금과 같은 한도·기간).
        // 실패는 여기서 이미 셌으므로 따로 기록하지 않고, 확인에 성공하면 초기화한다.
        // 한도를 처음 넘으면 그 회원의 모든 세션을 끊는다. 토큰을 탈취한 쪽이 일부러 틀려 잠금을 유지하는 것을 막기 위해서다
        // (탈취자도 쫓겨나고, 본인은 다시 로그인한 뒤 잠금이 풀리면 바꿀 수 있다).
        // 이 요청은 429 예외로 롤백되므로 세션 무효화는 별도 트랜잭션(REQUIRES_NEW)으로 먼저 커밋한다.
        // 무효화에 실패해도(동시 수정 충돌 등) Refresh Token만이라도 지우고 잠금 응답은 그대로 보낸다.
        String attemptKey = AttemptLimitRepository.passwordChangeKey(id);
        AttemptResult attempt = attemptLimitRepository.attempt(attemptKey);
        if (attempt != AttemptResult.ALLOWED) {
            if (attempt == AttemptResult.LOCKED_NOW) {
                log.warn("비밀번호 변경 시도 한도 초과: userId={}", id);
                sessionRevocationService.revokeAllSessionsOrDeleteRefresh(id);
            }
            throw UserException.passwordChangeLocked();
        }
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw UserException.passwordIncorrect();
        }
        attemptLimitRepository.reset(attemptKey);

        user.changePassword(passwordEncoder.encode(request.getNewPassword()));
        // 기존 세션을 모두 끊는다: Access Token은 버전 불일치로, Refresh Token은 일괄 삭제로 무효화한다.
        // 일괄 삭제는 커밋 후에 실행하므로 롤백(@Version 충돌 등)되면 세션이 끊기지 않는다.
        // 커밋과 일괄 삭제 사이에 /refresh로 새로 저장된 토큰은 저장된 버전 불일치로 거부된다(AuthService).
        // 회원 정보 수정과 동시에 실행되면 User의 @Version으로 한쪽이 409가 되어 password·tokenVersion이 덮어써지지 않는다.
        user.increaseTokenVersion();
        sessionRevocationService.deleteRefreshTokensAfterCommit(id);
    }
}
