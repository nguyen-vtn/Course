package com.coursebooking.entity;

import com.coursebooking.enums.PaymentTxStatus;
import com.coursebooking.enums.PaymentTxType;
import com.coursebooking.enums.RefundStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * Sổ cái bất biến ghi lại MỌI giao dịch tiền vào từ webhook SePay ánh xạ bảng [payment_transactions].
 * Không đặt unique=true trên sepay_tx_id ở JPA để khớp filtered unique index SQL Server (WHERE sepay_tx_id IS NOT NULL).
 */
@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tx_code", nullable = false, unique = true, length = 40)
    private String txCode;

    @Column(name = "sepay_tx_id")
    private Long sepayTxId;

    @Column(name = "bank_ref_code", length = 100)
    private String bankRefCode;

    @Column(name = "transfer_code", length = 30)
    private String transferCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "tx_type", nullable = false, length = 30)
    private PaymentTxType txType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private CourseOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "topup_request_id")
    private WalletTopupRequest topupRequest;

    @Column(name = "expected_amount")
    private Long expectedAmount;

    @Column(name = "received_amount", nullable = false)
    private Long receivedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PaymentTxStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_status", nullable = false, length = 20)
    private RefundStatus refundStatus = RefundStatus.NONE;

    @Column(name = "refund_note", length = 500)
    private String refundNote;

    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refunded_by")
    private User refundedBy;

    @Column(name = "raw_content", length = 1000)
    private String rawContent;

    @Column(name = "raw_payload", length = 4000)
    private String rawPayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getTxCode() {
        return txCode;
    }

    public void setTxCode(String txCode) {
        this.txCode = txCode;
    }

    public Long getSepayTxId() {
        return sepayTxId;
    }

    public void setSepayTxId(Long sepayTxId) {
        this.sepayTxId = sepayTxId;
    }

    public String getBankRefCode() {
        return bankRefCode;
    }

    public void setBankRefCode(String bankRefCode) {
        this.bankRefCode = bankRefCode;
    }

    public String getTransferCode() {
        return transferCode;
    }

    public void setTransferCode(String transferCode) {
        this.transferCode = transferCode;
    }

    public PaymentTxType getTxType() {
        return txType;
    }

    public void setTxType(PaymentTxType txType) {
        this.txType = txType;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public CourseOrder getOrder() {
        return order;
    }

    public void setOrder(CourseOrder order) {
        this.order = order;
    }

    public WalletTopupRequest getTopupRequest() {
        return topupRequest;
    }

    public void setTopupRequest(WalletTopupRequest topupRequest) {
        this.topupRequest = topupRequest;
    }

    public Long getExpectedAmount() {
        return expectedAmount;
    }

    public void setExpectedAmount(Long expectedAmount) {
        this.expectedAmount = expectedAmount;
    }

    public Long getReceivedAmount() {
        return receivedAmount;
    }

    public void setReceivedAmount(Long receivedAmount) {
        this.receivedAmount = receivedAmount;
    }

    public PaymentTxStatus getStatus() {
        return status;
    }

    public void setStatus(PaymentTxStatus status) {
        this.status = status;
    }

    public RefundStatus getRefundStatus() {
        return refundStatus;
    }

    public void setRefundStatus(RefundStatus refundStatus) {
        this.refundStatus = refundStatus;
    }

    public String getRefundNote() {
        return refundNote;
    }

    public void setRefundNote(String refundNote) {
        this.refundNote = refundNote;
    }

    public LocalDateTime getRefundedAt() {
        return refundedAt;
    }

    public void setRefundedAt(LocalDateTime refundedAt) {
        this.refundedAt = refundedAt;
    }

    public User getRefundedBy() {
        return refundedBy;
    }

    public void setRefundedBy(User refundedBy) {
        this.refundedBy = refundedBy;
    }

    public String getRawContent() {
        return rawContent;
    }

    public void setRawContent(String rawContent) {
        this.rawContent = rawContent;
    }

    public String getRawPayload() {
        return rawPayload;
    }

    public void setRawPayload(String rawPayload) {
        this.rawPayload = rawPayload;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
