package com.coursebooking.dto;

import com.coursebooking.config.AppConstants;
import com.coursebooking.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTO cho form đăng ký tài khoản khách hàng.
 */
public class RegisterRequest {

    @NotBlank(message = "Họ và tên không được để trống.")
    @Size(min = 2, max = 120, message = "Họ và tên phải từ 2 đến 120 ký tự.")
    private String fullName;

    @NotBlank(message = "Email không được để trống.")
    @Pattern(regexp = AppConstants.USER_EMAIL_REGEX, message = "Định dạng email không hợp lệ.")
    @Size(max = 150, message = "Email tối đa 150 ký tự.")
    private String email;

    @StrongPassword
    private String password;

    @NotBlank(message = "Vui lòng nhập lại mật khẩu xác nhận.")
    private String confirmPassword;

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getConfirmPassword() {
        return confirmPassword;
    }

    public void setConfirmPassword(String confirmPassword) {
        this.confirmPassword = confirmPassword;
    }
}
