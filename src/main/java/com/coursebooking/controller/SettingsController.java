package com.coursebooking.controller;

import com.coursebooking.dto.UpdatePriceSettingRequest;
import com.coursebooking.entity.SystemSetting;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.SystemSettingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Controller cấu hình giá mặc định môn Coursera (dành cho MANAGER và ADMIN).
 * Hỗ trợ cả submit trực tiếp từ Modal dùng chung (#pricingModal) lẫn trang /settings/pricing.
 */
@Controller
@RequestMapping("/settings")
@PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
public class SettingsController {

    private final SystemSettingService systemSettingService;

    public SettingsController(SystemSettingService systemSettingService) {
        this.systemSettingService = systemSettingService;
    }

    @GetMapping("/pricing")
    public String showPricingPage(Model model) {
        BigDecimal currentPrice = systemSettingService.getDefaultCoursePrice();
        Optional<SystemSetting> settingOpt = systemSettingService.getDefaultCoursePriceSetting();

        model.addAttribute("currentPrice", currentPrice);
        model.addAttribute("settingMeta", settingOpt.orElse(null));
        if (!model.containsAttribute("priceForm")) {
            UpdatePriceSettingRequest form = new UpdatePriceSettingRequest();
            form.setDefaultCoursePrice(currentPrice);
            model.addAttribute("priceForm", form);
        }
        return "settings/pricing";
    }

    @PostMapping("/pricing")
    public Object updatePricing(
            @Valid @ModelAttribute("priceForm") UpdatePriceSettingRequest request,
            BindingResult bindingResult,
            @RequestParam(value = "fromModal", defaultValue = "false") boolean fromModal,
            @RequestParam(value = "returnUrl", required = false) String returnUrl,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        String safeRedirect = resolveSafeRedirectUrl(httpRequest, returnUrl);
        boolean ajax = RequestInfoHelper.isJsonRequest(httpRequest);

        if (bindingResult.hasErrors()) {
            Map<String, String> fieldErrors = new LinkedHashMap<>();
            bindingResult.getFieldErrors().forEach(fe -> {
                String msg = fe.getDefaultMessage();
                if (fe.isBindingFailure()) {
                    msg = "Giá phải là số nguyên VNĐ hợp lệ.";
                }
                fieldErrors.putIfAbsent(fe.getField(), msg);
            });
            String firstError = fieldErrors.isEmpty()
                    ? bindingResult.getAllErrors().get(0).getDefaultMessage()
                    : fieldErrors.values().iterator().next();
            if (ajax) {
                return ResponseEntity.badRequest().body(Map.of(
                        "fieldErrors", fieldErrors,
                        "message", firstError
                ));
            }
            if (fromModal) {
                redirectAttributes.addFlashAttribute("errorMessage", firstError);
                return "redirect:" + safeRedirect;
            }
            model.addAttribute("currentPrice", systemSettingService.getDefaultCoursePrice());
            model.addAttribute("settingMeta", systemSettingService.getDefaultCoursePriceSetting().orElse(null));
            return "settings/pricing";
        }

        try {
            int synced = systemSettingService.updateDefaultCoursePrice(
                    request,
                    currentUser,
                    RequestInfoHelper.extractClientIp(httpRequest),
                    RequestInfoHelper.extractUserAgent(httpRequest)
            );
            String msg = "Đã cập nhật giá mặc định môn Coursera thành "
                    + String.format("%,d", request.getDefaultCoursePrice().longValue()) + " VNĐ.";
            if (request.isApplyToUnpaidOrders()) {
                msg += " Đã đồng bộ cho " + synced + " đơn chưa thanh toán (các đơn đã PAID được giữ nguyên).";
            }
            if (ajax) {
                return ResponseEntity.ok(Map.of(
                        "success", true,
                        "message", msg,
                        "redirectUrl", safeRedirect
                ));
            }
            redirectAttributes.addFlashAttribute("successMessage", msg);
        } catch (BusinessException ex) {
            if (ajax) {
                return ResponseEntity.badRequest().body(Map.of(
                        "fieldErrors", Map.of("defaultCoursePrice", ex.getMessage()),
                        "message", ex.getMessage()
                ));
            }
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:" + safeRedirect;
    }

    /**
     * Chỉ cho phép redirect về đường dẫn nội bộ cùng host (chống Open Redirect qua Referer/returnUrl).
     */
    private String resolveSafeRedirectUrl(HttpServletRequest request, String returnUrl) {
        String referer = request.getHeader("Referer");
        if (referer != null && !referer.isBlank()) {
            try {
                URI uri = URI.create(referer.trim());
                String scheme = uri.getScheme();
                String host = uri.getHost();
                if (("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                        && host != null && host.equalsIgnoreCase(request.getServerName())) {
                    String pathWithQuery = buildRelativePath(uri.getRawPath(), uri.getRawQuery(), request.getContextPath());
                    if (pathWithQuery != null) {
                        return pathWithQuery;
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Bỏ qua Referer không hợp lệ
            }
        }

        if (returnUrl != null && !returnUrl.isBlank()) {
            try {
                URI uri = URI.create(returnUrl.trim());
                if (uri.getScheme() == null && uri.getHost() == null) {
                    String pathWithQuery = buildRelativePath(uri.getRawPath(), uri.getRawQuery(), request.getContextPath());
                    if (pathWithQuery != null) {
                        return pathWithQuery;
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Bỏ qua returnUrl không hợp lệ
            }
        }

        return "/dashboard";
    }

    private String buildRelativePath(String rawPath, String rawQuery, String contextPath) {
        if (rawPath == null || !rawPath.startsWith("/") || rawPath.startsWith("//") || rawPath.contains("\\")) {
            return null;
        }
        String path = rawPath;
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        if (path.isEmpty() || "/login".equals(path) || "/logout".equals(path)
                || "/error".equals(path) || "/403".equals(path)) {
            return null;
        }
        return rawQuery != null && !rawQuery.isBlank() ? path + "?" + rawQuery : path;
    }
}
