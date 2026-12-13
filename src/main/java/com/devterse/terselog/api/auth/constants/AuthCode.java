package com.devterse.terselog.api.auth.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum AuthCode implements CodeData {

    LOGIN_SUCCESS("a000", HttpStatus.OK, "로그인이 성공적으로 완료되었습니다."),
    LOGIN_FAILURE("a001", HttpStatus.UNAUTHORIZED, "로그인에 실패하였습니다. 사용자 정보를 확인하세요."),
    LOGOUT_SUCCESS("a002", HttpStatus.OK, "로그아웃이 성공적으로 완료되었습니다."),
    REFRESH_TOKEN_INVALID("a007", HttpStatus.UNAUTHORIZED, "Refresh Token이 유효하지 않습니다."),
    ACCESS_TOKEN_SUCCESS("a008", HttpStatus.OK, "Access Token 갱신 완료되었습니다."),
    TOKEN_INVALID("a009", HttpStatus.UNAUTHORIZED, "유효하지 않은 인증 정보입니다. 다시 로그인하세요."),
    UNAUTHORIZED_ACCESS("a012", HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    ACCESS_DENIED("a013", HttpStatus.FORBIDDEN, "권한이 없습니다."),
    LOGIN_LOCKED("a014", HttpStatus.TOO_MANY_REQUESTS, "로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도하세요."),
    REFRESH_TOKEN_REUSED("a015", HttpStatus.UNAUTHORIZED, "이미 사용된 Refresh Token입니다. 보안을 위해 모든 기기에서 로그아웃되었습니다. 다시 로그인하세요.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
