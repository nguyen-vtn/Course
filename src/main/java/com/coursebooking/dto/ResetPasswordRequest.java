package com.coursebooking.dto;

import com.coursebooking.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;

/**
 * DTO Bước 2 khôi phục mật khẩu: chỉ nhập mật khẩu mới sau khi đã xác thực OTP ở Bước 1.
 */
public class ResetPasswordRequest {

    @StrongPassword
    private String newPassword;

    @NotBlank(message = "Vui lòng xác nhận mật khẩu mới.")
    private String confirmPassword;

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }

    public String getConfirmPassword() {
        return confirmPassword;
    }

    public void setConfirmPassword(String confirmPassword) {
        this.confirmPassword = confirmPassword;
    }
}
