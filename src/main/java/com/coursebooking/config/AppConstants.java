package com.coursebooking.config;

import java.math.BigDecimal;
import java.time.ZoneId;

/**
 * Tập trung toàn bộ hằng số, biểu thức chính quy (Regex) và giới hạn nghiệp vụ dùng chung.
 * Giúp tránh hardcode rải rác và dễ dàng thay đổi quy tắc khi mở rộng luồng xử lý.
 */
public final class AppConstants {

    private AppConstants() {
        // Ngăn khởi tạo class tiện ích
    }

    // Định dạng email hợp lệ khi đăng ký tài khoản hệ thống
    public static final String USER_EMAIL_REGEX = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$";

    // Định dạng email khóa học bắt buộc thuộc @gmail.com hoặc @fpt.edu.vn cho phương thức COURSE_ACCOUNT
    public static final String COURSE_EMAIL_REGEX = "(?i)^[A-Za-z0-9._%+-]+@(gmail\\.com|fpt\\.edu\\.vn)$";

    // Định dạng email bắt buộc @gmail.com cho phương thức GOOGLE_ACCOUNT
    public static final String GMAIL_ONLY_REGEX = "(?i)^[A-Za-z0-9._%+-]+@gmail\\.com$";

    // Định dạng số điện thoại Zalo Việt Nam gồm đúng 10 chữ số, bắt đầu bằng 03, 05, 07, 08, 09
    public static final String VN_PHONE_REGEX = "^(0[35789])[0-9]{8}$";

    // Định dạng đường dẫn Facebook hợp lệ (chỉ chấp nhận http/https tới facebook.com hoặc fb.com)
    public static final String FACEBOOK_URL_REGEX = "^https?://(www\\.|m\\.)?(facebook\\.com|fb\\.com)/[A-Za-z0-9._/?=&%-]+$";

    // Mật khẩu mạnh: tối thiểu 8 ký tự, tối đa 72 byte UTF-8 (giới hạn BCrypt, tránh CVE-2025-22228)
    public static final int MAX_PASSWORD_UTF8_BYTES = 72;
    public static final String STRONG_PASSWORD_REGEX = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9\\s]).{8,72}$";

    // Múi giờ chuẩn của ứng dụng để đồng nhất cửa sổ trượt 48 giờ và lịch sử đơn
    public static final ZoneId APP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    // Mã đơn hàng & OTP
    public static final String ORDER_CODE_PREFIX = "CB";
    public static final int OTP_LENGTH = 6;

    // Giới hạn độ dài dữ liệu đầu vào
    public static final int MAX_COURSE_NAME_LENGTH = 200;
    public static final int MAX_NOTE_LENGTH = 1000;
    public static final int MAX_PAGE_SIZE = 50;

    // Giới hạn & đường dẫn upload ảnh đại diện
    public static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;
    public static final String AVATAR_URL_PREFIX = "/uploads/avatars/";

    // Cấu hình giá mặc định môn Coursera trong bảng system_settings
    public static final String SETTING_DEFAULT_COURSE_PRICE = "default_course_price";
    public static final BigDecimal DEFAULT_COURSE_PRICE_VND = new BigDecimal("40000");
}
