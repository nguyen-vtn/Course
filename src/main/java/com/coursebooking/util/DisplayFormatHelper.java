package com.coursebooking.util;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Helper định dạng dữ liệu tiếng Việt dùng chung ở tầng hiển thị Thymeleaf (@fmt),
 * đảm bảo không lộ mã enum kỹ thuật hay số tiền thập phân thô (vd: 40000.00đ) ra giao diện.
 */
@Component("fmt")
public class DisplayFormatHelper {

    private static final Pattern RAW_AMOUNT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*đ");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}");

    /**
     * Định dạng số badge kiểu thông báo gọn gàng: ẩn khi <= 0, tối đa "99+" khi > 99.
     */
    public String formatBadgeCount(long count) {
        if (count <= 0) {
            return "";
        }
        return count > 99 ? "99+" : String.valueOf(count);
    }

    /**
     * Định dạng tiền tệ chuẩn: 40,000 VNĐ (dùng dấu phẩy tách hàng nghìn, không có phần thập phân thừa).
     */
    public String formatVnd(BigDecimal amount) {
        if (amount == null) {
            return "Chưa chốt giá";
        }
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        symbols.setGroupingSeparator(',');
        DecimalFormat formatter = new DecimalFormat("#,##0", symbols);
        return formatter.format(amount) + " VNĐ";
    }

    /**
     * Diễn giải nội dung chi tiết Audit Log sang tiếng Việt sạch, không lộ tên enum thô.
     */
    public String formatAuditDetail(String rawDetail) {
        if (rawDetail == null || rawDetail.isBlank()) {
            return "Không có mô tả chi tiết.";
        }
        String text = rawDetail;

        // Chuẩn hóa số tiền dạng 40000.00đ -> 40,000 VNĐ
        Matcher amountMatcher = RAW_AMOUNT_PATTERN.matcher(text);
        StringBuffer amountBuffer = new StringBuffer();
        while (amountMatcher.find()) {
            try {
                BigDecimal val = new BigDecimal(amountMatcher.group(1));
                amountMatcher.appendReplacement(amountBuffer, Matcher.quoteReplacement(formatVnd(val)));
            } catch (NumberFormatException ex) {
                amountMatcher.appendReplacement(amountBuffer, Matcher.quoteReplacement(amountMatcher.group(0)));
            }
        }
        amountMatcher.appendTail(amountBuffer);
        text = amountBuffer.toString();

        // Thay thế mũi tên ASCII sang Unicode
        text = text.replace(" -> ", " → ");

        // Thay thế toàn bộ mã enum trạng thái, vai trò, phương thức, thanh toán
        for (OrderStatus status : OrderStatus.values()) {
            text = replaceToken(text, status.name(), status.getLabel());
        }
        for (Role role : Role.values()) {
            text = replaceToken(text, role.name(), shortRoleLabel(role));
        }
        for (LoginMethod method : LoginMethod.values()) {
            text = replaceToken(text, method.name(), method.getLabel());
        }
        for (PaymentStatus payment : PaymentStatus.values()) {
            text = replaceToken(text, payment.name(), payment.getLabel());
        }
        return text;
    }

    /**
     * Trả về tên ngắn gọn cho đối tượng tác động của Audit Log (không để dấu "-" trống).
     */
    public String extractAuditTarget(AuditLog entry) {
        if (entry == null) {
            return "Hệ thống";
        }
        if (entry.getOrder() != null) {
            return entry.getOrder().getOrderCode();
        }
        if (entry.getAction() == AuditAction.UPDATE_COURSE_PRICE) {
            return "Cấu hình giá môn";
        }
        if (entry.getDetail() != null) {
            Matcher matcher = EMAIL_PATTERN.matcher(entry.getDetail());
            if (matcher.find()) {
                return matcher.group();
            }
        }
        return "Hệ thống";
    }

    /**
     * Lớp CSS badge phân màu theo mức độ rủi ro của từng loại hành động Audit Log.
     */
    public String actionBadgeClass(AuditAction action) {
        if (action == null) {
            return "cb-audit-blue";
        }
        return switch (action) {
            case VIEW_COURSE_CREDENTIALS, TOGGLE_USER_STATUS, ADJUST_WALLET_BALANCE -> "cb-audit-red";
            case UPDATE_USER_ROLE, UPDATE_COURSE_PRICE -> "cb-audit-amber";
            case CONFIRM_PAYMENT, CREATE_USER -> "cb-audit-emerald";
            case UPDATE_ORDER_STATUS, ASSIGN_MANAGER -> "cb-audit-blue";
        };
    }

    /**
     * Nhãn mức độ rủi ro tiếng Việt dùng trong Drawer chi tiết sự kiện kiểm toán.
     */
    public String riskLevelLabel(AuditAction action) {
        if (action == null) {
            return "Thấp";
        }
        return switch (action) {
            case VIEW_COURSE_CREDENTIALS, TOGGLE_USER_STATUS, ADJUST_WALLET_BALANCE -> "Cao (Nhạy cảm)";
            case UPDATE_USER_ROLE, UPDATE_COURSE_PRICE -> "Trung bình (Phân quyền / Cấu hình)";
            case CONFIRM_PAYMENT, CREATE_USER, UPDATE_ORDER_STATUS, ASSIGN_MANAGER -> "Thấp (Nghiệp vụ)";
        };
    }

    /**
     * Nhãn vai trò ngắn gọn hiển thị đồng nhất trên bảng và menu người dùng.
     */
    public String shortRoleLabel(Role role) {
        if (role == null) {
            return "";
        }
        return switch (role) {
            case USER -> "Khách hàng";
            case MANAGER -> "Quản lý";
            case ADMIN -> "Quản trị viên";
        };
    }

    /**
     * Tên phương thức đăng nhập tiếng Việt ngắn gọn cho bảng danh sách đơn.
     */
    public String shortMethodLabel(LoginMethod method) {
        if (method == null) {
            return "";
        }
        return switch (method) {
            case COURSE_ACCOUNT -> "Tài khoản Course";
            case GOOGLE_ACCOUNT -> "Tài khoản Google";
        };
    }

    private String replaceToken(String text, String token, String replacement) {
        return text.replaceAll("\\b" + Pattern.quote(token) + "\\b", Matcher.quoteReplacement(replacement));
    }
}
