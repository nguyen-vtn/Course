package com.coursebooking.entity;

import com.coursebooking.enums.Role;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Thực thể người dùng ánh xạ bảng [users] trong SQL Server.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(name = "email", nullable = false, unique = true, length = 150)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private Role role;

    // Đường dẫn ảnh đại diện tương đối (ví dụ: /uploads/avatars/<uuid>.jpg)
    @Column(name = "avatar_path", length = 255)
    private String avatarPath;

    // Số điện thoại cá nhân tùy chọn của người dùng
    @Column(name = "phone", length = 20)
    private String phone;

    // Số dư ví tài khoản (mặc định 0 VNĐ, dùng cho luồng nạp tiền / thanh toán nội bộ sau này)
    @Column(name = "balance", nullable = false, precision = 18, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    // Thời điểm lần cuối người dùng bấm mở chuông thông báo (lưu DB để giữ trạng thái khi F5)
    @Column(name = "notifications_last_seen_at")
    private LocalDateTime notificationsLastSeenAt;

    // JSON lưu mốc thời gian bấm xem lần cuối từng tab Dashboard (độc lập với chuông thông báo)
    @Column(name = "dashboard_tab_seen_json", length = 500)
    private String dashboardTabSeenJson;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.balance == null) {
            this.balance = BigDecimal.ZERO;
        }
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public String getAvatarPath() {
        return avatarPath;
    }

    public void setAvatarPath(String avatarPath) {
        this.avatarPath = avatarPath;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public void setBalance(BigDecimal balance) {
        this.balance = balance == null ? BigDecimal.ZERO : balance;
    }

    public LocalDateTime getNotificationsLastSeenAt() {
        return notificationsLastSeenAt;
    }

    public void setNotificationsLastSeenAt(LocalDateTime notificationsLastSeenAt) {
        this.notificationsLastSeenAt = notificationsLastSeenAt;
    }

    public String getDashboardTabSeenJson() {
        return dashboardTabSeenJson;
    }

    public void setDashboardTabSeenJson(String dashboardTabSeenJson) {
        this.dashboardTabSeenJson = dashboardTabSeenJson;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
