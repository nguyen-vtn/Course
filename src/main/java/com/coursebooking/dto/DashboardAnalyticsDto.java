package com.coursebooking.dto;

import com.coursebooking.entity.OrderStatusHistory;
import java.math.BigDecimal;
import java.util.List;

/**
 * Dữ liệu tổng hợp hiển thị cho các khối KeroUI Dashboard tùy biến theo vai trò (ADMIN / MANAGER / USER).
 */
public record DashboardAnalyticsDto(
        BigDecimal paidRevenue,
        BigDecimal unpaidAmount,
        long unpaidCompletedOrders,
        long paidOrders,
        long totalUsers,
        long managerCount,
        long customerCount,
        int completionRatePercent,
        int paymentRatePercent,
        String chartLabelsJson,
        String chartOrdersJson,
        String chartRevenueJson,
        List<OrderStatusHistory> recentTimeline) {
}
