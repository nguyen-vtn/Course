package com.coursebooking.dto;

/**
 * Dữ liệu trả về cho Manager/Admin khi bấm giải mã thông tin đăng nhập khóa học.
 */
public record DecryptedCredentialResponse(
        String orderCode,
        String courseEmail,
        String coursePassword,
        String auditedAt) {
}
