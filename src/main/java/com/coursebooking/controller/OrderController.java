package com.coursebooking.controller;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.BookingRequest;
import com.coursebooking.dto.DashboardAnalyticsDto;
import com.coursebooking.dto.DashboardTabStateDto;
import com.coursebooking.dto.DecryptedCredentialResponse;
import com.coursebooking.dto.OrderKpiSummary;
import com.coursebooking.dto.OrderUpdateRequest;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentMethod;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.DashboardTabService;
import com.coursebooking.service.OrderService;
import com.coursebooking.service.SystemSettingService;
import com.coursebooking.service.WalletService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Controller mỏng điều phối Dashboard KeroUI, tạo đơn đặt lịch, xem chi tiết, xử lý đơn và xác nhận VietQR.
 */
@Controller
public class OrderController {

    private final OrderService orderService;
    private final SystemSettingService systemSettingService;
    private final WalletService walletService;
    private final DashboardTabService dashboardTabService;
    private final AppProperties appProperties;
    private final Environment environment;

    public OrderController(
            OrderService orderService,
            SystemSettingService systemSettingService,
            WalletService walletService,
            DashboardTabService dashboardTabService,
            AppProperties appProperties,
            Environment environment) {
        this.orderService = orderService;
        this.systemSettingService = systemSettingService;
        this.walletService = walletService;
        this.dashboardTabService = dashboardTabService;
        this.appProperties = appProperties;
        this.environment = environment;
    }

