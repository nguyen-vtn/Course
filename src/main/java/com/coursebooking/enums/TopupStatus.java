package com.coursebooking.enums;

/**
 * Trạng thái yêu cầu nạp ví tự động VietQR.
 */
public enum TopupStatus {
    PENDING("Chờ chuyển khoản"),
    COMPLETED("Đã nạp ví"),
    EXPIRED("Đã hết hạn");

    private final String label;

    TopupStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
