package com.coursebooking.exception;

/**
 * Ngoại lệ khi người dùng vượt quá giới hạn tần suất gọi các endpoint nhạy cảm.
 */
public class RateLimitExceededException extends RuntimeException {
    public RateLimitExceededException(String message) {
        super(message);
    }
}
