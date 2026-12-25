package com.coursebooking.controller;

import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.NotificationService;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API cập nhật trạng thái đã xem chuông thông báo theo từng tài khoản (lưu trực tiếp vào DB).
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @PostMapping("/mark-seen")
    public Map<String, Integer> markSeen(@AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser != null) {
            notificationService.markAllSeen(currentUser.getId());
        }
        return Map.of("unseenCount", 0);
    }
}
