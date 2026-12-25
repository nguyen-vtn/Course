package com.coursebooking.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * DTO cập nhật thông tin cá nhân (/profile).
 * Cố ý KHÔNG chứa trường email để tuyệt đối không cho phép ghi đè email từ phía client.
 */
public class UpdateProfileRequest {

    @NotBlank(message = "Họ và tên không được để trống.")
    @Size(min = 2, max = 120, message = "Họ và tên phải từ 2 đến 120 ký tự.")
    private String fullName;

    @Pattern(
            regexp = "^$|^(0[35789])[0-9]{8}$",
            message = "Số điện thoại phải gồm đúng 10 số Việt Nam (bắt đầu bằng 03, 05, 07, 08, 09) hoặc để trống."
    )
    private String phone;

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
