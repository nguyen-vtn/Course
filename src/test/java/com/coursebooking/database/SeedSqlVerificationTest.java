package com.coursebooking.database;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm tra file script SQL duy nhất database/course_booking_db.sql:
 * - Đầy đủ 9 bảng và thiết lập SET ANSI_NULLS / SET QUOTED_IDENTIFIER cho SSMS & sqlcmd.
 * - Idempotent: không còn câu lệnh DELETE FROM hay ghi đè mật khẩu admin khi chạy lại.
 * - Không còn dữ liệu mẫu cũ (admin@gmail.com, manager@gmail.com, user@gmail.com, đơn demo).
 * - Chỉ seed tài khoản ADMIN mặc định admin@coursebook.local với mật khẩu BCrypt(12) khớp "Admin@123456".
 * - Seed giá mặc định môn Coursera = 40000.
 */
class SeedSqlVerificationTest {

    @Test
    void sqlScriptIsCleanWithSingleAdminAndDefaultPrice40000() throws Exception {
        assertThat(Files.exists(Path.of("database/migration_add_profile_fields.sql"))).isFalse();

        String sql = Files.readString(Path.of("database/course_booking_db.sql"), StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "CREATE TABLE dbo.users",
                "CREATE TABLE dbo.password_reset_otps",
                "CREATE TABLE dbo.course_orders",
                "CREATE TABLE dbo.order_status_history",
                "CREATE TABLE dbo.audit_logs",
                "CREATE TABLE dbo.system_settings",
                "avatar_path",
                "phone",
                "price_amount",
                "payment_status",
                "paid_at",
                "CONFIRM_PAYMENT",
                "UPDATE_COURSE_PRICE",
                "SET ANSI_NULLS ON;",
                "SET QUOTED_IDENTIFIER ON;",
                "CREATE TABLE dbo.wallet_transactions",
                "CREATE TABLE dbo.wallet_topup_requests",
                "CREATE TABLE dbo.payment_transactions",
                "IF NOT EXISTS (SELECT 1 FROM dbo.users WHERE email = N'admin@coursebook.local')",
                "IF NOT EXISTS (SELECT 1 FROM dbo.system_settings WHERE setting_key = N'default_course_price')",
                "WITH CHECK ADD CONSTRAINT CK_orders_method_fields",
                "admin@coursebook.local",
                "default_course_price",
                "N'40000'"
        );

        // Đảm bảo không còn dữ liệu mẫu cũ, DELETE vô điều kiện, WITH NOCHECK hay ghi đè mật khẩu admin
        assertThat(sql).doesNotContain(
                "admin@gmail.com",
                "manager@gmail.com",
                "user@gmail.com",
                "CB-20261217-DEMO",
                "DELETE FROM dbo.",
                "WITH NOCHECK",
                "UPDATE dbo.users"
        );

        // Kiểm tra BCrypt(12) hash trong SQL khớp chính xác với mật khẩu "Admin@123456"
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
        Matcher hashMatcher = Pattern.compile("N'(\\$2a\\$12\\$[^']+)'").matcher(sql);
        List<String> hashes = new ArrayList<>();
        while (hashMatcher.find()) {
            hashes.add(hashMatcher.group(1));
        }

        assertThat(hashes).hasSize(1);
        for (String hash : hashes) {
            assertThat(encoder.matches("Admin@123456", hash)).isTrue();
        }
    }
}
