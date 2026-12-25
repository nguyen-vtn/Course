package com.coursebooking.controller;

import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.ForgotPasswordRequest;
import com.coursebooking.dto.RegisterRequest;
import com.coursebooking.dto.ResetPasswordRequest;
import com.coursebooking.dto.VerifyOtpRequest;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.security.WebSecurityConfig;
import com.coursebooking.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.time.Instant;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Controller xử lý đăng nhập, đăng ký tài khoản và luồng quên mật khẩu OTP 2 bước (/verify-otp -> /reset-password).
 */
@Controller
public class AuthController {

    public static final String SESSION_VERIFIED_EMAIL = "RESET_PASSWORD_VERIFIED_EMAIL";
    public static final String SESSION_VERIFIED_AT = "RESET_PASSWORD_VERIFIED_AT";
    public static final String SESSION_OTP_REQUESTED_EMAIL = "RESET_PASSWORD_REQUESTED_EMAIL";
    public static final String SESSION_OTP_FALLBACK_EXPIRES_AT = "RESET_PASSWORD_OTP_FALLBACK_EXPIRES_AT";

    private final AuthService authService;
    private final AppProperties appProperties;
    private final String googleClientId;
    private final String googleClientSecret;

    public AuthController(
            AuthService authService,
            AppProperties appProperties,
            @Value("${spring.security.oauth2.client.registration.google.client-id:}") String googleClientId,
            @Value("${spring.security.oauth2.client.registration.google.client-secret:}") String googleClientSecret) {
        this.authService = authService;
        this.appProperties = appProperties;
        this.googleClientId = googleClientId;
        this.googleClientSecret = googleClientSecret;
    }

    private boolean isGoogleOAuthConfigured() {
        return googleClientId != null && !googleClientId.isBlank() && !"not-configured".equals(googleClientId.trim())
                && googleClientSecret != null && !googleClientSecret.isBlank() && !"not-configured".equals(googleClientSecret.trim());
    }

