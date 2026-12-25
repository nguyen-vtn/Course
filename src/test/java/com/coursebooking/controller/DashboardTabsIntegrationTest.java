package com.coursebooking.controller;

import com.coursebooking.dto.DashboardAnalyticsDto;
import com.coursebooking.entity.AuditLog;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.OrderStatusHistory;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.AuditLogRepository;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.OrderStatusHistoryRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử tab mặc định "Đang hoạt động" và cơ chế badge thông báo lưu DB trên Dashboard cho 3 vai trò.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DashboardTabsIntegrationTest {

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

    @Autowired
    private EntityManager entityManager;

    private User adminUser;
    private User managerUser;
    private User customerUser;
    private CustomUserDetails adminDetails;
    private CustomUserDetails managerDetails;
    private CustomUserDetails customerDetails;

    @BeforeEach
    void setup() {
        adminUser = saveUser("Admin Tab", "admin.tab@gmail.com", Role.ADMIN);
        managerUser = saveUser("Manager Tab", "mgr.tab@gmail.com", Role.MANAGER);
        customerUser = saveUser("Customer Tab", "user.tab@gmail.com", Role.USER);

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
        u.setActive(true);
        return userRepository.save(u);
    }

    private CourseOrder createOrder(String code, String name, OrderStatus status, PaymentStatus paymentStatus) {
        CourseOrder o = new CourseOrder();
        o.setOrderCode(code);
        o.setUser(customerUser);
        o.setCourseName(name);
        o.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        o.setCourseEmail("course@fpt.edu.vn");
        o.setCoursePasswordEncrypted("enc");
        o.setStatus(status);
        o.setPaymentStatus(paymentStatus);
        o.setPriceAmount(new BigDecimal("40000"));
        if (paymentStatus == PaymentStatus.PAID) {
            o.setPaidAt(LocalDateTime.now());
        }
        return orderRepository.saveAndFlush(o);
    }

    @Test
    void activeDefaultTabHidesClosedOrdersKeepsUnpaidCompletedAndTracksSeenDotsInDb() throws Exception {
        CourseOrder paidDone = createOrder("CB-TAB-PAID1", "Paid Archived Course", OrderStatus.COMPLETED, PaymentStatus.PAID);
        createOrder("CB-TAB-UNP01", "Unpaid Completed Course", OrderStatus.COMPLETED, PaymentStatus.UNPAID);
        createOrder("CB-TAB-CANC1", "Cancelled Archived Course", OrderStatus.CANCELLED, PaymentStatus.UNPAID);
        createOrder("CB-TAB-PND01", "Active Pending Course", OrderStatus.PENDING, PaymentStatus.UNPAID);

        // 1. Mặc định /dashboard (Đang hoạt động) cho Manager/Admin/User:
        //    - ẨN COMPLETED+PAID và CANCELLED
        //    - GIỮ COMPLETED+UNPAID và PENDING
        //    - Tab Hoàn thành có chấm đỏ cb-tab-dot (KHÔNG có số đỏ cố định)
        for (CustomUserDetails actor : new CustomUserDetails[]{managerDetails, adminDetails, customerDetails}) {
            MvcResult res = mockMvc.perform(get("/dashboard").with(user(actor)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Unpaid Completed Course")))
                    .andExpect(content().string(containsString("Active Pending Course")))
                    .andExpect(content().string(not(containsString("Paid Archived Course"))))
                    .andExpect(content().string(not(containsString("Cancelled Archived Course"))))
                    .andExpect(content().string(containsString("cb-tab-dot")))
                    .andExpect(content().string(not(containsString("cb-tab-count-alert"))))
                    .andReturn();
            String html = res.getResponse().getContentAsString();
            assertThat(html).contains("cb-tab-badge-urgent-new");
        }

        // 2. Mở tab Hoàn thành -> lưu dashboard_tab_seen_json vào DB, chấm đỏ biến mất & F5 vẫn mất
        //    Đồng thời đơn đã khép vòng (COMPLETED + PAID) hiển thị nút "Chi tiết" (btn-outline-secondary) thay vì "Xử lý"
        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Paid Archived Course")))
                .andExpect(content().string(containsString("btn-outline-secondary")))
                .andExpect(content().string(containsString("Chi tiết")));

        String mgrJson = userRepository.findById(managerUser.getId()).orElseThrow().getDashboardTabSeenJson();
        assertThat(mgrJson).isNotBlank().contains("COMPLETED");
        // Độc lập với chuông thông báo trên topbar
        assertThat(userRepository.findById(managerUser.getId()).orElseThrow().getNotificationsLastSeenAt()).isNull();
        // Độc lập giữa các tài khoản: User chưa xem nên vẫn chưa có JSON
        assertThat(userRepository.findById(customerUser.getId()).orElseThrow().getDashboardTabSeenJson()).isNull();

        // F5 quay về tab Đang hoạt động (backdate đơn cũ trước mốc đã xem để giả lập không có đơn mới hơn)
        entityManager.createNativeQuery("UPDATE course_orders SET updated_at = :oldTime")
                .setParameter("oldTime", LocalDateTime.now().minusMinutes(5))
                .executeUpdate();
        entityManager.clear();

        MvcResult mgrAfterF5 = mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andReturn();
        String afterF5Html = mgrAfterF5.getResponse().getContentAsString();
        // Tab Hoàn thành không còn chấm đỏ sau F5 (tab Đã hủy chưa bấm xem vẫn còn chấm đỏ)
        assertThat(afterF5Html).doesNotContain("Có đơn mới hoàn thành");
        assertThat(afterF5Html).contains("Có đơn mới đã hủy");

        // 3. Phát sinh đơn mới hoàn thành -> chấm đỏ ở Hoàn thành bật lại
        createOrder("CB-TAB-NEW01", "Newly Completed Course", OrderStatus.COMPLETED, PaymentStatus.PAID);
        mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Có đơn mới hoàn thành")));

        // 4. Endpoint POST /api/dashboard/tabs/mark-seen hoạt động đúng & độc lập từng tài khoản
        mockMvc.perform(post("/api/dashboard/tabs/mark-seen")
                        .with(user(managerDetails))
                        .with(csrf())
                        .param("tab", "CANCELLED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        assertThat(userRepository.findById(managerUser.getId()).orElseThrow().getDashboardTabSeenJson())
                .contains("CANCELLED");

        // 5. Khi tab Chờ xử lý đã được bấm xem -> hạ xuống pill đỏ nhạt (cb-tab-badge-urgent-seen), vẫn giữ số
        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("cb-tab-badge-urgent-seen")));

        // 6. Verify file SQL duy nhất có cột dashboard_tab_seen_json
        String sql = Files.readString(Path.of("database/course_booking_db.sql"), StandardCharsets.UTF_8);
        assertThat(sql).contains("dashboard_tab_seen_json");
        assertThat(paidDone.getId()).isNotNull();
    }

    private OrderStatusHistory createHistory(CourseOrder order, OrderStatus oldStatus, OrderStatus newStatus,
                                             User actor, String note, LocalDateTime changedAt) {
        OrderStatusHistory h = new OrderStatusHistory();
        h.setOrder(order);
        h.setOldStatus(oldStatus);
        h.setNewStatus(newStatus);
        h.setChangedBy(actor);
        h.setNote(note);
        OrderStatusHistory saved = historyRepository.saveAndFlush(h);
        entityManager.createNativeQuery("UPDATE order_status_history SET changed_at = :t WHERE id = :id")
                .setParameter("t", changedAt)
                .setParameter("id", saved.getId())
                .executeUpdate();
        return saved;
    }

    private AuditLog createAuditLog(User actor, CourseOrder order, AuditAction action,
                                    String detail, LocalDateTime createdAt) {
        AuditLog log = new AuditLog();
        log.setActor(actor);
        log.setOrder(order);
        log.setAction(action);
        log.setDetail(detail);
        AuditLog saved = auditLogRepository.saveAndFlush(log);
        entityManager.createNativeQuery("UPDATE audit_logs SET created_at = :t WHERE id = :id")
                .setParameter("t", createdAt)
                .setParameter("id", saved.getId())
                .executeUpdate();
        return saved;
    }

    @Test
    @SuppressWarnings("unchecked")
    void recentActivityWidgetFilters48HoursLimitsTo20NewestFirstAndShowsEmptyState() throws Exception {
        CourseOrder order = createOrder("CB-ACT-001", "Activity Window Course", OrderStatus.IN_PROGRESS, PaymentStatus.UNPAID);
        LocalDateTime now = LocalDateTime.now(com.coursebooking.config.AppConstants.APP_ZONE);

        // 0. Trạng thái không có hoạt động đơn trong 48h -> hiện empty state + link lịch sử (không dính paymentStatus=UNPAID)
        createHistory(order, OrderStatus.PENDING, OrderStatus.IN_PROGRESS, managerUser, "OLD-49H", now.minusHours(49));
        // Log đổi quyền/khóa tài khoản KHÔNG được lẫn vào khung Hoạt động mới nhất của ADMIN
        createAuditLog(adminUser, null, AuditAction.UPDATE_USER_ROLE, "SYS-ROLE-CHANGE", now.minusMinutes(5));
        createAuditLog(adminUser, null, AuditAction.TOGGLE_USER_STATUS, "SYS-LOCK-USER", now.minusMinutes(3));
        entityManager.clear();

        MvcResult mgrEmpty = mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andReturn();
        String mgrEmptyMain = extractMain(mgrEmpty);
        assertThat(mgrEmptyMain)
                .contains("Không có hoạt động mới trong 48 giờ qua")
                .contains("Xem lịch sử đơn hàng")
                .contains("scope=assigned&amp;tab=COMPLETED#ordersSection")
                .doesNotContain("paymentStatus=UNPAID#ordersSection")
                .doesNotContain("OLD-49H");
        DashboardAnalyticsDto analyticsEmpty = (DashboardAnalyticsDto) mgrEmpty.getModelAndView().getModel().get("analytics");
        assertThat(analyticsEmpty.recentTimeline()).isEmpty();

        MvcResult admEmpty = mockMvc.perform(get("/dashboard").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andReturn();
        String admEmptyMain = extractMain(admEmpty);
        assertThat(admEmptyMain)
                .contains("Không có hoạt động mới trong 48 giờ qua")
                .contains("tab=COMPLETED#ordersSection")
                .contains("/admin/audit-logs")
                .doesNotContain("OLD-49H")
                .doesNotContain("SYS-ROLE-CHANGE")
                .doesNotContain("SYS-LOCK-USER");
        DashboardAnalyticsDto admAnalyticsEmpty = (DashboardAnalyticsDto) admEmpty.getModelAndView().getModel().get("analytics");
        assertThat(admAnalyticsEmpty.recentTimeline()).isEmpty();

        // 1. Dòng 47h trước CÓ hiện; dòng 49h trước KHÔNG hiện (cả Manager và Admin)
        createHistory(order, OrderStatus.PENDING, OrderStatus.NEED_OTP, managerUser, "WITHIN-47H", now.minusHours(47));
        entityManager.clear();

        MvcResult mgr47 = mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractMain(mgr47)).contains("WITHIN-47H").doesNotContain("OLD-49H");
        DashboardAnalyticsDto analytics47 = (DashboardAnalyticsDto) mgr47.getModelAndView().getModel().get("analytics");
        assertThat(analytics47.recentTimeline()).hasSize(1);
        assertThat(analytics47.recentTimeline().get(0).getNote()).isEqualTo("WITHIN-47H");

        MvcResult adm47 = mockMvc.perform(get("/dashboard").with(user(adminDetails)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractMain(adm47))
                .contains("WITHIN-47H")
                .doesNotContain("OLD-49H")
                .doesNotContain("SYS-ROLE-CHANGE")
                .doesNotContain("SYS-LOCK-USER");
        DashboardAnalyticsDto admAnalytics47 = (DashboardAnalyticsDto) adm47.getModelAndView().getModel().get("analytics");
        assertThat(admAnalytics47.recentTimeline()).hasSize(1);
        assertThat(admAnalytics47.recentTimeline().get(0).getNote()).isEqualTo("WITHIN-47H");

        // 2. USER và MANAGER ở chế độ "Đơn tôi đặt" (scope=mine) KHÔNG hiện biểu đồ 7 ngày / widget 48h quản trị
        MvcResult userDash = mockMvc.perform(get("/dashboard").with(user(customerDetails)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractMain(userDash))
                .doesNotContain("dashboardTrendChart")
                .doesNotContain("Hoạt động mới nhất");
        assertThat(((DashboardAnalyticsDto) userDash.getModelAndView().getModel().get("analytics")).recentTimeline()).isEmpty();

        MvcResult mgrMineDash = mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("scope", "mine"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractMain(mgrMineDash))
                .doesNotContain("dashboardTrendChart")
                .doesNotContain("Hoạt động mới nhất");
        assertThat(((DashboardAnalyticsDto) mgrMineDash.getModelAndView().getModel().get("analytics")).recentTimeline()).isEmpty();

        // 3. Tạo thêm 25 hoạt động trong 48h -> chỉ trả về đúng 20 dòng mới nhất, xếp mới -> cũ
        for (int i = 1; i <= 25; i++) {
            String tag = String.format("ACT-%02d", i);
            createHistory(order, OrderStatus.PENDING, OrderStatus.IN_PROGRESS, managerUser,
                    tag, now.minusMinutes(30 - i));
        }
        entityManager.clear();

        MvcResult mgr25 = mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andReturn();
        String mgr25Main = extractMain(mgr25);
        assertThat(mgr25Main)
                .contains("ACT-25")
                .contains("ACT-06")
                .doesNotContain("ACT-05")
                .doesNotContain("ACT-01")
                .doesNotContain("WITHIN-47H");
        DashboardAnalyticsDto analytics25 = (DashboardAnalyticsDto) mgr25.getModelAndView().getModel().get("analytics");
        assertThat(analytics25.recentTimeline()).hasSize(20);
        assertThat(analytics25.recentTimeline().get(0).getNote()).isEqualTo("ACT-25");
        assertThat(analytics25.recentTimeline().get(19).getNote()).isEqualTo("ACT-06");
    }

    @Test
    @SuppressWarnings("unchecked")
    void paginationDateFilterAndHistoryCollapseWorkAcrossRoles() throws Exception {
        LocalDate today = LocalDate.now(com.coursebooking.config.AppConstants.APP_ZONE);
        for (int i = 1; i <= 15; i++) {
            CourseOrder o = createOrder(
                    String.format("CB-PG-%02d", i),
                    String.format("Paged Course %02d", i),
                    OrderStatus.COMPLETED,
                    PaymentStatus.PAID);
            LocalDateTime createdAt = (i <= 5) ? today.minusDays(5).atTime(10, i) : today.atTime(9, i);
            entityManager.createNativeQuery("UPDATE course_orders SET created_at = :t WHERE id = :id")
                    .setParameter("t", createdAt)
                    .setParameter("id", o.getId())
                    .executeUpdate();
        }
        entityManager.clear();

        // 1. Tab ACTIVE (công việc): ẩn ô lọc ngày, khối xu hướng/48h MỞ mặc định
        MvcResult activeRes = mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "ACTIVE"))
                .andExpect(status().isOk())
                .andReturn();
        String activeMain = extractMain(activeRes);
        assertThat(activeMain)
                .doesNotContain("name=\"fromDate\"")
                .contains("data-default-collapsed=\"false\"");

        // 2. Tab COMPLETED trang 0: 10 đơn, hiện "Hiển thị 1–10 trên tổng 15 đơn", khối 48h/xu hướng thu gọn mặc định
        MvcResult page0Res = mockMvc.perform(get("/dashboard")
                        .with(user(managerDetails))
                        .param("scope", "assigned")
                        .param("tab", "COMPLETED")
                        .param("page", "0"))
                .andExpect(status().isOk())
                .andReturn();
        Page<CourseOrder> page0 = (Page<CourseOrder>) page0Res.getModelAndView().getModel().get("orderPage");
        assertThat(page0.getTotalElements()).isEqualTo(15);
        assertThat(page0.getContent()).hasSize(10);
        String page0Main = extractMain(page0Res);
        assertThat(page0Main)
                .contains("name=\"fromDate\"")
                .contains("name=\"toDate\"")
                .contains("data-default-collapsed=\"true\"")
                .contains("Hiển thị <strong>1</strong>–<strong>10</strong>")
                .contains("trên tổng <strong>15</strong> đơn")
                .contains("scope=assigned&amp;tab=COMPLETED&amp;page=1")
                .contains("Chi tiết");

        // 3. Trang 1: 5 đơn còn lại
        MvcResult page1Res = mockMvc.perform(get("/dashboard")
                        .with(user(managerDetails))
                        .param("scope", "assigned")
                        .param("tab", "COMPLETED")
                        .param("page", "1"))
                .andExpect(status().isOk())
                .andReturn();
        Page<CourseOrder> page1 = (Page<CourseOrder>) page1Res.getModelAndView().getModel().get("orderPage");
        assertThat(page1.getContent()).hasSize(5);
        assertThat(extractMain(page1Res))
                .contains("Hiển thị <strong>11</strong>–<strong>15</strong>")
                .contains("trên tổng <strong>15</strong> đơn");

        // 4. Truyền page vượt quá tổng số trang -> tự lùi về trang hợp lệ cuối (page=1, 5 đơn)
        MvcResult clampRes = mockMvc.perform(get("/dashboard")
                        .with(user(managerDetails))
                        .param("tab", "COMPLETED")
                        .param("page", "99"))
                .andExpect(status().isOk())
                .andReturn();
        Page<CourseOrder> clamped = (Page<CourseOrder>) clampRes.getModelAndView().getModel().get("orderPage");
        assertThat(clamped.getNumber()).isEqualTo(1);
        assertThat(clamped.getContent()).hasSize(5);

        // 5. Lọc khoảng ngày hợp lệ giữ nguyên param khi chuyển trang
        String fiveDaysAgo = today.minusDays(5).toString();
        MvcResult dateRes = mockMvc.perform(get("/dashboard")
                        .with(user(adminDetails))
                        .param("tab", "COMPLETED")
                        .param("fromDate", fiveDaysAgo)
                        .param("toDate", fiveDaysAgo))
                .andExpect(status().isOk())
                .andReturn();
        Page<CourseOrder> datePage = (Page<CourseOrder>) dateRes.getModelAndView().getModel().get("orderPage");
        assertThat(datePage.getTotalElements()).isEqualTo(5);

        // 6. Lọc fromDate > toDate trả lỗi inline tiếng Việt ngay dưới ô ngày (HTTP 200)
        MvcResult invalidDateRes = mockMvc.perform(get("/dashboard")
                        .with(user(customerDetails))
                        .param("tab", "COMPLETED")
                        .param("fromDate", today.toString())
                        .param("toDate", fiveDaysAgo))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractMain(invalidDateRes))
                .contains("Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu.");

        // 7. USER xem phân trang tab COMPLETED: 10 đơn trang 0, nút "Chi tiết" (btn-outline-secondary)
        MvcResult userPage0 = mockMvc.perform(get("/dashboard")
                        .with(user(customerDetails))
                        .param("tab", "COMPLETED")
                        .param("keyword", "Paged Course")
                        .param("fromDate", fiveDaysAgo)
                        .param("toDate", today.toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(((Page<CourseOrder>) userPage0.getModelAndView().getModel().get("orderPage")).getContent()).hasSize(10);
        assertThat(extractMain(userPage0))
                .contains("fromDate=" + fiveDaysAgo)
                .contains("toDate=" + today)
                .contains("keyword=Paged%20Course")
                .contains("btn-outline-secondary")
                .contains("Chi tiết");
    }

    private String extractMain(MvcResult result) throws Exception {
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        int start = html.indexOf("<main");
        int end = html.indexOf("</main>");
        return (start >= 0 && end > start) ? html.substring(start, end) : html;
    }

    @Test
    @SuppressWarnings("unchecked")
    void archivedOrderOlderThan48HoursRemainsSearchableAndShowsFullHistoryOnDetail() throws Exception {
        CourseOrder archived = createOrder("CB-OLD-72H", "Archived Completed Course", OrderStatus.COMPLETED, PaymentStatus.PAID);
        LocalDateTime base = LocalDateTime.now().minusHours(72);

        createHistory(archived, null, OrderStatus.PENDING, customerUser, "Khách hàng khởi tạo đơn đặt lịch.", base);
        createHistory(archived, OrderStatus.PENDING, OrderStatus.IN_PROGRESS, managerUser, "Bắt đầu làm bài.", base.plusMinutes(30));
        createHistory(archived, OrderStatus.IN_PROGRESS, OrderStatus.COMPLETED, managerUser, "Hoàn tất khóa học.", base.plusHours(2));
        entityManager.clear();

        // Không còn trong Hoạt động mới nhất trên Dashboard
        MvcResult dashRes = mockMvc.perform(get("/dashboard").with(user(managerDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Không có hoạt động mới trong 48 giờ qua")))
                .andReturn();
        DashboardAnalyticsDto analytics = (DashboardAnalyticsDto) dashRes.getModelAndView().getModel().get("analytics");
        assertThat(analytics.recentTimeline()).isEmpty();

        // Vẫn tra cứu được qua tab Hoàn thành và tab Tất cả + tìm kiếm
        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("CB-OLD-72H")));
        mockMvc.perform(get("/dashboard").with(user(managerDetails)).param("tab", "ALL").param("keyword", "CB-OLD-72H"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Archived Completed Course")));

        // Trang Chi tiết đơn vẫn hiển thị đủ 3 mốc lịch sử cho cả USER, MANAGER và ADMIN
        for (CustomUserDetails actor : new CustomUserDetails[]{customerDetails, managerDetails, adminDetails}) {
            MvcResult detailRes = mockMvc.perform(get("/orders/{id}", archived.getId()).with(user(actor)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Khách hàng khởi tạo đơn đặt lịch.")))
                    .andExpect(content().string(containsString("Bắt đầu làm bài.")))
                    .andExpect(content().string(containsString("Hoàn tất khóa học.")))
                    .andReturn();
            List<OrderStatusHistory> historyList =
                    (List<OrderStatusHistory>) detailRes.getModelAndView().getModel().get("historyList");
            assertThat(historyList).hasSize(3);
            assertThat(historyList.get(0).getNote()).isEqualTo("Hoàn tất khóa học.");
            assertThat(historyList.get(2).getNote()).isEqualTo("Khách hàng khởi tạo đơn đặt lịch.");
        }
    }

    @Test
    void completedOrdersDedicatedPageAndSidebarLinksWork() throws Exception {
        // 1. Chưa đăng nhập bị chuyển về /login
        mockMvc.perform(get("/orders/completed"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        // 2. Tạo 12 đơn COMPLETED và 1 đơn PENDING cho khách hiện tại
        CourseOrder firstCompleted = null;
        for (int i = 1; i <= 12; i++) {
            CourseOrder o = createOrder(
                    String.format("CB-CMP-%02d", i),
                    String.format("Completed Course %02d", i),
                    OrderStatus.COMPLETED,
                    PaymentStatus.PAID);
            if (i == 1) {
                firstCompleted = o;
            }
        }
        createOrder("CB-CMP-PEND", "Still Pending Course", OrderStatus.PENDING, PaymentStatus.UNPAID);
        entityManager.clear();

        // 3. Dashboard tab COMPLETED có nút "Xem thêm" -> /orders/completed và Sidebar có đủ 2 link mới
        MvcResult dashCompleted = mockMvc.perform(get("/dashboard").with(user(customerDetails)).param("tab", "COMPLETED"))
                .andExpect(status().isOk())
                .andReturn();
        String dashHtml = dashCompleted.getResponse().getContentAsString();
        assertThat(dashHtml)
                .contains("/profile/wallet-history")
                .contains("Lịch sử số dư")
                .contains("/orders/completed")
                .contains("Khóa học đã hoàn thành")
                .contains("Xem thêm");

        // 4. Trang /orders/completed phân trang đúng (10 đơn/trang) và giữ link /orders/{id}
        MvcResult page0 = mockMvc.perform(get("/orders/completed").with(user(customerDetails)).param("page", "0"))
                .andExpect(status().isOk())
                .andReturn();
        String page0Main = extractMain(page0);
        assertThat(page0Main)
                .contains("Danh sách khóa học đã hoàn thành")
                .contains("Chi tiết")
                .contains("page=1")
                .doesNotContain("CB-CMP-PEND");

        MvcResult page1 = mockMvc.perform(get("/orders/completed").with(user(customerDetails)).param("page", "1"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(extractMain(page1))
                .contains("CB-CMP-01")
                .contains("/orders/" + firstCompleted.getId())
                .contains("Chi tiết")
                .doesNotContain("CB-CMP-PEND");
    }
}
