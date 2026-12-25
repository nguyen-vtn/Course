package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.dto.UpdatePriceSettingRequest;
import com.coursebooking.entity.SystemSetting;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.exception.AccessDeniedBusinessException;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.exception.ResourceNotFoundException;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.SystemSettingRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ quản lý cấu hình hệ thống (giá mặc định môn Coursera đồng bộ toàn hệ thống).
 */
@Service
public class SystemSettingService {

    private final SystemSettingRepository settingRepository;
    private final CourseOrderRepository orderRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;

    public SystemSettingService(
            SystemSettingRepository settingRepository,
            CourseOrderRepository orderRepository,
            UserRepository userRepository,
            AuditLogService auditLogService) {
        this.settingRepository = settingRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
    }

    /**
     * Đọc mức giá mặc định môn Coursera hiện tại từ DB (mặc định 40.000đ nếu chưa cấu hình).
     */
    @Transactional(readOnly = true)
    public BigDecimal getDefaultCoursePrice() {
        return settingRepository.findById(AppConstants.SETTING_DEFAULT_COURSE_PRICE)
                .map(SystemSetting::getSettingValue)
                .map(this::parsePriceOrDefault)
                .orElse(AppConstants.DEFAULT_COURSE_PRICE_VND);
    }

    @Transactional(readOnly = true)
    public Optional<SystemSetting> getDefaultCoursePriceSetting() {
        return settingRepository.findWithActorBySettingKey(AppConstants.SETTING_DEFAULT_COURSE_PRICE);
    }

    /**
     * Cập nhật mức giá mặc định mới cho môn Coursera (chỉ MANAGER/ADMIN) và ghi Audit Log bắt buộc.
     * Nếu bật applyToUnpaidOrders, đồng bộ thêm cho các đơn UNPAID chưa hủy (giữ nguyên mọi đơn đã PAID).
     */
    @Transactional
    public int updateDefaultCoursePrice(
            UpdatePriceSettingRequest request,
            CustomUserDetails currentUser,
            String ipAddress,
            String userAgent) {
        if (currentUser == null || !currentUser.isStaff()) {
            throw new AccessDeniedBusinessException("Chỉ Quản lý hoặc Quản trị viên mới được thay đổi giá mặc định.");
        }
        if (request.getDefaultCoursePrice() == null
                || request.getDefaultCoursePrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Giá môn Coursera phải lớn hơn 0 VNĐ.");
        }

        BigDecimal oldPrice = getDefaultCoursePrice();
        BigDecimal newPrice = request.getDefaultCoursePrice().setScale(0, RoundingMode.HALF_UP);

        User actor = userRepository.findById(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + currentUser.getId()));

        SystemSetting setting = settingRepository.findById(AppConstants.SETTING_DEFAULT_COURSE_PRICE)
                .orElseGet(SystemSetting::new);
        setting.setSettingKey(AppConstants.SETTING_DEFAULT_COURSE_PRICE);
        setting.setSettingValue(newPrice.toPlainString());
        setting.setUpdatedBy(actor);
        settingRepository.save(setting);

        int syncedUnpaid = 0;
        if (request.isApplyToUnpaidOrders()) {
            syncedUnpaid = orderRepository.updatePriceForUnpaidOrders(newPrice);
        }

        String detail = String.format("Đổi giá mặc định môn Coursera: %sđ -> %sđ%s",
                oldPrice.toPlainString(),
                newPrice.toPlainString(),
                request.isApplyToUnpaidOrders()
                        ? " (đã đồng bộ " + syncedUnpaid + " đơn chưa thanh toán)"
                        : " (áp dụng cho đơn tạo mới)");
        auditLogService.log(actor, null, AuditAction.UPDATE_COURSE_PRICE, ipAddress, userAgent, detail);
        return syncedUnpaid;
    }

    private BigDecimal parsePriceOrDefault(String raw) {
        if (raw == null || raw.isBlank()) {
            return AppConstants.DEFAULT_COURSE_PRICE_VND;
        }
        try {
            BigDecimal parsed = new BigDecimal(raw.trim());
            return parsed.compareTo(BigDecimal.ZERO) > 0 ? parsed : AppConstants.DEFAULT_COURSE_PRICE_VND;
        } catch (NumberFormatException ex) {
            return AppConstants.DEFAULT_COURSE_PRICE_VND;
        }
    }
}
