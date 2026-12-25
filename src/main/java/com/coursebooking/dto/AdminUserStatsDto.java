package com.coursebooking.dto;

/**
 * Thống kê số lượng tài khoản thực tế theo từng vai trò và trạng thái khóa cho trang /admin/users.
 */
public record AdminUserStatsDto(
        long totalUsers,
        long adminCount,
        long managerCount,
        long customerCount,
        long lockedTotal,
        long lockedManagers,
        long lockedCustomers
) {
}
