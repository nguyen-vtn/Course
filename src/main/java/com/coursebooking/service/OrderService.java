package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.BookingRequest;
import com.coursebooking.dto.DashboardAnalyticsDto;
import com.coursebooking.dto.DecryptedCredentialResponse;
import com.coursebooking.dto.OrderKpiSummary;
import com.coursebooking.dto.OrderUpdateRequest;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.OrderStatusHistory;
import com.coursebooking.entity.PaymentTransaction;
import com.coursebooking.entity.User;
import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentMethod;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.enums.WalletTransactionSource;
import com.coursebooking.exception.AccessDeniedBusinessException;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.exception.ResourceNotFoundException;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.OrderStatusHistoryRepository;
import com.coursebooking.repository.PaymentTransactionRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.repository.WalletTransactionRepository;
import com.coursebooking.security.AesEncryptionUtil;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.util.DisplayFormatHelper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ nghiệp vụ cốt lõi cho đơn đặt lịch làm thuê khóa học:
 * - Tạo đơn & mã hóa AES-256-GCM cho cả COURSE_ACCOUNT và GOOGLE_ACCOUNT.
 * - Phân quyền dữ liệu 3 vai trò (USER / MANAGER / ADMIN) chống IDOR.
 * - Giải mã mật khẩu kèm ghi Audit Log bắt buộc.
 * - Thanh toán chuyển khoản VietQR hoặc ví điện tử CourseBook.
 */
@Service
public class OrderService {

    private static final DateTimeFormatter CODE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter AUDIT_TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final DateTimeFormatter DAY_LABEL_FORMAT = DateTimeFormatter.ofPattern("dd/MM");
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final long RECENT_ACTIVITY_HOURS = 48L;
    private static final int RECENT_ACTIVITY_LIMIT = 20;

    private final CourseOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final AesEncryptionUtil aesEncryptionUtil;
    private final AuditLogService auditLogService;
    private final SystemSettingService systemSettingService;
    private final DisplayFormatHelper displayFormatHelper;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();

    public OrderService(
            CourseOrderRepository orderRepository,
            OrderStatusHistoryRepository historyRepository,
            AuditLogRepository auditLogRepository,
            UserRepository userRepository,
            WalletTransactionRepository walletTransactionRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            AesEncryptionUtil aesEncryptionUtil,
            AuditLogService auditLogService,
            SystemSettingService systemSettingService,
            DisplayFormatHelper displayFormatHelper,
            AppProperties appProperties,
            ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.aesEncryptionUtil = aesEncryptionUtil;
        this.auditLogService = auditLogService;
        this.systemSettingService = systemSettingService;
        this.displayFormatHelper = displayFormatHelper;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    private record ScopeIds(Long ownerUserId, Long managerId) {
    }

    private ScopeIds resolveScope(CustomUserDetails currentUser, String scope) {
        if (currentUser.isAdmin()) {
            return new ScopeIds(null, null);
        }
        if (currentUser.getRole() == Role.MANAGER) {
            if ("mine".equalsIgnoreCase(scope)) {
                return new ScopeIds(currentUser.getId(), null);
            }
            return new ScopeIds(null, currentUser.getId());
        }
        return new ScopeIds(currentUser.getId(), null);
    }

    /**
     * Tạo mới đơn đặt lịch hỗ trợ thanh toán ngay bằng Ví CourseBook hoặc Chuyển khoản VietQR.
     * - WALLET: khóa dòng User (PESSIMISTIC_WRITE), trừ tiền + tạo đơn PAID + ghi sổ cái + Audit Log trong 1 transaction.
     * - VIETQR: tạo đơn UNPAID kèm mã transferCode viết liền không gạch ngang để chờ webhook tự duyệt.
     */
    @Transactional
    public CourseOrder createOrder(
            BookingRequest dto,
            CustomUserDetails currentUser,
            String ipAddress,
            String userAgent) {
        if (currentUser == null || currentUser.isAdmin()) {
            throw new AccessDeniedBusinessException("Tài khoản Quản trị viên không có chức năng đặt lịch làm khóa học.");
        }
        PaymentMethod method = dto.getPaymentMethod() != null ? dto.getPaymentMethod() : PaymentMethod.VIETQR;
        BigDecimal price = systemSettingService.getDefaultCoursePrice();
        User owner = method == PaymentMethod.WALLET
                ? userRepository.findByIdForUpdate(currentUser.getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + currentUser.getId()))
                : getUserEntity(currentUser.getId());

        BigDecimal balanceBefore = owner.getBalance() == null ? BigDecimal.ZERO : owner.getBalance();
        if (method == PaymentMethod.WALLET && balanceBefore.compareTo(price) < 0) {
            throw new BusinessException("Số dư không đủ (cần " + displayFormatHelper.formatVnd(price)
                    + ", hiện có " + displayFormatHelper.formatVnd(balanceBefore)
                    + "). Hãy chọn Chuyển khoản VietQR.");
        }

        String orderCode = generateUniqueOrderCode();
        String transferCode = generateUniqueTransferCode();

        CourseOrder order = new CourseOrder();
        order.setOrderCode(orderCode);
        order.setTransferCode(transferCode);
        order.setUser(owner);
        order.setCourseName(dto.getCourseName().trim());
        order.setLoginMethod(dto.getLoginMethod());
        order.setCourseEmail(dto.getCourseEmail().trim().toLowerCase());
        // Mã hóa AES-256-GCM cho cả COURSE_ACCOUNT và GOOGLE_ACCOUNT, tuyệt đối không lưu plain text
        order.setCoursePasswordEncrypted(aesEncryptionUtil.encrypt(dto.getCoursePassword()));
        order.setStatus(OrderStatus.PENDING);
        order.setPaymentMethod(method);
        order.setPriceAmount(price);
        order.setCustomerNote(trimToNull(dto.getCustomerNote()));

        if (dto.getLoginMethod() == LoginMethod.GOOGLE_ACCOUNT) {
            order.setContactZalo(trimToNull(dto.getContactZalo()));
            order.setContactFbLink(trimToNull(dto.getContactFbLink()));
        } else {
            order.setContactZalo(null);
            order.setContactFbLink(null);
        }

        if (method == PaymentMethod.WALLET) {
            order.setPaymentStatus(PaymentStatus.PAID);
            order.setPaidAt(LocalDateTime.now(AppConstants.APP_ZONE));
        } else {
            order.setPaymentStatus(PaymentStatus.UNPAID);
            order.setPaidAt(null);
        }

        CourseOrder saved = orderRepository.save(order);

        if (method == PaymentMethod.WALLET) {
            debitWalletOnOrderCreate(saved, owner, price, balanceBefore, ipAddress, userAgent);
        } else {
            recordStatusHistory(saved, null, OrderStatus.PENDING, owner,
                    "Khách hàng khởi tạo đơn đặt lịch (chờ thanh toán VietQR).");
        }
        return saved;
    }

