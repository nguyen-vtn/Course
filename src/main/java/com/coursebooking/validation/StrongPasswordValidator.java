package com.coursebooking.validation;

import com.coursebooking.config.AppConstants;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Bộ kiểm tra hợp lệ cho annotation @StrongPassword.
 */
public class StrongPasswordValidator implements ConstraintValidator<StrongPassword, String> {

    private static final Pattern PASSWORD_PATTERN = Pattern.compile(AppConstants.STRONG_PASSWORD_REGEX);

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return false;
        }
        // Chặn mật khẩu vượt 72 byte UTF-8 (giới hạn gốc của BCrypt / CVE-2025-22228)
        if (value.getBytes(StandardCharsets.UTF_8).length > AppConstants.MAX_PASSWORD_UTF8_BYTES) {
            return false;
        }
        return PASSWORD_PATTERN.matcher(value).matches();
    }
}
