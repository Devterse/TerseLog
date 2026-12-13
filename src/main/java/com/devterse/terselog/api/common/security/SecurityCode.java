package com.devterse.terselog.api.common.security;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 모든 도메인이 쓰는 인증·권한 응답 코드. 로그인 여부·본인/ADMIN 확인({@link SecurityUtil})은 모든 도메인이 쓰므로
 * auth가 아니라 common에 둔다(CLAUDE.md 패키지 구조 규칙: 여러 도메인이 쓰는 도구는 common).
 * 코드 값(a012·a013)은 API 계약이라 auth에 있을 때와 같게 유지한다(클라이언트 규칙: a012면 토큰 갱신 후 재시도·재연결).
 */
@Getter
@RequiredArgsConstructor
public enum SecurityCode implements CodeData {

    UNAUTHORIZED_ACCESS("a012", HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    ACCESS_DENIED("a013", HttpStatus.FORBIDDEN, "권한이 없습니다.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
