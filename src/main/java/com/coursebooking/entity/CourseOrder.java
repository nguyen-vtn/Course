package com.coursebooking.entity;

import com.coursebooking.config.AppConstants;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentMethod;
import com.coursebooking.enums.PaymentStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Thực thể đơn đặt lịch làm thuê khóa học ánh xạ bảng [course_orders].
 */
@Entity
@Table(name = "course_orders")
public class CourseOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_code", nullable = false, unique = true, length = 30)
    private String orderCode;

    // Khách hàng tạo đơn
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // Quản lý được phân công xử lý đơn (có thể null khi đơn mới tạo)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_manager_id")
    private User assignedManager;

    @Column(name = "course_name", nullable = false, length = 200)
    private String courseName;

    @Enumerated(EnumType.STRING)
    @Column(name = "login_method", nullable = false, length = 30)
    private LoginMethod loginMethod;

    // Thông tin cho phương thức COURSE_ACCOUNT
    @Column(name = "course_email", length = 150)
    private String courseEmail;

    // Mật khẩu đã mã hóa bằng AES-256-GCM (tuyệt đối không lưu plain text)
    @Column(name = "course_password_encrypted", length = 500)
    private String coursePasswordEncrypted;

    // Thông tin liên hệ cho phương thức GOOGLE_ACCOUNT
    @Column(name = "contact_zalo", length = 20)
    private String contactZalo;

    @Column(name = "contact_fb_link", length = 300)
    private String contactFbLink;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OrderStatus status = OrderStatus.PENDING;

    @Column(name = "customer_note", length = 1000)
    private String customerNote;

    @Column(name = "manager_note", length = 1000)
    private String managerNote;

    // Deadline dự kiến hoàn thành do Manager/Admin cập nhật
    @Column(name = "expected_deadline")
    private LocalDate expectedDeadline;

    // Số tiền của đơn hàng (VNĐ) và trạng thái thanh toán VietQR
    @Column(name = "price_amount", precision = 12, scale = 2)
    private BigDecimal priceAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    // Phương thức thanh toán chọn khi đặt lịch (WALLET / VIETQR); null với đơn cũ
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private PaymentMethod paymentMethod;

    // Nội dung chuyển khoản VietQR viết liền không dấu gạch ngang (ví dụ: CB20261224ABCD)
    @Column(name = "transfer_code", length = 30)
    private String transferCode;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now(AppConstants.APP_ZONE);
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now(AppConstants.APP_ZONE);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOrderCode() {
        return orderCode;
    }

    public void setOrderCode(String orderCode) {
        this.orderCode = orderCode;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public User getAssignedManager() {
        return assignedManager;
    }

    public void setAssignedManager(User assignedManager) {
        this.assignedManager = assignedManager;
    }

    public String getCourseName() {
        return courseName;
    }

    public void setCourseName(String courseName) {
        this.courseName = courseName;
    }

    public LoginMethod getLoginMethod() {
        return loginMethod;
    }

    public void setLoginMethod(LoginMethod loginMethod) {
        this.loginMethod = loginMethod;
    }

    public String getCourseEmail() {
        return courseEmail;
    }

    public void setCourseEmail(String courseEmail) {
        this.courseEmail = courseEmail;
    }

    public String getCoursePasswordEncrypted() {
        return coursePasswordEncrypted;
    }

    public void setCoursePasswordEncrypted(String coursePasswordEncrypted) {
        this.coursePasswordEncrypted = coursePasswordEncrypted;
    }

    public String getContactZalo() {
        return contactZalo;
    }

    public void setContactZalo(String contactZalo) {
        this.contactZalo = contactZalo;
    }

    public String getContactFbLink() {
        return contactFbLink;
    }

    public void setContactFbLink(String contactFbLink) {
        this.contactFbLink = contactFbLink;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public String getCustomerNote() {
        return customerNote;
    }

    public void setCustomerNote(String customerNote) {
        this.customerNote = customerNote;
    }

    public String getManagerNote() {
        return managerNote;
    }

    public void setManagerNote(String managerNote) {
        this.managerNote = managerNote;
    }

    public LocalDate getExpectedDeadline() {
        return expectedDeadline;
    }

    public void setExpectedDeadline(LocalDate expectedDeadline) {
        this.expectedDeadline = expectedDeadline;
    }

    public BigDecimal getPriceAmount() {
        return priceAmount;
    }

    public void setPriceAmount(BigDecimal priceAmount) {
        this.priceAmount = priceAmount;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public String getTransferCode() {
        return transferCode;
    }

    public void setTransferCode(String transferCode) {
        this.transferCode = transferCode;
    }

    public boolean isAwaitingPrepaidVietQr() {
        return status == OrderStatus.PENDING
                && paymentStatus == PaymentStatus.UNPAID
                && paymentMethod == PaymentMethod.VIETQR;
    }

    public LocalDateTime getPaidAt() {
        return paidAt;
    }

    public void setPaidAt(LocalDateTime paidAt) {
        this.paidAt = paidAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
