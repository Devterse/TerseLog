package com.devterse.terselog.api.user.dto.request;

import com.devterse.terselog.api.user.entity.User;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * bcrypt는 72바이트를 넘는 입력을 잘라서 처리하므로, 평문 비밀번호의 UTF-8 바이트 수를 제한한다.
 * null은 통과시킨다(@NotBlank가 처리).
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = BcryptMaxBytes.Validator.class)
public @interface BcryptMaxBytes {

    String message() default "비밀번호가 너무 깁니다(UTF-8 기준 " + User.PASSWORD_MAX_BYTES + "바이트 이하).";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<BcryptMaxBytes, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null || value.getBytes(StandardCharsets.UTF_8).length <= User.PASSWORD_MAX_BYTES;
        }
    }
}
