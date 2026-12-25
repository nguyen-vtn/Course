package com.coursebooking.dto;

import java.util.List;

/**
 * Dữ liệu tổng hợp cho Dropdown Chuông thông báo theo vai trò người dùng.
 */
public record NotificationSummaryDto(
        int badgeCount,
        List<NotificationItemDto> items,
        String viewAllUrl) {
}
