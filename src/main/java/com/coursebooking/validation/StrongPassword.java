package com.coursebooking.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.*;

/**
 * Annotation kiểm tra mật khẩu mạnh: tối thiểu 8 ký tự, gồm chữ hoa, chữ thường, số và ký tự đặc biệt.
 */
@Documented
@Constraint(validatedBy = StrongPasswordValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {
    String message() default "Mật khẩu phải từ 8 ký tự (tối đa 72 byte UTF-8), gồm chữ hoa, chữ thường, chữ số và ký tự đặc biệt.";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
