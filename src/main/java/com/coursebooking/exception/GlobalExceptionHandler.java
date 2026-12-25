package com.coursebooking.exception;

import com.coursebooking.controller.RequestInfoHelper;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Bộ xử lý ngoại lệ tập trung cho toàn bộ Controller:
 * - Tách riêng phản hồi HTML (trang lỗi thân thiện) và JSON (cho lời gọi AJAX).
 * - Tuyệt đối không trả stack trace hoặc chi tiết nội bộ hệ thống ra giao diện người dùng.
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final NotificationService notificationService;

    public GlobalExceptionHandler(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public Object handleNotFound(ResourceNotFoundException ex, HttpServletRequest request,
                                 HttpServletResponse response, Model model) {
        return buildErrorResponse(HttpStatus.NOT_FOUND, "Không tìm thấy dữ liệu", ex.getMessage(),
                request, response, model);
    }

    @ExceptionHandler({AccessDeniedBusinessException.class, AccessDeniedException.class})
    public Object handleForbidden(Exception ex, HttpServletRequest request,
                                  HttpServletResponse response, Model model) {
        String message = ex instanceof AccessDeniedBusinessException
                ? ex.getMessage()
                : "Bạn không có quyền truy cập tài nguyên này.";
        return buildErrorResponse(HttpStatus.FORBIDDEN, "Truy cập bị từ chối", message,
                request, response, model);
    }

    @ExceptionHandler(BusinessException.class)
    public Object handleBusiness(BusinessException ex, HttpServletRequest request,
                                 HttpServletResponse response, Model model) {
        return buildErrorResponse(HttpStatus.BAD_REQUEST, "Yêu cầu không hợp lệ", ex.getMessage(),
                request, response, model);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public Object handleRateLimit(RateLimitExceededException ex, HttpServletRequest request,
                                  HttpServletResponse response, Model model) {
        return buildErrorResponse(HttpStatus.TOO_MANY_REQUESTS, "Thao tác quá nhanh", ex.getMessage(),
                request, response, model);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Object handleMaxUploadSize(MaxUploadSizeExceededException ex, HttpServletRequest request,
                                      HttpServletResponse response, Model model) {
        return buildErrorResponse(HttpStatus.BAD_REQUEST, "Tệp tải lên quá lớn",
                "Ảnh đại diện vượt quá dung lượng tối đa 2MB. Vui lòng chọn ảnh nhỏ hơn.",
                request, response, model);
    }

    @ExceptionHandler(Exception.class)
    public Object handleUnexpected(Exception ex, HttpServletRequest request,
                                   HttpServletResponse response, Model model) {
        // Ghi log chi tiết phía server để debug, nhưng chỉ trả thông báo chung cho client
        log.error("Lỗi hệ thống tại URI [{}]: {}", request.getRequestURI(), ex.getMessage(), ex);
        return buildErrorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Đã xảy ra sự cố hệ thống",
                "Hệ thống đang gặp gián đoạn tạm thời. Vui lòng thử lại sau.",
                request, response, model);
    }

    private Object buildErrorResponse(HttpStatus status, String title, String message,
                                      HttpServletRequest request, HttpServletResponse response, Model model) {
        if (response.isCommitted()) {
            return null;
        }
        if (RequestInfoHelper.isJsonRequest(request)) {
            return ResponseEntity.status(status).body(Map.of(
                    "status", status.value(),
                    "error", title,
                    "message", message
            ));
        }
        response.setStatus(status.value());
        model.addAttribute("statusCode", status.value());
        model.addAttribute("errorTitle", title);
        model.addAttribute("errorMessage", message);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails userDetails) {
            model.addAttribute("currentUser", userDetails);
            model.addAttribute("notificationSummary", notificationService.getNotifications(userDetails));
        }
        return "error/error";
    }
}
