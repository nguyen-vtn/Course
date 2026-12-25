package com.coursebooking.config;

import com.coursebooking.dto.NotificationSummaryDto;
import com.coursebooking.entity.SystemSetting;
import com.coursebooking.entity.User;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.NotificationService;
import com.coursebooking.service.SystemSettingService;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Đưa thông tin người dùng hiện tại, URI, số dư ví, giá mặc định (cho Modal) và thông báo chuông vào toàn bộ template Thymeleaf.
 */
@ControllerAdvice
public class GlobalModelAttributes {

    private final NotificationService notificationService;
    private final SystemSettingService systemSettingService;
    private final UserRepository userRepository;

    public GlobalModelAttributes(
            NotificationService notificationService,
            SystemSettingService systemSettingService,
            UserRepository userRepository) {
        this.notificationService = notificationService;
        this.systemSettingService = systemSettingService;
        this.userRepository = userRepository;
    }

    @ModelAttribute("currentUser")
    public CustomUserDetails currentUser(@AuthenticationPrincipal CustomUserDetails userDetails) {
        return userDetails;
    }

    @ModelAttribute("currentUri")
    public String currentUri(HttpServletRequest request) {
        return request.getRequestURI();
    }

    @ModelAttribute("notificationSummary")
    public NotificationSummaryDto notificationSummary(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return new NotificationSummaryDto(0, List.of(), "/dashboard");
        }
        return notificationService.getNotifications(userDetails);
    }

    @ModelAttribute("currentUserBalance")
    public BigDecimal currentUserBalance(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return null;
        }
        return userRepository.findById(userDetails.getId())
                .map(User::getBalance)
                .orElse(BigDecimal.ZERO);
    }

    @ModelAttribute("globalDefaultCoursePrice")
    public BigDecimal globalDefaultCoursePrice(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null || !userDetails.isStaff()) {
            return null;
        }
        return systemSettingService.getDefaultCoursePrice();
    }

    @ModelAttribute("globalPriceSettingMeta")
    public SystemSetting globalPriceSettingMeta(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null || !userDetails.isStaff()) {
            return null;
        }
        return systemSettingService.getDefaultCoursePriceSetting().orElse(null);
    }
}