    private void debitWalletOnOrderCreate(
            CourseOrder saved, User owner, BigDecimal price, BigDecimal balanceBefore,
            String ipAddress, String userAgent) {
        BigDecimal balanceAfter = balanceBefore.subtract(price);
        owner.setBalance(balanceAfter);
        userRepository.save(owner);

        WalletTransaction tx = new WalletTransaction();
        tx.setUser(owner);
        tx.setAmount(price);
        tx.setDirection(WalletDirection.DEBIT);
        tx.setSource(WalletTransactionSource.ORDER_PAYMENT);
        tx.setBalanceBefore(balanceBefore);
        tx.setBalanceAfter(balanceAfter);
        tx.setReferenceCode(null);
        tx.setOrder(saved);
        tx.setNote("Thanh toán đơn hàng " + saved.getOrderCode());
        tx.setCreatedBy(owner);
        walletTransactionRepository.save(tx);

        String formattedPrice = displayFormatHelper.formatVnd(price);
        recordStatusHistory(saved, null, OrderStatus.PENDING, owner,
                "Khách hàng đặt lịch và thanh toán bằng số dư ví (" + formattedPrice + ").");
        auditLogService.log(owner, saved, AuditAction.CONFIRM_PAYMENT, ipAddress, userAgent,
                "Đặt lịch & thanh toán đơn " + saved.getOrderCode() + " bằng số dư ví: " + formattedPrice);
    }

    /**
     * Lấy danh sách đơn hàng theo tab Dashboard có phân trang phía DB và lọc khoảng ngày trên các tab lịch sử.
     */
    @Transactional(readOnly = true)
    public Page<CourseOrder> getOrdersForDashboardTab(
            CustomUserDetails currentUser,
            String tab,
            String keyword,
            String scopeParam,
            LocalDate fromDate,
            LocalDate toDate,
            int page) {
        ScopeIds scope = resolveScope(currentUser, scopeParam);
        int pageSize = Math.min(appProperties.getPagination().getDefaultSize(), AppConstants.MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));
        Pageable pageable = PageRequest.of(safePage, pageSize, sort);
        String cleanKeyword = keyword == null ? null : keyword.trim();

        String normalizedTab = tab == null ? DashboardTabService.TAB_ACTIVE : tab.toUpperCase();
        boolean isHistoryTab = DashboardTabService.TAB_COMPLETED.equals(normalizedTab)
                || DashboardTabService.TAB_CANCELLED.equals(normalizedTab)
                || DashboardTabService.TAB_ALL.equals(normalizedTab);
        LocalDateTime fromTime = (isHistoryTab && fromDate != null) ? fromDate.atStartOfDay() : null;
        LocalDateTime toTimeExclusive = (isHistoryTab && toDate != null) ? toDate.plusDays(1).atStartOfDay() : null;

