package com.coursebooking.exception;

/**
 * Lỗi nghiệp vụ chung (vi phạm quy tắc luồng xử lý).
 */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
