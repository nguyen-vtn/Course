package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.AuditLogStatsDto;
import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.util.DisplayFormatHelper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ ghi, thống kê, xuất CSV và tra cứu nhật ký kiểm toán bảo mật (Audit Log).
 */
@Service
public class AuditLogService {

    private static final int MAX_EXPORT_ROWS = 5000;
    private static final DateTimeFormatter CSV_TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private static final List<AuditAction> SECURITY_ACTIONS = List.of(
            AuditAction.VIEW_COURSE_CREDENTIALS,
            AuditAction.TOGGLE_USER_STATUS,
            AuditAction.ADJUST_WALLET_BALANCE
    );
    private static final List<AuditAction> ORDER_ACTIONS = List.of(
            AuditAction.UPDATE_ORDER_STATUS,
            AuditAction.ASSIGN_MANAGER,
            AuditAction.CONFIRM_PAYMENT
    );
    private static final List<AuditAction> USER_ACTIONS = List.of(
            AuditAction.CREATE_USER,
            AuditAction.UPDATE_USER_ROLE,
            AuditAction.TOGGLE_USER_STATUS
    );
    private static final List<AuditAction> PRICING_ACTIONS = List.of(
            AuditAction.UPDATE_COURSE_PRICE
    );
    private static final List<AuditAction> PERMISSION_CONFIG_ACTIONS = List.of(
            AuditAction.UPDATE_USER_ROLE,
            AuditAction.UPDATE_COURSE_PRICE
    );

    private final AuditLogRepository auditLogRepository;
    private final AppProperties appProperties;
    private final DisplayFormatHelper displayFormatHelper;

    public AuditLogService(
            AuditLogRepository auditLogRepository,
            AppProperties appProperties,
            DisplayFormatHelper displayFormatHelper) {
        this.auditLogRepository = auditLogRepository;
        this.appProperties = appProperties;
        this.displayFormatHelper = displayFormatHelper;
    }

    /**
     * Ghi nhận một sự kiện kiểm toán vào bảng audit_logs.
     */
    @Transactional
    public void log(User actor, CourseOrder order, AuditAction action,
                    String ipAddress, String userAgent, String detail) {
        AuditLog entry = new AuditLog();
        entry.setActor(actor);
        entry.setOrder(order);
        entry.setAction(action);
        entry.setIpAddress(truncate(ipAddress, 64));
        entry.setUserAgent(truncate(userAgent, 300));
        entry.setDetail(truncate(detail, 500));
        auditLogRepository.save(entry);
    }

