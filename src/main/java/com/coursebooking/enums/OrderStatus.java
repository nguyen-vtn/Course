package com.coursebooking.enums;

/**
 * Trạng thái vòng đời của đơn đặt lịch làm khóa học.
 * Mỗi trạng thái gắn với nhãn tiếng Việt và lớp CSS badge tương ứng.
 */
public enum OrderStatus {
    PENDING("Chờ xử lý", "badge-pending"),
    NEED_OTP("Cần OTP", "badge-need-otp"),
    IN_PROGRESS("Đang thực hiện", "badge-in-progress"),
    COMPLETED("Hoàn thành", "badge-completed"),
    CANCELLED("Đã hủy", "badge-cancelled");

    private final String label;
    private final String badgeClass;

    OrderStatus(String label, String badgeClass) {
        this.label = label;
        this.badgeClass = badgeClass;
    }

    public String getLabel() {
        return label;
    }

    public String getBadgeClass() {
        return badgeClass;
    }

    /**
     * Allowlist chuyển đổi trạng thái hợp lệ (ngăn đảo ngược từ COMPLETED/CANCELLED).
     */
    public boolean canTransitionTo(OrderStatus target) {
        if (target == null) {
            return false;
        }
        if (this == target) {
            return true;
        }
        return switch (this) {
            case PENDING -> true;
            case NEED_OTP -> target == IN_PROGRESS || target == COMPLETED || target == CANCELLED;
            case IN_PROGRESS -> target == NEED_OTP || target == COMPLETED || target == CANCELLED;
            case COMPLETED, CANCELLED -> false;
        };
    }
}
