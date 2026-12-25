package com.coursebooking.controller;

import com.coursebooking.dto.AdminCreateUserRequest;
import com.coursebooking.dto.WalletTransactionViewDto;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.Role;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.AdminUserService;
import com.coursebooking.service.AuditLogService;
import com.coursebooking.service.WalletService;
import com.coursebooking.util.DisplayFormatHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Controller khu vực Quản trị viên (ADMIN): quản lý tài khoản, xem & xuất CSV Nhật ký kiểm toán.
 */
@Controller
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private static final DateTimeFormatter FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final AdminUserService adminUserService;
    private final AuditLogService auditLogService;
    private final WalletService walletService;
    private final DisplayFormatHelper displayFormatHelper;

    public AdminController(
            AdminUserService adminUserService,
            AuditLogService auditLogService,
            WalletService walletService,
            DisplayFormatHelper displayFormatHelper) {
        this.adminUserService = adminUserService;
        this.auditLogService = auditLogService;
        this.walletService = walletService;
        this.displayFormatHelper = displayFormatHelper;
    }

    @GetMapping("/users")
    public String listUsers(
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            Model model) {
        model.addAttribute("userStats", adminUserService.getUserStats());
        model.addAttribute("selectedRole", role);
        model.addAttribute("selectedActive", active);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("roles", Role.values());
        // Quy tắc 1 Admin duy nhất: chỉ cho phép tạo/chuyển đổi giữa USER và MANAGER
        model.addAttribute("assignableRoles", List.of(Role.USER, Role.MANAGER));

        if (role == null) {
            var adminGroup = adminUserService.searchUsersGroup(Role.ADMIN, active, keyword, 10);
            var managerGroup = adminUserService.searchUsersGroup(Role.MANAGER, active, keyword, 20);
            var customerGroup = adminUserService.searchUsersGroup(Role.USER, active, keyword, 20);
            model.addAttribute("isGroupedView", true);
            model.addAttribute("adminGroupPage", adminGroup);
            model.addAttribute("managerGroupPage", managerGroup);
            model.addAttribute("customerGroupPage", customerGroup);
            model.addAttribute("allGroupsEmpty", adminGroup.isEmpty() && managerGroup.isEmpty() && customerGroup.isEmpty());
        } else {
            model.addAttribute("isGroupedView", false);
            model.addAttribute("userPage", adminUserService.searchUsers(role, active, keyword, page));
        }

        if (!model.containsAttribute("createUserRequest")) {
            AdminCreateUserRequest defaultReq = new AdminCreateUserRequest();
            defaultReq.setRole(Role.MANAGER);
            model.addAttribute("createUserRequest", defaultReq);
        }
        return "admin/users";
    }

    @PostMapping("/users/create")
    public Object createUser(
            @Valid @ModelAttribute("createUserRequest") AdminCreateUserRequest request,
            BindingResult bindingResult,
            @AuthenticationPrincipal CustomUserDetails currentAdmin,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        boolean ajax = RequestInfoHelper.isJsonRequest(httpRequest);
        if (bindingResult.hasErrors()) {
            Map<String, String> fieldErrors = extractFieldErrors(bindingResult);
            String firstError = bindingResult.getAllErrors().get(0).getDefaultMessage();
            return ajaxOrRedirectError(ajax, fieldErrors, firstError, "/admin/users", redirectAttributes);
        }
        try {
            adminUserService.createUser(
                    request,
                    currentAdmin,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            String okMsg = "Đã tạo tài khoản " + request.getEmail().trim().toLowerCase() + " thành công.";
            return ajaxOrRedirectSuccess(ajax, okMsg, "/admin/users", redirectAttributes);
        } catch (BusinessException ex) {
            String field = ex.getMessage().toLowerCase().contains("email") ? "email" : "role";
            return ajaxOrRedirectError(ajax, Map.of(field, ex.getMessage()), ex.getMessage(), "/admin/users", redirectAttributes);
        }
    }

    @PostMapping("/users/{id}/role")
    public String updateRole(
            @PathVariable Long id,
            @RequestParam Role role,
            @AuthenticationPrincipal CustomUserDetails currentAdmin,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        try {
            adminUserService.updateUserRole(
                    id,
                    role,
                    currentAdmin,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật vai trò tài khoản.");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/users/{id}/toggle-status")
    public String toggleStatus(
            @PathVariable Long id,
            @AuthenticationPrincipal CustomUserDetails currentAdmin,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        try {
            boolean active = adminUserService.toggleUserStatus(
                    id,
                    currentAdmin,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            redirectAttributes.addFlashAttribute("successMessage",
                    active ? "Đã mở khóa tài khoản." : "Đã khóa tài khoản.");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    /**
     * Chỉ ADMIN được phép cộng / trừ số dư ví thủ công; ghi sổ cái và Audit Log.
     * Hỗ trợ cả form POST thường lẫn AJAX JSON trả về fieldErrors từng ô.
     */
    @PostMapping("/users/{id}/wallet/adjust")
    public Object adjustWalletBalance(
            @PathVariable Long id,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String amount,
            @RequestParam(required = false) String note,
            @AuthenticationPrincipal CustomUserDetails currentAdmin,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        boolean ajax = RequestInfoHelper.isJsonRequest(httpRequest);
        Map<String, String> fieldErrors = new LinkedHashMap<>();

        WalletDirection parsedDirection = null;
        if (direction == null || direction.isBlank()) {
            fieldErrors.put("direction", "Vui lòng chọn loại điều chỉnh (Cộng tiền hoặc Trừ tiền).");
        } else {
            try {
                parsedDirection = WalletDirection.valueOf(direction.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                fieldErrors.put("direction", "Loại điều chỉnh không hợp lệ.");
            }
        }

        BigDecimal parsedAmount = null;
        try {
            parsedAmount = walletService.parsePositiveIntegerVnd(amount);
        } catch (BusinessException ex) {
            fieldErrors.put("amount", ex.getMessage());
        }

        String cleanNote = note == null ? "" : note.trim();
        if (cleanNote.isEmpty()) {
            fieldErrors.put("note", "Vui lòng nhập lý do điều chỉnh số dư.");
        } else if (cleanNote.length() > 500) {
            fieldErrors.put("note", "Lý do điều chỉnh tối đa 500 ký tự.");
        }

        if (!fieldErrors.isEmpty()) {
            String firstError = fieldErrors.values().iterator().next();
            return ajaxOrRedirectError(ajax, fieldErrors, firstError, "/admin/users", redirectAttributes);
        }

        try {
            walletService.adjustBalanceByAdmin(
                    id,
                    parsedDirection,
                    parsedAmount,
                    cleanNote,
                    currentAdmin,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            String actionText = parsedDirection == WalletDirection.CREDIT ? "cộng " : "trừ ";
            String okMsg = "Đã " + actionText + displayFormatHelper.formatVnd(parsedAmount) + " thành công và ghi vào sổ cái.";
            return ajaxOrRedirectSuccess(ajax, okMsg, "/admin/users", redirectAttributes);
        } catch (BusinessException ex) {
            return ajaxOrRedirectError(ajax, Map.of("amount", ex.getMessage()), ex.getMessage(), "/admin/users", redirectAttributes);
        }
    }

    /**
     * Trả về tối đa 25 biến động số dư gần nhất của một tài khoản cho Modal lịch sử ví.
     */
    @GetMapping("/users/{id}/wallet-history")
    @ResponseBody
    public List<WalletTransactionViewDto> walletHistory(@PathVariable Long id) {
        return walletService.getRecentTransactionViews(id);
    }

    @GetMapping("/audit-logs")
    public String auditLogs(
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) String group,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            Model model) {
        String cleanGroup = group == null ? "" : group.trim().toUpperCase();
        model.addAttribute("logPage", auditLogService.searchLogs(action, cleanGroup, keyword, fromDate, toDate, page));
        model.addAttribute("auditStats", auditLogService.getStats());
        model.addAttribute("selectedAction", action);
        model.addAttribute("selectedGroup", cleanGroup);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("fromDate", fromDate);
        model.addAttribute("toDate", toDate);
        model.addAttribute("actions", AuditAction.values());
        return "admin/audit-logs";
    }

    /**
     * Xuất báo cáo Nhật ký kiểm toán ra file CSV (UTF-8 có BOM để mở đúng tiếng Việt trên Excel)
     * và phòng chống CSV Formula Injection.
     */
    @GetMapping("/audit-logs/export")
    public ResponseEntity<byte[]> exportAuditLogsCsv(
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) String group,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        byte[] csvBytes = auditLogService.buildAuditLogsCsv(action, group, keyword, fromDate, toDate);
        String filename = "audit-logs-" + LocalDate.now().format(FILE_DATE_FORMAT) + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csvBytes);
    }

    private Object ajaxOrRedirectSuccess(boolean ajax, String message, String redirectUrl, RedirectAttributes ra) {
        if (ajax) {
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", message,
                    "redirectUrl", redirectUrl
            ));
        }
        ra.addFlashAttribute("successMessage", message);
        return "redirect:" + redirectUrl;
    }

    private Object ajaxOrRedirectError(
            boolean ajax, Map<String, String> fieldErrors, String message, String redirectUrl, RedirectAttributes ra) {
        if (ajax) {
            return ResponseEntity.badRequest().body(Map.of(
                    "fieldErrors", fieldErrors,
                    "message", message
            ));
        }
        ra.addFlashAttribute("errorMessage", message);
        return "redirect:" + redirectUrl;
    }

    private Map<String, String> extractFieldErrors(BindingResult bindingResult) {
        Map<String, String> errors = new LinkedHashMap<>();
        bindingResult.getFieldErrors().forEach(fe -> errors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        if (errors.isEmpty() && bindingResult.hasGlobalErrors()) {
            errors.put("email", bindingResult.getGlobalErrors().get(0).getDefaultMessage());
        }
        return errors;
    }
}
