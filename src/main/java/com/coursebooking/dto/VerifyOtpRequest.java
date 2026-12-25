package com.coursebooking.dto;

import com.coursebooking.config.AppConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTO Bước 1 khôi phục mật khẩu: xác thực mã OTP 6 chữ số qua email.
 */
public class VerifyOtpRequest {

    @NotBlank(message = "Email không được để trống.")
    @Pattern(regexp = AppConstants.USER_EMAIL_REGEX, message = "Định dạng email không hợp lệ.")
    @Size(max = 150)
    private String email;

    @NotBlank(message = "Vui lòng nhập mã OTP 6 số.")
    @Pattern(regexp = "^[0-9]{6}$", message = "Mã OTP phải gồm đúng 6 chữ số.")
    private String otpCode;

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getOtpCode() {
        return otpCode;
    }

    public void setOtpCode(String otpCode) {
        this.otpCode = otpCode;
    }
}
