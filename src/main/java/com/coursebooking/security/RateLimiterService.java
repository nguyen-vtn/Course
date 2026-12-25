package com.coursebooking.security;

import com.coursebooking.config.AppProperties;
import com.coursebooking.exception.RateLimitExceededException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * Bộ giới hạn tần suất (Rate Limiter) theo cửa sổ trượt để chống brute-force OTP và đăng ký/đặt lại mật khẩu.
 */
@Service
public class RateLimiterService {

    private static final int MAX_TRACKED_KEYS = 10_000;

    // shortcut: in-memory rate limiter for single-instance deployment, upgrade to Redis/Bucket4j when scaling horizontally
    private final Map<String, Deque<Instant>> requestWindows = new ConcurrentHashMap<>();
    private final AppProperties appProperties;

    public RateLimiterService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    /**
     * Kiểm tra khóa (ví dụ: "otp-req:127.0.0.1") có còn trong ngưỡng cấu hình mặc định hay không.
     */
    public void checkAllowed(String key) {
        checkAllowed(key, appProperties.getRateLimit().getAuthMaxRequests());
    }

    /**
     * Kiểm tra giới hạn tần suất cho POST /login: kết hợp theo IP (ngưỡng cao hơn cho NAT) và theo cặp (IP, email).
     * Tuyệt đối KHÔNG khóa cứng chỉ theo email để tránh attacker cố tình DoS khóa tài khoản người khác.
     */
    public void checkLoginAllowed(String clientIp, String rawEmail) {
        String safeIp = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        int maxRequests = appProperties.getRateLimit().getAuthMaxRequests();
        checkAllowed("login-ip:" + safeIp, maxRequests * 3);
        if (rawEmail != null && !rawEmail.isBlank()) {
            checkAllowed("login-pair:" + safeIp + ":" + rawEmail.trim().toLowerCase(), maxRequests);
        }
    }

    /**
     * Kiểm tra khóa có còn trong ngưỡng maxRequests trong cửa sổ trượt hay không; tự dọn key hết hạn tránh OOM.
     */
    public void checkAllowed(String key, int maxRequests) {
        long windowSeconds = appProperties.getRateLimit().getWindowSeconds();
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(windowSeconds);

        if (!requestWindows.containsKey(key) && requestWindows.size() >= MAX_TRACKED_KEYS) {
            pruneExpired(cutoff);
            if (requestWindows.size() >= MAX_TRACKED_KEYS) {
                throw new RateLimitExceededException(
                        "Hệ thống đang nhận quá nhiều yêu cầu. Vui lòng thử lại sau ít phút.");
            }
        }

        Deque<Instant> timestamps = requestWindows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequests) {
                throw new RateLimitExceededException(
                        "Bạn đã thao tác quá nhiều lần trong thời gian ngắn. Vui lòng thử lại sau ít phút.");
            }
            timestamps.addLast(now);
        }
    }

    private void pruneExpired(Instant cutoff) {
        requestWindows.entrySet().removeIf(entry -> {
            Deque<Instant> q = entry.getValue();
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) {
                    q.pollFirst();
                }
                return q.isEmpty();
            }
        });
    }
}
