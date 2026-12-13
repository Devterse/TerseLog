package com.devterse.terselog.api.common.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;

import java.sql.SQLException;

/**
 * DB 충돌(제약 위반·락 실패) 로그 문구. HTTP({@link GlobalExceptionHandler})와 STOMP(ChatController)가 함께 쓴다.
 * DB 오류 메시지에는 입력값("Duplicate entry '이메일'" 등)이 담기므로 예외 클래스명·제약 이름·SQL 오류 코드만 남긴다.
 */
public final class DataConflictLogs {

    private DataConflictLogs() {
    }

    /** {@code exception=..., constraint=..., sqlErrorCode=...} */
    public static String describe(DataAccessException ex) {
        return "exception=" + ex.getMostSpecificCause().getClass().getSimpleName()
                + ", constraint=" + findConstraintName(ex)
                + ", sqlErrorCode=" + findSqlErrorCode(ex);
    }

    // Hibernate가 DB 오류 메시지에서 추출한 위반 제약 이름(uk_user_email 등). 없으면 null
    private static String findConstraintName(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve) {
                return cve.getConstraintName();
            }
        }
        return null;
    }

    // 원인 체인에서 가장 안쪽 SQLException의 벤더 오류 코드(1062 중복 등). 없으면 null
    private static Integer findSqlErrorCode(Throwable ex) {
        Integer errorCode = null;
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof SQLException sqlEx) {
                errorCode = sqlEx.getErrorCode();
            }
        }
        return errorCode;
    }
}
