package com.coursebooking.controller;

import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.PaymentTransaction;
import com.coursebooking.entity.User;
import com.coursebooking.entity.WalletTopupRequest;
import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentMethod;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.PaymentTxStatus;
import com.coursebooking.enums.PaymentTxType;
import com.coursebooking.enums.RefundStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.enums.TopupStatus;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.enums.WalletTransactionSource;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.PaymentTransactionRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.repository.WalletTopupRequestRepository;
import com.coursebooking.repository.WalletTransactionRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.WalletService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử luồng thanh toán VietQR + SEVQR + sổ cái payment_transactions + webhook SePay:
 * 1. Nạp ví 23,456đ (content "123-456-SEVQR NAP...") -> cộng đúng 23,456đ, tạo tx_code.
 * 2. Gửi lại cùng sepay_tx_id -> idempotent, không cộng lần 2, trả 200 {"success": true}.
 * 3. Book course đúng 40,000đ -> duyệt đơn PAID.
 * 4. Book course 35,000đ và 50,000đ -> đơn AMOUNT_MISMATCH, refund_status=PENDING_REFUND, trả 200 {"success": true}.
 * 5. Content không chứa CB/NAP -> lưu UNMATCHED, refund_status=PENDING_REFUND.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CheckoutAndVietQrWebhookIntegrationTest {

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
    private WalletTopupRequestRepository topupRequestRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private WalletService walletService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User customer;
    private User otherCustomer;
    private User manager;
    private User admin;
    private CustomUserDetails customerDetails;
    private CustomUserDetails otherCustomerDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails adminDetails;

    @BeforeEach
    void setup() {
        customer = createUser("Khách Checkout", "checkout.user@gmail.com", Role.USER, new BigDecimal("100000"));
        otherCustomer = createUser("Khách Khác", "other.user@gmail.com", Role.USER, BigDecimal.ZERO);
        manager = createUser("Quản lý Checkout", "checkout.mgr@gmail.com", Role.MANAGER, BigDecimal.ZERO);
        admin = createUser("Admin Checkout", "checkout.admin@gmail.com", Role.ADMIN, BigDecimal.ZERO);

        customerDetails = new CustomUserDetails(customer);
        otherCustomerDetails = new CustomUserDetails(otherCustomer);
        managerDetails = new CustomUserDetails(manager);
        adminDetails = new CustomUserDetails(admin);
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

    private CourseOrder createVietQrOrder(String courseName) throws Exception {
        mockMvc.perform(post("/orders/new")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", courseName)
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "qr@fpt.edu.vn")
                        .param("coursePassword", "Secret#123")
                        .param("paymentMethod", "VIETQR"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/orders/*#vietqrSection"));

        return orderRepository.findAll().stream()
                .filter(o -> courseName.equals(o.getCourseName()))
                .findFirst().orElseThrow();
    }

    @Test
    void walletCheckoutDeductsBalanceAndRefundsOnCancelWithoutHardDelete() throws Exception {
        mockMvc.perform(post("/orders/new")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", "Wallet Paid Course")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "wallet@fpt.edu.vn")
                        .param("coursePassword", "Secret#123")
                        .param("paymentMethod", "WALLET"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        CourseOrder order = orderRepository.findAll().stream()
                .filter(o -> "Wallet Paid Course".equals(o.getCourseName()))
                .findFirst().orElseThrow();
        assertThat(order.getPaymentMethod()).isEqualTo(PaymentMethod.WALLET);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getTransferCode()).matches("^CB[A-Z0-9]{8}$");

        User afterPay = userRepository.findById(customer.getId()).orElseThrow();
        assertThat(afterPay.getBalance()).isEqualByComparingTo("60000");

        List<WalletTransaction> payTxs = walletTransactionRepository
                .findByUserIdOrderByCreatedAtDesc(customer.getId(), PageRequest.of(0, 10)).getContent();
        assertThat(payTxs).hasSize(1);
        assertThat(payTxs.get(0).getSource()).isEqualTo(WalletTransactionSource.ORDER_PAYMENT);
        assertThat(payTxs.get(0).getDirection()).isEqualTo(WalletDirection.DEBIT);

        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Wallet Paid Course")));

        mockMvc.perform(post("/orders/" + order.getId() + "/cancel")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("successMessage", containsString("hoàn 100%")));

        CourseOrder cancelled = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(userRepository.findById(customer.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("100000");

        mockMvc.perform(post("/orders/new")
                        .with(user(otherCustomerDetails))
                        .with(csrf())
                        .param("courseName", "Should Fail Wallet")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "fail@fpt.edu.vn")
                        .param("coursePassword", "Secret#123")
                        .param("paymentMethod", "WALLET"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Số dư không đủ")));
    }

    @Test
    void walletTopupSePay23456DuplicateIdAndUnmatchedAreTrackedInPaymentTransactions() throws Exception {
        // 1. Tạo yêu cầu nạp ví (NAP + 8 ký tự), không lấy số tiền từ client
        WalletTopupRequest topup = walletService.createTopupRequest(customer.getId());
        assertThat(topup.getTransferCode()).matches("^NAP[A-Z0-9]{8}$");
        assertThat(walletService.buildTopupVietQrUrl(topup))
                .contains("https://img.vietqr.io/image/970415-0123456789-compact2.png")
                .contains("addInfo=SEVQR%20" + topup.getTransferCode());

        // Nạp ví 23,456đ với content bị VietinBank chèn dãy số phía trước
        String topupPayload = "{\"id\":88001,\"gateway\":\"VietinBank\",\"accountNumber\":\"0123456789\","
                + "\"transferType\":\"in\",\"transferAmount\":23456,\"referenceCode\":\"FT-88001\","
                + "\"content\":\"123-456-SEVQR " + topup.getTransferCode().toLowerCase() + " NGUYEN\"}";
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(topupPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.txCode").value(org.hamcrest.Matchers.startsWith("TXN-")));

        assertThat(userRepository.findById(customer.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("123456");
        assertThat(topupRequestRepository.findById(topup.getId()).orElseThrow().getStatus())
                .isEqualTo(TopupStatus.COMPLETED);

        PaymentTransaction savedTopupTx = paymentTransactionRepository.findAll().stream()
                .filter(tx -> Long.valueOf(88001L).equals(tx.getSepayTxId()))
                .findFirst().orElseThrow();
        assertThat(savedTopupTx.getTxType()).isEqualTo(PaymentTxType.WALLET_TOPUP);
        assertThat(savedTopupTx.getStatus()).isEqualTo(PaymentTxStatus.SUCCESS);
        assertThat(savedTopupTx.getRefundStatus()).isEqualTo(RefundStatus.NONE);
        assertThat(savedTopupTx.getReceivedAmount()).isEqualTo(23456L);
        assertThat(savedTopupTx.getTxCode()).matches("^TXN-\\d{8}-[A-Z0-9]{6}$");

        // 2. Gửi lại cùng sepay_tx_id = 88001 -> không cộng lần 2, vẫn trả 200 {"success": true}
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(topupPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("ALREADY_PROCESSED"));
        assertThat(userRepository.findById(customer.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("123456");

        // 5. Content không chứa mã CB/NAP -> lưu UNMATCHED + PENDING_REFUND, trả 200 {"success": true}
        String unmatchedPayload = "{\"id\":88002,\"gateway\":\"VietinBank\",\"accountNumber\":\"0123456789\","
                + "\"transferType\":\"in\",\"transferAmount\":15000,\"referenceCode\":\"FT-88002\","
                + "\"content\":\"Chuyen tien khong ghi ma don\"}";
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unmatchedPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("UNMATCHED"));

        PaymentTransaction unmatchedTx = paymentTransactionRepository.findAll().stream()
                .filter(tx -> Long.valueOf(88002L).equals(tx.getSepayTxId()))
                .findFirst().orElseThrow();
        assertThat(unmatchedTx.getTxType()).isEqualTo(PaymentTxType.UNMATCHED);
        assertThat(unmatchedTx.getStatus()).isEqualTo(PaymentTxStatus.UNMATCHED);
        assertThat(unmatchedTx.getRefundStatus()).isEqualTo(RefundStatus.PENDING_REFUND);
    }

    @Test
    void courseBookingWebhookExactMatchApprovesAndWrongAmountsFlagAmountMismatch() throws Exception {
        // 3. Book course đúng 40,000đ -> duyệt đơn PAID (kiểm tra cả SEVQR prefix & HMAC)
        CourseOrder exactOrder = createVietQrOrder("Exact Match Course");
        String exactCode = exactOrder.getTransferCode();
        assertThat(exactCode).matches("^CB[A-Z0-9]{8}$");

        String expectedQrUrl = "https://img.vietqr.io/image/970415-0123456789-compact2.png?amount=40000&addInfo=SEVQR%20"
                + exactCode + "&accountName=COURSEBOOK%20DEMO";
        mockMvc.perform(get("/orders/" + exactOrder.getId()).with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("vietQrUrl", expectedQrUrl))
                .andExpect(content().string(containsString("SEVQR " + exactCode)))
                .andExpect(content().string(containsString("VietinBank (ICB)")))
                .andExpect(content().string(containsString("0123456789")))
                .andExpect(content().string(containsString("COURSEBOOK DEMO")));

        // Chặn quyền thiếu/sai secret -> 401
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        // Manager KHÔNG thấy đơn chờ QR ở tab Chờ xử lý
        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Exact Match Course"))));

        // Polling chủ đơn thấy paid=false, người khác bị 403
        mockMvc.perform(get("/api/orders/" + exactOrder.getOrderCode() + "/payment-status").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paid").value(false));
        mockMvc.perform(get("/api/orders/" + exactOrder.getOrderCode() + "/payment-status").with(user(otherCustomerDetails)))
                .andExpect(status().isForbidden());

        // Sai accountNumber -> 200 {"success": true}, KHÔNG tự duyệt
        String mismatchAcct = "{\"id\":92703,\"gateway\":\"VietinBank\",\"accountNumber\":\"999999999999\","
                + "\"transferType\":\"in\",\"transferAmount\":40000,\"content\":\"SEVQR " + exactCode + "\"}";
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mismatchAcct))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("IGNORED_ACCOUNT_MISMATCH"));
        assertThat(orderRepository.findById(exactOrder.getId()).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.UNPAID);

        // Chuyển đúng 40,000đ + HMAC-SHA256 + lowercase -> PAID
        String exactPayload = "{\"id\":92704,\"gateway\":\"VietinBank\",\"accountNumber\":\"0123456789\","
                + "\"transferType\":\"in\",\"transferAmount\":40000,\"referenceCode\":\"FT-92704\","
                + "\"content\":\"CT DEN:998877 SEVQR " + exactCode.toLowerCase() + " COURSEBOOK DEMO\"}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String hmacHex = java.util.HexFormat.of().formatHex(mac.doFinal(exactPayload.getBytes(StandardCharsets.UTF_8)));

        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("X-Webhook-Signature", "sha256=" + hmacHex)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exactPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        assertThat(orderRepository.findById(exactOrder.getId()).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(paymentTransactionRepository.existsBySepayTxId(92704L)).isTrue();

        // Sau khi PAID -> đơn đã vào tab Chờ xử lý của Manager
        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Exact Match Course")));

        // 4a. Book course chuyển THIẾU 35,000đ -> AMOUNT_MISMATCH + PENDING_REFUND
        CourseOrder underOrder = createVietQrOrder("Underpaid Course");
        String underPayload = "{\"id\":92710,\"gateway\":\"VietinBank\",\"accountNumber\":\"0123456789\","
                + "\"transferType\":\"in\",\"transferAmount\":35000,\"referenceCode\":\"FT-92710\","
                + "\"content\":\"999-SEVQR " + underOrder.getTransferCode() + "\"}";
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(underPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("AMOUNT_MISMATCH"));

        assertThat(orderRepository.findById(underOrder.getId()).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.AMOUNT_MISMATCH);
        PaymentTransaction underTx = paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(underOrder.getId()).orElseThrow();
        assertThat(underTx.getStatus()).isEqualTo(PaymentTxStatus.AMOUNT_MISMATCH);
        assertThat(underTx.getRefundStatus()).isEqualTo(RefundStatus.PENDING_REFUND);
        assertThat(underTx.getExpectedAmount()).isEqualTo(40000L);
        assertThat(underTx.getReceivedAmount()).isEqualTo(35000L);

        // UI chi tiết đơn và polling hiển thị rõ sai số tiền + tx_code
        mockMvc.perform(get("/api/orders/" + underOrder.getOrderCode() + "/payment-status").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountMismatch").value(true))
                .andExpect(jsonPath("$.mismatchTxCode").value(underTx.getTxCode()));
        mockMvc.perform(get("/orders/" + underOrder.getId()).with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(underTx.getTxCode())))
                .andExpect(content().string(containsString("Sai số tiền — đơn chưa được xác nhận")));

        // Admin thấy cột mã giao dịch & badge Chờ hoàn tiền trên /dashboard
        mockMvc.perform(get("/dashboard").with(user(adminDetails)).param("tab", "ALL"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(underTx.getTxCode())))
                .andExpect(content().string(containsString("Chờ hoàn tiền")));

        // 4b. Book course chuyển DƯ 50,000đ -> AMOUNT_MISMATCH + PENDING_REFUND (KHÔNG duyệt đơn)
        CourseOrder overOrder = createVietQrOrder("Overpaid Course");
        String overPayload = "{\"id\":92711,\"gateway\":\"VietinBank\",\"accountNumber\":\"0123456789\","
                + "\"transferType\":\"in\",\"transferAmount\":50000,\"referenceCode\":\"FT-92711\","
                + "\"content\":\"SEVQR " + overOrder.getTransferCode() + "\"}";
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("AMOUNT_MISMATCH"));

        assertThat(orderRepository.findById(overOrder.getId()).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.AMOUNT_MISMATCH);
        PaymentTransaction overTx = paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(overOrder.getId()).orElseThrow();
        assertThat(overTx.getStatus()).isEqualTo(PaymentTxStatus.AMOUNT_MISMATCH);
        assertThat(overTx.getRefundStatus()).isEqualTo(RefundStatus.PENDING_REFUND);
        assertThat(overTx.getExpectedAmount()).isEqualTo(40000L);
        assertThat(overTx.getReceivedAmount()).isEqualTo(50000L);

        // Kiểm tra endpoint giả lập vẫn chặn USER, cho phép ADMIN
        mockMvc.perform(post("/api/dev/vietqr/simulate")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("orderId", exactOrder.getId().toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/dev/vietqr/simulate")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("orderId", exactOrder.getId().toString()))
                .andExpect(status().isOk());

        // Kiểm tra script SQL duy nhất có đủ bảng mới & GO batch separation
        String sql = Files.readString(Path.of("database/course_booking_db.sql"), StandardCharsets.UTF_8);
        assertThat(sql).contains("payment_transactions", "wallet_topup_requests", "UX_payment_tx_sepay_tx_id", "AMOUNT_MISMATCH");
    }

    @Test
    void walletTopupModalApiCreatesQrEnforcesIdorAndUpdatesStatusAfterWebhook() throws Exception {
        // 1. Giao diện Dashboard & Profile hiển thị modal & nút Nạp tiền vào ví
        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"walletTopupModal\"")))
                .andExpect(content().string(containsString("Nạp tiền vào ví")));
        mockMvc.perform(get("/profile").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"walletTopupModal\"")))
                .andExpect(content().string(containsString("Nạp tiền")));

        // 2. API tạo mã nạp ví trả mã NAP + 8 ký tự, tiền tố SEVQR và Quick Link VietinBank
        String createBody = mockMvc.perform(post("/api/wallet/topup/create")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferCode").value(org.hamcrest.Matchers.matchesPattern("^NAP[A-Z0-9]{8}$")))
                .andExpect(jsonPath("$.addInfo").value(org.hamcrest.Matchers.startsWith("SEVQR NAP")))
                .andExpect(jsonPath("$.qrUrl").value(containsString("https://img.vietqr.io/image/970415-0123456789-compact2.png")))
                .andReturn().getResponse().getContentAsString();

        String napCode = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(createBody).get("transferCode").asString();

        // 3. Polling: chủ sở hữu xem được (completed=false), người khác bị chặn 403
        mockMvc.perform(get("/api/wallet/topup/" + napCode + "/status").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completed").value(false));
        mockMvc.perform(get("/api/wallet/topup/" + napCode + "/status").with(user(otherCustomerDetails)))
                .andExpect(status().isForbidden());

        // 4. Sau khi webhook SePay nạp 50,000đ -> completed=true, newBalance=150,000 VNĐ
        String webhookBody = "{\"id\":99001,\"gateway\":\"VietinBank\",\"accountNumber\":\"0123456789\","
                + "\"transferType\":\"in\",\"transferAmount\":50000,\"referenceCode\":\"FT-99001\","
                + "\"content\":\"SEVQR " + napCode + "\"}";
        mockMvc.perform(post("/api/webhooks/vietqr")
                        .header("Authorization", "Apikey " + WEBHOOK_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        mockMvc.perform(get("/api/wallet/topup/" + napCode + "/status").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completed").value(true))
                .andExpect(jsonPath("$.receivedAmount").value("50,000 VNĐ"))
                .andExpect(jsonPath("$.newBalance").value("150,000 VNĐ"));
    }
}
