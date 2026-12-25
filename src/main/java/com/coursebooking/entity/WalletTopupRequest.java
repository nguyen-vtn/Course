package com.coursebooking.entity;

import com.coursebooking.enums.TopupStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * Thực thể yêu cầu nạp ví tự động VietQR ánh xạ bảng [wallet_topup_requests].
 * Mã chuyển khoản có dạng NAP + 8 ký tự in hoa/số (UNIQUE).
 */
@Entity
@Table(name = "wallet_topup_requests")
public class WalletTopupRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "transfer_code", nullable = false, unique = true, length = 30)
    private String transferCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TopupStatus status = TopupStatus.PENDING;

    @Column(name = "received_amount")
    private Long receivedAmount;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public String getTransferCode() {
        return transferCode;
    }

    public void setTransferCode(String transferCode) {
        this.transferCode = transferCode;
    }

    public TopupStatus getStatus() {
        return status;
    }

    public void setStatus(TopupStatus status) {
        this.status = status;
    }

    public Long getReceivedAmount() {
        return receivedAmount;
    }

    public void setReceivedAmount(Long receivedAmount) {
        this.receivedAmount = receivedAmount;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
