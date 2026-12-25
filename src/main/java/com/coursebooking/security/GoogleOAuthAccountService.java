package com.coursebooking.security;

import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.service.AuditLogService;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Xử lý nghiệp vụ DB khi đăng nhập/đăng ký qua Google OAuth2:
 * - Bắt buộc email_verified == true.
 * - Tài khoản mới -> tạo USER, số dư 0, mật khẩu ngẫu nhiên BCrypt, ghi Audit Log.
 * - Tài khoản đã có -> giữ nguyên role, balance và kiểm tra trạng thái khóa.
 */
@Service
public class GoogleOAuthAccountService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;

    public GoogleOAuthAccountService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuditLogService auditLogService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public User resolveOrCreateGoogleUser(
            String email,
            Boolean emailVerified,
            String fullName,
            String ipAddress,
            String userAgent) {
        if (email == null || email.isBlank() || !Boolean.TRUE.equals(emailVerified)) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("email_not_verified",
                            "Email Google chưa được xác minh. Vui lòng dùng tài khoản Google đã xác minh email.", null));
        }

        String normalizedEmail = email.trim().toLowerCase();
        Optional<User> existingOpt = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (existingOpt.isPresent()) {
            User existing = existingOpt.get();
            if (!existing.isActive()) {
                throw new OAuth2AuthenticationException(
                        new OAuth2Error("account_locked",
                                "Tài khoản của bạn đã bị khóa. Vui lòng liên hệ Quản trị viên.", null));
            }
            // Giữ nguyên hoàn toàn role, balance và is_active hiện có
            return existing;
        }

        String resolvedName = resolveDisplayName(fullName, normalizedEmail);
        User newUser = new User();
        newUser.setFullName(resolvedName);
        newUser.setEmail(normalizedEmail);
        // Sinh mật khẩu ngẫu nhiên không đoán được để thỏa ràng buộc NOT NULL của bảng users
        newUser.setPasswordHash(passwordEncoder.encode(UUID.randomUUID() + "Aa1@" + UUID.randomUUID()));
        newUser.setRole(Role.USER);
        newUser.setBalance(BigDecimal.ZERO);
        newUser.setActive(true);
        User saved = userRepository.save(newUser);

        auditLogService.log(
                saved,
                null,
                AuditAction.CREATE_USER,
                ipAddress,
                userAgent,
                "Đăng ký tài khoản mới qua Google: " + saved.getEmail());
        return saved;
    }

    private String resolveDisplayName(String fullName, String normalizedEmail) {
        if (fullName != null && !fullName.isBlank()) {
            String trimmed = fullName.trim();
            return trimmed.length() <= 120 ? trimmed : trimmed.substring(0, 120);
        }
        int atIndex = normalizedEmail.indexOf('@');
        String fallback = atIndex > 0 ? normalizedEmail.substring(0, atIndex) : "Khách hàng";
        return fallback.length() <= 120 ? fallback : fallback.substring(0, 120);
    }
}
