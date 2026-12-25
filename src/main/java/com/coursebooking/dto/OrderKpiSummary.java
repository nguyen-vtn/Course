package com.coursebooking.dto;

/**
 * Tổng hợp các chỉ số KPI hiển thị trên Dashboard.
 */
public record OrderKpiSummary(
        long totalOrders,
        long pendingOrders,
        long needOtpOrders,
        long inProgressOrders,
        long completedOrders,
        long cancelledOrders) {
}
