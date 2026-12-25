package com.coursebooking.dto;

import com.coursebooking.config.AppConstants;
import com.coursebooking.enums.Role;
import com.coursebooking.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTO để Admin tạo mới tài khoản USER, MANAGER hoặc ADMIN.
 */
public class AdminCreateUserRequest {

    @NotBlank(message = "Họ và tên không được để trống.")
    @Size(min = 2, max = 120, message = "Họ và tên từ 2 đến 120 ký tự.")
    private String fullName;

    @NotBlank(message = "Email không được để trống.")
    @Pattern(regexp = AppConstants.USER_EMAIL_REGEX, message = "Định dạng email không hợp lệ.")
    @Size(max = 150)
    private String email;

    @StrongPassword
    private String password;

    @NotNull(message = "Vui lòng chọn vai trò.")
    private Role role = Role.MANAGER;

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

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }
}
