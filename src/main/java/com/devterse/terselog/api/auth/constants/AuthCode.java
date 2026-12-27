package com.devterse.terselog.api.auth.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
// a012(인증 필요)·a013(권한 없음)은 모든 도메인이 쓰므로 common의 SecurityCode에 있다
public enum AuthCode implements CodeData {

    LOGIN_SUCCESS("a000", HttpStatus.OK, "로그인이 성공적으로 완료되었습니다."),
    LOGIN_FAILURE("a001", HttpStatus.UNAUTHORIZED, "로그인에 실패하였습니다. 이메일과 비밀번호를 확인하세요."),
    LOGOUT_SUCCESS("a002", HttpStatus.OK, "로그아웃이 성공적으로 완료되었습니다."),
    REFRESH_TOKEN_INVALID("a007", HttpStatus.UNAUTHORIZED, "Refresh Token이 유효하지 않습니다."),
    ACCESS_TOKEN_SUCCESS("a008", HttpStatus.OK, "Access Token 갱신 완료되었습니다."),
    TOKEN_INVALID("a009", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 유효하지 않습니다."),
    LOGIN_LOCKED("a014", HttpStatus.TOO_MANY_REQUESTS, "로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도하세요."),
    REFRESH_TOKEN_REUSED("a015", HttpStatus.UNAUTHORIZED, "이미 사용된 Refresh Token입니다. 보안을 위해 모든 기기에서 로그아웃되었습니다. 다시 로그인하세요."),
    LOGOUT_ALL_SUCCESS("a016", HttpStatus.OK, "모든 기기에서 로그아웃되었습니다."),
    // 가입 여부를 알려 주지 않도록, 계정이 없어도 같은 응답을 준다
    PASSWORD_RESET_REQUESTED("a017", HttpStatus.OK, "입력한 이메일로 가입된 계정이 있으면 비밀번호 재설정 메일을 보냈습니다."),
    PASSWORD_RESET_TOKEN_INVALID("a018", HttpStatus.BAD_REQUEST, "비밀번호 재설정 링크가 유효하지 않거나 만료되었습니다. 다시 요청하세요."),
    PASSWORD_RESET_SUCCESS("a019", HttpStatus.OK, "비밀번호가 재설정되었습니다. 새 비밀번호로 로그인하세요."),
    PASSWORD_RESET_RATE_LIMITED("a020", HttpStatus.TOO_MANY_REQUESTS, "비밀번호 재설정 요청이 너무 많습니다. 나중에 다시 시도하세요."),
    PASSWORD_RESET_UNAVAILABLE("a021", HttpStatus.SERVICE_UNAVAILABLE, "지금은 비밀번호 재설정 메일을 보낼 수 없습니다. 관리자에게 문의하세요."),
    EMAIL_NOT_VERIFIED("a022", HttpStatus.FORBIDDEN, "이메일 인증이 필요합니다. 가입한 이메일의 인증 링크를 확인하거나 인증 메일을 다시 요청하세요."),
    EMAIL_VERIFICATION_REQUESTED("a023", HttpStatus.OK, "입력한 이메일로 인증이 필요한 계정이 있으면 인증 메일을 보냈습니다."),
    EMAIL_VERIFIED("a024", HttpStatus.OK, "이메일이 인증되었습니다. 로그인하세요."),
    EMAIL_VERIFICATION_TOKEN_INVALID("a025", HttpStatus.BAD_REQUEST, "이메일 인증 링크가 유효하지 않거나 만료되었습니다. 인증 메일을 다시 요청하세요."),
    EMAIL_VERIFICATION_RATE_LIMITED("a026", HttpStatus.TOO_MANY_REQUESTS, "인증 메일 요청이 너무 많습니다. 나중에 다시 시도하세요."),
    EMAIL_VERIFICATION_UNAVAILABLE("a027", HttpStatus.SERVICE_UNAVAILABLE, "지금은 인증 메일을 보낼 수 없습니다. 관리자에게 문의하세요."),
    OAUTH_PROVIDERS_RETRIEVED("a028", HttpStatus.OK, "소셜 로그인 정보를 조회했습니다."),
    OAUTH_STARTED("a029", HttpStatus.OK, "소셜 로그인 화면으로 이동하세요."),
    OAUTH_SIGNUP_REQUIRED("a030", HttpStatus.OK, "처음 오셨네요. 닉네임을 정하면 가입이 끝납니다."),
    OAUTH_SIGNUP_SUCCESS("a031", HttpStatus.CREATED, "가입하고 로그인했습니다."),
    OAUTH_REQUEST_INVALID("a032", HttpStatus.BAD_REQUEST, "로그인 요청이 만료되었거나 올바르지 않습니다. 처음부터 다시 시도하세요."),
    OAUTH_EMAIL_UNAVAILABLE("a033", HttpStatus.BAD_REQUEST, "확인된 이메일을 받지 못했습니다. 구글·GitHub에서 이메일을 인증한 뒤 다시 시도하세요."),
    // 이 이메일의 주인임을 제공자가 확인한 사람에게만 보인다
    OAUTH_EMAIL_NOT_VERIFIED("a034", HttpStatus.CONFLICT, "같은 이메일로 만든 계정이 있지만 이메일 인증이 끝나지 않았습니다. 비밀번호 찾기로 새 비밀번호를 정하면 인증도 함께 끝납니다. 그 뒤에 다시 시도하세요."),
    OAUTH_SIGNUP_TOKEN_INVALID("a035", HttpStatus.BAD_REQUEST, "가입 시간이 지났거나 가입 정보가 올바르지 않습니다. 처음부터 다시 시도하세요."),
    OAUTH_UNAVAILABLE("a036", HttpStatus.SERVICE_UNAVAILABLE, "지금은 이 방법으로 로그인할 수 없습니다. 잠시 후 다시 시도하거나 이메일로 로그인하세요."),
    OAUTH_RATE_LIMITED("a037", HttpStatus.TOO_MANY_REQUESTS, "소셜 로그인 요청이 너무 많습니다. 나중에 다시 시도하세요."),
    OAUTH_ACCOUNT_MISMATCH("a038", HttpStatus.FORBIDDEN, "이 계정에 연결된 구글·GitHub 계정이 아닙니다. 연결된 계정을 골라 다시 시도하세요.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
