package com.coursebooking.enums;

/**
 * Nguồn phát sinh biến động số dư ví (phục vụ chạy song song thủ công và VietQR webhook sau này).
 */
public enum WalletTransactionSource {
    MANUAL_ADMIN("Admin điều chỉnh"),
    AUTO_VIETQR("Nạp tự động VietQR"),
    ORDER_PAYMENT("Thanh toán đơn"),
    ORDER_REFUND("Hoàn tiền");

    private final String label;

    WalletTransactionSource(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
