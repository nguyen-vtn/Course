package com.coursebooking.service;

import com.coursebooking.dto.DashboardTabStateDto;
import com.coursebooking.entity.User;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quản lý tab mặc định "Đang hoạt động" và mốc đã xem từng tab Dashboard lưu trong users.dashboard_tab_seen_json.
 * Hoàn toàn độc lập với chuông thông báo trên topbar (users.notifications_last_seen_at).
 */
@Service
public class DashboardTabService {

    public static final String TAB_ACTIVE = "ACTIVE";
    public static final String TAB_PENDING = "PENDING";
    public static final String TAB_NEED_OTP = "NEED_OTP";
    public static final String TAB_IN_PROGRESS = "IN_PROGRESS";
    public static final String TAB_UNPAID_QR = "UNPAID_QR";
    public static final String TAB_COMPLETED = "COMPLETED";
    public static final String TAB_CANCELLED = "CANCELLED";
    public static final String TAB_ALL = "ALL";

    private static final Set<String> TRACKABLE_TABS = Set.of(
            TAB_PENDING, TAB_NEED_OTP, TAB_UNPAID_QR, TAB_COMPLETED, TAB_CANCELLED
    );
    private static final int MAX_JSON_LENGTH = 500;
    private static final TypeReference<Map<String, String>> MAP_TYPE = new TypeReference<>() {};

    private final UserRepository userRepository;
    private final CourseOrderRepository orderRepository;
    private final ObjectMapper objectMapper;

    public DashboardTabService(
            UserRepository userRepository,
            CourseOrderRepository orderRepository,
            ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.orderRepository = orderRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Chuẩn hóa tab từ ?tab=... hoặc ?status=...&paymentStatus=...; mặc định trả về ACTIVE (Đang hoạt động).
     */
    public String normalizeTab(String tabParam, OrderStatus status, PaymentStatus paymentStatus) {
        if (tabParam != null && !tabParam.isBlank()) {
            String normalized = tabParam.trim().toUpperCase();
            return switch (normalized) {
                case TAB_ACTIVE, TAB_PENDING, TAB_NEED_OTP, TAB_IN_PROGRESS,
                     TAB_UNPAID_QR, TAB_COMPLETED, TAB_CANCELLED, TAB_ALL -> normalized;
                default -> TAB_ACTIVE;
            };
        }
        if (paymentStatus == PaymentStatus.UNPAID && (status == null || status == OrderStatus.COMPLETED)) {
            return TAB_UNPAID_QR;
        }
        if (status != null) {
            return status.name();
        }
        return TAB_ACTIVE;
    }

    public boolean isTrackableTab(String tab) {
        return tab != null && TRACKABLE_TABS.contains(tab.toUpperCase());
    }

    /**
     * Lưu mốc thời gian đã xem của một tab vào cột users.dashboard_tab_seen_json (độc lập theo tài khoản).
     */
    @Transactional
    public void markTabSeen(Long userId, String tab, String scopeParam) {
        if (userId == null || !isTrackableTab(tab)) {
            return;
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            return;
        }
        Map<String, String> seenMap = parseSeenMap(user.getDashboardTabSeenJson());
        seenMap.put(buildKey(tab.toUpperCase(), scopeParam), Instant.now().toString());
        String serialized = serializeSafe(seenMap);
        userRepository.updateDashboardTabSeenJson(userId, serialized);
    }

    /**
     * Tính số đơn Đang hoạt động và cờ chưa xem của từng tab so với dashboard_tab_seen_json.
     */
    @Transactional(readOnly = true)
    public DashboardTabStateDto getTabState(CustomUserDetails currentUser, String scopeParam) {
        if (currentUser == null) {
            return new DashboardTabStateDto(0L, false, false, false, false, false, false);
        }
        Long ownerUserId = null;
        Long managerId = null;
        if (currentUser.getRole() == Role.MANAGER) {
            if ("mine".equalsIgnoreCase(scopeParam)) {
                ownerUserId = currentUser.getId();
            } else {
                managerId = currentUser.getId();
            }
        } else if (!currentUser.isAdmin()) {
            ownerUserId = currentUser.getId();
        }

        User user = userRepository.findById(currentUser.getId()).orElse(null);
        Map<String, String> seenMap = parseSeenMap(user != null ? user.getDashboardTabSeenJson() : null);

        long activeCount = orderRepository.countActiveOrdersScoped(ownerUserId, managerId);
        boolean pendingUnseen = isTabUnseen(ownerUserId, managerId, OrderStatus.PENDING, null, seenMap, buildKey(TAB_PENDING, scopeParam));
        boolean needOtpUnseen = isTabUnseen(ownerUserId, managerId, OrderStatus.NEED_OTP, null, seenMap, buildKey(TAB_NEED_OTP, scopeParam));
        boolean unpaidQrUnseen = isTabUnseen(ownerUserId, managerId, OrderStatus.COMPLETED, PaymentStatus.UNPAID, seenMap, buildKey(TAB_UNPAID_QR, scopeParam));
        boolean completedUnseen = isTabUnseen(ownerUserId, managerId, OrderStatus.COMPLETED, null, seenMap, buildKey(TAB_COMPLETED, scopeParam));
        boolean cancelledUnseen = isTabUnseen(ownerUserId, managerId, OrderStatus.CANCELLED, null, seenMap, buildKey(TAB_CANCELLED, scopeParam));

        return new DashboardTabStateDto(
                activeCount,
                pendingUnseen,
                needOtpUnseen,
                false,
                unpaidQrUnseen,
                completedUnseen,
                cancelledUnseen
        );
    }

    private boolean isTabUnseen(
            Long ownerUserId,
            Long managerId,
            OrderStatus status,
            PaymentStatus paymentStatus,
            Map<String, String> seenMap,
            String key) {
        LocalDateTime maxUpdatedAt = orderRepository.findMaxUpdatedAtScoped(ownerUserId, managerId, status, paymentStatus);
        if (maxUpdatedAt == null) {
            return false;
        }
        String seenRaw = seenMap.get(key);
        if (seenRaw == null || seenRaw.isBlank()) {
            return true;
        }
        try {
            Instant seenAt = Instant.parse(seenRaw);
            Instant maxInstant = maxUpdatedAt.atZone(ZoneId.systemDefault()).toInstant();
            return maxInstant.isAfter(seenAt);
        } catch (Exception ex) {
            return true;
        }
    }

    private String buildKey(String tab, String scopeParam) {
        return "mine".equalsIgnoreCase(scopeParam) ? "M_" + tab : tab;
    }

    private Map<String, String> parseSeenMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> parsed = objectMapper.readValue(json, MAP_TYPE);
            return parsed != null ? new LinkedHashMap<>(parsed) : new LinkedHashMap<>();
        } catch (Exception ex) {
            return new LinkedHashMap<>();
        }
    }

    private String serializeSafe(Map<String, String> map) {
        try {
            String json = objectMapper.writeValueAsString(map);
            while (json.length() > MAX_JSON_LENGTH && !map.isEmpty()) {
                // Giữ độ dài JSON luôn nằm gọn trong NVARCHAR(500)
                String firstKey = map.keySet().iterator().next();
                map.remove(firstKey);
                json = objectMapper.writeValueAsString(map);
            }
            return json;
        } catch (Exception ex) {
            return "{}";
        }
    }
}
