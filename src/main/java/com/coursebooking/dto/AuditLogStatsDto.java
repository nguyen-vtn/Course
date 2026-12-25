package com.coursebooking.dto;

/**
 * Thống kê KPI & bộ đếm nhóm nhanh cho trang Nhật ký kiểm toán hệ thống (Admin).
 */
public record AuditLogStatsDto(
        long totalEvents,
        long sensitiveEvents,
        long permissionConfigEvents,
        long todayEvents,
        long securityCount,
        long ordersCount,
        long usersCount,
        long pricingCount
) {
}
