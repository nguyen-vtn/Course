package com.coursebooking.exception;

/**
 * Ngoại lệ khi người dùng cố truy cập tài nguyên không thuộc quyền sở hữu (chống IDOR).
 */
public class AccessDeniedBusinessException extends RuntimeException {
    public AccessDeniedBusinessException(String message) {
        super(message);
    }
}
