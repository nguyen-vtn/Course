package com.coursebooking.util;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.enums.AuditAction;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm thử đơn vị cho helper định dạng tiếng Việt (@fmt) dùng chung trên toàn bộ giao diện.
 */
class DisplayFormatHelperTest {

    private final DisplayFormatHelper fmt = new DisplayFormatHelper();

    @Test
    void formatVndFormatsCleanlyWithoutDecimals() {
        assertThat(fmt.formatVnd(new BigDecimal("40000.00"))).isEqualTo("40,000 VNĐ");
        assertThat(fmt.formatVnd(BigDecimal.ZERO)).isEqualTo("0 VNĐ");
        assertThat(fmt.formatVnd(null)).isEqualTo("Chưa chốt giá");
    }

    @Test
    void formatAuditDetailTranslatesRawEnumsAndAmounts() {
        assertThat(fmt.formatAuditDetail("Cập nhật đơn CB-01: PENDING -> IN_PROGRESS, giá 40000.00đ"))
                .isEqualTo("Cập nhật đơn CB-01: Chờ xử lý → Đang thực hiện, giá 40,000 VNĐ");
        assertThat(fmt.formatAuditDetail("Đổi quyền tài khoản a@gmail.com: USER -> MANAGER"))
                .isEqualTo("Đổi quyền tài khoản a@gmail.com: Khách hàng → Quản lý");
    }

    @Test
    void extractAuditTargetNeverReturnsEmptyDash() {
        AuditLog orderLog = new AuditLog();
        CourseOrder order = new CourseOrder();
        order.setOrderCode("CB-20261219-TEST");
        orderLog.setOrder(order);
        assertThat(fmt.extractAuditTarget(orderLog)).isEqualTo("CB-20261219-TEST");

        AuditLog pricingLog = new AuditLog();
        pricingLog.setAction(AuditAction.UPDATE_COURSE_PRICE);
        assertThat(fmt.extractAuditTarget(pricingLog)).isEqualTo("Cấu hình giá môn");

        AuditLog userLog = new AuditLog();
        userLog.setAction(AuditAction.UPDATE_USER_ROLE);
        userLog.setDetail("Đổi quyền tài khoản target@gmail.com: USER -> MANAGER");
        assertThat(fmt.extractAuditTarget(userLog)).isEqualTo("target@gmail.com");
    }

    @Test
    void formatBadgeCountCapsAt99Plus() {
        assertThat(fmt.formatBadgeCount(0)).isEmpty();
        assertThat(fmt.formatBadgeCount(-5)).isEmpty();
        assertThat(fmt.formatBadgeCount(1)).isEqualTo("1");
        assertThat(fmt.formatBadgeCount(99)).isEqualTo("99");
        assertThat(fmt.formatBadgeCount(100)).isEqualTo("99+");
        assertThat(fmt.formatBadgeCount(250)).isEqualTo("99+");
    }
}
