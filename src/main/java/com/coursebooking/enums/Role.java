package com.coursebooking.enums;

/**
 * Vai trò người dùng trong hệ thống phân quyền (RBAC).
 */
public enum Role {
    USER("Khách hàng", "badge-role-user"),
    MANAGER("Quản lý / Người làm đơn", "badge-role-manager"),
    ADMIN("Quản trị viên", "badge-role-admin");

    private final String label;
    private final String badgeClass;

    Role(String label, String badgeClass) {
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
     * Trả về tên quyền chuẩn Spring Security (tiền tố ROLE_).
     */
    public String getAuthority() {
        return "ROLE_" + name();
    }
}
