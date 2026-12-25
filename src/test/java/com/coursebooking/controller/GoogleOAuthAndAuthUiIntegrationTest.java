package com.coursebooking.controller;

import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomOidcUserService;
import com.coursebooking.security.CustomUserDetails;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử giao diện split 2 cột cho 5 trang Auth và nghiệp vụ Google OAuth2 OIDC.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GoogleOAuthAndAuthUiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomOidcUserService customOidcUserService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private OidcIdToken fakeIdToken(String sub, String email, boolean verified, String name) {
        return new OidcIdToken(
                "fake-id-token-value",
                Instant.now(),
                Instant.now().plusSeconds(3600),
                Map.of(
                        "sub", sub,
                        "email", email,
                        "email_verified", verified,
                        "name", name
                )
        );
    }

    @Test
    void allFiveAuthPagesRenderDoodleCardPatrickHandNovalidateGooglePillAndOtpGrid() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("theme-sketch.css")))
                .andExpect(content().string(containsString("cb-cta-sweep")))
                .andExpect(content().string(containsString("cb-vtl")))
                .andExpect(content().string(containsString("cb-theme-switch")))
                .andExpect(content().string(containsString("cb-footer-inner")))
                .andExpect(content().string(containsString("cb-closing-cta")));

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Patrick+Hand")))
                .andExpect(content().string(containsString("Be+Vietnam+Pro")))
                .andExpect(content().string(containsString("theme-sketch.css")))
                .andExpect(content().string(containsString("cb-theme-switch")))
                .andExpect(content().string(containsString("doodle-wrapper")))
                .andExpect(content().string(containsString("doodle-card-scene")))
                .andExpect(content().string(containsString("doodle-star")))
                .andExpect(content().string(containsString("doodle-sparkle")))
                .andExpect(content().string(containsString("doodle-swirl")))
                .andExpect(content().string(containsString("novalidate")))
                .andExpect(content().string(containsString("cb-google-btn")))
                .andExpect(content().string(containsString("Đăng nhập Google chưa được cấu hình môi trường")));

        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("doodle-wrapper")))
                .andExpect(content().string(containsString("id=\"doodle-flip\"")))
                .andExpect(content().string(containsString("checked=\"checked\"")))
                .andExpect(content().string(containsString("novalidate")))
                .andExpect(content().string(containsString("cb-google-btn")));

        mockMvc.perform(get("/forgot-password"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("doodle-wrapper")))
                .andExpect(content().string(containsString("cb-back-circle")))
                .andExpect(content().string(containsString("doodle-star")))
                .andExpect(content().string(containsString("novalidate")));

        mockMvc.perform(get("/verify-otp").param("email", "demo@gmail.com"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("doodle-wrapper")))
                .andExpect(content().string(containsString("cb-back-circle")))
                .andExpect(content().string(containsString("doodle-sparkle")))
                .andExpect(content().string(containsString("cb-otp-digit")))
                .andExpect(content().string(containsString("otpCountdownWrapper")))
                .andExpect(content().string(containsString("novalidate")));

        mockMvc.perform(get("/reset-password")
                        .sessionAttr(AuthController.SESSION_VERIFIED_EMAIL, "demo@gmail.com")
                        .sessionAttr(AuthController.SESSION_VERIFIED_AT, java.time.LocalDateTime.now()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("doodle-wrapper")))
                .andExpect(content().string(containsString("cb-back-circle")))
                .andExpect(content().string(containsString("doodle-swirl")))
                .andExpect(content().string(containsString("novalidate")));
    }

    @Test
    void googleOAuthCreatesNewUserWithEmailPrincipalAndAuditLog() throws Exception {
        OidcIdToken idToken = fakeIdToken("10928374651092837465", "NewGoogle@Gmail.com", true, "Google Learner");
        CustomUserDetails principal = customOidcUserService.buildPrincipalFromOidcClaims(
                "NewGoogle@Gmail.com", true, "Google Learner", idToken, new OidcUserInfo(idToken.getClaims()));

        // Principal BẮT BUỘC trả về email chuẩn hóa (không phải numeric Google sub)
        assertThat(principal.getName()).isEqualTo("newgoogle@gmail.com");
        assertThat(principal.getUsername()).isEqualTo("newgoogle@gmail.com");
        assertThat(principal.getRole()).isEqualTo(Role.USER);

        User saved = userRepository.findByEmailIgnoreCase("newgoogle@gmail.com").orElseThrow();
        assertThat(saved.getRole()).isEqualTo(Role.USER);
        assertThat(saved.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(saved.isActive()).isTrue();
        assertThat(saved.getPasswordHash()).isNotBlank();
        assertThat(auditLogRepository.findAll()).anyMatch(log ->
                log.getAction() == AuditAction.CREATE_USER
                        && log.getActor().getId().equals(saved.getId()));

        // Đăng nhập xong truy cập thẳng /dashboard bình thường
        mockMvc.perform(get("/dashboard").with(user(principal)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đơn khóa học của bạn")));
    }

    @Test
    void googleOAuthRejectsUnverifiedEmailAndLockedAccountAndPreservesExistingRole() {
        // 1. Chặn email chưa xác minh
        OidcIdToken unverifiedToken = fakeIdToken("999001", "unverified@gmail.com", false, "Unverified");
        assertThatThrownBy(() -> customOidcUserService.buildPrincipalFromOidcClaims(
                "unverified@gmail.com", false, "Unverified", unverifiedToken, null))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .hasMessageContaining("chưa được xác minh");

        // 2. Chặn tài khoản đang bị khóa
        User locked = new User();
        locked.setFullName("Locked User");
        locked.setEmail("locked.google@gmail.com");
        locked.setPasswordHash(passwordEncoder.encode("Strong@123"));
        locked.setRole(Role.USER);
        locked.setActive(false);
        userRepository.save(locked);

        OidcIdToken lockedToken = fakeIdToken("999002", "locked.google@gmail.com", true, "Locked");
        assertThatThrownBy(() -> customOidcUserService.buildPrincipalFromOidcClaims(
                "locked.google@gmail.com", true, "Locked", lockedToken, null))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .hasMessageContaining("bị khóa");

        // 3. Tài khoản MANAGER / ADMIN đã có -> giữ nguyên role & số dư ví
        User manager = new User();
        manager.setFullName("Existing Manager");
        manager.setEmail("mgr.google@gmail.com");
        manager.setPasswordHash(passwordEncoder.encode("Strong@123"));
        manager.setRole(Role.MANAGER);
        manager.setBalance(new BigDecimal("250000"));
        manager.setActive(true);
        userRepository.save(manager);

        OidcIdToken mgrToken = fakeIdToken("999003", "mgr.google@gmail.com", true, "Manager Name Changed");
        CustomUserDetails mgrPrincipal = customOidcUserService.buildPrincipalFromOidcClaims(
                "mgr.google@gmail.com", true, "Manager Name Changed", mgrToken, null);
        assertThat(mgrPrincipal.getName()).isEqualTo("mgr.google@gmail.com");
        assertThat(mgrPrincipal.getRole()).isEqualTo(Role.MANAGER);

        User reloaded = userRepository.findByEmailIgnoreCase("mgr.google@gmail.com").orElseThrow();
        assertThat(reloaded.getRole()).isEqualTo(Role.MANAGER);
        assertThat(reloaded.getBalance()).isEqualByComparingTo("250000");
        assertThat(reloaded.isActive()).isTrue();
    }
}
