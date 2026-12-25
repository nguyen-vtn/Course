package com.coursebooking.service;

import com.coursebooking.dto.NotificationItemDto;
import com.coursebooking.dto.NotificationSummaryDto;
import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.OrderStatusHistory;
import com.coursebooking.entity.User;
import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.OrderStatusHistoryRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.repository.WalletTransactionRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.util.DisplayFormatHelper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ tổng hợp thông báo thực tế từ Database cho Chuông thông báo Topbar theo từng vai trò:
 * - Mọi vai trò (USER / MANAGER / ADMIN): gộp thêm biến động ví (wallet_transactions) của chính mình.
 * - Sắp xếp chung mới nhất lên đầu và đếm số chưa xem dựa trên users.notifications_last_seen_at.
 */
@Service
public class NotificationService {

    private static final int MAX_ITEMS = 10;
    private static final int FETCH_LIMIT = 20;
    private static final String WALLET_HISTORY_URL = "/profile#walletHistorySection";

    private final CourseOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final AuditLogRepository auditLogRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final UserRepository userRepository;
    private final DisplayFormatHelper displayFormatHelper;

    private record TimedNotification(
            String title,
            String message,
            String targetUrl,
            String iconClass,
            String toneClass,
            LocalDateTime occurredAt,
            String fallbackTimeLabel) {
    }

