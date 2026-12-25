package com.coursebooking.enums;

/**
 * Trạng thái thanh toán chuyển khoản VietQR của đơn hàng.
 */
public enum PaymentStatus {
    UNPAID("Chưa thanh toán", "badge-unpaid"),
    PAID("Đã thanh toán", "badge-paid"),
    AMOUNT_MISMATCH("Sai số tiền", "badge-cancelled");

    private final String label;
    private final String badgeClass;

    PaymentStatus(String label, String badgeClass) {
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
