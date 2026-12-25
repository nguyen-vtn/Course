package com.coursebooking.exception;

/**
 * Ngoại lệ khi không tìm thấy tài nguyên (đơn hàng, người dùng...).
 */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
