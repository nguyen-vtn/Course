package com.coursebooking.enums;

/**
 * Trạng thái đối soát của bản ghi webhook trong bảng [payment_transactions].
 */
public enum PaymentTxStatus {
    SUCCESS("Thành công", "badge-completed"),
    AMOUNT_MISMATCH("Sai số tiền", "badge-cancelled"),
    EXPIRED_OR_PAID("Hết hạn / Đã xử lý", "badge-need-otp"),
    UNMATCHED("Không khớp mã", "badge-unpaid");

    private final String label;
    private final String badgeClass;

    PaymentTxStatus(String label, String badgeClass) {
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
