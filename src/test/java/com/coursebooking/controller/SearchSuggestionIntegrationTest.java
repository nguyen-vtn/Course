package com.coursebooking.controller;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử tích hợp API gợi ý tìm kiếm (/api/search/suggestions): RBAC, chống IDOR và khớp tên tiếng Việt.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SearchSuggestionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseOrderRepository orderRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User adminUser;
    private User managerUser;
    private User phamUser;
    private User otherUser;
    private CustomUserDetails adminDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails phamDetails;

    @BeforeEach
    void setUp() {
        String hash = passwordEncoder.encode("Pass@123456");

        adminUser = saveUser("Quản Trị", "admin.sug@test.local", hash, Role.ADMIN);
        managerUser = saveUser("Quản Lý", "mgr.sug@test.local", hash, Role.MANAGER);
        phamUser = saveUser("Phạm Phương Anh", "pham.anh@test.local", hash, Role.USER);
        otherUser = saveUser("Trần Minh Khôi", "tran.khoi@test.local", hash, Role.USER);

        adminDetails = new CustomUserDetails(adminUser);
        managerDetails = new CustomUserDetails(managerUser);
        phamDetails = new CustomUserDetails(phamUser);

        CourseOrder phamCompleted = saveOrder("CB-SUG-01", "WDU203c", phamUser, OrderStatus.COMPLETED, PaymentStatus.PAID);
        saveOrder("CB-SUG-02", "SWP391", phamUser, OrderStatus.PENDING, PaymentStatus.UNPAID);
        saveOrder("CB-SUG-03", "Secret Other Course", otherUser, OrderStatus.COMPLETED, PaymentStatus.PAID);

        AuditLog log = new AuditLog();
        log.setActor(adminUser);
        log.setOrder(phamCompleted);
        log.setAction(AuditAction.VIEW_COURSE_CREDENTIALS);
        log.setIpAddress("127.0.0.1");
        log.setDetail("Kiểm tra gợi ý");
        auditLogRepository.save(log);
    }

    private User saveUser(String name, String email, String hash, Role role) {
        User u = new User();
        u.setFullName(name);
        u.setEmail(email);
        u.setPasswordHash(hash);
        u.setRole(role);
        u.setActive(true);
        u.setBalance(BigDecimal.ZERO);
        return userRepository.save(u);
    }

    private CourseOrder saveOrder(String code, String courseName, User owner, OrderStatus status, PaymentStatus paymentStatus) {
        CourseOrder o = new CourseOrder();
        o.setOrderCode(code);
        o.setUser(owner);
        o.setCourseName(courseName);
        o.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        o.setCourseEmail("course@fpt.edu.vn");
        o.setCoursePasswordEncrypted("enc");
        o.setStatus(status);
        o.setPaymentStatus(paymentStatus);
        o.setPriceAmount(new BigDecimal("40000"));
        return orderRepository.save(o);
    }

    @Test
    void enforcesAuthRbacAndAntiIdorAcrossAllSuggestionTypes() throws Exception {
        // 1. Chưa đăng nhập bị chuyển về /login
        mockMvc.perform(get("/api/search/suggestions").param("type", "orders").param("q", "CB"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        // 2. USER và MANAGER bị chặn 403 khi dò type=users hoặc type=audit
        mockMvc.perform(get("/api/search/suggestions").with(user(phamDetails)).param("type", "users").param("q", "Phạm"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/search/suggestions").with(user(managerDetails)).param("type", "audit").param("q", "CB"))
                .andExpect(status().isForbidden());

        // 3. ADMIN tìm thấy "Phạm Phương Anh" ở type=users và không lộ passwordHash
        mockMvc.perform(get("/api/search/suggestions").with(user(adminDetails)).param("type", "users").param("q", "Phạm"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].label").value("Phạm Phương Anh"))
                .andExpect(jsonPath("$[0].sublabel").value("pham.anh@test.local"))
                .andExpect(content().string(not(containsString("passwordHash"))));

        // 4. USER chỉ thấy đơn của mình (chống IDOR) và tab=COMPLETED loại bỏ đơn PENDING
        mockMvc.perform(get("/api/search/suggestions").with(user(phamDetails))
                        .param("type", "orders").param("tab", "COMPLETED").param("q", "CB-SUG"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].value").value("CB-SUG-01"));

        // 5. MANAGER tìm được đơn theo tên khách hàng "Phạm"
        mockMvc.perform(get("/api/search/suggestions").with(user(managerDetails))
                        .param("type", "orders").param("scope", "assigned").param("tab", "ALL").param("q", "Phạm"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(content().string(containsString("Phạm Phương Anh")));

        // 6. ADMIN tìm thấy Audit Log
        mockMvc.perform(get("/api/search/suggestions").with(user(adminDetails))
                        .param("type", "audit").param("q", "CB-SUG-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].value").value("CB-SUG-01"));
    }
}
