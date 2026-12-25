package com.coursebooking.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * DTO cập nhật mức giá mặc định cho mỗi đơn đặt lịch môn Coursera (dành cho MANAGER / ADMIN).
 */
public class UpdatePriceSettingRequest {

    @NotNull(message = "Vui lòng nhập mức giá mặc định.")
    @DecimalMin(value = "1000", message = "Giá môn Coursera phải từ 1,000 VNĐ trở lên.")
    @DecimalMax(value = "9999999999", message = "Giá không được vượt quá 9,999,999,999 VNĐ.")
    @Digits(integer = 10, fraction = 0, message = "Giá phải là số nguyên VNĐ hợp lệ.")
    private BigDecimal defaultCoursePrice;

    // Tùy chọn đồng bộ giá mới cho các đơn chưa thanh toán (UNPAID) đang mở; KHÔNG chạm đơn đã PAID
    private boolean applyToUnpaidOrders = false;

    public BigDecimal getDefaultCoursePrice() {
        return defaultCoursePrice;
    }

    public void setDefaultCoursePrice(BigDecimal defaultCoursePrice) {
        this.defaultCoursePrice = defaultCoursePrice;
    }

    public boolean isApplyToUnpaidOrders() {
        return applyToUnpaidOrders;
    }

    public void setApplyToUnpaidOrders(boolean applyToUnpaidOrders) {
        this.applyToUnpaidOrders = applyToUnpaidOrders;
    }
}
