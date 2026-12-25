package com.coursebooking.controller;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.User;
import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.enums.WalletTransactionSource;
import com.coursebooking.exception.AccessDeniedBusinessException;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.repository.WalletTransactionRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.WalletService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử tích hợp cho sổ cái wallet_transactions, điều chỉnh ví thủ công (CHỈ ADMIN),
 * idempotency theo reference_code (AUTO_VIETQR) và thanh toán đơn bằng số dư ví.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class WalletIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WalletService walletService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Autowired
    private CourseOrderRepository orderRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User adminUser;
    private User managerUser;
    private User customerUser;
    private CustomUserDetails adminDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails customerDetails;

    @BeforeEach
    void setup() {
        adminUser = saveUser("Admin Ví", "admin.wallet@gmail.com", Role.ADMIN);
        managerUser = saveUser("Manager Ví", "manager.wallet@gmail.com", Role.MANAGER);
        customerUser = saveUser("Khách Ví", "user.wallet@gmail.com", Role.USER);

        adminDetails = new CustomUserDetails(adminUser);
        managerDetails = new CustomUserDetails(managerUser);
        customerDetails = new CustomUserDetails(customerUser);
    }

    private User saveUser(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("Strong@123"));
        u.setRole(role);
        u.setBalance(BigDecimal.ZERO);
        u.setActive(true);
        return userRepository.save(u);
    }

    @Test
    void nonAdminCannotAdjustBalanceOrViewOtherWalletHistory() throws Exception {
        // MANAGER và USER bị chặn 403 ở tầng Spring Security / Controller
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("direction", "CREDIT")
                        .param("amount", "50000")
                        .param("note", "Manager tự cộng"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("direction", "CREDIT")
                        .param("amount", "50000")
                        .param("note", "User tự cộng"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/users/" + customerUser.getId() + "/wallet-history")
                        .with(user(managerDetails)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/users/" + customerUser.getId() + "/wallet-history")
                        .with(user(customerDetails)))
                .andExpect(status().isForbidden());

        // Chặn cả ở tầng Service (defense-in-depth)
        assertThatThrownBy(() -> walletService.adjustBalanceByAdmin(
                customerUser.getId(),
                WalletDirection.CREDIT,
                new BigDecimal("50000"),
                "Manager cố gọi service",
                managerDetails,
                "127.0.0.1",
                "JUnit"))
                .isInstanceOf(AccessDeniedBusinessException.class);

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("0");
    }

    @Test
    void adminAdjustsBalanceRecordsLedgerAuditLogAndBlocksOverdraft() throws Exception {
        // 1. Admin cộng +100,000 VNĐ
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("direction", "CREDIT")
                        .param("amount", "100000")
                        .param("note", "Khách chuyển khoản MB Bank, kiểm tra thủ công"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/users"))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("100000");

        // 2. Admin trừ -30,000 VNĐ -> còn 70,000 VNĐ
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("direction", "DEBIT")
                        .param("amount", "30000")
                        .param("note", "Điều chỉnh sai lệch giao dịch"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("70000");

        // 3. Trừ vượt số dư (80,000 > 70,000) bị từ chối và không làm thay đổi ví hay sổ cái
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("direction", "DEBIT")
                        .param("amount", "80000")
                        .param("note", "Thử trừ âm tiền"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("errorMessage", "Số dư không đủ để trừ."));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("70000");

        List<WalletTransaction> txs = walletTransactionRepository.findAll();
        assertThat(txs).hasSize(2);
        assertThat(txs).allMatch(tx -> tx.getSource() == WalletTransactionSource.MANUAL_ADMIN
                && tx.getReferenceCode() == null
                && tx.getCreatedBy().getId().equals(adminUser.getId()));

        List<AuditLog> auditLogs = auditLogRepository.findAll();
        assertThat(auditLogs).filteredOn(l -> l.getAction() == AuditAction.ADJUST_WALLET_BALANCE).hasSize(2);

        // 4. API lịch sử ví JSON cho Admin, trang /profile của khách và /admin/audit-logs + export CSV
        mockMvc.perform(get("/admin/users/" + customerUser.getId() + "/wallet-history")
                        .with(user(adminDetails))
                        .header("Accept", "application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].sourceLabel").value("Admin điều chỉnh"));

        mockMvc.perform(get("/profile").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lịch sử số dư")))
                .andExpect(content().string(containsString("/profile/wallet-history")))
                .andExpect(content().string(containsString("Xem thêm")))
                .andExpect(content().string(containsString("+100,000 VNĐ")))
                .andExpect(content().string(containsString("-30,000 VNĐ")))
                .andExpect(content().string(containsString("Admin điều chỉnh")));

        mockMvc.perform(get("/profile/wallet-history"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        mockMvc.perform(get("/profile/wallet-history").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lịch sử số dư ví")))
                .andExpect(content().string(containsString("+100,000 VNĐ")))
                .andExpect(content().string(containsString("-30,000 VNĐ")));

        mockMvc.perform(get("/admin/audit-logs").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Điều chỉnh số dư ví")))
                .andExpect(content().string(containsString("user.wallet@gmail.com")));

        MvcResult csvResult = mockMvc.perform(get("/admin/audit-logs/export")
                        .with(user(adminDetails))
                        .param("action", "ADJUST_WALLET_BALANCE"))
                .andExpect(status().isOk())
                .andReturn();
        String csv = new String(csvResult.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("\uFEFF").contains("Điều chỉnh số dư ví");
    }

    @Test
    void creditFromExternalDepositIsIdempotentByReferenceCode() {
        Optional<WalletTransaction> first = walletService.creditFromExternalDeposit(
                customerUser.getId(),
                new BigDecimal("50000"),
                "MB-FT261219-001",
                "Nạp tự động qua VietQR");
        Optional<WalletTransaction> duplicate = walletService.creditFromExternalDeposit(
                customerUser.getId(),
                new BigDecimal("50000"),
                "MB-FT261219-001",
                "Webhook gửi lại lần 2");

        assertThat(first).isPresent();
        assertThat(first.get().getSource()).isEqualTo(WalletTransactionSource.AUTO_VIETQR);
        assertThat(first.get().getCreatedBy()).isNull();
        assertThat(duplicate).isEmpty();

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("50000");
        assertThat(walletTransactionRepository.count()).isEqualTo(1);
    }

    @Test
    void customerPaysCompletedOrderWithWalletBalanceAndCannotDoublePay() throws Exception {
        // Nạp sẵn 60,000 VNĐ cho khách
        walletService.adjustBalanceByAdmin(
                customerUser.getId(),
                WalletDirection.CREDIT,
                new BigDecimal("60000"),
                "Nạp test thanh toán đơn",
                adminDetails,
                "127.0.0.1",
                "JUnit");

        CourseOrder order = new CourseOrder();
        order.setOrderCode("CB-20261219-WAL1");
        order.setUser(customerUser);
        order.setCourseName("Wallet Payment Course");
        order.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        order.setCourseEmail("wal@fpt.edu.vn");
        order.setCoursePasswordEncrypted("enc");
        order.setStatus(OrderStatus.COMPLETED);
        order.setPaymentStatus(PaymentStatus.UNPAID);
        order.setPriceAmount(new BigDecimal("40000"));
        order = orderRepository.save(order);

        // Trang chi tiết đơn hiện nút Thanh toán bằng ví khi đủ số dư
        mockMvc.perform(get("/orders/" + order.getId()).with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Thanh toán bằng ví")))
                .andExpect(content().string(containsString("/pay-with-wallet")));

        // Thanh toán lần 1 thành công: trừ 40,000 -> còn 20,000, đơn -> PAID, ghi ORDER_PAYMENT + Audit Log
        mockMvc.perform(post("/orders/" + order.getId() + "/pay-with-wallet")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/" + order.getId()))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("20000");
        CourseOrder paid = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(paid.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(paid.getPaidAt()).isNotNull();

        assertThat(walletTransactionRepository.existsByOrderId(order.getId())).isTrue();
        assertThat(auditLogRepository.findAll()).anyMatch(l ->
                l.getAction() == AuditAction.CONFIRM_PAYMENT
                        && l.getOrder() != null
                        && l.getOrder().getId().equals(paid.getId()));

        // Thanh toán lần 2 bị từ chối
        mockMvc.perform(post("/orders/" + order.getId() + "/pay-with-wallet")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("20000");
    }

    @Test
    void sqlScriptHasFilteredUniqueIndexAndAuditConstraint() throws Exception {
        assertThat(Files.exists(Path.of("database/add_wallet_transactions.sql"))).isFalse();
        String sql = Files.readString(Path.of("database/course_booking_db.sql"), StandardCharsets.UTF_8);
        assertThat(sql).contains(
                "CREATE TABLE dbo.wallet_transactions",
                "REFERENCES dbo.course_orders(id)",
                "CREATE UNIQUE NONCLUSTERED INDEX UX_wallet_tx_reference_code",
                "WHERE reference_code IS NOT NULL",
                "IX_wallet_tx_user_created",
                "CK_users_balance",
                "DECIMAL(18,2)",
                "NVARCHAR(500)",
                "DATETIME2",
                "N'ADJUST_WALLET_BALANCE'"
        );
    }

    @Test
    void walletAccepts2000000And12345AndReturnsVietnameseFieldErrorsOnInvalidAjaxInput() throws Exception {
        // 1. Cộng 2000000 và 12345 đều thành công (không bị lỗi step="1000" / 1999001)
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("direction", "CREDIT")
                        .param("amount", "2000000")
                        .param("note", "Nạp 2 triệu kiểm tra"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("direction", "CREDIT")
                        .param("amount", "12345")
                        .param("note", "Nạp số lẻ 12345"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo("2012345");

        // 2. Các trường hợp sai: 0, âm, chữ, thập phân, vượt trần -> 400 + fieldErrors.amount tiếng Việt
        for (String badAmount : List.of("0", "-500", "abc", "12.5", "9999999999999")) {
            mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                            .with(user(adminDetails))
                            .with(csrf())
                            .header("Accept", "application/json")
                            .param("direction", "CREDIT")
                            .param("amount", badAmount)
                            .param("note", "Kiểm tra invalid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.amount").isNotEmpty());
        }

        // 3. Để trống lý do -> 400 + fieldErrors.note
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("direction", "CREDIT")
                        .param("amount", "5000")
                        .param("note", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.note").isNotEmpty());

        // 4. Trừ vượt số dư -> 400 + fieldErrors.amount = "Số dư không đủ để trừ."
        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/wallet/adjust")
                        .with(user(adminDetails))
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("direction", "DEBIT")
                        .param("amount", "5000000")
                        .param("note", "Trừ quá số dư"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.amount").value("Số dư không đủ để trừ."));
    }

    @Test
    void allTemplateFormsHaveNovalidateAndNoStep1000Remains() throws Exception {
        java.util.regex.Pattern formPattern = java.util.regex.Pattern.compile(
                "<form\\b(?:[^>\"']|\"[^\"]*\"|'[^']*')*>", java.util.regex.Pattern.DOTALL);
        try (java.util.stream.Stream<Path> paths = Files.walk(Path.of("src/main/resources/templates"))) {
            List<Path> htmlFiles = paths.filter(p -> p.toString().endsWith(".html")).toList();
            assertThat(htmlFiles).isNotEmpty();
            for (Path file : htmlFiles) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                assertThat(content)
                        .as("Không được còn step=\"1000\" trong %s", file)
                        .doesNotContain("step=\"1000\"");
                java.util.regex.Matcher matcher = formPattern.matcher(content);
                while (matcher.find()) {
                    assertThat(matcher.group())
                            .as("Thẻ <form> thiếu novalidate trong %s: %s", file, matcher.group())
                            .contains("novalidate");
                }
            }
        }
    }

    @Test
    void bellNotificationsIncludeWalletTransactionsMarkSeenPersistsAndIsolatesUsers() throws Exception {
        // 1. Admin cộng tiền cho User A -> User A thấy thông báo biến động ví và số chưa xem = 1
        walletService.adjustBalanceByAdmin(
                customerUser.getId(),
                WalletDirection.CREDIT,
                new BigDecimal("100000"),
                "Khách chuyển khoản MB Bank",
                adminDetails,
                "127.0.0.1",
                "JUnit");

        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cộng tiền vào ví")))
                .andExpect(content().string(containsString("+100,000 VNĐ")))
                .andExpect(content().string(containsString("id=\"notificationBellBadge\"")))
                .andExpect(content().string(containsString("1 chưa xem")))
                .andExpect(content().string(containsString("/profile#walletHistorySection")));

        // 2. Tạo thêm User B có biến động ví riêng -> User A xem chuông KHÔNG ảnh hưởng User B
        User userB = saveUser("Khách B", "userb.notif@gmail.com", Role.USER);
        CustomUserDetails userBDetails = new CustomUserDetails(userB);
        walletService.adjustBalanceByAdmin(
                userB.getId(),
                WalletDirection.CREDIT,
                new BigDecimal("50000"),
                "Nạp cho User B",
                adminDetails,
                "127.0.0.1",
                "JUnit");

        // User A gọi POST /api/notifications/mark-seen -> DB lưu mốc xem, F5 vẫn còn 0
        mockMvc.perform(post("/api/notifications/mark-seen")
                        .with(user(customerDetails))
                        .with(csrf())
                        .header("Accept", "application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unseenCount").value(0));

        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getNotificationsLastSeenAt())
                .isNotNull();

        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("id=\"notificationBellBadge\""))))
                .andExpect(content().string(containsString("Đã xem tất cả")))
                .andExpect(content().string(containsString("Cộng tiền vào ví")));

        // User B vẫn còn nguyên badge chưa xem = 1
        mockMvc.perform(get("/dashboard").with(user(userBDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"notificationBellBadge\"")))
                .andExpect(content().string(containsString("1 chưa xem")));

        // 3. Phát sinh giao dịch ví mới cho User A sau mốc đã xem -> chỉ đếm đúng 1 thông báo mới
        Long oldTxId = walletTransactionRepository.findAll().stream()
                .filter(tx -> tx.getUser().getId().equals(customerUser.getId()))
                .findFirst().orElseThrow().getId();
        entityManager.createNativeQuery("UPDATE wallet_transactions SET created_at = :oldTime WHERE id = :id")
                .setParameter("oldTime", java.time.LocalDateTime.now().minusMinutes(2))
                .setParameter("id", oldTxId)
                .executeUpdate();
        entityManager.clear();
        userRepository.updateNotificationsLastSeenAt(
                customerUser.getId(), java.time.LocalDateTime.now().minusMinutes(1));
        walletService.adjustBalanceByAdmin(
                customerUser.getId(),
                WalletDirection.DEBIT,
                new BigDecimal("20000"),
                "Trừ điều chỉnh",
                adminDetails,
                "127.0.0.1",
                "JUnit");

        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Trừ tiền ví")))
                .andExpect(content().string(containsString("-20,000 VNĐ")))
                .andExpect(content().string(containsString("id=\"notificationBellBadge\"")))
                .andExpect(content().string(containsString("1 chưa xem")));

        // 4. Admin tự cộng tiền cho chính mình -> không bị lặp 2 dòng giống nhau trong chuông Admin
        walletService.adjustBalanceByAdmin(
                adminUser.getId(),
                WalletDirection.CREDIT,
                new BigDecimal("30000"),
                "Tự nạp kiểm tra",
                adminDetails,
                "127.0.0.1",
                "JUnit");

        MvcResult adminDash = mockMvc.perform(get("/dashboard").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cộng tiền vào ví")))
                .andReturn();
        String adminHtml = adminDash.getResponse().getContentAsString();
        int listStart = adminHtml.indexOf("cb-notif-list");
        int listEnd = adminHtml.indexOf("Xem tất cả", listStart);
        String bellHtml = adminHtml.substring(listStart, listEnd);
        assertThat(bellHtml).contains("Tự nạp kiểm tra");
        assertThat(bellHtml.indexOf("Tự nạp kiểm tra"))
                .isEqualTo(bellHtml.lastIndexOf("Tự nạp kiểm tra"));

        // 5. Kiểm tra cột SQL notifications_last_seen_at có trong file SQL duy nhất
        String sql = Files.readString(Path.of("database/course_booking_db.sql"), StandardCharsets.UTF_8);
        assertThat(sql).contains("notifications_last_seen_at");
    }

    @Test
    void adminUsersGroupsByRoleInOrderFiltersByTabAndUsesNeutralBadges() throws Exception {
        // 1. Tab Tất cả: tách 3 khối theo đúng thứ tự Quản trị viên -> Quản lý -> Khách hàng, không lặp dropdown vai trò
        MvcResult allRes = mockMvc.perform(get("/admin/users").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cb-role-section-admin")))
                .andExpect(content().string(containsString("cb-role-section-manager")))
                .andExpect(content().string(containsString("cb-role-section-user")))
                .andExpect(content().string(containsString("cb-tab-count-neutral")))
                .andExpect(content().string(containsString("changeRoleModal")))
                .andExpect(content().string(containsString("confirmUserActionModal")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Tất cả vai trò"))))
                .andReturn();
        String allHtml = allRes.getResponse().getContentAsString();
        int idxAdmin = allHtml.indexOf("cb-role-section-admin");
        int idxManager = allHtml.indexOf("cb-role-section-manager");
        int idxUser = allHtml.indexOf("cb-role-section-user");
        assertThat(idxAdmin).isPositive();
        assertThat(idxManager).isGreaterThan(idxAdmin);
        assertThat(idxUser).isGreaterThan(idxManager);

        // 2. Lọc riêng từng tab vai trò
        mockMvc.perform(get("/admin/users").with(user(adminDetails)).param("role", "MANAGER"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("manager.wallet@gmail.com")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("user.wallet@gmail.com"))));

        mockMvc.perform(get("/admin/users").with(user(adminDetails)).param("role", "USER"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("user.wallet@gmail.com")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("manager.wallet@gmail.com"))));

        mockMvc.perform(get("/admin/users").with(user(adminDetails)).param("role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("admin.wallet@gmail.com")))
                .andExpect(content().string(containsString("Được bảo vệ")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("user.wallet@gmail.com"))));

        // 3. Phân quyền: MANAGER & USER vẫn bị chặn 403 khi truy cập /admin/users
        mockMvc.perform(get("/admin/users").with(user(managerDetails)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/users").with(user(customerDetails)))
                .andExpect(status().isForbidden());
    }
}
