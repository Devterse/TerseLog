package com.devterse.terselog.api.user.constants;

import com.devterse.terselog.api.common.constant.CodeData;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum UserCode implements CodeData {

    USER_RETRIEVED("u000",HttpStatus.OK,"계정이 성공적으로 조회되었습니다."),
    USER_CREATED("u001",HttpStatus.CREATED, "계정이 등록되었습니다."),
    USER_NOT_FOUND("u003", HttpStatus.NOT_FOUND, "등록된 계정이 없습니다."),
    USER_UPDATED("u004", HttpStatus.OK, "계정이 수정되었습니다."),
    USER_DELETED("u006", HttpStatus.OK, "계정이 삭제되었습니다."),
    USER_EMAIL_DUPLICATE("u008", HttpStatus.CONFLICT, "이미 가입된 이메일입니다."),
    USER_PW_INCORRECT("u009", HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."),
    USER_PW_UPDATED("u010",HttpStatus.OK,"비밀번호를 변경하였습니다."),
    USER_NICKNAME_DUPLICATE("u012", HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
    USER_PW_CHANGE_LOCKED("u013", HttpStatus.TOO_MANY_REQUESTS, "현재 비밀번호 확인 시도 횟수를 초과했습니다. 잠시 후 다시 시도하세요. 보안을 위해 모든 기기에서 로그아웃되었을 수 있으니, 로그인이 풀렸다면 다시 로그인하세요."),
    USER_ROLE_UPDATED("u014", HttpStatus.OK, "회원 권한이 변경되었습니다."),
    USER_ROLE_SELF_CHANGE("u015", HttpStatus.FORBIDDEN, "자신의 권한은 변경할 수 없습니다."),
    USER_LAST_ADMIN("u016", HttpStatus.CONFLICT, "마지막 관리자는 탈퇴할 수 없습니다."),
    USER_JOIN_RATE_LIMITED("u017", HttpStatus.TOO_MANY_REQUESTS, "회원가입 요청이 너무 많습니다. 나중에 다시 시도하세요."),
    USER_NICKNAME_RESERVED("u018", HttpStatus.BAD_REQUEST, "운영자로 오해할 수 있어 사용할 수 없는 닉네임입니다."),
    USER_PW_NOT_SET("u019", HttpStatus.BAD_REQUEST, "비밀번호가 없는 계정입니다. 비밀번호를 먼저 설정하세요.");

    private final String code;
    private final HttpStatus httpStatus;
    private final String message;
}
