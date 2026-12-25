package com.coursebooking.security;

import com.coursebooking.controller.VietQrWebhookController;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.PaymentTransaction;
import com.coursebooking.entity.User;
import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentMethod;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.PaymentTxStatus;
import com.coursebooking.enums.PaymentTxType;
import com.coursebooking.enums.RefundStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.enums.WalletTransactionSource;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.exception.GlobalExceptionHandler;
import com.coursebooking.exception.RateLimitExceededException;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.PasswordResetOtpRepository;
import com.coursebooking.repository.PaymentTransactionRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.repository.WalletTransactionRepository;
import com.coursebooking.service.AuthService;
import com.coursebooking.validation.StrongPasswordValidator;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.ExtendedModelMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Bộ test khóa lại toàn bộ các bản vá bảo mật Đợt 1.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SecurityHardeningWave1Test {

    private static final String WEBHOOK_SECRET = "test-webhook-secret-2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseOrderRepository orderRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private PasswordResetOtpRepository otpRepository;

    @Autowired
    private AuthService authService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private VietQrWebhookController webhookController;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User admin;
    private User manager;
    private User customer;
    private CustomUserDetails adminDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails customerDetails;

    @BeforeEach
    void setup() {
        admin = createUser("Admin Test", "sec.admin@gmail.com", Role.ADMIN, BigDecimal.ZERO);
        manager = createUser("Manager Test", "sec.mgr@gmail.com", Role.MANAGER, new BigDecimal("200000"));
        customer = createUser("Customer Test", "sec.user@gmail.com", Role.USER, new BigDecimal("100000"));
        adminDetails = new CustomUserDetails(admin);
        managerDetails = new CustomUserDetails(manager);
        customerDetails = new CustomUserDetails(customer);
    }

    private User createUser(String name, String email, Role role, BigDecimal balance) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("Strong@123"));
        u.setRole(role);
        u.setBalance(balance);
        u.setActive(true);
        return userRepository.save(u);
    }

    private CourseOrder createOrder(User owner, OrderStatus status, PaymentStatus payStatus, String amount) {
        CourseOrder o = new CourseOrder();
        o.setOrderCode("CB-SEC-" + System.nanoTime() % 1000000);
        o.setUser(owner);
        o.setCourseName("Security Test Course");
        o.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        o.setCourseEmail("sec@fpt.edu.vn");
        o.setCoursePasswordEncrypted("enc");
        o.setStatus(status);
        o.setPaymentStatus(payStatus);
        o.setPaymentMethod(PaymentMethod.VIETQR);
        o.setPriceAmount(new BigDecimal(amount));
        return orderRepository.saveAndFlush(o);
    }

    @Test
    void orderServiceBlocksPriceTamperingCancelledRollbackSelfApprovalAndDoubleRefund() throws Exception {
        // 1. Manager không được sửa priceAmount trên đơn đã PAID
        CourseOrder paidOrder = createOrder(customer, OrderStatus.PENDING, PaymentStatus.PAID, "40000");
        mockMvc.perform(post("/orders/" + paidOrder.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "IN_PROGRESS")
                        .param("priceAmount", "999999"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("errorMessage", containsString("không được phép thay đổi số tiền")));
        assertThat(orderRepository.findById(paidOrder.getId()).orElseThrow().getPriceAmount())
                .isEqualByComparingTo("40000");

        // 2. Không được chuyển ngược từ CANCELLED -> PENDING
        CourseOrder cancelledOrder = createOrder(customer, OrderStatus.CANCELLED, PaymentStatus.PAID, "40000");
        mockMvc.perform(post("/orders/" + cancelledOrder.getId() + "/update")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("status", "PENDING")
                        .param("priceAmount", "40000"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("errorMessage", containsString("Không thể chuyển trạng thái")));
        assertThat(orderRepository.findById(cancelledOrder.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);

        // 3. Manager không được tự xử lý / xác nhận thanh toán đơn do chính mình đặt
        CourseOrder mgrOwnOrder = createOrder(manager, OrderStatus.PENDING, PaymentStatus.UNPAID, "40000");
        mockMvc.perform(post("/orders/" + mgrOwnOrder.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "IN_PROGRESS")
                        .param("priceAmount", "40000"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/orders/" + mgrOwnOrder.getId() + "/confirm-payment")
                        .with(user(managerDetails))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        // 4. Hủy đơn PENDING + AMOUNT_MISMATCH có PaymentTransaction -> chuyển CANCELLED, KHÔNG hard-delete lỗi FK
        CourseOrder mismatchOrder = createOrder(customer, OrderStatus.PENDING, PaymentStatus.AMOUNT_MISMATCH, "40000");
        PaymentTransaction ptx = new PaymentTransaction();
        ptx.setTxCode("TXN-SEC-000001");
        ptx.setSepayTxId(77001L);
        ptx.setTxType(PaymentTxType.COURSE_BOOKING);
        ptx.setUser(customer);
        ptx.setOrder(mismatchOrder);
        ptx.setExpectedAmount(40000L);
        ptx.setReceivedAmount(35000L);
        ptx.setStatus(PaymentTxStatus.AMOUNT_MISMATCH);
        ptx.setRefundStatus(RefundStatus.PENDING_REFUND);
        paymentTransactionRepository.saveAndFlush(ptx);

        mockMvc.perform(post("/orders/" + mismatchOrder.getId() + "/cancel")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("successMessage", containsString("giữ lại hồ sơ")));
        assertThat(orderRepository.findById(mismatchOrder.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(paymentTransactionRepository.existsByOrderId(mismatchOrder.getId())).isTrue();

        // 5. Không thể hoàn tiền 2 lần nếu đã có WalletTransaction ORDER_REFUND cho đơn đó
        WalletTransaction existingRefund = new WalletTransaction();
        existingRefund.setUser(customer);
        existingRefund.setAmount(new BigDecimal("40000"));
        existingRefund.setDirection(WalletDirection.CREDIT);
        existingRefund.setSource(WalletTransactionSource.ORDER_REFUND);
        existingRefund.setBalanceBefore(new BigDecimal("100000"));
        existingRefund.setBalanceAfter(new BigDecimal("140000"));
        existingRefund.setOrder(paidOrder);
        existingRefund.setNote("Hoàn tiền trước đó");
        walletTransactionRepository.saveAndFlush(existingRefund);

        mockMvc.perform(post("/orders/" + paidOrder.getId() + "/cancel")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("errorMessage", containsString("đã được hoàn tiền trước đó")));
    }

    @Test
    void spoofedXForwardedForCannotBypassRateLimitAndLoginLimitsByPairNotEmailAlone() throws Exception {
        // 1. Giả mạo X-Forwarded-For không vượt được rate limit (trả về remoteAddr thật)
        String keyIp = "198.51.100.10";
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/forgot-password")
                            .with(csrf())
                            .header("X-Forwarded-For", "10.0.0." + i)
                            .with(req -> { req.setRemoteAddr(keyIp); return req; })
                            .param("email", "nobody@gmail.com"))
                    .andExpect(status().is3xxRedirection());
        }
        mockMvc.perform(post("/forgot-password")
                        .with(csrf())
                        .header("X-Forwarded-For", "10.99.99.99")
                        .with(req -> { req.setRemoteAddr(keyIp); return req; })
                        .param("email", "nobody@gmail.com"))
                .andExpect(status().isTooManyRequests());

        // 2. POST /login bị chặn 429 theo cặp (IP, email) nhưng KHÔNG khóa email đó từ IP khác
        String victimEmail = "sec.user@gmail.com";
        String attackerIp = "203.0.113.55";
        String legitimateIp = "203.0.113.99";
        for (int i = 0; i < 20; i++) {
            rateLimiterService.checkLoginAllowed(attackerIp, victimEmail);
        }
        assertThatThrownBy(() -> rateLimiterService.checkLoginAllowed(attackerIp, victimEmail))
                .isInstanceOf(RateLimitExceededException.class);
        // IP hợp lệ vẫn đăng nhập được bình thường
        mockMvc.perform(post("/login")
                        .with(csrf())
                        .with(req -> { req.setRemoteAddr(legitimateIp); return req; })
                        .param("email", victimEmail)
                        .param("password", "Strong@123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void password72ByteCapUniformOtpErrorsAndSessionInvalidationWork() throws Exception {
        // 1. Chặn mật khẩu > 72 byte UTF-8 (dù ít hơn 72 ký tự)
        StrongPasswordValidator validator = new StrongPasswordValidator();
        String multiBytePassword = "A1!" + "ệ".repeat(25); // 28 ký tự nhưng 3 + 75 = 78 bytes UTF-8
        assertThat(multiBytePassword.length()).isLessThan(72);
        assertThat(validator.isValid(multiBytePassword, null)).isFalse();
        assertThat(validator.isValid("Strong@123", null)).isTrue();

        // 2. Sai OTP trả thông báo giống hệt giữa email tồn tại và email không tồn tại
        authService.requestPasswordResetOtp("sec.user@gmail.com", "127.0.0.88");
        String existingErr = "";
        String missingErr = "";
        try {
            authService.verifyPasswordResetOtp("sec.user@gmail.com", "111111", "127.0.0.88");
        } catch (BusinessException ex) {
            existingErr = ex.getMessage();
        }
        try {
            authService.verifyPasswordResetOtp("khongtontai@gmail.com", "111111", "127.0.0.88");
        } catch (BusinessException ex) {
            missingErr = ex.getMessage();
        }
        assertThat(existingErr).isEqualTo("Mã OTP không hợp lệ hoặc đã hết hạn.");
        assertThat(missingErr).isEqualTo(existingErr);

        // 3. Khóa tài khoản -> session đang đăng nhập của user bị expire ngay
        MvcResult loginResult = mockMvc.perform(post("/login")
                        .with(csrf())
                        .with(req -> { req.setRemoteAddr("192.0.2.77"); return req; })
                        .param("email", "sec.user@gmail.com")
                        .param("password", "Strong@123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andReturn();
        MockHttpSession userSession = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(userSession).isNotNull();

        mockMvc.perform(post("/admin/users/" + customer.getId() + "/toggle-status")
                        .with(user(adminDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(get("/dashboard").session(userSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error=true"));
    }

    @Test
    void parseAmountRejectsNegativeOrMalformedAndHandlersProtectCommittedOrApiResponses() throws Exception {
        // 1. parseAmount unit test trực tiếp
        assertThat(webhookController.parseAmount("40000")).isEqualByComparingTo("40000");
        assertThat(webhookController.parseAmount("40000.00")).isEqualByComparingTo("40000");
        assertThat(webhookController.parseAmount(40000.0)).isEqualByComparingTo("40000");
        assertThat(webhookController.parseAmount("-40000")).isNull();
        assertThat(webhookController.parseAmount("1.2.3")).isNull();
        assertThat(webhookController.parseAmount("0")).isNull();
        assertThat(webhookController.parseAmount("40000.5")).isNull();

        // Webhook với transferAmount âm hoặc lỗi định dạng -> HTTP 200 INVALID_AMOUNT (không 500, không cộng tiền)
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":99101,\"accountNumber\":\"0123456789\",\"transferType\":\"in\",\"transferAmount\":\"-40000\",\"content\":\"SEVQR CB12345678\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID_AMOUNT"));
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":99102,\"accountNumber\":\"0123456789\",\"transferType\":\"in\",\"transferAmount\":\"1.2.3\",\"content\":\"SEVQR CB12345678\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID_AMOUNT"));

        // 2. GlobalExceptionHandler trả null khi response đã committed (tránh getOutputStream() error)
        MockHttpServletRequest apiReq = new MockHttpServletRequest("GET", "/api/orders/CB-123/payment-status");
        MockHttpServletResponse committedResp = new MockHttpServletResponse();
        committedResp.setCommitted(true);
        assertThat(globalExceptionHandler.handleUnexpected(new RuntimeException("boom"), apiReq, committedResp, new ExtendedModelMap()))
                .isNull();

        // 3. Path bắt đầu bằng /api/ luôn trả JSON kể cả không có Accept: application/json
        MockHttpServletResponse jsonResp = new MockHttpServletResponse();
        Object result = globalExceptionHandler.handleUnexpected(new RuntimeException("boom"), apiReq, jsonResp, new ExtendedModelMap());
        assertThat(result).isInstanceOf(ResponseEntity.class);

        // 4. CustomUserDetails chấp nhận map attributes có value null (không văng NPE)
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("email", customer.getEmail());
        attrs.put("picture", null);
        CustomUserDetails details = new CustomUserDetails(customer, null, null, attrs);
        assertThat(details.getAttributes()).containsKey("picture");
        assertThat(details.getAttributes().get("picture")).isNull();
    }
}