    /**
     * Tra cứu Audit Log nâng cao theo nhóm hành động, loại hành động, từ khóa (bao gồm IP) và khoảng ngày.
     */
    @Transactional(readOnly = true)
    public Page<AuditLog> searchLogs(
            AuditAction action,
            String group,
            String keyword,
            LocalDate fromDate,
            LocalDate toDate,
            int page) {
        int pageSize = Math.min(appProperties.getPagination().getDefaultSize(), AppConstants.MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Pageable pageable = PageRequest.of(safePage, pageSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        return queryWithFilters(action, group, keyword, fromDate, toDate, pageable);
    }

    /**
     * Lấy tối đa 5.000 dòng theo bộ lọc hiện tại để xuất file CSV báo cáo kiểm toán.
     */
    @Transactional(readOnly = true)
    public List<AuditLog> findAllForExport(
            AuditAction action,
            String group,
            String keyword,
            LocalDate fromDate,
            LocalDate toDate) {
        Pageable pageable = PageRequest.of(0, MAX_EXPORT_ROWS, Sort.by(Sort.Direction.DESC, "createdAt"));
        return queryWithFilters(action, group, keyword, fromDate, toDate, pageable).getContent();
    }

    /**
     * Lấy tối đa limit sự kiện kiểm toán trong hours giờ gần nhất (mới nhất lên trên cùng) cho Dashboard Admin.
     */
    @Transactional(readOnly = true)
    public List<AuditLog> findRecentWithinHours(long hours, int limit) {
        LocalDateTime since = LocalDateTime.now().minusHours(hours);
        return auditLogRepository.findRecentSince(since, PageRequest.of(0, limit));
    }

    /**
     * Thống kê KPI 4 thẻ và số lượng từng nhóm lọc nhanh trên trang Nhật ký kiểm toán.
     */
    @Transactional(readOnly = true)
    public AuditLogStatsDto getStats() {
        long total = auditLogRepository.count();
        long sensitive = auditLogRepository.countByActionIn(SECURITY_ACTIONS);
        long permissionConfig = auditLogRepository.countByActionIn(PERMISSION_CONFIG_ACTIONS);
        long today = auditLogRepository.countByCreatedAtGreaterThanEqual(LocalDate.now().atStartOfDay());
        long orders = auditLogRepository.countByActionIn(ORDER_ACTIONS);
        long users = auditLogRepository.countByActionIn(USER_ACTIONS);
        long pricing = auditLogRepository.countByActionIn(PRICING_ACTIONS);
        return new AuditLogStatsDto(total, sensitive, permissionConfig, today, sensitive, orders, users, pricing);
    }

    private Page<AuditLog> queryWithFilters(
            AuditAction action,
            String group,
            String keyword,
            LocalDate fromDate,
            LocalDate toDate,
            Pageable pageable) {
        List<AuditAction> groupActions = resolveGroupActions(group);
        boolean filterByGroup = !groupActions.isEmpty();
        // Tránh truyền collection rỗng vào mệnh đề JPQL IN
        List<AuditAction> safeActions = filterByGroup ? groupActions : List.of(AuditAction.VIEW_COURSE_CREDENTIALS);
        LocalDateTime fromTime = fromDate != null ? fromDate.atStartOfDay() : null;
        LocalDateTime toTimeExclusive = toDate != null ? toDate.plusDays(1).atStartOfDay() : null;
        String cleanKeyword = keyword == null ? null : keyword.trim();
        return auditLogRepository.searchLogsAdvanced(
                action, filterByGroup, safeActions, cleanKeyword, fromTime, toTimeExclusive, pageable);
    }

    private List<AuditAction> resolveGroupActions(String group) {
        if (group == null || group.isBlank()) {
            return List.of();
        }
        return switch (group.trim().toUpperCase()) {
            case "SECURITY" -> SECURITY_ACTIONS;
            case "ORDERS" -> ORDER_ACTIONS;
            case "USERS" -> USER_ACTIONS;
            case "PRICING" -> PRICING_ACTIONS;
            case "CONFIG" -> PERMISSION_CONFIG_ACTIONS;
            default -> List.of();
        };
    }

    /**
     * Dựng nội dung CSV Nhật ký kiểm toán (UTF-8 có BOM) và chống CSV Formula Injection.
     */
    @Transactional(readOnly = true)
    public byte[] buildAuditLogsCsv(
            AuditAction action,
            String group,
            String keyword,
            LocalDate fromDate,
            LocalDate toDate) {
        List<AuditLog> logs = findAllForExport(action, group, keyword, fromDate, toDate);
        StringBuilder csv = new StringBuilder();
        // UTF-8 BOM để Microsoft Excel hiển thị chuẩn dấu tiếng Việt
        csv.append('\uFEFF');
        csv.append("Mã log,Thời gian,Mức rủi ro,Hành động,Người thực hiện,Email,Vai trò,Đối tượng,Nội dung thay đổi,Địa chỉ IP,User-Agent\r\n");

        for (AuditLog entry : logs) {
            csv.append(csvCell(String.valueOf(entry.getId()))).append(',')
               .append(csvCell(entry.getCreatedAt() != null ? entry.getCreatedAt().format(CSV_TIME_FORMAT) : "")).append(',')
               .append(csvCell(displayFormatHelper.riskLevelLabel(entry.getAction()))).append(',')
               .append(csvCell(entry.getAction() != null ? entry.getAction().getLabel() : "")).append(',')
               .append(csvCell(entry.getActor() != null ? entry.getActor().getFullName() : "")).append(',')
               .append(csvCell(entry.getActor() != null ? entry.getActor().getEmail() : "")).append(',')
               .append(csvCell(entry.getActor() != null ? displayFormatHelper.shortRoleLabel(entry.getActor().getRole()) : "")).append(',')
               .append(csvCell(displayFormatHelper.extractAuditTarget(entry))).append(',')
               .append(csvCell(displayFormatHelper.formatAuditDetail(entry.getDetail()))).append(',')
               .append(csvCell(entry.getIpAddress() != null ? entry.getIpAddress() : "")).append(',')
               .append(csvCell(entry.getUserAgent() != null ? entry.getUserAgent() : ""))
               .append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String csvCell(String value) {
        String safe = value == null ? "" : value;
        // Chống CSV Formula Injection khi mở trên Excel / Google Sheets
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
