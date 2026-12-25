package com.coursebooking.service;

import com.coursebooking.dto.RegisterRequest;
import com.coursebooking.dto.ResetPasswordRequest;
import com.coursebooking.entity.PasswordResetOtp;
import com.coursebooking.entity.User;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.repository.PasswordResetOtpRepository;
import com.coursebooking.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Kiểm thử tích hợp cho luồng đăng ký, chống trùng email và OTP quên mật khẩu.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AuthAndOtpIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordResetOtpRepository otpRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void registerRejectsDuplicateEmailAndStoresBcryptHash() {
        RegisterRequest req = new RegisterRequest();
        req.setFullName("Nguyễn Minh An");
        req.setEmail("MinhAn@gmail.com");
        req.setPassword("StrongPass@123");
        req.setConfirmPassword("StrongPass@123");

        User saved = authService.register(req, "127.0.0.1");
        assertThat(saved.getEmail()).isEqualTo("minhan@gmail.com");
        assertThat(saved.getPasswordHash()).startsWith("$2");

        RegisterRequest duplicate = new RegisterRequest();
        duplicate.setFullName("Duplicate User");
        duplicate.setEmail("minhan@gmail.com");
        duplicate.setPassword("StrongPass@123");
        duplicate.setConfirmPassword("StrongPass@123");

        assertThatThrownBy(() -> authService.register(duplicate, "127.0.0.1"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("đã được đăng ký");
    }

    @Test
    void otpRequestStoresHashedOtpAndResetsPasswordSuccessfully() {
        RegisterRequest reg = new RegisterRequest();
        reg.setFullName("Lê Thị Bình");
        reg.setEmail("binh.le@gmail.com");
        reg.setPassword("OldPass@123");
        reg.setConfirmPassword("OldPass@123");
        User user = authService.register(reg, "127.0.0.2");
        assertThat(user.getBalance()).isEqualByComparingTo("0");

        authService.requestPasswordResetOtp("binh.le@gmail.com", "127.0.0.2");

        PasswordResetOtp storedOtp = otpRepository.findTopByUserIdAndUsedFalseOrderByCreatedAtDesc(user.getId())
                .orElseThrow();
        assertThat(storedOtp.getOtpCode()).startsWith("$2");

        // Ghi đè hash cho mã OTP biết trước để kiểm tra xác thực 2 bước & giới hạn nhập sai
        storedOtp.setOtpCode(passwordEncoder.encode("654321"));
        otpRepository.saveAndFlush(storedOtp);

        assertThatThrownBy(() -> authService.verifyPasswordResetOtp("binh.le@gmail.com", "000000", "127.0.0.2"))
                .isInstanceOf(BusinessException.class);
        assertThat(otpRepository.findById(storedOtp.getId()).orElseThrow().getAttemptCount()).isEqualTo(1);

        // Bước 1: xác nhận đúng OTP
        authService.verifyPasswordResetOtp("binh.le@gmail.com", "654321", "127.0.0.2");

        // Bước 2: đặt lại mật khẩu mới và xóa OTP trong DB
        ResetPasswordRequest resetReq = new ResetPasswordRequest();
        resetReq.setNewPassword("NewPass@123");
        resetReq.setConfirmPassword("NewPass@123");

        authService.completePasswordReset("binh.le@gmail.com", resetReq);

        User updated = userRepository.findById(user.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("NewPass@123", updated.getPasswordHash())).isTrue();
        assertThat(otpRepository.findById(storedOtp.getId())).isEmpty();
    }
}
