package com.coursebooking.enums;

/**
 * Hai phương thức đăng nhập khóa học mà khách hàng có thể chọn khi đặt đơn.
 */
public enum LoginMethod {
    COURSE_ACCOUNT("Tài khoản Course (Email + Mật khẩu)"),
    GOOGLE_ACCOUNT("Tài khoản Google (Liên hệ lấy mã)");

    private final String label;

    LoginMethod(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
