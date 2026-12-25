package com.coursebooking.validation;

import com.coursebooking.config.AppConstants;
import com.coursebooking.dto.BookingRequest;
import com.coursebooking.enums.LoginMethod;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.regex.Pattern;

/**
 * Triển khai logic kiểm tra chéo 2 phương thức đăng nhập khóa học ở tầng Backend.
 * Gắn lỗi chính xác vào từng trường (propertyNode) để Thymeleaf hiển thị ngay dưới ô nhập.
 */
public class BookingRequestValidator implements ConstraintValidator<ValidBookingRequest, BookingRequest> {

    private static final Pattern COURSE_EMAIL_PATTERN = Pattern.compile(AppConstants.COURSE_EMAIL_REGEX);
    private static final Pattern GMAIL_ONLY_PATTERN = Pattern.compile(AppConstants.GMAIL_ONLY_REGEX);
    private static final Pattern VN_PHONE_PATTERN = Pattern.compile(AppConstants.VN_PHONE_REGEX);
    private static final Pattern FACEBOOK_URL_PATTERN = Pattern.compile(AppConstants.FACEBOOK_URL_REGEX);

    @Override
    public boolean isValid(BookingRequest dto, ConstraintValidatorContext context) {
        if (dto == null || dto.getLoginMethod() == null) {
            return true; // Đã có @NotNull trên trường loginMethod xử lý
        }

        context.disableDefaultConstraintViolation();

        if (dto.getLoginMethod() == LoginMethod.COURSE_ACCOUNT) {
            return validateCourseAccount(dto, context);
        }
        return validateGoogleAccount(dto, context);
    }

    /**
     * Kiểm tra phương thức 1: Tài khoản Course (bắt buộc @gmail.com hoặc @fpt.edu.vn và mật khẩu khác rỗng).
     */
    private boolean validateCourseAccount(BookingRequest dto, ConstraintValidatorContext context) {
        boolean valid = true;
        String email = trimToNull(dto.getCourseEmail());
        String password = dto.getCoursePassword();

        if (email == null) {
            addViolation(context, "courseEmail", "Vui lòng nhập email đăng nhập khóa học.");
            valid = false;
        } else if (!COURSE_EMAIL_PATTERN.matcher(email).matches()) {
            addViolation(context, "courseEmail", "Email khóa học bắt buộc phải thuộc @gmail.com hoặc @fpt.edu.vn.");
            valid = false;
        }

        // Mật khẩu khóa học chấp nhận mọi ký tự, chỉ bắt buộc không được để trống
        if (password == null || password.isBlank()) {
            addViolation(context, "coursePassword", "Vui lòng nhập mật khẩu khóa học.");
            valid = false;
        }
        return valid;
    }

    /**
     * Kiểm tra phương thức 2: Tài khoản Google
     * - Bắt buộc nhập email @gmail.com và mật khẩu Google (chấp nhận mọi ký tự, không để trống).
     * - Bắt buộc nhập ít nhất 1 kênh liên hệ lấy mã 2FA: Zalo (10 số VN) hoặc Link Facebook hợp lệ.
     */
    private boolean validateGoogleAccount(BookingRequest dto, ConstraintValidatorContext context) {
        boolean valid = true;
        String email = trimToNull(dto.getCourseEmail());
        String password = dto.getCoursePassword();

        if (email == null) {
            addViolation(context, "courseEmail", "Vui lòng nhập email Google (@gmail.com).");
            valid = false;
        } else if (!GMAIL_ONLY_PATTERN.matcher(email).matches()) {
            addViolation(context, "courseEmail", "Phương thức Tài khoản Google bắt buộc dùng địa chỉ @gmail.com.");
            valid = false;
        }

        if (password == null || password.isBlank()) {
            addViolation(context, "coursePassword", "Vui lòng nhập mật khẩu tài khoản Google.");
            valid = false;
        }

        String zalo = trimToNull(dto.getContactZalo());
        String fbLink = trimToNull(dto.getContactFbLink());

        if (zalo == null && fbLink == null) {
            addViolation(context, "contactZalo",
                    "Vui lòng nhập ít nhất SĐT Zalo (10 số) hoặc Link Facebook để liên hệ lấy mã 2FA.");
            addViolation(context, "contactFbLink",
                    "Vui lòng nhập ít nhất SĐT Zalo (10 số) hoặc Link Facebook để liên hệ lấy mã 2FA.");
            valid = false;
        }

        if (zalo != null && !VN_PHONE_PATTERN.matcher(zalo).matches()) {
            addViolation(context, "contactZalo", "Số điện thoại Zalo phải đúng 10 số Việt Nam (bắt đầu bằng 03, 05, 07, 08, 09).");
            valid = false;
        }

        if (fbLink != null && !FACEBOOK_URL_PATTERN.matcher(fbLink).matches()) {
            addViolation(context, "contactFbLink", "Link Facebook phải bắt đầu bằng http:// hoặc https:// tới facebook.com hoặc fb.com.");
            valid = false;
        }
        return valid;
    }

    private void addViolation(ConstraintValidatorContext context, String field, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(field)
                .addConstraintViolation();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
