package com.coursebooking.controller;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.OrderStatusHistoryRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử End-to-End cho phân quyền RBAC, chống IDOR, mã hóa AES-256 và ghi Audit Log.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class OrderSecurityAndWorkflowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseOrderRepository orderRepository;

    @Autowired
    private OrderStatusHistoryRepository historyRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private CustomUserDetails customerDetails;
    private CustomUserDetails otherCustomerDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails adminDetails;

    @BeforeEach
    void setupUsers() {
        customerDetails = new CustomUserDetails(createUser("Khách A", "khacha@gmail.com", Role.USER));
        otherCustomerDetails = new CustomUserDetails(createUser("Khách B", "khachb@gmail.com", Role.USER));
        managerDetails = new CustomUserDetails(createUser("Quản lý", "manager@gmail.com", Role.MANAGER));
        adminDetails = new CustomUserDetails(createUser("Admin", "admin@gmail.com", Role.ADMIN));
    }

    private User createUser(String name, String email, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode("Strong@123"));
        u.setRole(role);
        u.setActive(true);
        return userRepository.save(u);
    }

    @Test
    void fullBookingEncryptionAuditLogAndIdorProtectionFlow() throws Exception {
        // 1. Khách A đặt đơn COURSE_ACCOUNT -> mật khẩu lưu DB phải được mã hóa AES-256
        mockMvc.perform(post("/orders/new")
                        .with(user(customerDetails))
                        .with(csrf())
                        .param("courseName", "Coursera Deep Learning")
                        .param("loginMethod", "COURSE_ACCOUNT")
                        .param("courseEmail", "khacha@fpt.edu.vn")
                        .param("coursePassword", "MySecretCoursePass#99")
                        .param("customerNote", "Hoàn thành trong tuần"))
                .andExpect(status().is3xxRedirection());

        List<CourseOrder> orders = orderRepository.findAll();
        assertThat(orders).hasSize(1);
        CourseOrder created = orders.get(0);
        assertThat(created.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(created.getCoursePasswordEncrypted())
                .isNotBlank()
                .doesNotContain("MySecretCoursePass#99");

        // 2. Khách B (khác chủ đơn) không được xem hoặc hủy đơn của Khách A (chống IDOR)
        mockMvc.perform(get("/orders/" + created.getId())
                        .with(user(otherCustomerDetails)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/orders/" + created.getId() + "/cancel")
                        .with(user(otherCustomerDetails))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        // 3. Khách A tự gọi endpoint reveal-credentials -> bị chặn 403
        mockMvc.perform(post("/orders/" + created.getId() + "/reveal-credentials")
                        .with(user(customerDetails))
                        .with(csrf())
                        .header("Accept", "application/json"))
                .andExpect(status().isForbidden());

        // 4. Manager giải mã mật khẩu -> trả về đúng mật khẩu gốc VÀ ghi AuditLog bắt buộc
        mockMvc.perform(post("/orders/" + created.getId() + "/reveal-credentials")
                        .with(user(managerDetails))
                        .with(csrf())
                        .header("Accept", "application/json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseEmail").value("khacha@fpt.edu.vn"))
                .andExpect(jsonPath("$.coursePassword").value("MySecretCoursePass#99"));

        List<AuditLog> logs = auditLogRepository.findAll();
        assertThat(logs).anyMatch(log ->
                log.getAction() == AuditAction.VIEW_COURSE_CREDENTIALS
                        && log.getActor().getId().equals(managerDetails.getId())
                        && log.getOrder().getId().equals(created.getId()));

        // 5. Mô phỏng đơn cũ (paymentMethod = null) hoặc đã thanh toán để Manager cập nhật trạng thái -> IN_PROGRESS
        created.setPaymentMethod(null);
        orderRepository.saveAndFlush(created);
        mockMvc.perform(post("/orders/" + created.getId() + "/update")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("status", "IN_PROGRESS")
                        .param("assignedManagerId", managerDetails.getId().toString())
                        .param("expectedDeadline", "2026-12-25")
                        .param("managerNote", "Đã bắt đầu module 1"))
                .andExpect(status().is3xxRedirection());

        CourseOrder updated = orderRepository.findById(created.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(OrderStatus.IN_PROGRESS);
        assertThat(historyRepository.findByOrderIdOrderByChangedAtDesc(created.getId())).hasSize(2);

        // 6. Khách A không được hủy đơn khi trạng thái không còn PENDING
        mockMvc.perform(post("/orders/" + created.getId() + "/cancel")
                        .with(user(customerDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("errorMessage", "Đơn đã được tiếp nhận xử lý, không thể hủy."));
        assertThat(orderRepository.findById(created.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.IN_PROGRESS);

        // 7. Chỉ ADMIN được truy cập /admin/audit-logs
        mockMvc.perform(get("/admin/audit-logs").with(user(managerDetails)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/audit-logs").with(user(adminDetails)))
                .andExpect(status().isOk());

        // 8. Dashboard lọc theo từ khóa/trạng thái, phân trang và kiểm tra phạm vi đơn hàng USER vs MANAGER
        mockMvc.perform(get("/dashboard")
                        .with(user(customerDetails))
                        .param("keyword", "Deep Learning")
                        .param("status", "IN_PROGRESS")
                        .param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("kpi", "orderPage"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Coursera Deep Learning")));

        mockMvc.perform(get("/dashboard").with(user(otherCustomerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Coursera Deep Learning"))));
    }
}