    @GetMapping("/dashboard")
    public String dashboard(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String tab,
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) PaymentStatus paymentStatus,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            Model model) {
        String selectedScope = (currentUser != null && currentUser.getRole().name().equals("MANAGER") && "mine".equalsIgnoreCase(scope))
                ? "mine"
                : "assigned";

        String selectedTab = dashboardTabService.normalizeTab(tab, status, paymentStatus);
        boolean isHistoryTab = DashboardTabService.TAB_COMPLETED.equals(selectedTab)
                || DashboardTabService.TAB_CANCELLED.equals(selectedTab)
                || DashboardTabService.TAB_ALL.equals(selectedTab);
        boolean explicitTabVisit = (tab != null && !tab.isBlank()) || status != null || paymentStatus != null;
        if (explicitTabVisit && dashboardTabService.isTrackableTab(selectedTab)) {
            dashboardTabService.markTabSeen(currentUser.getId(), selectedTab, selectedScope);
        }

        LocalDate effectiveFromDate = isHistoryTab ? fromDate : null;
        LocalDate effectiveToDate = isHistoryTab ? toDate : null;
        String dateRangeError = null;
        Page<CourseOrder> orderPage;
        if (isHistoryTab && effectiveFromDate != null && effectiveToDate != null && effectiveFromDate.isAfter(effectiveToDate)) {
            dateRangeError = "Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu.";
            int pageSize = Math.min(appProperties.getPagination().getDefaultSize(), AppConstants.MAX_PAGE_SIZE);
            orderPage = Page.empty(PageRequest.of(0, pageSize));
        } else {
            orderPage = orderService.getOrdersForDashboardTab(
                    currentUser, selectedTab, keyword, selectedScope, effectiveFromDate, effectiveToDate, page);
        }

        OrderKpiSummary kpi = orderService.getKpiSummary(currentUser, selectedScope);
        DashboardAnalyticsDto analytics = orderService.getDashboardAnalytics(currentUser, kpi, selectedScope);
        DashboardTabStateDto tabState = dashboardTabService.getTabState(currentUser, selectedScope);

        OrderStatus effectiveStatus = switch (selectedTab) {
            case DashboardTabService.TAB_PENDING -> OrderStatus.PENDING;
            case DashboardTabService.TAB_NEED_OTP -> OrderStatus.NEED_OTP;
            case DashboardTabService.TAB_IN_PROGRESS -> OrderStatus.IN_PROGRESS;
            case DashboardTabService.TAB_COMPLETED, DashboardTabService.TAB_UNPAID_QR -> OrderStatus.COMPLETED;
            case DashboardTabService.TAB_CANCELLED -> OrderStatus.CANCELLED;
            default -> null;
        };
        PaymentStatus effectivePayment = DashboardTabService.TAB_UNPAID_QR.equals(selectedTab) ? PaymentStatus.UNPAID : null;

        model.addAttribute("kpi", kpi);
        model.addAttribute("analytics", analytics);
        model.addAttribute("tabState", tabState);
        model.addAttribute("orderPage", orderPage);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("selectedTab", selectedTab);
        model.addAttribute("isHistoryTab", isHistoryTab);
        model.addAttribute("fromDate", effectiveFromDate);
        model.addAttribute("toDate", effectiveToDate);
        model.addAttribute("dateRangeError", dateRangeError);
        model.addAttribute("selectedStatus", effectiveStatus);
        model.addAttribute("selectedPaymentStatus", effectivePayment);
        model.addAttribute("selectedScope", selectedScope);
        model.addAttribute("statuses", OrderStatus.values());
        if (currentUser.isAdmin()) {
            model.addAttribute("vietQrConfig", appProperties.getVietqr());
            model.addAttribute("defaultCoursePrice", systemSettingService.getDefaultCoursePrice());
            model.addAttribute("latestPaymentTxMap", walletService.findLatestPaymentTxMapForOrders(
                    orderPage.getContent().stream().map(CourseOrder::getId).toList()));
        }
        return "orders/dashboard";
    }

    /**
     * Trang đầy đủ danh sách khóa học đã hoàn thành (phân trang server-side, giữ nguyên phạm vi RBAC).
     */
    @GetMapping("/orders/completed")
    public String completedOrders(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            Model model) {
        String selectedScope = (currentUser != null && currentUser.getRole().name().equals("MANAGER") && "mine".equalsIgnoreCase(scope))
                ? "mine"
                : "assigned";

        String dateRangeError = null;
        Page<CourseOrder> orderPage;
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            dateRangeError = "Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu.";
            int pageSize = Math.min(appProperties.getPagination().getDefaultSize(), AppConstants.MAX_PAGE_SIZE);
            orderPage = Page.empty(PageRequest.of(0, pageSize));
        } else {
            orderPage = orderService.getOrdersForDashboardTab(
                    currentUser, DashboardTabService.TAB_COMPLETED, keyword, selectedScope, fromDate, toDate, page);
        }

        OrderKpiSummary kpi = orderService.getKpiSummary(currentUser, selectedScope);
        model.addAttribute("orderPage", orderPage);
        model.addAttribute("kpi", kpi);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("selectedScope", selectedScope);
        model.addAttribute("fromDate", fromDate);
        model.addAttribute("toDate", toDate);
        model.addAttribute("dateRangeError", dateRangeError);
        return "orders/completed";
    }

    /**
     * Endpoint đánh dấu đã xem một tab trên Dashboard (độc lập với chuông thông báo).
     */
    @PostMapping("/api/dashboard/tabs/mark-seen")
    @ResponseBody
    public Map<String, Boolean> markDashboardTabSeen(
            @RequestParam String tab,
            @RequestParam(required = false) String scope,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser != null) {
            dashboardTabService.markTabSeen(currentUser.getId(), tab, scope);
        }
        return Map.of("ok", true);
    }

    @GetMapping({"/orders/new", "/orders/create"})
    @PreAuthorize("hasAnyRole('USER','MANAGER')")
    public String showCreateForm(Model model) {
        if (!model.containsAttribute("bookingRequest")) {
            model.addAttribute("bookingRequest", new BookingRequest());
        }
        model.addAttribute("defaultCoursePrice", systemSettingService.getDefaultCoursePrice());
        return "orders/create";
    }

    @PostMapping({"/orders/new", "/orders/create"})
    @PreAuthorize("hasAnyRole('USER','MANAGER')")
    public String createOrder(
            @Valid @ModelAttribute("bookingRequest") BookingRequest request,
            BindingResult bindingResult,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("defaultCoursePrice", systemSettingService.getDefaultCoursePrice());
            return "orders/create";
        }
        CourseOrder created;
        try {
            created = orderService.createOrder(
                    request,
                    currentUser,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest));
        } catch (BusinessException ex) {
            bindingResult.rejectValue("paymentMethod", "paymentError", ex.getMessage());
            model.addAttribute("defaultCoursePrice", systemSettingService.getDefaultCoursePrice());
            return "orders/create";
        }
        if (created.getPaymentMethod() == PaymentMethod.WALLET) {
            redirectAttributes.addFlashAttribute("successMessage",
                    "Đặt lịch và thanh toán bằng số dư ví thành công! Mã đơn: " + created.getOrderCode());
            return "redirect:/orders/" + created.getId();
        }
        redirectAttributes.addFlashAttribute("infoMessage",
                "Đã tạo đơn " + created.getOrderCode() + ". Vui lòng quét mã VietQR để hoàn tất thanh toán.");
        return "redirect:/orders/" + created.getId() + "#vietqrSection";
    }

    @GetMapping("/orders/{id}")
    public String orderDetail(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            Model model) {
        CourseOrder order = orderService.getOrderDetail(id, currentUser);
        populateDetailModel(model, order, currentUser);

        OrderUpdateRequest updateForm = new OrderUpdateRequest();
        updateForm.setStatus(order.getStatus());
        updateForm.setAssignedManagerId(order.getAssignedManager() != null ? order.getAssignedManager().getId() : null);
        updateForm.setExpectedDeadline(order.getExpectedDeadline());
        updateForm.setPriceAmount(order.getPriceAmount() != null ? BigDecimal.valueOf(order.getPriceAmount().longValue()) : null);
        updateForm.setManagerNote(order.getManagerNote());
        model.addAttribute("updateRequest", updateForm);

        return "orders/detail";
    }

    @PostMapping("/orders/{id}/cancel")
    public String cancelOrder(
            @PathVariable Long id,
            @RequestParam(value = "from", defaultValue = "detail") String from,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        try {
            OrderService.CancelResult result = orderService.cancelOrderByUserWithRefund(
                    id,
                    currentUser,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest));
            if (result == OrderService.CancelResult.REFUNDED_TO_WALLET) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã hủy đơn hàng và hoàn 100% số tiền vào ví tài khoản của bạn.");
                return "dashboard".equals(from) ? "redirect:/dashboard" : "redirect:/orders/" + id;
            }
            if (result == OrderService.CancelResult.CANCELLED_PRESERVED) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Đã hủy đơn hàng và giữ lại hồ sơ giao dịch để đối soát/hoàn tiền.");
                return "dashboard".equals(from) ? "redirect:/dashboard" : "redirect:/orders/" + id;
            }
            redirectAttributes.addFlashAttribute("successMessage", "Đã hủy và xóa đơn hàng khỏi hệ thống.");
            return "redirect:/dashboard";
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "dashboard".equals(from) ? "redirect:/dashboard" : "redirect:/orders/" + id;
        }
    }

    @PostMapping("/orders/{id}/update")
    @PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
    public String updateOrderByStaff(
            @PathVariable Long id,
            @Valid @ModelAttribute("updateRequest") OrderUpdateRequest request,
            BindingResult bindingResult,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            CourseOrder order = orderService.getOrderDetail(id, currentUser);
            populateDetailModel(model, order, currentUser);
            return "orders/detail";
        }
        try {
            orderService.updateOrderByStaff(
                    id,
                    request,
                    currentUser,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật trạng thái và tiến độ đơn hàng.");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    /**
     * Manager/Admin xác nhận đã nhận tiền chuyển khoản VietQR.
     */
    @PostMapping("/orders/{id}/confirm-payment")
    @PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
    public String confirmPayment(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        try {
            orderService.confirmPayment(
                    id,
                    currentUser,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            redirectAttributes.addFlashAttribute("successMessage", "Đã xác nhận thanh toán thành công.");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    /**
     * Khách hàng tự thanh toán đơn hàng COMPLETED chưa thanh toán bằng số dư ví tài khoản.
     */
    @PostMapping("/orders/{id}/pay-with-wallet")
    public String payOrderWithWallet(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        try {
            walletService.payOrderWithWallet(
                    id,
                    currentUser,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            redirectAttributes.addFlashAttribute("successMessage", "Thanh toán đơn hàng bằng số dư ví thành công.");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/orders/" + id;
    }

    /**
     * Endpoint AJAX giải mã mật khẩu khóa học cho Manager/Admin.
     * Bắt buộc gọi bằng POST (có CSRF token) và luôn ghi Audit Log.
     */
    @PostMapping("/orders/{id}/reveal-credentials")
    @ResponseBody
    @PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
    public DecryptedCredentialResponse revealCredentials(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest) {
        return orderService.decryptAndAuditCredentials(
                id,
                currentUser,
                RequestInfoHelper.extractClientIp(httpRequest),
                RequestInfoHelper.extractUserAgent(httpRequest)
        );
    }

    private void populateDetailModel(Model model, CourseOrder order, CustomUserDetails currentUser) {
        boolean awaitingPrepaidQr = order.isAwaitingPrepaidVietQr();
        boolean isDevProfile = Arrays.asList(environment.getActiveProfiles()).contains("dev");
        long qrExpiresAtEpochMs = 0L;
        if (awaitingPrepaidQr && order.getCreatedAt() != null) {
            qrExpiresAtEpochMs = order.getCreatedAt()
                    .plusMinutes(appProperties.getVietqr().getQrExpirationMinutes())
                    .atZone(AppConstants.APP_ZONE)
                    .toInstant()
                    .toEpochMilli();
        }
        boolean isAmountMismatch = order.getPaymentStatus() == PaymentStatus.AMOUNT_MISMATCH;
        model.addAttribute("order", order);
        model.addAttribute("historyList", orderService.getOrderHistory(order.getId(), currentUser));
        model.addAttribute("statuses", OrderStatus.values());
        model.addAttribute("vietQrUrl", orderService.buildVietQrUrl(order));
        model.addAttribute("vietQrConfig", appProperties.getVietqr());
        model.addAttribute("transferCode", orderService.formatVietQrAddInfo(orderService.resolveTransferCode(order)));
        model.addAttribute("latestPaymentTx", walletService.findLatestPaymentTxForOrder(order.getId()));
        model.addAttribute("isAmountMismatch", isAmountMismatch);
        model.addAttribute("isAwaitingPrepaidQr", awaitingPrepaidQr);
        model.addAttribute("qrExpiresAtEpochMs", qrExpiresAtEpochMs);
        model.addAttribute("canSimulateVietQr", awaitingPrepaidQr && currentUser != null && currentUser.isAdmin());
        model.addAttribute("isOrderOwner", currentUser != null && order.getUser().getId().equals(currentUser.getId()));
        if (currentUser.isStaff()) {
            model.addAttribute("staffMembers", orderService.getActiveStaffMembers());
        }
    }
}
