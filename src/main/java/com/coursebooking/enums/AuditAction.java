package com.coursebooking.enums;

/**
 * Các loại hành động nhạy cảm bắt buộc ghi vào bảng audit_logs để truy vết bảo mật.
 */
public enum AuditAction {
    VIEW_COURSE_CREDENTIALS("Xem mật khẩu khóa học"),
    UPDATE_ORDER_STATUS("Cập nhật đơn hàng"),
    ASSIGN_MANAGER("Phân công người xử lý"),
    CONFIRM_PAYMENT("Xác nhận thanh toán"),
    ADJUST_WALLET_BALANCE("Điều chỉnh số dư ví"),
    UPDATE_COURSE_PRICE("Cập nhật giá khóa học"),
    CREATE_USER("Tạo tài khoản mới"),
    UPDATE_USER_ROLE("Thay đổi phân quyền"),
    TOGGLE_USER_STATUS("Khóa / Mở khóa tài khoản");

    private final String label;

    AuditAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
