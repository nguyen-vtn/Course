package com.coursebooking.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.*;

/**
 * Custom Validator 2 hướng cho form đặt lịch làm khóa học:
 * - COURSE_ACCOUNT: bắt buộc email @gmail.com hoặc @fpt.edu.vn và mật khẩu (mọi ký tự).
 * - GOOGLE_ACCOUNT: bắt buộc ít nhất Zalo (SĐT VN 10 số) hoặc Link Facebook hợp lệ.
 */
@Documented
@Constraint(validatedBy = BookingRequestValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidBookingRequest {
    String message() default "Thông tin đăng nhập khóa học không hợp lệ.";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