    @GetMapping("/login")
    public String showLogin(Authentication authentication, HttpServletRequest httpRequest, Model model) {
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            return "redirect:/dashboard";
        }
        HttpSession session = httpRequest.getSession(false);
        if (session != null && session.getAttribute(WebSecurityConfig.SESSION_OAUTH_ERROR) instanceof String oauthErr) {
            model.addAttribute("oauthErrorMessage", oauthErr);
            session.removeAttribute(WebSecurityConfig.SESSION_OAUTH_ERROR);
        }
        if (!model.containsAttribute("registerRequest")) {
            model.addAttribute("registerRequest", new RegisterRequest());
        }
        model.addAttribute("isRegisterMode", false);
        model.addAttribute("googleOAuthEnabled", isGoogleOAuthConfigured());
        return "auth/login";
    }

    @GetMapping("/register")
    public String showRegister(Model model) {
        if (!model.containsAttribute("registerRequest")) {
            model.addAttribute("registerRequest", new RegisterRequest());
        }
        model.addAttribute("isRegisterMode", true);
        model.addAttribute("googleOAuthEnabled", isGoogleOAuthConfigured());
        return "auth/register";
    }

    @PostMapping("/register")
    public String processRegister(
            @Valid @ModelAttribute("registerRequest") RegisterRequest request,
            BindingResult bindingResult,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("isRegisterMode", true);
            model.addAttribute("googleOAuthEnabled", isGoogleOAuthConfigured());
            return "auth/register";
        }
        try {
            authService.register(request, RequestInfoHelper.extractClientIp(httpRequest));
        } catch (BusinessException ex) {
            bindingResult.reject("registerError", ex.getMessage());
            model.addAttribute("isRegisterMode", true);
            model.addAttribute("googleOAuthEnabled", isGoogleOAuthConfigured());
            return "auth/register";
        }
        redirectAttributes.addFlashAttribute("successMessage",
                "Đăng ký tài khoản thành công! Vui lòng đăng nhập để đặt lịch.");
        return "redirect:/login";
    }

    @GetMapping("/forgot-password")
    public String showForgotPassword(Model model) {
        if (!model.containsAttribute("forgotRequest")) {
            model.addAttribute("forgotRequest", new ForgotPasswordRequest());
        }
        return "auth/forgot-password";
    }

    @PostMapping("/forgot-password")
    public String processForgotPassword(
            @Valid @ModelAttribute("forgotRequest") ForgotPasswordRequest request,
            BindingResult bindingResult,
            HttpServletRequest httpRequest,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "auth/forgot-password";
        }
        clearResetSession(httpRequest.getSession(false));
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        authService.requestPasswordResetOtp(normalizedEmail, RequestInfoHelper.extractClientIp(httpRequest));
        // Lưu mốc dự phòng theo thời hạn cấu hình để không lộ email tồn tại nếu chưa đăng ký
        long fallbackExpiresAt = Instant.now()
                .plusSeconds(appProperties.getOtp().getExpirationMinutes() * 60L)
                .toEpochMilli();
        HttpSession session = httpRequest.getSession(true);
        session.setAttribute(SESSION_OTP_REQUESTED_EMAIL, normalizedEmail);
        session.setAttribute(SESSION_OTP_FALLBACK_EXPIRES_AT, fallbackExpiresAt);
        redirectAttributes.addFlashAttribute("infoMessage",
                "Nếu email tồn tại trong hệ thống, mã OTP 6 số đã được gửi (hiệu lực "
                        + appProperties.getOtp().getExpirationMinutes() + " phút).");
        redirectAttributes.addAttribute("email", normalizedEmail);
        return "redirect:/verify-otp";
    }

    @GetMapping("/verify-otp")
    public String showVerifyOtp(
            @RequestParam(required = false) String email,
            HttpServletRequest httpRequest,
            Model model) {
        if (!model.containsAttribute("verifyRequest")) {
            if (email == null || email.isBlank()) {
                return "redirect:/forgot-password";
            }
            VerifyOtpRequest dto = new VerifyOtpRequest();
            dto.setEmail(email.trim().toLowerCase());
            model.addAttribute("verifyRequest", dto);
        }
        VerifyOtpRequest form = (VerifyOtpRequest) model.getAttribute("verifyRequest");
        populateOtpExpiry(model, form != null ? form.getEmail() : email, httpRequest.getSession(false));
        return "auth/verify-otp";
    }

    @PostMapping("/verify-otp")
    public String processVerifyOtp(
            @Valid @ModelAttribute("verifyRequest") VerifyOtpRequest request,
            BindingResult bindingResult,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        String normalizedEmail = request.getEmail() == null ? "" : request.getEmail().trim().toLowerCase();
        if (bindingResult.hasErrors()) {
            populateOtpExpiry(model, normalizedEmail, httpRequest.getSession(false));
            return "auth/verify-otp";
        }
        try {
            authService.verifyPasswordResetOtp(
                    normalizedEmail,
                    request.getOtpCode(),
                    RequestInfoHelper.extractClientIp(httpRequest)
            );
        } catch (BusinessException ex) {
            bindingResult.reject("verifyOtpError", ex.getMessage());
            populateOtpExpiry(model, normalizedEmail, httpRequest.getSession(false));
            return "auth/verify-otp";
        }

        // Đánh dấu đã qua bước xác thực OTP vào HttpSession trước khi cho phép vào /reset-password
        HttpSession session = httpRequest.getSession(true);
        session.setAttribute(SESSION_VERIFIED_EMAIL, normalizedEmail);
        session.setAttribute(SESSION_VERIFIED_AT, LocalDateTime.now());
        redirectAttributes.addFlashAttribute("successMessage",
                "Xác nhận mã OTP thành công! Vui lòng nhập mật khẩu mới.");
        return "redirect:/reset-password";
    }

    @GetMapping("/reset-password")
    public String showResetPassword(HttpServletRequest httpRequest, RedirectAttributes redirectAttributes, Model model) {
        String verifiedEmail = getValidVerifiedEmail(httpRequest.getSession(false));
        if (verifiedEmail == null) {
            clearResetSession(httpRequest.getSession(false));
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Vui lòng nhập email và xác nhận mã OTP trước khi đặt lại mật khẩu.");
            return "redirect:/forgot-password";
        }
        model.addAttribute("verifiedEmail", verifiedEmail);
        if (!model.containsAttribute("resetRequest")) {
            model.addAttribute("resetRequest", new ResetPasswordRequest());
        }
        return "auth/reset-password";
    }

    @PostMapping("/reset-password")
    public String processResetPassword(
            @Valid @ModelAttribute("resetRequest") ResetPasswordRequest request,
            BindingResult bindingResult,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        HttpSession session = httpRequest.getSession(false);
        String verifiedEmail = getValidVerifiedEmail(session);
        if (verifiedEmail == null) {
            clearResetSession(session);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Phiên xác thực OTP đã hết hạn. Vui lòng thực hiện lại từ đầu.");
            return "redirect:/forgot-password";
        }

        if (bindingResult.hasErrors()) {
            model.addAttribute("verifiedEmail", verifiedEmail);
            return "auth/reset-password";
        }
        try {
            authService.completePasswordReset(verifiedEmail, request);
        } catch (BusinessException ex) {
            model.addAttribute("verifiedEmail", verifiedEmail);
            bindingResult.reject("resetError", ex.getMessage());
            return "auth/reset-password";
        }

        clearResetSession(session);
        redirectAttributes.addFlashAttribute("successMessage",
                "Đặt lại mật khẩu thành công! Bạn có thể đăng nhập bằng mật khẩu mới.");
        return "redirect:/login";
    }

    private String getValidVerifiedEmail(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object emailAttr = session.getAttribute(SESSION_VERIFIED_EMAIL);
        Object timeAttr = session.getAttribute(SESSION_VERIFIED_AT);
        if (!(emailAttr instanceof String email) || email.isBlank() || !(timeAttr instanceof LocalDateTime verifiedAt)) {
            return null;
        }
        LocalDateTime expiry = verifiedAt.plusMinutes(appProperties.getOtp().getExpirationMinutes());
        return LocalDateTime.now().isAfter(expiry) ? null : email;
    }

    private void populateOtpExpiry(Model model, String email, HttpSession session) {
        long fallback = 0L;
        String requestedEmail = null;
        if (session != null) {
            if (session.getAttribute(SESSION_OTP_FALLBACK_EXPIRES_AT) instanceof Long ms) {
                fallback = ms;
            }
            if (session.getAttribute(SESSION_OTP_REQUESTED_EMAIL) instanceof String reqEmail) {
                requestedEmail = reqEmail;
            }
        }
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase();
        // Chỉ trả mốc hết hạn thật trong DB nếu đúng session đã gọi /forgot-password cho email đó (chống dò email)
        boolean matchesSession = requestedEmail != null && requestedEmail.equals(normalizedEmail);
        long expiresAtEpochMs = matchesSession
                ? authService.findActiveOtpExpiresAtEpochMs(normalizedEmail).orElse(fallback)
                : fallback;
        model.addAttribute("otpExpiresAtEpochMs", expiresAtEpochMs);
    }

    private void clearResetSession(HttpSession session) {
        if (session != null) {
            session.removeAttribute(SESSION_VERIFIED_EMAIL);
            session.removeAttribute(SESSION_VERIFIED_AT);
            session.removeAttribute(SESSION_OTP_REQUESTED_EMAIL);
            session.removeAttribute(SESSION_OTP_FALLBACK_EXPIRES_AT);
        }
    }
}
