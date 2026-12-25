package com.coursebooking.dto;

import com.coursebooking.config.AppConstants;
import com.coursebooking.enums.OrderStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * DTO cập nhật tiến độ, trạng thái, deadline và người phụ trách đơn (dành cho MANAGER/ADMIN).
 */
public class OrderUpdateRequest {

    @NotNull(message = "Vui lòng chọn trạng thái đơn hàng.")
    private OrderStatus status;

    private Long assignedManagerId;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate expectedDeadline;

    @DecimalMin(value = "0", inclusive = true, message = "Số tiền đơn hàng không được âm.")
    @DecimalMax(value = "9999999999", message = "Số tiền không được vượt quá 9,999,999,999 VNĐ.")
    @Digits(integer = 10, fraction = 0, message = "Số tiền phải là số nguyên VNĐ hợp lệ.")
    private BigDecimal priceAmount;

    @Size(max = AppConstants.MAX_NOTE_LENGTH, message = "Ghi chú tiến độ tối đa 1000 ký tự.")
    private String managerNote;

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public Long getAssignedManagerId() {
        return assignedManagerId;
    }

    public void setAssignedManagerId(Long assignedManagerId) {
        this.assignedManagerId = assignedManagerId;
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

    public String getManagerNote() {
        return managerNote;
    }

    public void setManagerNote(String managerNote) {
        this.managerNote = managerNote;
    }
}
