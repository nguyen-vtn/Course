package com.coursebooking.controller;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.PasswordResetOtp;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.OrderStatusHistoryRepository;
import com.coursebooking.repository.PasswordResetOtpRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
 * Kiểm thử các tính năng nâng cấp:
 * 1. GOOGLE_ACCOUNT bắt buộc đủ email @gmail.com + mật khẩu AES-256 + Zalo/FB, Manager giải mã được.
 * 2. Giá mặc định môn Coursera (40.000đ) tự áp dụng cho đơn mới & đồng bộ khi Manager/Admin đổi giá.
 * 3. Quy tắc duy nhất 1 tài khoản ADMIN (cấm tạo/nâng/hạ/khóa ADMIN).
 * 4. Thanh toán QR VietQR khi COMPLETED & xác nhận PAID bởi Manager/Admin.
 * 5. Light/Dark Mode toggle + Chuông thông báo Dropdown dữ liệu thực theo 3 vai trò.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UpgradeFeaturesIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseOrderRepository orderRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private OrderStatusHistoryRepository historyRepository;

    @Autowired
    private PasswordResetOtpRepository otpRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User adminUser;
    private User managerUser;
    private User otherManagerUser;
    private User customerUser;
    private CustomUserDetails adminDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails otherManagerDetails;
    private CustomUserDetails customerDetails;

    @BeforeEach
    void setup() {
        adminUser = saveUser("Admin Duy Nhất", "admin@coursebook.local", Role.ADMIN);
        managerUser = saveUser("Manager Một", "mgr1@gmail.com", Role.MANAGER);
        otherManagerUser = saveUser("Manager Hai", "mgr2@gmail.com", Role.MANAGER);
        customerUser = saveUser("Khách Hàng", "cust@gmail.com", Role.USER);

        adminDetails = new CustomUserDetails(adminUser);
        managerDetails = new CustomUserDetails(managerUser);
        otherManagerDetails = new CustomUserDetails(otherManagerUser);
        customerDetails = new CustomUserDetails(customerUser);
    }

    private User saveUser(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("Admin@123456"));
        u.setRole(role);
        u.setActive(true);
        return userRepository.save(u);
    }

    @Test
    void googleAccountBookingDefaults40kAndVietQrPaymentFlowWorks() throws Exception {
        // 1. Trang đặt lịch hiển thị giá mặc định 40,000 VNĐ
        mockMvc.perform(get("/orders/new").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("40,000 VNĐ")));

        // 2. Tạo đơn GOOGLE_ACCOUNT -> tự động gán 40000 và mã hóa mật khẩu AES-256
        mockMvc.perform(post("/orders/create")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", "Google Data Analytics")
                        .param("loginMethod", "GOOGLE_ACCOUNT")
                        .param("courseEmail", "learner.google@gmail.com")
                        .param("coursePassword", "GoogleSecret!2026")
                        .param("contactZalo", "0912345678"))
                .andExpect(status().is3xxRedirection());

        CourseOrder order = orderRepository.findAll().get(0);
        assertThat(order.getLoginMethod()).isEqualTo(LoginMethod.GOOGLE_ACCOUNT);
        assertThat(order.getCourseEmail()).isEqualTo("learner.google@gmail.com");
        assertThat(order.getCoursePasswordEncrypted())
                .isNotBlank()
                .doesNotContain("GoogleSecret!2026");
        assertThat(order.getPriceAmount()).isEqualByComparingTo("40000");
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.UNPAID);

        // 3. Manager giải mã được mật khẩu của đơn GOOGLE_ACCOUNT và ghi Audit Log
        mockMvc.perform(post("/orders/" + order.getId() + "/reveal-credentials")
                        .with(user(managerDetails))
                        .with(csrf())
                        .header("Accept", "application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseEmail").value("learner.google@gmail.com"))
                .andExpect(jsonPath("$.coursePassword").value("GoogleSecret!2026"));

        // 4. Không cho phép chuyển đơn sang COMPLETED với số tiền = 0
        mockMvc.perform(post("/orders/" + order.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "COMPLETED")
                        .param("assignedManagerId", managerUser.getId().toString())
                        .param("priceAmount", "0")
                        .param("managerNote", "Thử giá 0đ"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PENDING);

        // Đánh dấu đơn kiểu cũ (paymentMethod = null) để kiểm tra tương thích ngược luồng trả sau khi COMPLETED
        order.setPaymentMethod(null);
        orderRepository.saveAndFlush(order);

        // 5. Chuyển sang COMPLETED với giá mặc định (40,000đ) -> sinh QR VietQR đúng 40000
        mockMvc.perform(post("/orders/" + order.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "COMPLETED")
                        .param("assignedManagerId", managerUser.getId().toString())
                        .param("priceAmount", "40000")
                        .param("managerNote", "Đã hoàn tất 100%"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        mockMvc.perform(get("/orders/" + order.getId()).with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"vietqrSection\"")))
                .andExpect(content().string(containsString("cb-stepper")))
                .andExpect(content().string(containsString("data-copy-text=\"40000\"")))
                .andExpect(content().string(containsString("https://img.vietqr.io/image/")))
                .andExpect(content().string(containsString("amount=40000")))
                .andExpect(content().string(containsString(order.getOrderCode())));

        // 5b. Trên Dashboard của USER, đơn COMPLETED + UNPAID hiển thị mini progress & nút Thanh toán QR
        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cb-mini-progress")))
                .andExpect(content().string(containsString("#vietqrSection")))
                .andExpect(content().string(containsString("Thanh toán QR")));

        // 6. Manager khác (không được phân công) không thể xem đơn đã gán riêng cho Manager Một
        mockMvc.perform(get("/orders/" + order.getId()).with(user(otherManagerDetails)))
                .andExpect(status().isForbidden());

        // 7. Manager Một xác nhận đã nhận tiền -> paymentStatus = PAID + ghi AuditLog(CONFIRM_PAYMENT)
        mockMvc.perform(post("/orders/" + order.getId() + "/confirm-payment")
                        .with(user(managerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        CourseOrder paidOrder = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(paidOrder.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(paidOrder.getPaidAt()).isNotNull();

        List<AuditLog> logs = auditLogRepository.findAll();
        assertThat(logs).anyMatch(l -> l.getAction() == AuditAction.CONFIRM_PAYMENT
                && l.getOrder().getId().equals(order.getId()));
    }

    @Test
    void pricingSettingUpdatesNewOrdersAndProtectsPaidOrders() throws Exception {
        // USER không được phép vào /settings/pricing
        mockMvc.perform(get("/settings/pricing").with(user(customerDetails)))
                .andExpect(status().isForbidden());

        // Tạo 1 đơn đã PAID ở mức 40.000đ trước khi đổi giá
        CourseOrder paidOrder = new CourseOrder();
        paidOrder.setOrderCode("CB-20261218-PAID1");
        paidOrder.setUser(customerUser);
        paidOrder.setCourseName("Paid Course");
        paidOrder.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        paidOrder.setCourseEmail("paid@gmail.com");
        paidOrder.setCoursePasswordEncrypted("enc");
        paidOrder.setStatus(OrderStatus.COMPLETED);
        paidOrder.setPaymentStatus(PaymentStatus.PAID);
        paidOrder.setPriceAmount(new BigDecimal("40000"));
        orderRepository.save(paidOrder);

        // MANAGER đổi giá chung từ 40.000đ -> 50.000đ (kèm applyToUnpaidOrders=true)
        mockMvc.perform(post("/settings/pricing")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("defaultCoursePrice", "50000")
                        .param("applyToUnpaidOrders", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        // Đơn mới đặt sau khi đổi giá tự nhận 50.000đ
        mockMvc.perform(post("/orders/new")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", "Coursera New Price Course")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "newprice@gmail.com")
                        .param("coursePassword", "Pass@123"))
                .andExpect(status().is3xxRedirection());

        CourseOrder newOrder = orderRepository.findAll().stream()
                .filter(o -> "Coursera New Price Course".equals(o.getCourseName()))
                .findFirst()
                .orElseThrow();
        assertThat(newOrder.getPriceAmount()).isEqualByComparingTo("50000");

        // Đơn đã PAID vẫn phải giữ nguyên 40.000đ
        assertThat(orderRepository.findById(paidOrder.getId()).orElseThrow().getPriceAmount())
                .isEqualByComparingTo("40000");

        // AuditLog ghi nhận UPDATE_COURSE_PRICE
        assertThat(auditLogRepository.findAll()).anyMatch(l ->
                l.getAction() == AuditAction.UPDATE_COURSE_PRICE
                        && l.getDetail().contains("40000")
                        && l.getDetail().contains("50000"));
    }

    @Test
    void singleAdminRulePreventsCreatingPromotingDemotingOrLockingAdmin() throws Exception {
        mockMvc.perform(post("/admin/users/create")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("fullName", "Fake Admin")
                        .param("email", "fake.admin@gmail.com")
                        .param("password", "Strong@123")
                        .param("role", "ADMIN"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(userRepository.existsByEmailIgnoreCase("fake.admin@gmail.com")).isFalse();

        mockMvc.perform(post("/admin/users/create")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("fullName", "Manager Mới")
                        .param("email", "new.mgr@gmail.com")
                        .param("password", "Strong@123")
                        .param("role", "MANAGER"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(userRepository.existsByEmailIgnoreCase("new.mgr@gmail.com")).isTrue();

        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/role")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("role", "ADMIN"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getRole()).isEqualTo(Role.USER);

        mockMvc.perform(post("/admin/users/" + customerUser.getId() + "/role")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("role", "MANAGER"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getRole()).isEqualTo(Role.MANAGER);

        mockMvc.perform(post("/admin/users/" + adminUser.getId() + "/role")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("role", "USER"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(userRepository.findById(adminUser.getId()).orElseThrow().getRole()).isEqualTo(Role.ADMIN);

        mockMvc.perform(post("/admin/users/" + adminUser.getId() + "/toggle-status")
                        .with(user(adminDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(userRepository.findById(adminUser.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void dashboardRendersLightDarkToggleAndRoleSpecificNotificationDropdown() throws Exception {
        // Tạo 1 đơn NEED_OTP và 1 đơn PENDING để kiểm tra thông báo thực tế theo từng role
        CourseOrder otpOrder = new CourseOrder();
        otpOrder.setOrderCode("CB-20261218-OTP01");
        otpOrder.setUser(customerUser);
        otpOrder.setCourseName("Coursera Need OTP");
        otpOrder.setLoginMethod(LoginMethod.GOOGLE_ACCOUNT);
        otpOrder.setCourseEmail("cust@gmail.com");
        otpOrder.setCoursePasswordEncrypted("enc");
        otpOrder.setContactZalo("0912345678");
        otpOrder.setStatus(OrderStatus.NEED_OTP);
        otpOrder.setPaymentStatus(PaymentStatus.UNPAID);
        otpOrder.setPriceAmount(new BigDecimal("40000"));
        orderRepository.save(otpOrder);

        CourseOrder pendingOrder = new CourseOrder();
        pendingOrder.setOrderCode("CB-20261218-PND01");
        pendingOrder.setUser(customerUser);
        pendingOrder.setCourseName("Coursera Pending");
        pendingOrder.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        pendingOrder.setCourseEmail("cust@fpt.edu.vn");
        pendingOrder.setCoursePasswordEncrypted("enc");
        pendingOrder.setStatus(OrderStatus.PENDING);
        pendingOrder.setPaymentStatus(PaymentStatus.UNPAID);
        pendingOrder.setPriceAmount(new BigDecimal("40000"));
        orderRepository.save(pendingOrder);

        // USER thấy nút Light/Dark + thông báo NEED_OTP trên dropdown chuông + nút hành động nhanh & chỉ hiện tab có đơn (ẩn tab rỗng)
        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("btnThemeToggle")))
                .andExpect(content().string(containsString("notificationDropdownBtn")))
                .andExpect(content().string(containsString("Cần gửi mã OTP 2FA (CB-20261218-OTP01)")))
                .andExpect(content().string(containsString("Hủy đơn")))
                .andExpect(content().string(containsString("Nhập OTP")))
                .andExpect(content().string(not(containsString("Đã hủy"))))
                .andExpect(content().string(not(containsString("Cần thanh toán QR"))));

        // MANAGER thấy thông báo đơn PENDING & NEED_OTP, đủ toàn bộ tab, badge hành động đỏ cho Chờ xử lý & badge trung tính cho Cần OTP, không thấy menu Admin
        mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đơn mới chờ xử lý (CB-20261218-PND01)")))
                .andExpect(content().string(containsString("Cài đặt giá môn")))
                .andExpect(content().string(containsString("Đang hoạt động")))
                .andExpect(content().string(containsString("Chờ thu QR")))
                .andExpect(content().string(containsString("Đã hủy")))
                .andExpect(content().string(containsString("cb-tab-badge-urgent-new")))
                .andExpect(content().string(containsString("cb-tab-badge-info")))
                .andExpect(content().string(not(containsString("Quản trị hệ thống"))));

        // ADMIN thấy dashboard tinh gọn (tổng doanh thu không lộ mã PAID, Hoạt động mới nhất đơn hàng 48h, link Nhật ký kiểm toán, số dư topbar, không có đặt lịch)
        mockMvc.perform(get("/dashboard").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tổng doanh thu đã thanh toán")))
                .andExpect(content().string(not(containsString("Tổng doanh thu (PAID)"))))
                .andExpect(content().string(containsString("Hoạt động mới nhất")))
                .andExpect(content().string(containsString("Nhật ký kiểm toán")))
                .andExpect(content().string(containsString("Quản lý tài khoản")))
                .andExpect(content().string(containsString("Số dư:")))
                .andExpect(content().string(containsString("Tổng quan hệ thống: 1 đơn chờ xử lý")))
                .andExpect(content().string(not(containsString("đơn PENDING"))))
                .andExpect(content().string(not(containsString("Chờ thu tiền QR"))))
                .andExpect(content().string(not(containsString("Đặt lịch làm khóa học"))));
    }

    @Test
    void securityHardeningAdminBlockSavedRequestCacheControlAndPasswordToggles() throws Exception {
        // 1. ADMIN bị chặn tuyệt đối GET/POST /orders/new và /orders/create (403 Forbidden + thông báo rõ ràng)
        mockMvc.perform(get("/orders/new").with(user(adminDetails)))
                .andExpect(status().isForbidden())
                .andExpect(forwardedUrl("/403"))
                .andExpect(request().attribute("deniedReason",
                        containsString("không có chức năng đặt lịch làm khóa học")));

        mockMvc.perform(get("/403")
                        .with(user(adminDetails))
                        .requestAttr("deniedReason", "Tài khoản Quản trị viên không có chức năng đặt lịch làm khóa học."))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("không có chức năng đặt lịch làm khóa học")));

        mockMvc.perform(get("/orders/create").with(user(adminDetails)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/orders/new")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("courseName", "Admin Should Fail")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "admin@gmail.com")
                        .param("coursePassword", "Pass@123"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/orders/create")
                        .with(user(adminDetails))
                        .with(csrf())
                        .param("courseName", "Admin Should Fail")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "admin@gmail.com")
                        .param("coursePassword", "Pass@123"))
                .andExpect(status().isForbidden());

        // 2. Người chưa đăng nhập truy cập mọi link nội bộ bị chuyển hướng về /login
        for (String protectedPath : List.of(
                "/dashboard", "/orders/1", "/orders/new", "/profile",
                "/admin/users", "/settings/pricing", "/uploads/avatars/demo.png")) {
            mockMvc.perform(get(protectedPath))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login"));
        }

        // 3. Phân luồng SavedRequest theo vai trò:
        //    - USER: luôn vào thẳng /dashboard dù trước đó truy cập /profile, và vẫn bị 403 nếu vào /admin/**
        MvcResult userSavedReqResult = mockMvc.perform(get("/profile"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andReturn();
        MockHttpSession userSession = (MockHttpSession) userSavedReqResult.getRequest().getSession(false);
        assertThat(userSession).isNotNull();

        mockMvc.perform(post("/login")
                        .session(userSession)
                        .with(csrf())
                        .param("email", "cust@gmail.com")
                        .param("password", "Admin@123456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));

        mockMvc.perform(get("/admin/users").with(user(customerDetails)))
                .andExpect(status().isForbidden());

        //    - MANAGER: quay lại SavedRequest hợp lệ (/profile)
        MvcResult mgrSavedReqResult = mockMvc.perform(get("/profile"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andReturn();
        MockHttpSession mgrSession = (MockHttpSession) mgrSavedReqResult.getRequest().getSession(false);
        assertThat(mgrSession).isNotNull();

        mockMvc.perform(post("/login")
                        .session(mgrSession)
                        .with(csrf())
                        .param("email", "mgr1@gmail.com")
                        .param("password", "Admin@123456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/profile*"));

        //    - ADMIN: quay lại SavedRequest hợp lệ (/admin/users)
        MvcResult adminSavedReqResult = mockMvc.perform(get("/admin/users"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andReturn();
        MockHttpSession adminSession = (MockHttpSession) adminSavedReqResult.getRequest().getSession(false);
        assertThat(adminSession).isNotNull();

        mockMvc.perform(post("/login")
                        .session(adminSession)
                        .with(csrf())
                        .param("email", "admin@coursebook.local")
                        .param("password", "Admin@123456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/admin/users*"));

        // 4. Cache-Control: no-store, no-cache trên các trang sau đăng nhập
        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Cache-Control", containsString("no-cache")));

        // 5. Nút mắt ẩn/hiện mật khẩu và password-toggle.js có mặt ở toàn bộ trang nhập mật khẩu
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("password-toggle.js")))
                .andExpect(content().string(containsString("data-password-toggle=\"password\"")));

        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-password-toggle=\"password\"")))
                .andExpect(content().string(containsString("data-password-toggle=\"confirmPassword\"")));

        mockMvc.perform(get("/reset-password"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/forgot-password"));

        mockMvc.perform(get("/reset-password")
                        .sessionAttr(AuthController.SESSION_VERIFIED_EMAIL, "cust@gmail.com")
                        .sessionAttr(AuthController.SESSION_VERIFIED_AT, LocalDateTime.now()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-password-toggle=\"newPassword\"")))
                .andExpect(content().string(containsString("data-password-toggle=\"confirmPassword\"")))
                .andExpect(content().string(not(containsString("name=\"otpCode\""))));

        mockMvc.perform(get("/profile").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-password-toggle=\"currentPassword\"")))
                .andExpect(content().string(containsString("data-password-toggle=\"newPassword\"")))
                .andExpect(content().string(containsString("data-password-toggle=\"confirmPassword\"")));

        mockMvc.perform(get("/orders/new").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-password-toggle=\"coursePassword\"")))
                .andExpect(content().string(containsString("autocomplete=\"new-password\"")));
    }

    @Test
    void loginRedirectsToDashboardCleanFiltersAndPricingModalWorksInPlace() throws Exception {
        // 1. Đăng nhập trực tiếp (không có SavedRequest) cho cả 3 vai trò đều vào thẳng /dashboard
        for (String email : List.of("cust@gmail.com", "mgr1@gmail.com", "admin@coursebook.local")) {
            mockMvc.perform(post("/login")
                            .with(csrf())
                            .param("email", email)
                            .param("password", "Admin@123456"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/dashboard"));
        }

        // 2. Đường dẫn rác trước khi login (vd probe của Chrome DevTools) không làm sai lệch redirect về /dashboard
        MvcResult noiseResult = mockMvc.perform(get("/.well-known/appspecific/com.chrome.devtools.json"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andReturn();
        MockHttpSession noiseSession = (MockHttpSession) noiseResult.getRequest().getSession(false);
        MockHttpSession sessionToUse = noiseSession != null ? noiseSession : new MockHttpSession();

        mockMvc.perform(post("/login")
                        .session(sessionToUse)
                        .with(csrf())
                        .param("email", "mgr1@gmail.com")
                        .param("password", "Admin@123456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));

        // 3. Dashboard đã bỏ thanh cb-subnav-tabs; Manager/Admin luôn render biểu đồ Chart.js khi 0 đơn; User giao diện tối giản không có biểu đồ
        mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("cb-subnav-tabs"))))
                .andExpect(content().string(not(containsString("cb-empty-state"))))
                .andExpect(content().string(not(containsString("cb-tab-badge-urgent-new"))))
                .andExpect(content().string(not(containsString("cb-tab-badge-urgent-seen"))))
                .andExpect(content().string(containsString("id=\"dashboardTrendChart\"")))
                .andExpect(content().string(containsString("cb-filter-card")))
                .andExpect(content().string(containsString("Chờ thu QR")))
                .andExpect(content().string(containsString("Đơn xử lý cho khách")))
                .andExpect(content().string(containsString("Đơn tôi đặt")))
                .andExpect(content().string(containsString("id=\"pricingModal\"")))
                .andExpect(content().string(containsString("cb-toast-container")))
                .andExpect(content().string(not(containsString("RBAC 3 Vai trò"))));

        mockMvc.perform(get("/dashboard").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("cb-subnav-tabs"))))
                .andExpect(content().string(not(containsString("cb-empty-state"))))
                .andExpect(content().string(containsString("id=\"dashboardTrendChart\"")))
                .andExpect(content().string(containsString("id=\"pricingModal\"")));

        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("cb-subnav-tabs"))))
                .andExpect(content().string(containsString("cb-empty-state")))
                .andExpect(content().string(containsString("Đặt lịch khóa học đầu tiên")))
                .andExpect(content().string(not(containsString("id=\"dashboardTrendChart\""))))
                .andExpect(content().string(not(containsString("id=\"pricingModal\""))));

        // Flash message hiển thị dưới dạng Toast tự ẩn
        mockMvc.perform(get("/dashboard")
                        .with(user(customerDetails))
                        .flashAttr("successMessage", "Thao tác thử nghiệm thành công"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-cb-auto-toast=\"true\"")))
                .andExpect(content().string(containsString("Thao tác thử nghiệm thành công")));

        // 4. Submit Modal đổi giá (#pricingModal) giữ lại đúng trang hiện tại và chặn Open Redirect
        mockMvc.perform(post("/settings/pricing")
                        .with(user(managerDetails))
                        .with(csrf())
                        .header("Referer", "http://localhost/dashboard?status=PENDING")
                        .param("fromModal", "true")
                        .param("returnUrl", "/dashboard")
                        .param("defaultCoursePrice", "45000")
                        .param("applyToUnpaidOrders", "false"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard?status=PENDING"))
                .andExpect(flash().attributeExists("successMessage"));

        mockMvc.perform(post("/settings/pricing")
                        .with(user(adminDetails))
                        .with(csrf())
                        .header("Referer", "https://evil.example/steal")
                        .param("fromModal", "true")
                        .param("returnUrl", "https://evil.example/steal")
                        .param("defaultCoursePrice", "0"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(flash().attributeExists("errorMessage"));
    }

    @Test
    void twoStepOtpPasswordResetAndWalletBalanceBadgeWorkCorrectly() throws Exception {
        // 1. Vào thẳng /reset-password (GET & POST) khi chưa verify OTP đều bị đẩy về /forgot-password
        mockMvc.perform(get("/reset-password"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/forgot-password"));

        mockMvc.perform(post("/reset-password")
                        .with(csrf())
                        .param("newPassword", "StrongNew@123")
                        .param("confirmPassword", "StrongNew@123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/forgot-password"));

        // 2. Gửi yêu cầu /forgot-password -> redirect sang /verify-otp?email=...
        MvcResult forgotResult = mockMvc.perform(post("/forgot-password")
                        .with(csrf())
                        .param("email", "cust@gmail.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/verify-otp?email=cust%40gmail.com"))
                .andReturn();
        MockHttpSession otpSession = (MockHttpSession) forgotResult.getRequest().getSession(false);

        PasswordResetOtp otp = otpRepository.findTopByUserIdAndUsedFalseOrderByCreatedAtDesc(customerUser.getId())
                .orElseThrow();
        long expectedEpochMs = otp.getExpiresAt().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();

        // Session khác / không có session không được lộ mốc expiresAt thật (chống dò email)
        mockMvc.perform(get("/verify-otp").param("email", "cust@gmail.com"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-expires-at=\"0\"")));

        mockMvc.perform(get("/verify-otp").session(otpSession).param("email", "cust@gmail.com"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("readonly")))
                .andExpect(content().string(containsString("Xác nhận mã OTP")))
                .andExpect(content().string(containsString("verify-otp.js")))
                .andExpect(content().string(containsString("data-expires-at=\"" + expectedEpochMs + "\"")));

        otp.setOtpCode(passwordEncoder.encode("123456"));
        otpRepository.saveAndFlush(otp);

        // 3. Nhập sai OTP ở Bước 1 -> ở lại trang /verify-otp và không tạo session
        MvcResult wrongResult = mockMvc.perform(post("/verify-otp")
                        .with(csrf())
                        .param("email", "cust@gmail.com")
                        .param("otpCode", "999999"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/verify-otp"))
                .andReturn();
        assertThat(wrongResult.getRequest().getSession(false) == null
                || wrongResult.getRequest().getSession(false).getAttribute(AuthController.SESSION_VERIFIED_EMAIL) == null)
                .isTrue();

        // 4. Nhập đúng OTP ở Bước 1 -> lưu session và redirect sang /reset-password
        MvcResult okResult = mockMvc.perform(post("/verify-otp")
                        .with(csrf())
                        .param("email", "cust@gmail.com")
                        .param("otpCode", "123456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/reset-password"))
                .andReturn();

        MockHttpSession resetSession = (MockHttpSession) okResult.getRequest().getSession(false);
        assertThat(resetSession).isNotNull();
        assertThat(resetSession.getAttribute(AuthController.SESSION_VERIFIED_EMAIL)).isEqualTo("cust@gmail.com");

        // 5. Bước 2: đổi mật khẩu -> xóa OTP khỏi DB, xóa session và redirect về /login
        mockMvc.perform(post("/reset-password")
                        .session(resetSession)
                        .with(csrf())
                        .param("newPassword", "StrongNew@123")
                        .param("confirmPassword", "StrongNew@123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        assertThat(resetSession.getAttribute(AuthController.SESSION_VERIFIED_EMAIL)).isNull();
        assertThat(otpRepository.findById(otp.getId())).isEmpty();
        assertThat(passwordEncoder.matches("StrongNew@123",
                userRepository.findById(customerUser.getId()).orElseThrow().getPasswordHash())).isTrue();

        // 6. Badge Số dư ví hiển thị đồng bộ trên tất cả các trang (USER & MANAGER), bỏ badge Giá môn trên Dashboard
        customerUser.setBalance(new BigDecimal("1000000"));
        userRepository.saveAndFlush(customerUser);

        mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Số dư:")))
                .andExpect(content().string(containsString("1,000,000 VNĐ")))
                .andExpect(content().string(not(containsString("cb-price-pill"))));

        mockMvc.perform(get("/profile").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Số dư:")))
                .andExpect(content().string(containsString("1,000,000 VNĐ")));

        mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Số dư:")))
                .andExpect(content().string(containsString("0 VNĐ")))
                .andExpect(content().string(not(containsString("Giá môn:"))));
    }

    @Test
    void customerHardDeletesPendingOrderWithChildRecordsAndRejectsNonPendingCancel() throws Exception {
        // 1. Tạo đơn PENDING + sinh lịch sử + cho Manager giải mã (sinh AuditLog gắn với order_id)
        mockMvc.perform(post("/orders/new")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", "Pending Hard Delete Course")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "pending.del@gmail.com")
                        .param("coursePassword", "Secret@2026"))
                .andExpect(status().is3xxRedirection());

        CourseOrder pendingOrder = orderRepository.findAll().stream()
                .filter(o -> "Pending Hard Delete Course".equals(o.getCourseName()))
                .findFirst()
                .orElseThrow();

        mockMvc.perform(post("/orders/" + pendingOrder.getId() + "/reveal-credentials")
                        .with(user(managerDetails))
                        .with(csrf())
                        .header("Accept", "application/json"))
                .andExpect(status().isOk());

        assertThat(historyRepository.findByOrderIdOrderByChangedAtDesc(pendingOrder.getId())).isNotEmpty();
        assertThat(auditLogRepository.findAll()).anyMatch(l ->
                l.getOrder() != null && l.getOrder().getId().equals(pendingOrder.getId()));

        // Trên trang chi tiết & Dashboard khi còn PENDING đều có nút Hủy đơn kèm confirm
        mockMvc.perform(get("/orders/" + pendingOrder.getId()).with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đơn chưa xử lý sẽ bị xóa vĩnh viễn. Bạn chắc chắn muốn hủy?")));

        // 2. Khách hàng hủy đơn -> xóa vĩnh viễn khỏi DB (kể cả lịch sử & audit log của đơn) và redirect /dashboard
        mockMvc.perform(post("/orders/" + pendingOrder.getId() + "/cancel")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(flash().attributeExists("successMessage"));

        assertThat(orderRepository.findById(pendingOrder.getId())).isEmpty();
        assertThat(historyRepository.findByOrderIdOrderByChangedAtDesc(pendingOrder.getId())).isEmpty();
        assertThat(auditLogRepository.findAll()).noneMatch(l ->
                l.getOrder() != null && l.getOrder().getId().equals(pendingOrder.getId()));

        // 3. Tạo đơn khác rồi Manager chuyển sang IN_PROGRESS -> nút Hủy đơn ẩn và POST /cancel bị từ chối
        mockMvc.perform(post("/orders/new")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", "In Progress Locked Course")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "locked@gmail.com")
                        .param("coursePassword", "Secret@2026"))
                .andExpect(status().is3xxRedirection());

        CourseOrder activeOrder = orderRepository.findAll().stream()
                .filter(o -> "In Progress Locked Course".equals(o.getCourseName()))
                .findFirst()
                .orElseThrow();

        // Đánh dấu đơn kiểu cũ (paymentMethod = null) để Manager chuyển thẳng sang IN_PROGRESS
        activeOrder.setPaymentMethod(null);
        orderRepository.saveAndFlush(activeOrder);

        mockMvc.perform(post("/orders/" + activeOrder.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "IN_PROGRESS")
                        .param("assignedManagerId", managerUser.getId().toString())
                        .param("managerNote", "Đã nhận xử lý"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(get("/orders/" + activeOrder.getId()).with(user(customerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/cancel"))));

        mockMvc.perform(post("/orders/" + activeOrder.getId() + "/cancel")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("from", "dashboard"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(flash().attribute("errorMessage", "Đơn đã được tiếp nhận xử lý, không thể hủy."));

        assertThat(orderRepository.findById(activeOrder.getId())).isPresent();
    }

    @Test
    void adminAuditLogsRedesignExportCsvUserFilterAndManagerScopeWork() throws Exception {
        // Tạo dữ liệu audit log thuộc nhiều nhóm khác nhau
        AuditLog sensitiveLog = new AuditLog();
        sensitiveLog.setActor(managerUser);
        sensitiveLog.setAction(AuditAction.VIEW_COURSE_CREDENTIALS);
        sensitiveLog.setIpAddress("10.0.0.8");
        sensitiveLog.setUserAgent("Mozilla/5.0");
        sensitiveLog.setDetail("Đã giải mã mật khẩu (GOOGLE_ACCOUNT) của đơn CB-20261219-TEST");
        auditLogRepository.save(sensitiveLog);

        AuditLog roleLog = new AuditLog();
        roleLog.setActor(adminUser);
        roleLog.setAction(AuditAction.UPDATE_USER_ROLE);
        roleLog.setIpAddress("127.0.0.1");
        roleLog.setDetail("Đổi quyền tài khoản =hack@gmail.com: USER -> MANAGER");
        auditLogRepository.save(roleLog);

        AuditLog orderLog = new AuditLog();
        orderLog.setActor(managerUser);
        orderLog.setAction(AuditAction.UPDATE_ORDER_STATUS);
        orderLog.setIpAddress("192.168.1.5");
        orderLog.setDetail("Cập nhật đơn CB-20261219-ABCD: PENDING -> IN_PROGRESS, giá 40000.00đ");
        auditLogRepository.save(orderLog);

        // 1. Trang /admin/audit-logs hiển thị KPI, badge chỉ đọc, diễn giải tiếng Việt sạch & Drawer
        mockMvc.perform(get("/admin/audit-logs").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nhật ký kiểm toán hệ thống")))
                .andExpect(content().string(containsString("Chỉ đọc")))
                .andExpect(content().string(containsString("Xuất CSV")))
                .andExpect(content().string(containsString("auditDetailDrawer")))
                .andExpect(content().string(containsString("Chờ xử lý → Đang thực hiện")))
                .andExpect(content().string(containsString("40,000 VNĐ")))
                .andExpect(content().string(containsString("Khách hàng → Quản lý")))
                .andExpect(content().string(containsString("<strong>1</strong>–<strong>3</strong>")))
                .andExpect(content().string(containsString("trên tổng <strong>3</strong> bản ghi")));

        // Lọc theo nhóm SECURITY và từ khóa IP
        mockMvc.perform(get("/admin/audit-logs")
                        .with(user(adminDetails))
                        .param("group", "SECURITY")
                        .param("keyword", "10.0.0.8"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("10.0.0.8")))
                .andExpect(content().string(not(containsString("192.168.1.5"))));

        // 2. Endpoint xuất CSV chỉ dành cho ADMIN, có UTF-8 BOM & chặn formula injection
        mockMvc.perform(get("/admin/audit-logs/export").with(user(managerDetails)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/audit-logs/export").with(user(customerDetails)))
                .andExpect(status().isForbidden());

        MvcResult csvResult = mockMvc.perform(get("/admin/audit-logs/export")
                        .with(user(adminDetails))
                        .param("group", "CONFIG"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andReturn();
        String csvBody = new String(csvResult.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csvBody).startsWith("\uFEFFMã log,Thời gian,Mức rủi ro");
        assertThat(csvBody).contains("Khách hàng → Quản lý");
        assertThat(csvBody).doesNotContain("192.168.1.5");

        // 3. Trang /admin/users hỗ trợ lọc trạng thái hoạt động, hiển thị số dư xanh lá & vai trò tiếng Việt sạch
        customerUser.setActive(false);
        customerUser.setBalance(new BigDecimal("250000"));
        userRepository.saveAndFlush(customerUser);

        mockMvc.perform(get("/admin/users")
                        .with(user(adminDetails))
                        .param("active", "false"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cust@gmail.com")))
                .andExpect(content().string(containsString("250,000 VNĐ")))
                .andExpect(content().string(containsString("Đã khóa")))
                .andExpect(content().string(containsString("confirmUserActionModal")))
                .andExpect(content().string(not(containsString("mgr1@gmail.com"))));

        // 4. Manager tách biệt "Đơn xử lý cho khách" và "Đơn tôi đặt" (?scope=mine)
        CourseOrder mgrOwnOrder = new CourseOrder();
        mgrOwnOrder.setOrderCode("CB-20261219-MGR1");
        mgrOwnOrder.setUser(managerUser);
        mgrOwnOrder.setCourseName("Manager Personal Course");
        mgrOwnOrder.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        mgrOwnOrder.setCourseEmail("mgr1@fpt.edu.vn");
        mgrOwnOrder.setCoursePasswordEncrypted("enc");
        mgrOwnOrder.setStatus(OrderStatus.PENDING);
        mgrOwnOrder.setPaymentStatus(PaymentStatus.UNPAID);
        mgrOwnOrder.setPriceAmount(new BigDecimal("40000"));
        orderRepository.save(mgrOwnOrder);

        mockMvc.perform(get("/dashboard")
                        .with(user(managerDetails))
                        .param("scope", "mine"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Manager Personal Course")))
                .andExpect(content().string(containsString("Đơn tôi đặt")));
    }

    @Test
    void integerPricePrefillOnOrderDetailWorks() throws Exception {
        CourseOrder order = new CourseOrder();
        order.setOrderCode("CB-20261224-PRC1");
        order.setUser(customerUser);
        order.setAssignedManager(managerUser);
        order.setCourseName("WED201c");
        order.setLoginMethod(LoginMethod.GOOGLE_ACCOUNT);
        order.setCourseEmail("cust@gmail.com");
        order.setCoursePasswordEncrypted("enc");
        order.setContactZalo("0912345678");
        order.setStatus(OrderStatus.PENDING);
        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPriceAmount(new BigDecimal("40000.00"));
        order = orderRepository.saveAndFlush(order);

        // 1. Manager mở chi tiết đơn: ô Số tiền thanh toán hiển thị số nguyên "40000", không còn "40000.00"
        mockMvc.perform(get("/orders/" + order.getId()).with(user(managerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"40000\"")))
                .andExpect(content().string(not(containsString("value=\"40000.00\""))));

        // 2. Manager chuyển đơn sang NEED_OTP với giá nguyên 40000 thành công và giữ nguyên luồng OTP cũ
        mockMvc.perform(post("/orders/" + order.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "NEED_OTP")
                        .param("assignedManagerId", managerUser.getId().toString())
                        .param("priceAmount", "40000")
                        .param("managerNote", "Cần OTP đăng nhập"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/" + order.getId()));

        CourseOrder updated = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(OrderStatus.NEED_OTP);
        assertThat(updated.getPriceAmount()).isEqualByComparingTo("40000");
        assertThat(updated.getPriceAmount().scale()).isEqualTo(0);
    }
}
