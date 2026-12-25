package com.coursebooking.dto;

/**
 * Trạng thái đếm đơn đang hoạt động và cờ chưa xem của từng tab lọc trên Dashboard (lưu DB theo từng tài khoản).
 */
public record DashboardTabStateDto(
        long activeCount,
        boolean pendingUnseen,
        boolean needOtpUnseen,
        boolean inProgressUnseen,
        boolean unpaidQrUnseen,
        boolean completedUnseen,
        boolean cancelledUnseen
) {
}
