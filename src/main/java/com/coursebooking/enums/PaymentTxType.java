package com.coursebooking.enums;

/**
 * Phân loại giao dịch webhook tiền vào từ SePay.
 */
public enum PaymentTxType {
    WALLET_TOPUP("Nạp ví tự động"),
    COURSE_BOOKING("Thanh toán đơn hàng"),
    UNMATCHED("Không khớp mã");

    private final String label;

    PaymentTxType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