        Page<CourseOrder> result = queryDashboardTabPage(scope, normalizedTab, cleanKeyword, fromTime, toTimeExclusive, pageable);
        // Nếu URL truyền page vượt quá tổng số trang hợp lệ thì tự lùi về trang cuối
        if (safePage > 0 && result.getTotalPages() > 0 && safePage >= result.getTotalPages()) {
            Pageable lastPageable = PageRequest.of(result.getTotalPages() - 1, pageSize, sort);
            result = queryDashboardTabPage(scope, normalizedTab, cleanKeyword, fromTime, toTimeExclusive, lastPageable);
        }
        return result;
    }

    private Page<CourseOrder> queryDashboardTabPage(
            ScopeIds scope,
            String normalizedTab,
            String cleanKeyword,
            LocalDateTime fromTime,
            LocalDateTime toTimeExclusive,
            Pageable pageable) {
        return switch (normalizedTab) {
            case DashboardTabService.TAB_ACTIVE ->
                    orderRepository.searchActiveOrdersScoped(scope.ownerUserId(), scope.managerId(), cleanKeyword, pageable);
            case DashboardTabService.TAB_UNPAID_QR ->
                    orderRepository.searchOrdersScoped(scope.ownerUserId(), scope.managerId(),
                            OrderStatus.COMPLETED, PaymentStatus.UNPAID, cleanKeyword, null, null, pageable);
            case DashboardTabService.TAB_ALL ->
                    orderRepository.searchOrdersScoped(scope.ownerUserId(), scope.managerId(),
                            null, null, cleanKeyword, fromTime, toTimeExclusive, pageable);
            default ->
                    orderRepository.searchOrdersScoped(scope.ownerUserId(), scope.managerId(),
                            OrderStatus.valueOf(normalizedTab), null, cleanKeyword, fromTime, toTimeExclusive, pageable);
        };
    }

    /**
     * Tổng hợp số lượng đơn theo trạng thái trong phạm vi vai trò.
     */
    @Transactional(readOnly = true)
    public OrderKpiSummary getKpiSummary(CustomUserDetails currentUser, String scopeParam) {
        ScopeIds scope = resolveScope(currentUser, scopeParam);
        List<Object[]> rows = orderRepository.countByStatusGroupedScoped(scope.ownerUserId(), scope.managerId());

        Map<OrderStatus, Long> counts = new EnumMap<>(OrderStatus.class);
        for (OrderStatus s : OrderStatus.values()) {
            counts.put(s, 0L);
        }

        long total = 0L;
        for (Object[] row : rows) {
            OrderStatus status = (OrderStatus) row[0];
            long count = ((Number) row[1]).longValue();
            counts.put(status, count);
            total += count;
        }

        return new OrderKpiSummary(
                total,
                counts.get(OrderStatus.PENDING),
                counts.get(OrderStatus.NEED_OTP),
                counts.get(OrderStatus.IN_PROGRESS),
                counts.get(OrderStatus.COMPLETED),
                counts.get(OrderStatus.CANCELLED)
        );
    }

    /**
     * Tổng hợp dữ liệu biểu đồ 7 ngày, doanh thu, tỉ lệ hoàn thành & Timeline hoạt động theo vai trò.
     */
    @Transactional(readOnly = true)
    public DashboardAnalyticsDto getDashboardAnalytics(CustomUserDetails currentUser, OrderKpiSummary kpi, String scopeParam) {
        ScopeIds scope = resolveScope(currentUser, scopeParam);

        BigDecimal paidRevenue = orderRepository.sumAmountByPaymentStatusScoped(
                scope.ownerUserId(), scope.managerId(), PaymentStatus.PAID);
        BigDecimal unpaidAmount = orderRepository.sumAmountByPaymentStatusScoped(
                scope.ownerUserId(), scope.managerId(), PaymentStatus.UNPAID);

        long unpaidCompletedOrders = orderRepository.countByStatusAndPaymentScoped(
                scope.ownerUserId(), scope.managerId(), OrderStatus.COMPLETED, PaymentStatus.UNPAID);
        long paidOrders = orderRepository.countByStatusAndPaymentScoped(
                scope.ownerUserId(), scope.managerId(), null, PaymentStatus.PAID);

        long totalUsers = 0L;
        long managerCount = 0L;
        long customerCount = 0L;
        if (currentUser.isAdmin()) {
            totalUsers = userRepository.count();
            managerCount = userRepository.countByRole(Role.MANAGER);
            customerCount = userRepository.countByRole(Role.USER);
        }

        long activeBase = Math.max(kpi.totalOrders() - kpi.cancelledOrders(), 0L);
        int completionRate = activeBase > 0
                ? (int) Math.round((kpi.completedOrders() * 100.0) / activeBase)
                : 0;
        long billableCompleted = kpi.completedOrders();
        int paymentRate = billableCompleted > 0
                ? (int) Math.round((paidOrders * 100.0) / billableCompleted)
                : 0;

        SevenDaySeries series = buildSevenDaySeries(scope);

        // USER và MANAGER ở chế độ "Đơn tôi đặt" (ownerUserId != null) không hiển thị feed 48h quản trị
        List<OrderStatusHistory> recentTimeline;
        if (scope.ownerUserId() != null) {
            recentTimeline = List.of();
        } else {
            LocalDateTime activitySince = LocalDateTime.now(AppConstants.APP_ZONE).minusHours(RECENT_ACTIVITY_HOURS);
            recentTimeline = historyRepository.findRecentTimelineSinceScoped(
                    null, scope.managerId(), activitySince, PageRequest.of(0, RECENT_ACTIVITY_LIMIT));
        }

        return new DashboardAnalyticsDto(
                paidRevenue,
                unpaidAmount,
                unpaidCompletedOrders,
                paidOrders,
                totalUsers,
                managerCount,
                customerCount,
                Math.min(completionRate, 100),
                Math.min(paymentRate, 100),
                series.labelsJson(),
                series.orderSeriesJson(),
                series.revenueSeriesJson(),
                recentTimeline
        );
    }

    private record SevenDaySeries(String labelsJson, String orderSeriesJson, String revenueSeriesJson) {
    }

    private SevenDaySeries buildSevenDaySeries(ScopeIds scope) {
        // Gom thống kê 7 ngày gần nhất bằng Java để chạy đồng nhất trên cả SQL Server và H2
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(6);
        Map<LocalDate, Long> dayOrders = new LinkedHashMap<>();
        Map<LocalDate, BigDecimal> dayRevenue = new LinkedHashMap<>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = startDate.plusDays(i);
            dayOrders.put(d, 0L);
            dayRevenue.put(d, BigDecimal.ZERO);
        }

        List<CourseOrder> recentOrders = orderRepository.findRecentOrdersScoped(
                scope.ownerUserId(), scope.managerId(), startDate.atStartOfDay());
        for (CourseOrder o : recentOrders) {
            LocalDate d = o.getCreatedAt().toLocalDate();
            if (dayOrders.containsKey(d)) {
                dayOrders.put(d, dayOrders.get(d) + 1);
                if (o.getPriceAmount() != null && o.getPaymentStatus() == PaymentStatus.PAID) {
                    dayRevenue.put(d, dayRevenue.get(d).add(o.getPriceAmount()));
                }
            }
        }

        List<String> labels = new ArrayList<>();
        List<Long> orderSeries = new ArrayList<>();
        List<BigDecimal> revenueSeries = new ArrayList<>();
        for (LocalDate d : dayOrders.keySet()) {
            labels.add(d.format(DAY_LABEL_FORMAT));
            orderSeries.add(dayOrders.get(d));
            revenueSeries.add(dayRevenue.get(d));
        }
        return new SevenDaySeries(toJson(labels), toJson(orderSeries), toJson(revenueSeries));
    }

    /**
     * Lấy chi tiết đơn hàng, kiểm tra quyền sở hữu / phân công để ngăn chặn IDOR.
     */
    @Transactional(readOnly = true)
    public CourseOrder getOrderDetail(Long orderId, CustomUserDetails currentUser) {
        CourseOrder order = orderRepository.findWithDetailsById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng #" + orderId));
        enforceReadPermission(order, currentUser);
        return order;
    }

    /**
     * Lấy lịch sử chuyển đổi trạng thái của đơn hàng.
     */
    @Transactional(readOnly = true)
    public List<OrderStatusHistory> getOrderHistory(Long orderId, CustomUserDetails currentUser) {
        CourseOrder order = getOrderDetail(orderId, currentUser);
        return historyRepository.findByOrderIdOrderByChangedAtDesc(order.getId());
    }

    public enum CancelResult {
        REFUNDED_TO_WALLET,
        CANCELLED_PRESERVED,
        HARD_DELETED
    }

    /**
     * Khách hàng hủy đơn PENDING (có khóa dòng CourseOrder để chống race condition với Manager/Webhook):
     * - Nếu PAID: KHÔNG hard-delete, kiểm tra chưa hoàn tiền rồi chuyển CANCELLED và hoàn 100% vào ví.
     * - Nếu AMOUNT_MISMATCH hoặc đã có payment_transactions: KHÔNG hard-delete (tránh lỗi FK), chuyển CANCELLED.
     * - Nếu UNPAID và chưa có giao dịch: xóa vĩnh viễn như cũ.
     */
    @Transactional
    public CancelResult cancelOrderByUserWithRefund(
            Long orderId,
            CustomUserDetails currentUser,
            String ipAddress,
            String userAgent) {
        CourseOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng #" + orderId));
        if (currentUser == null || !order.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedBusinessException("Bạn không có quyền hủy đơn hàng của người khác.");
        }

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BusinessException("Đơn đã được tiếp nhận xử lý, không thể hủy.");
        }

        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            refundAndCancelPaidOrder(order, currentUser.getId(), ipAddress, userAgent);
            return CancelResult.REFUNDED_TO_WALLET;
        }

        if (order.getPaymentStatus() == PaymentStatus.AMOUNT_MISMATCH
                || paymentTransactionRepository.existsByOrderId(order.getId())) {
            User owner = getUserEntity(currentUser.getId());
            order.setStatus(OrderStatus.CANCELLED);
            orderRepository.save(order);

            String note = "Khách hàng hủy đơn (giữ lại hồ sơ đối soát thanh toán / chờ admin hoàn tiền nếu sai số tiền).";
            recordStatusHistory(order, OrderStatus.PENDING, OrderStatus.CANCELLED, owner, note);
            auditLogService.log(owner, order, AuditAction.UPDATE_ORDER_STATUS, ipAddress, userAgent,
                    "Khách hủy đơn " + order.getOrderCode() + " (giữ lại lịch sử giao dịch VietQR).");
            return CancelResult.CANCELLED_PRESERVED;
        }

        // Đơn PENDING chưa thanh toán và chưa có giao dịch: dọn sạch bản ghi con trước khi hard delete
        Long targetOrderId = order.getId();
        historyRepository.deleteByOrderId(targetOrderId);
        auditLogRepository.deleteByOrderId(targetOrderId);
        orderRepository.deleteById(targetOrderId);
        orderRepository.flush();
        return CancelResult.HARD_DELETED;
    }

    private void refundAndCancelPaidOrder(
            CourseOrder order, Long currentUserId, String ipAddress, String userAgent) {
        if (walletTransactionRepository.existsByOrderIdAndSource(order.getId(), WalletTransactionSource.ORDER_REFUND)) {
            throw new BusinessException("Đơn hàng này đã được hoàn tiền trước đó.");
        }
        User owner = userRepository.findByIdForUpdate(currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + currentUserId));
        BigDecimal refundAmount = order.getPriceAmount() == null ? BigDecimal.ZERO : order.getPriceAmount();
        BigDecimal before = owner.getBalance() == null ? BigDecimal.ZERO : owner.getBalance();
        BigDecimal after = before.add(refundAmount);

        owner.setBalance(after);
        userRepository.save(owner);

        if (refundAmount.compareTo(BigDecimal.ZERO) > 0) {
            WalletTransaction refundTx = new WalletTransaction();
            refundTx.setUser(owner);
            refundTx.setAmount(refundAmount);
            refundTx.setDirection(WalletDirection.CREDIT);
            refundTx.setSource(WalletTransactionSource.ORDER_REFUND);
            refundTx.setBalanceBefore(before);
            refundTx.setBalanceAfter(after);
            refundTx.setReferenceCode(null);
            refundTx.setOrder(order);
            refundTx.setNote("Hoàn tiền 100% do hủy đơn " + order.getOrderCode());
            refundTx.setCreatedBy(owner);
            walletTransactionRepository.save(refundTx);
        }

        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);

        String formattedRefund = displayFormatHelper.formatVnd(refundAmount);
        recordStatusHistory(order, OrderStatus.PENDING, OrderStatus.CANCELLED, owner,
                "Khách hàng hủy đơn và đã được hoàn 100% số tiền (" + formattedRefund + ") vào ví.");
        auditLogService.log(owner, order, AuditAction.UPDATE_ORDER_STATUS, ipAddress, userAgent,
                "Khách hủy đơn " + order.getOrderCode() + " đã thanh toán, hoàn " + formattedRefund + " vào ví.");
    }

    /**
     * Manager hoặc Admin cập nhật trạng thái, người phụ trách, deadline, số tiền và ghi chú tiến độ.
     * Bắt buộc có số tiền > 0 khi chuyển sang COMPLETED để phục vụ xuất mã QR VietQR.
     */
    @Transactional
    public void updateOrderByStaff(Long orderId, OrderUpdateRequest dto, CustomUserDetails currentUser,
                                   String ipAddress, String userAgent) {
        if (!currentUser.isStaff()) {
            throw new AccessDeniedBusinessException("Chỉ Quản lý hoặc Quản trị viên mới được cập nhật tiến độ đơn.");
        }

        CourseOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng #" + orderId));
        enforceReadPermission(order, currentUser);
        if (!currentUser.isAdmin() && order.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedBusinessException("Quản lý không được tự xử lý đơn hàng do chính mình đặt.");
        }
        if (order.isAwaitingPrepaidVietQr()
                && dto.getStatus() != OrderStatus.PENDING
                && dto.getStatus() != OrderStatus.CANCELLED) {
            throw new BusinessException("Đơn hàng chưa được thanh toán VietQR, chưa thể chuyển sang xử lý.");
        }
        User actor = getUserEntity(currentUser.getId());

        OrderStatus oldStatus = order.getStatus();
        OrderStatus newStatus = dto.getStatus();
        if (!oldStatus.canTransitionTo(newStatus)) {
            throw new BusinessException("Không thể chuyển trạng thái đơn từ "
                    + oldStatus.getLabel() + " sang " + newStatus.getLabel() + ".");
        }
        if (order.getPaymentStatus() == PaymentStatus.PAID
                && dto.getPriceAmount() != null
                && order.getPriceAmount() != null
                && dto.getPriceAmount().compareTo(order.getPriceAmount()) != 0) {
            throw new BusinessException("Đơn hàng đã thanh toán, không được phép thay đổi số tiền.");
        }

        BigDecimal effectivePrice = dto.getPriceAmount() != null ? dto.getPriceAmount() : order.getPriceAmount();
        effectivePrice = effectivePrice != null ? BigDecimal.valueOf(effectivePrice.longValue()) : null;
        if (newStatus == OrderStatus.COMPLETED
                && (effectivePrice == null || effectivePrice.compareTo(BigDecimal.ZERO) <= 0)) {
            throw new BusinessException("Khi chuyển đơn sang Hoàn thành, vui lòng nhập số tiền thanh toán (> 0 VNĐ).");
        }

        if (dto.getAssignedManagerId() != null) {
            User assignee = getUserEntity(dto.getAssignedManagerId());
            if (!assignee.isActive() || (assignee.getRole() != Role.MANAGER && assignee.getRole() != Role.ADMIN)) {
                throw new BusinessException("Người được phân công phải là Quản lý hoặc Quản trị viên đang hoạt động.");
            }
            order.setAssignedManager(assignee);
        } else {
            order.setAssignedManager(null);
        }

        order.setStatus(newStatus);
        order.setExpectedDeadline(dto.getExpectedDeadline());
        order.setPriceAmount(effectivePrice);
        order.setManagerNote(trimToNull(dto.getManagerNote()));
        orderRepository.save(order);

        if (oldStatus != newStatus) {
            String note = trimToNull(dto.getManagerNote());
            recordStatusHistory(order, oldStatus, newStatus, actor,
                    note != null ? note : "Cập nhật trạng thái đơn hàng.");
        }

        String detail = String.format("Cập nhật đơn %s: %s -> %s%s",
                order.getOrderCode(),
                oldStatus.name(),
                newStatus.name(),
                effectivePrice != null ? ", giá " + effectivePrice.toPlainString() + "đ" : "");
        auditLogService.log(actor, order, AuditAction.UPDATE_ORDER_STATUS, ipAddress, userAgent, detail);
    }

    /**
     * Manager hoặc Admin xác nhận khách hàng đã chuyển khoản VietQR thành công.
     */
    @Transactional
    public void confirmPayment(Long orderId, CustomUserDetails currentUser, String ipAddress, String userAgent) {
        if (!currentUser.isStaff()) {
            throw new AccessDeniedBusinessException("Chỉ Quản lý hoặc Quản trị viên mới được xác nhận thanh toán.");
        }

        CourseOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng #" + orderId));
        enforceReadPermission(order, currentUser);
        if (!currentUser.isAdmin() && order.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedBusinessException("Quản lý không được tự xác nhận thanh toán cho đơn do chính mình đặt.");
        }

        if (order.getStatus() != OrderStatus.COMPLETED && !order.isAwaitingPrepaidVietQr()) {
            throw new BusinessException("Chỉ có thể xác nhận thanh toán cho đơn chờ VietQR hoặc đã Hoàn thành.");
        }
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            throw new BusinessException("Đơn hàng này đã được xác nhận thanh toán trước đó.");
        }
        if (order.getPriceAmount() == null || order.getPriceAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Đơn hàng chưa có số tiền hợp lệ.");
        }

        User actor = getUserEntity(currentUser.getId());
        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPaidAt(LocalDateTime.now());
        orderRepository.save(order);

        String note = "Xác nhận đã nhận thanh toán chuyển khoản VietQR (" + order.getPriceAmount().longValue() + "đ).";
        recordStatusHistory(order, order.getStatus(), order.getStatus(), actor, note);
        auditLogService.log(actor, order, AuditAction.CONFIRM_PAYMENT, ipAddress, userAgent,
                "Xác nhận thanh toán đơn " + order.getOrderCode() + ": " + order.getPriceAmount().toPlainString() + "đ");
    }

    /**
     * Sinh URL ảnh VietQR Quick Link chuẩn img.vietqr.io (không gọi API /v2/generate):
     * - Đơn trả trước đang chờ thanh toán VietQR (PENDING + UNPAID + VIETQR).
     * - Đơn cũ trả sau (COMPLETED + UNPAID).
     */
    public String buildVietQrUrl(CourseOrder order) {
        boolean eligible = order.getPaymentStatus() == PaymentStatus.UNPAID
                && order.getPriceAmount() != null
                && order.getPriceAmount().compareTo(BigDecimal.ZERO) > 0
                && (order.isAwaitingPrepaidVietQr() || order.getStatus() == OrderStatus.COMPLETED);
        if (!eligible) {
            return null;
        }
        AppProperties.VietQr qr = appProperties.getVietqr();
        long amountVnd = order.getPriceAmount().longValue();
        if (amountVnd <= 0) {
            return null;
        }
        String bankBin = qr.getBankId() == null ? "" : qr.getBankId().trim();
        String accountNo = qr.getAccountNo() == null ? "" : qr.getAccountNo().trim();
        String template = (qr.getTemplate() == null || qr.getTemplate().isBlank()) ? "compact2" : qr.getTemplate().trim();
        String transferCode = resolveTransferCode(order);
        String rawAddInfo = formatVietQrAddInfo(transferCode);
        String rawAccountName = qr.getAccountName() == null ? "" : qr.getAccountName().trim();
        String addInfo = URLEncoder.encode(rawAddInfo, StandardCharsets.UTF_8).replace("+", "%20");
        String accountName = URLEncoder.encode(rawAccountName, StandardCharsets.UTF_8).replace("+", "%20");
        return String.format(
                "https://img.vietqr.io/image/%s-%s-%s.png?amount=%d&addInfo=%s&accountName=%s",
                bankBin, accountNo, template, amountVnd, addInfo, accountName
        );
    }

    /**
     * Tiền tố SEVQR bắt buộc cho VietinBank/SePay khi hiển thị nội dung CK và nhúng vào addInfo Quick Link.
     */
    public String formatVietQrAddInfo(String transferCode) {
        String clean = transferCode == null ? "" : transferCode.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        return clean.isEmpty() ? "" : "SEVQR " + clean;
    }

    public String resolveTransferCode(CourseOrder order) {
        String raw = (order.getTransferCode() != null && !order.getTransferCode().isBlank())
                ? order.getTransferCode()
                : (order.getOrderCode() == null ? "" : order.getOrderCode());
        String normalized = raw.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        // Giới hạn tối đa 25 ký tự không dấu theo chuẩn addInfo VietQR
        return normalized.length() > 25 ? normalized.substring(0, 25) : normalized;
    }

    /**
     * Trả về trạng thái thanh toán của đơn hàng cho cơ chế polling từ giao diện (chống IDOR).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getPaymentStatusView(String code, CustomUserDetails currentUser) {
        if (currentUser == null) {
            throw new AccessDeniedBusinessException("Vui lòng đăng nhập để kiểm tra trạng thái thanh toán.");
        }
        String clean = code == null ? "" : code.trim();
        String normalized = clean.replace("-", "").toUpperCase();
        CourseOrder order = orderRepository.findByOrderCodeIgnoreCase(clean)
                .or(() -> orderRepository.findByTransferCodeIgnoreCase(normalized))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng " + clean));
        enforceReadPermission(order, currentUser);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderCode", order.getOrderCode());
        payload.put("transferCode", resolveTransferCode(order));
        payload.put("transferAddInfo", formatVietQrAddInfo(resolveTransferCode(order)));
        payload.put("status", order.getStatus().name());
        payload.put("statusLabel", order.getStatus().getLabel());
        payload.put("paymentStatus", order.getPaymentStatus().name());
        payload.put("paid", order.getPaymentStatus() == PaymentStatus.PAID);
        boolean isMismatch = order.getPaymentStatus() == PaymentStatus.AMOUNT_MISMATCH;
        payload.put("amountMismatch", isMismatch);
        if (isMismatch) {
            PaymentTransaction latestTx = paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(order.getId()).orElse(null);
            if (latestTx != null) {
                payload.put("mismatchTxCode", latestTx.getTxCode());
                long exp = latestTx.getExpectedAmount() != null ? latestTx.getExpectedAmount() : 0L;
                long rec = latestTx.getReceivedAmount() != null ? latestTx.getReceivedAmount() : 0L;
                payload.put("mismatchExpectedAmount", displayFormatHelper.formatVnd(BigDecimal.valueOf(exp)));
                payload.put("mismatchReceivedAmount", displayFormatHelper.formatVnd(BigDecimal.valueOf(rec)));
            }
        }
        payload.put("paidAt", order.getPaidAt() != null ? order.getPaidAt().format(AUDIT_TIME_FORMAT) : null);
        payload.put("priceAmount", order.getPriceAmount() != null ? displayFormatHelper.formatVnd(order.getPriceAmount()) : "");
        return payload;
    }

    /**
     * Giải mã mật khẩu khóa học (áp dụng cho cả COURSE_ACCOUNT và GOOGLE_ACCOUNT).
     * BẮT BUỘC ghi Audit Log trong cùng transaction.
     */
    @Transactional
    public DecryptedCredentialResponse decryptAndAuditCredentials(Long orderId, CustomUserDetails currentUser,
                                                                  String ipAddress, String userAgent) {
        if (!currentUser.isStaff()) {
            throw new AccessDeniedBusinessException("Bạn không có quyền xem thông tin đăng nhập khóa học.");
        }

        CourseOrder order = orderRepository.findWithDetailsById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng #" + orderId));
        enforceReadPermission(order, currentUser);

        if (order.getCoursePasswordEncrypted() == null || order.getCoursePasswordEncrypted().isBlank()) {
            throw new BusinessException("Đơn hàng này chưa lưu mật khẩu đăng nhập.");
        }

        User actor = getUserEntity(currentUser.getId());
        String decryptedPassword = aesEncryptionUtil.decrypt(order.getCoursePasswordEncrypted());

        String detail = "Đã giải mã và xem mật khẩu tài khoản (" + order.getLoginMethod().name()
                + ") của đơn " + order.getOrderCode();
        auditLogService.log(actor, order, AuditAction.VIEW_COURSE_CREDENTIALS, ipAddress, userAgent, detail);

        return new DecryptedCredentialResponse(
                order.getOrderCode(),
                order.getCourseEmail(),
                decryptedPassword,
                LocalDateTime.now().format(AUDIT_TIME_FORMAT)
        );
    }

    /**
     * Lấy danh sách nhân sự (MANAGER + ADMIN đang hoạt động) cho dropdown phân công đơn.
     */
    @Transactional(readOnly = true)
    public List<User> getActiveStaffMembers() {
        return userRepository.findByRoleInAndActiveTrueOrderByFullNameAsc(List.of(Role.MANAGER, Role.ADMIN));
    }

    private void enforceReadPermission(CourseOrder order, CustomUserDetails currentUser) {
        if (currentUser.isAdmin()) {
            return;
        }
        if (currentUser.getRole() == Role.MANAGER) {
            boolean isOpenOrAssigned = order.getAssignedManager() == null
                    || order.getAssignedManager().getId().equals(currentUser.getId());
            if (!isOpenOrAssigned) {
                throw new AccessDeniedBusinessException("Đơn hàng này đã được phân công cho Quản lý khác.");
            }
            return;
        }
        if (!order.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedBusinessException("Bạn không có quyền xem hoặc thao tác trên đơn hàng của người khác.");
        }
    }

    private void recordStatusHistory(CourseOrder order, OrderStatus oldStatus, OrderStatus newStatus,
                                     User changedBy, String note) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrder(order);
        history.setOldStatus(oldStatus);
        history.setNewStatus(newStatus);
        history.setChangedBy(changedBy);
        history.setNote(note);
        historyRepository.save(history);
    }

    private User getUserEntity(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + userId));
    }

    private String generateUniqueOrderCode() {
        String datePart = LocalDateTime.now(AppConstants.APP_ZONE).format(CODE_DATE_FORMAT);
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = AppConstants.ORDER_CODE_PREFIX + "-" + datePart + "-" + randomCode(4);
            if (!orderRepository.existsByOrderCode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Không thể sinh mã đơn hàng duy nhất.");
    }

    private String generateUniqueTransferCode() {
        // Mã ngắn gọn CB + 8 ký tự in hoa/số để ngân hàng không cắt cụt (đi cùng tiền tố "SEVQR ")
        for (int attempt = 0; attempt < 25; attempt++) {
            String candidate = "CB" + randomCode(8);
            if (!orderRepository.existsByTransferCode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Không thể sinh mã nội dung chuyển khoản duy nhất.");
    }

    private String randomCode(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CODE_ALPHABET.charAt(secureRandom.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return "[]";
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
