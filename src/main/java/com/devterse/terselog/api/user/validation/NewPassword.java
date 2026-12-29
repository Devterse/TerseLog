package com.devterse.terselog.api.user.validation;

import com.devterse.terselog.api.user.constants.PasswordPolicy;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Size;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 새로 정하는 비밀번호의 규칙(가입·변경·재설정 공용, 값은 {@link PasswordPolicy}). 글자 수(아래 {@code @Size})와 UTF-8 바이트 수를 함께 확인한다.
 * bcrypt encode는 72바이트 초과를 예외로 거부하고(검증이 없으면 500), matches는 앞 72바이트만 잘라서 비교하므로
 * 요청 단계에서 400으로 막는다. null은 통과시킨다(문구가 화면마다 달라 필수 여부는 필드의 @NotBlank가 처리).
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = NewPassword.MaxBytesValidator.class)
@Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH, message = "비밀번호는 {min}자 이상 {max}자 이하로 입력해주세요.")
public @interface NewPassword {

    String message() default "비밀번호가 너무 깁니다(UTF-8 기준 " + PasswordPolicy.MAX_BYTES + "바이트 이하).";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class MaxBytesValidator implements ConstraintValidator<NewPassword, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return !PasswordPolicy.exceedsMaxBytes(value);
        }
    }
}