    public NotificationService(
            CourseOrderRepository orderRepository,
            OrderStatusHistoryRepository historyRepository,
            AuditLogRepository auditLogRepository,
            WalletTransactionRepository walletTransactionRepository,
            UserRepository userRepository,
            DisplayFormatHelper displayFormatHelper) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.auditLogRepository = auditLogRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.userRepository = userRepository;
        this.displayFormatHelper = displayFormatHelper;
    }

    @Transactional
    public void markAllSeen(Long userId) {
        if (userId == null) {
            return;
        }
        userRepository.updateNotificationsLastSeenAt(userId, LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public NotificationSummaryDto getNotifications(CustomUserDetails currentUser) {
        if (currentUser == null) {
            return new NotificationSummaryDto(0, List.of(), "/dashboard");
        }

        User user = userRepository.findById(currentUser.getId()).orElse(null);
        LocalDateTime lastSeenAt = user != null ? user.getNotificationsLastSeenAt() : null;
        String currentEmail = user != null ? user.getEmail() : currentUser.getUsername();

        List<TimedNotification> merged = new ArrayList<>();
        String viewAllUrl;

        // 1. Mọi vai trò đều nhận thông báo biến động ví của chính mình
        addWalletNotifications(currentUser.getId(), merged);

        // 2. Gộp thêm nguồn thông báo đặc thù theo từng vai trò
        if (currentUser.isAdmin()) {
            addAdminNotifications(currentUser.getId(), currentEmail, merged);
            viewAllUrl = "/admin/audit-logs";
        } else if (currentUser.getRole() == Role.MANAGER) {
            addManagerNotifications(currentUser.getId(), merged);
            viewAllUrl = "/dashboard?status=PENDING";
        } else {
            addUserNotifications(currentUser.getId(), merged);
            viewAllUrl = "/dashboard";
        }

        // Sắp xếp chung mới nhất lên đầu
        merged.sort(Comparator.comparing(
                TimedNotification::occurredAt,
                Comparator.nullsLast(Comparator.reverseOrder())));

        int unseenCount = 0;
        List<NotificationItemDto> items = new ArrayList<>(Math.min(merged.size(), MAX_ITEMS));
        for (TimedNotification n : merged) {
            boolean unread = n.occurredAt() != null
                    && (lastSeenAt == null || n.occurredAt().isAfter(lastSeenAt));
            if (unread) {
                unseenCount++;
            }
            if (items.size() < MAX_ITEMS) {
                String timeText = n.occurredAt() != null
                        ? formatRelativeTime(n.occurredAt())
                        : (n.fallbackTimeLabel() != null ? n.fallbackTimeLabel() : "");
                items.add(new NotificationItemDto(
                        n.title(),
                        n.message(),
                        n.targetUrl(),
                        n.iconClass(),
                        n.toneClass(),
                        timeText,
                        unread
                ));
            }
        }

        return new NotificationSummaryDto(unseenCount, items, viewAllUrl);
    }

    private void addWalletNotifications(Long userId, List<TimedNotification> out) {
        List<WalletTransaction> txs = walletTransactionRepository
                .findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, FETCH_LIMIT))
                .getContent();

        for (WalletTransaction tx : txs) {
            String amountText = displayFormatHelper.formatVnd(tx.getAmount());
            String orderCode = tx.getOrder() != null ? tx.getOrder().getOrderCode() : null;
            String note = tx.getNote() != null ? tx.getNote() : "";

            switch (tx.getSource()) {
                case MANUAL_ADMIN -> {
                    if (tx.getDirection() == WalletDirection.CREDIT) {
                        out.add(new TimedNotification(
                                "Cộng tiền vào ví",
                                "Tài khoản vừa được cộng +" + amountText + ". Lý do: " + note,
                                WALLET_HISTORY_URL,
                                "bi-plus-circle-fill",
                                "text-success",
                                tx.getCreatedAt(),
                                null
                        ));
                    } else {
                        out.add(new TimedNotification(
                                "Trừ tiền ví",
                                "Tài khoản vừa bị trừ -" + amountText + ". Lý do: " + note,
                                WALLET_HISTORY_URL,
                                "bi-dash-circle-fill",
                                "text-danger",
                                tx.getCreatedAt(),
                                null
                        ));
                    }
                }
                case AUTO_VIETQR -> out.add(new TimedNotification(
                        "Nạp tiền thành công",
                        "Nạp tự động VietQR thành công +" + amountText,
                        WALLET_HISTORY_URL,
                        "bi-qr-code-scan",
                        "text-success",
                        tx.getCreatedAt(),
                        null
                ));
                case ORDER_PAYMENT -> {
                    String targetUrl = tx.getOrder() != null
                            ? "/orders/" + tx.getOrder().getId()
                            : WALLET_HISTORY_URL;
                    String msg = orderCode != null
                            ? "Đã thanh toán đơn " + orderCode + ": -" + amountText
                            : "Đã thanh toán đơn hàng: -" + amountText;
                    out.add(new TimedNotification(
                            "Thanh toán đơn hàng",
                            msg,
                            targetUrl,
                            "bi-bag-check-fill",
                            "text-primary",
                            tx.getCreatedAt(),
                            null
                    ));
                }
                case ORDER_REFUND -> {
                    String msg = orderCode != null
                            ? "Đã hoàn +" + amountText + " từ đơn " + orderCode
                            : "Đã hoàn +" + amountText + " vào ví tài khoản";
                    out.add(new TimedNotification(
                            "Hoàn tiền đơn hàng",
                            msg,
                            WALLET_HISTORY_URL,
                            "bi-arrow-counterclockwise",
                            "text-success",
                            tx.getCreatedAt(),
                            null
                    ));
                }
            }
        }
    }

    private void addUserNotifications(Long userId, List<TimedNotification> out) {
        // Đơn đang cần khách gửi mã OTP / 2FA
        List<CourseOrder> needOtpOrders = orderRepository.findTopOrdersForNotification(
                userId, null, OrderStatus.NEED_OTP, null, PageRequest.of(0, 5));
        for (CourseOrder o : needOtpOrders) {
            out.add(new TimedNotification(
                    "Cần gửi mã OTP 2FA (" + o.getOrderCode() + ")",
                    o.getCourseName() + " đang chờ bạn cung cấp mã xác nhận.",
                    "/orders/" + o.getId(),
                    "bi-key-fill",
                    "text-warning",
                    o.getUpdatedAt(),
                    null
            ));
        }

        // Đơn đã hoàn thành và chờ khách thanh toán
        List<CourseOrder> unpaidCompleted = orderRepository.findTopOrdersForNotification(
                userId, null, OrderStatus.COMPLETED, PaymentStatus.UNPAID, PageRequest.of(0, 5));
        for (CourseOrder o : unpaidCompleted) {
            String amountText = o.getPriceAmount() != null
                    ? displayFormatHelper.formatVnd(o.getPriceAmount())
                    : "VietQR";
            out.add(new TimedNotification(
                    "Hoàn thành — Chờ thanh toán (" + o.getOrderCode() + ")",
                    o.getCourseName() + " đã xong. Vui lòng thanh toán " + amountText + ".",
                    "/orders/" + o.getId(),
                    "bi-qr-code",
                    "text-success",
                    o.getUpdatedAt(),
                    null
            ));
        }

        // Lịch sử chuyển trạng thái gần đây của đơn khách đặt
        List<OrderStatusHistory> historyList = historyRepository.findRecentTimelineScoped(
                userId, null, PageRequest.of(0, FETCH_LIMIT));
        for (OrderStatusHistory h : historyList) {
            String noteText = h.getNote() != null
                    ? displayFormatHelper.formatAuditDetail(h.getNote())
                    : h.getOrder().getCourseName();
            out.add(new TimedNotification(
                    h.getOrder().getOrderCode() + " • " + h.getNewStatus().getLabel(),
                    noteText,
                    "/orders/" + h.getOrder().getId(),
                    "bi-clock-history",
                    "text-primary",
                    h.getChangedAt(),
                    null
            ));
        }
    }

    private void addManagerNotifications(Long managerId, List<TimedNotification> out) {
        List<CourseOrder> pendingOrders = orderRepository.findTopOrdersForNotification(
                null, managerId, OrderStatus.PENDING, null, PageRequest.of(0, 5));
        for (CourseOrder o : pendingOrders) {
            out.add(new TimedNotification(
                    "Đơn mới chờ xử lý (" + o.getOrderCode() + ")",
                    o.getCourseName() + " — " + o.getUser().getFullName(),
                    "/orders/" + o.getId(),
                    "bi-hourglass-split",
                    "text-warning",
                    o.getCreatedAt(),
                    null
            ));
        }

        List<CourseOrder> unpaidCompleted = orderRepository.findTopOrdersForNotification(
                null, managerId, OrderStatus.COMPLETED, PaymentStatus.UNPAID, PageRequest.of(0, 5));
        for (CourseOrder o : unpaidCompleted) {
            out.add(new TimedNotification(
                    "Chờ xác nhận thu tiền QR (" + o.getOrderCode() + ")",
                    o.getCourseName() + " — " + o.getUser().getFullName(),
                    "/orders/" + o.getId(),
                    "bi-qr-code-scan",
                    "text-success",
                    o.getUpdatedAt(),
                    null
            ));
        }

        List<CourseOrder> needOtpOrders = orderRepository.findTopOrdersForNotification(
                null, managerId, OrderStatus.NEED_OTP, null, PageRequest.of(0, 5));
        for (CourseOrder o : needOtpOrders) {
            out.add(new TimedNotification(
                    "Đang chờ OTP từ khách (" + o.getOrderCode() + ")",
                    o.getCourseName() + " — " + o.getUser().getFullName(),
                    "/orders/" + o.getId(),
                    "bi-key",
                    "text-danger",
                    o.getUpdatedAt(),
                    null
            ));
        }

        List<OrderStatusHistory> historyList = historyRepository.findRecentTimelineScoped(
                null, managerId, PageRequest.of(0, FETCH_LIMIT));
        for (OrderStatusHistory h : historyList) {
            String noteText = h.getNote() != null
                    ? displayFormatHelper.formatAuditDetail(h.getNote())
                    : h.getOrder().getCourseName();
            out.add(new TimedNotification(
                    h.getOrder().getOrderCode() + " • " + h.getNewStatus().getLabel(),
                    noteText,
                    "/orders/" + h.getOrder().getId(),
                    "bi-activity",
                    "text-primary",
                    h.getChangedAt(),
                    null
            ));
        }
    }

    private void addAdminNotifications(Long adminId, String adminEmail, List<TimedNotification> out) {
        List<AuditLog> logs = auditLogRepository.searchLogs(
                null, null, PageRequest.of(0, FETCH_LIMIT, Sort.by(Sort.Direction.DESC, "createdAt")))
                .getContent();

        String emailLower = adminEmail == null ? "" : adminEmail.toLowerCase();
        for (AuditLog log : logs) {
            // Tránh lặp lại 2 dòng khi Admin tự cộng/trừ ví cho chính mình (đã hiện ở thông báo biến động ví cá nhân)
            if (log.getAction() == AuditAction.ADJUST_WALLET_BALANCE
                    && log.getActor() != null
                    && log.getActor().getId().equals(adminId)
                    && !emailLower.isEmpty()
                    && log.getDetail() != null
                    && log.getDetail().toLowerCase().contains(emailLower)) {
                continue;
            }

            String url = "/admin/audit-logs";
            if (log.getAction() == AuditAction.UPDATE_COURSE_PRICE) {
                url = "/settings/pricing";
            } else if (log.getOrder() != null) {
                url = "/orders/" + log.getOrder().getId();
            }
            String message = log.getDetail() != null
                    ? displayFormatHelper.formatAuditDetail(log.getDetail())
                    : log.getActor().getEmail();
            out.add(new TimedNotification(
                    log.getAction().getLabel(),
                    message,
                    url,
                    log.getAction() == AuditAction.ADJUST_WALLET_BALANCE ? "bi-wallet2" : "bi-shield-check",
                    log.getAction() == AuditAction.ADJUST_WALLET_BALANCE ? "text-warning" : "text-primary",
                    log.getCreatedAt(),
                    null
            ));
        }

        long pendingCount = orderRepository.countByStatusAndPaymentScoped(
                null, null, OrderStatus.PENDING, PaymentStatus.UNPAID);
        if (pendingCount > 0) {
            List<CourseOrder> latestPending = orderRepository.findTopOrdersForNotification(
                    null, null, OrderStatus.PENDING, null, PageRequest.of(0, 1));
            LocalDateTime latestPendingTime = latestPending.isEmpty() ? null : latestPending.get(0).getCreatedAt();
            out.add(new TimedNotification(
                    "Tổng quan hệ thống: " + pendingCount + " đơn chờ xử lý",
                    "Các đơn mới đang chờ Quản lý tiếp nhận xử lý.",
                    "/dashboard",
                    "bi-speedometer2",
                    "text-warning",
                    latestPendingTime,
                    "Hiện tại"
            ));
        }
    }

    /**
     * Chuyển đổi mốc thời gian sang dạng tương đối tiếng Việt (ví dụ: "5 phút trước", "2 giờ trước").
     */
    String formatRelativeTime(LocalDateTime time) {
        if (time == null) {
            return "";
        }
        Duration d = Duration.between(time, LocalDateTime.now());
        long minutes = Math.max(d.toMinutes(), 0);
        if (minutes < 1) {
            return "Vừa xong";
        }
        if (minutes < 60) {
            return minutes + " phút trước";
        }
        long hours = d.toHours();
        if (hours < 24) {
            return hours + " giờ trước";
        }
        long days = d.toDays();
        return days + " ngày trước";
    }
}
