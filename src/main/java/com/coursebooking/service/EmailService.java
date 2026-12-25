package com.coursebooking.service;

import com.coursebooking.config.AppProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Dịch vụ gửi Email thông báo (OTP 6 số khôi phục mật khẩu).
 * Hỗ trợ cờ app.mail.enabled để chạy mượt ở môi trường test trước khi gửi SMTP thật.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final String SENDER_NAME = "CourseBook";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final AppProperties appProperties;
    private final String mailUsername;

    public EmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            AppProperties appProperties,
            @Value("${spring.mail.username:noreply@coursebooking.local}") String mailUsername) {
        this.mailSenderProvider = mailSenderProvider;
        this.appProperties = appProperties;
        this.mailUsername = mailUsername;
    }

    /**
     * Gửi mã OTP 6 số có thời hạn về email đã đăng ký với tên người gửi hiển thị là CourseBook.
     */
    public void sendPasswordResetOtp(String toEmail, String fullName, String otpCode, int expirationMinutes) {
        if (!appProperties.getMail().isEnabled()) {
            log.info("Chế độ app.mail.enabled=false: Đã tạo mã OTP khôi phục mật khẩu cho email [{}] (hiệu lực {} phút).",
                    toEmail, expirationMinutes);
            return;
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            log.warn("Không tìm thấy JavaMailSender bean dù app.mail.enabled=true.");
            return;
        }

        String configuredFrom = appProperties.getMail().getFrom();
        String fromEmail = (configuredFrom != null && !configuredFrom.isBlank()) ? configuredFrom.trim() : mailUsername;

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, StandardCharsets.UTF_8.name());
            helper.setFrom(fromEmail, SENDER_NAME);
            helper.setTo(toEmail);
            helper.setSubject("[CourseBook] Mã OTP đặt lại mật khẩu của bạn");
            helper.setText(
                    "Xin chào " + fullName + ",\n\n"
                            + "Mã OTP đặt lại mật khẩu của bạn là: " + otpCode + "\n"
                            + "Mã có hiệu lực trong " + expirationMinutes + " phút và chỉ sử dụng một lần.\n\n"
                            + "Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email này.\n"
                            + "Trân trọng,\nCourseBook Team",
                    false
            );
            mailSender.send(mimeMessage);
            log.info("Đã gửi email OTP đặt lại mật khẩu tới [{}].", toEmail);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            throw new MailPreparationException("Không thể tạo nội dung email OTP khôi phục mật khẩu.", ex);
        }
    }
}
