package com.coursebooking.enums;

/**
 * Phương thức thanh toán được khách hàng chọn ngay khi đặt lịch (/orders/new).
 */
public enum PaymentMethod {
    WALLET("Ví CourseBook"),
    VIETQR("Chuyển khoản VietQR");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
