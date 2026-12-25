package com.coursebooking.enums;

/**
 * Trạng thái hoàn tiền thủ công cho các giao dịch sai số tiền / không khớp / hết hạn.
 */
public enum RefundStatus {
    NONE("Không", ""),
    PENDING_REFUND("Chờ hoàn tiền", "badge-need-otp"),
    REFUNDED("Đã hoàn tiền", "badge-completed");

    private final String label;
    private final String badgeClass;

    RefundStatus(String label, String badgeClass) {
        this.label = label;
        this.badgeClass = badgeClass;
    }

    public String getLabel() {
        return label;
    }

    public String getBadgeClass() {
        return badgeClass;
    }
}
