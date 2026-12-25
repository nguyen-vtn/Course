package com.coursebooking.dto;

/**
 * Một dòng thông báo thực tế hiển thị trong Dropdown Chuông thông báo ở Topbar.
 */
public record NotificationItemDto(
        String title,
        String message,
        String targetUrl,
        String iconClass,
        String toneClass,
        String relativeTime,
        boolean unread) {
}
