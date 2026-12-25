package com.coursebooking.service;

import com.coursebooking.dto.SearchSuggestionDto;
import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.exception.AccessDeniedBusinessException;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.util.DisplayFormatHelper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ gợi ý tìm kiếm (autocomplete) dùng chung cho Tài khoản, Đơn hàng và Audit Log,
 * luôn kiểm tra chặt chẽ quyền RBAC và phạm vi sở hữu dữ liệu.
 */
@Service
public class SearchSuggestionService {

    private static final int MAX_SUGGESTIONS = 7;
    private static final int AUDIT_SCAN_LIMIT = 12;
    private static final int MAX_QUERY_LENGTH = 100;

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final OrderService orderService;
    private final DisplayFormatHelper displayFormatHelper;

    public SearchSuggestionService(
            UserRepository userRepository,
            AuditLogRepository auditLogRepository,
            OrderService orderService,
            DisplayFormatHelper displayFormatHelper) {
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.orderService = orderService;
        this.displayFormatHelper = displayFormatHelper;
    }

    @Transactional(readOnly = true)
    public List<SearchSuggestionDto> suggest(
            CustomUserDetails currentUser,
            String type,
            String query,
            String scope,
            String tab) {
        if (currentUser == null || type == null || query == null) {
            return List.of();
        }
        String q = query.trim();
        if (q.isEmpty() || q.length() > MAX_QUERY_LENGTH) {
            return List.of();
        }

        return switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "users" -> suggestUsers(currentUser, q);
            case "audit" -> suggestAuditLogs(currentUser, q);
            case "orders" -> suggestOrders(currentUser, q, scope, tab);
            default -> List.of();
        };
    }

    private List<SearchSuggestionDto> suggestUsers(CustomUserDetails currentUser, String q) {
        if (!currentUser.isAdmin()) {
            throw new AccessDeniedBusinessException("Bạn không có quyền tìm kiếm danh sách tài khoản.");
        }
        Page<User> page = userRepository.searchUsers(
                null, null, q, PageRequest.of(0, MAX_SUGGESTIONS, Sort.by(Sort.Direction.ASC, "fullName")));
        List<SearchSuggestionDto> items = new ArrayList<>();
        for (User u : page.getContent()) {
            String roleLabel = displayFormatHelper.shortRoleLabel(u.getRole());
            String badge = u.isActive() ? roleLabel : roleLabel + " · Đã khóa";
            String tone = !u.isActive() ? "slate" : roleTone(u.getRole());
            items.add(new SearchSuggestionDto(
                    u.getFullName(),
                    u.getEmail(),
                    badge,
                    tone,
                    u.getFullName(),
                    null
            ));
        }
        return items;
    }

    private List<SearchSuggestionDto> suggestAuditLogs(CustomUserDetails currentUser, String q) {
        if (!currentUser.isAdmin()) {
            throw new AccessDeniedBusinessException("Bạn không có quyền tìm kiếm nhật ký kiểm toán.");
        }
        Page<AuditLog> page = auditLogRepository.searchLogs(
                null, q, PageRequest.of(0, AUDIT_SCAN_LIMIT, Sort.by(Sort.Direction.DESC, "createdAt")));
        String qLower = q.toLowerCase(Locale.ROOT);
        Set<String> seenValues = new LinkedHashSet<>();
        List<SearchSuggestionDto> items = new ArrayList<>();

        for (AuditLog a : page.getContent()) {
            if (items.size() >= MAX_SUGGESTIONS) {
                break;
            }
            String orderCode = a.getOrder() != null ? a.getOrder().getOrderCode() : null;
            String actorName = a.getActor() != null ? a.getActor().getFullName() : "Hệ thống";
            String actorEmail = a.getActor() != null ? a.getActor().getEmail() : "";
            String ip = a.getIpAddress() != null ? a.getIpAddress() : "";

            boolean matchesOrder = orderCode != null && orderCode.toLowerCase(Locale.ROOT).contains(qLower);
            String value = matchesOrder ? orderCode : (!actorEmail.isEmpty() ? actorEmail : actorName);
            if (!seenValues.add(value)) {
                continue;
            }

            String label = orderCode != null ? orderCode + " · " + actorName : actorName;
            String sublabel = !ip.isEmpty() ? actorEmail + " · " + ip : actorEmail;
            AuditAction action = a.getAction();
            String badge = action != null ? action.getLabel() : "Sự kiện";
            items.add(new SearchSuggestionDto(label, sublabel, badge, auditTone(action), value, null));
        }
        return items;
    }

    private List<SearchSuggestionDto> suggestOrders(
            CustomUserDetails currentUser, String q, String scope, String tab) {
        String normalizedTab = (tab == null || tab.isBlank()) ? DashboardTabService.TAB_ALL : tab.trim();
        Page<CourseOrder> page = orderService.getOrdersForDashboardTab(
                currentUser, normalizedTab, q, scope, null, null, 0);
        boolean showCustomer = currentUser.isStaff() && !"mine".equalsIgnoreCase(scope);

        List<SearchSuggestionDto> items = new ArrayList<>();
        for (CourseOrder o : page.getContent()) {
            if (items.size() >= MAX_SUGGESTIONS) {
                break;
            }
            String tail = showCustomer && o.getUser() != null
                    ? o.getUser().getFullName()
                    : displayFormatHelper.shortMethodLabel(o.getLoginMethod());
            String sublabel = o.getOrderCode() + (tail.isEmpty() ? "" : " · " + tail);
            OrderStatus status = o.getStatus();
            items.add(new SearchSuggestionDto(
                    o.getCourseName(),
                    sublabel,
                    status != null ? status.getLabel() : "",
                    statusTone(status),
                    o.getOrderCode(),
                    "/orders/" + o.getId()
            ));
        }
        return items;
    }

    private String roleTone(Role role) {
        if (role == null) {
            return "slate";
        }
        return switch (role) {
            case ADMIN -> "red";
            case MANAGER -> "blue";
            case USER -> "emerald";
        };
    }

    private String statusTone(OrderStatus status) {
        if (status == null) {
            return "slate";
        }
        return switch (status) {
            case COMPLETED -> "emerald";
            case NEED_OTP, PENDING -> "amber";
            case IN_PROGRESS -> "blue";
            case CANCELLED -> "slate";
        };
    }

    private String auditTone(AuditAction action) {
        if (action == null) {
            return "blue";
        }
        return switch (action) {
            case VIEW_COURSE_CREDENTIALS, TOGGLE_USER_STATUS, ADJUST_WALLET_BALANCE -> "red";
            case UPDATE_USER_ROLE, UPDATE_COURSE_PRICE -> "amber";
            case CONFIRM_PAYMENT, CREATE_USER -> "emerald";
            case UPDATE_ORDER_STATUS, ASSIGN_MANAGER -> "blue";
        };
    }
}
