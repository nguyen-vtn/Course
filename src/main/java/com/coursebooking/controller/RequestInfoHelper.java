package com.coursebooking.controller;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Tiện ích trích xuất thông tin IP, User-Agent và nhận diện AJAX/API JSON request.
 */
public final class RequestInfoHelper {

    private RequestInfoHelper() {
    }

    public static String extractClientIp(HttpServletRequest request) {
        // Không tự parse X-Forwarded-For để tránh giả mạo IP phá rate limit / làm giả Audit Log.
        // Khi chạy sau proxy tin cậy, bật server.forward-headers-strategy=native để container xử lý.
        return request.getRemoteAddr();
    }

    public static String extractUserAgent(HttpServletRequest request) {
        return request.getHeader("User-Agent");
    }

    /**
     * Hợp nhất tiêu chí nhận diện request JSON từ AdminController, SettingsController và GlobalExceptionHandler.
     */
    public static boolean isJsonRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith(request.getContextPath() + "/api/")) {
            return true;
        }
        String accept = request.getHeader("Accept");
        String xrw = request.getHeader("X-Requested-With");
        return (accept != null && accept.contains("application/json"))
                || "XMLHttpRequest".equalsIgnoreCase(xrw);
    }
}
