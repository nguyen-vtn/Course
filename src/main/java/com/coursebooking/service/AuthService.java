package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.RegisterRequest;
import com.coursebooking.dto.ResetPasswordRequest;
import com.coursebooking.entity.PasswordResetOtp;
import com.coursebooking.entity.User;
import com.coursebooking.enums.Role;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.repository.PasswordResetOtpRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.RateLimiterService;
import com.coursebooking.security.WebSecurityConfig;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ xác thực: đăng ký tài khoản, tạo OTP 6 số và đặt lại mật khẩu.
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordResetOtpRepository otpRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final RateLimiterService rateLimiterService;
    private final SessionRegistry sessionRegistry;
    private final AppProperties appProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            UserRepository userRepository,
            PasswordResetOtpRepository otpRepository,
            PasswordEncoder passwordEncoder,
            EmailService emailService,
            RateLimiterService rateLimiterService,
            SessionRegistry sessionRegistry,
            AppProperties appProperties) {
        this.userRepository = userRepository;
        this.otpRepository = otpRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.rateLimiterService = rateLimiterService;
        this.sessionRegistry = sessionRegistry;
        this.appProperties = appProperties;
    }

    /**
     * Đăng ký tài khoản Khách hàng (Role.USER), kiểm tra trùng email và băm mật khẩu BCrypt.
     */
    @Transactional
    public User register(RegisterRequest request, String clientIp) {
        rateLimiterService.checkAllowed("register:" + clientIp);

        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("Mật khẩu xác nhận không khớp.");
        }
        if (request.getPassword().getBytes(StandardCharsets.UTF_8).length > AppConstants.MAX_PASSWORD_UTF8_BYTES) {
            throw new BusinessException("Mật khẩu không được vượt quá 72 byte (UTF-8).");
        }

        String normalizedEmail = request.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessException("Email này đã được đăng ký trong hệ thống.");
        }

        User user = new User();
        user.setFullName(request.getFullName().trim());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setRole(Role.USER);
        user.setActive(true);
        return userRepository.save(user);
    }

    /**
     * Tạo mã OTP 6 số có thời hạn (mặc định 10 phút) và gửi qua Email.
     * Lưu OTP dưới dạng hash BCrypt để tránh lộ mã nếu dữ liệu DB bị đọc.
     */
    @Transactional
    public void requestPasswordResetOtp(String rawEmail, String clientIp) {
        rateLimiterService.checkAllowed("otp-req:" + clientIp);
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();

        userRepository.findByEmailIgnoreCase(email).ifPresent(user -> {
            if (!user.isActive()) {
                return;
            }
            // Vô hiệu hóa toàn bộ OTP chưa sử dụng trước đó của tài khoản
            otpRepository.invalidateActiveOtpsByUserId(user.getId());

            String otpCode = generateNumericOtp(AppConstants.OTP_LENGTH);
            int expiryMinutes = appProperties.getOtp().getExpirationMinutes();

            PasswordResetOtp otp = new PasswordResetOtp();
            otp.setUser(user);
            otp.setOtpCode(passwordEncoder.encode(otpCode));
            otp.setAttemptCount(0);
            otp.setExpiresAt(LocalDateTime.now().plusMinutes(expiryMinutes));
            otp.setUsed(false);
            otpRepository.save(otp);

            emailService.sendPasswordResetOtp(user.getEmail(), user.getFullName(), otpCode, expiryMinutes);
        });
    }

    /**
     * Bước 1 đặt lại mật khẩu: xác thực mã OTP 6 số, kiểm tra hạn dùng và số lần nhập sai.
     * Dùng noRollbackFor = BusinessException để vẫn lưu số lần nhập sai OTP vào DB.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public void verifyPasswordResetOtp(String rawEmail, String rawOtpCode, String clientIp) {
        rateLimiterService.checkAllowed("otp-verify:" + clientIp);

        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
        String otpCode = rawOtpCode == null ? "" : rawOtpCode.trim();
        final String invalidOtpMsg = "Mã OTP không hợp lệ hoặc đã hết hạn.";

        User userRef = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new BusinessException(invalidOtpMsg));

        // Khóa dòng User để chống gửi song song nhiều request vượt ngưỡng maxAttempts
        User user = userRepository.findByIdForUpdate(userRef.getId())
                .orElseThrow(() -> new BusinessException(invalidOtpMsg));

        PasswordResetOtp otp = otpRepository.findTopByUserIdAndUsedFalseOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new BusinessException(invalidOtpMsg));

        if (otp.getExpiresAt().isBefore(LocalDateTime.now())) {
            otp.setUsed(true);
            otpRepository.save(otp);
            throw new BusinessException(invalidOtpMsg);
        }

        int maxAttempts = appProperties.getOtp().getMaxAttempts();
        if (otp.getAttemptCount() >= maxAttempts) {
            otp.setUsed(true);
            otpRepository.save(otp);
            throw new BusinessException(invalidOtpMsg);
        }

        if (!passwordEncoder.matches(otpCode, otp.getOtpCode())) {
            int nextAttempts = otp.getAttemptCount() + 1;
            otp.setAttemptCount(nextAttempts);
            if (nextAttempts >= maxAttempts) {
                otp.setUsed(true);
            }
            otpRepository.save(otp);
            throw new BusinessException(invalidOtpMsg);
        }

        // OTP hợp lệ -> đánh dấu đã sử dụng để chống dùng lại từ phiên khác
        otp.setUsed(true);
        otpRepository.save(otp);
    }

    /**
     * Bước 2 đặt lại mật khẩu: cập nhật mật khẩu mới cho email đã được xác thực trong HttpSession
     * và xóa toàn bộ OTP cũ của tài khoản trong DB.
     */
    @Transactional
    public void completePasswordReset(String verifiedEmail, ResetPasswordRequest request) {
        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("Mật khẩu mới và mật khẩu xác nhận không khớp.");
        }
        if (request.getNewPassword().getBytes(StandardCharsets.UTF_8).length > AppConstants.MAX_PASSWORD_UTF8_BYTES) {
            throw new BusinessException("Mật khẩu không được vượt quá 72 byte (UTF-8).");
        }

        String normalizedEmail = verifiedEmail == null ? "" : verifiedEmail.trim().toLowerCase();
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .filter(User::isActive)
                .orElseThrow(() -> new BusinessException("Phiên đặt lại mật khẩu không hợp lệ hoặc tài khoản đã bị khóa."));

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        // Xóa sạch OTP của user khỏi DB và vô hiệu hóa toàn bộ phiên đăng nhập cũ
        otpRepository.deleteByUserId(user.getId());
        WebSecurityConfig.expireUserSessions(sessionRegistry, user.getId(), null);
    }

    /**
     * Lấy thời điểm hết hạn (epoch milliseconds) của mã OTP đang còn hiệu lực trong DB để hiển thị đồng hồ đếm ngược.
     */
    @Transactional(readOnly = true)
    public Optional<Long> findActiveOtpExpiresAtEpochMs(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return Optional.empty();
        }
        String email = rawEmail.trim().toLowerCase();
        return userRepository.findByEmailIgnoreCase(email)
                .filter(User::isActive)
                .flatMap(user -> otpRepository.findTopByUserIdAndUsedFalseOrderByCreatedAtDesc(user.getId()))
                .map(otp -> otp.getExpiresAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
    }

    private String generateNumericOtp(int length) {
        int bound = (int) Math.pow(10, length);
        int number = secureRandom.nextInt(bound);
        return String.format("%0" + length + "d", number);
    }
}
