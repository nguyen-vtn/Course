package com.coursebooking.dto;

import com.coursebooking.config.AppConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTO yêu cầu gửi mã OTP quên mật khẩu.
 */
public class ForgotPasswordRequest {

    @NotBlank(message = "Vui lòng nhập email đã đăng ký.")
    @Pattern(regexp = AppConstants.USER_EMAIL_REGEX, message = "Định dạng email không hợp lệ.")
    @Size(max = 150)
    private String email;

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }
}
