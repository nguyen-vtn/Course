# CourseBook — Hệ Thống Đặt Lịch Làm Thuê Khóa Học

Ứng dụng web quản lý đặt lịch và tiến độ thực hiện khóa học theo mô hình Layered MVC (**Controller → Service → Repository + DTO**), xây dựng bằng **Java 17, Spring Boot 4.2.1, Spring Security 7, Spring Data JPA, Microsoft SQL Server và Thymeleaf**.

---

## 1. Giới thiệu & Tính năng chính

- **Đặt lịch khóa học & mã hóa thông tin:** Hỗ trợ 2 phương thức (`COURSE_ACCOUNT` và `GOOGLE_ACCOUNT` kèm Zalo/Facebook liên hệ lấy mã 2FA). Mật khẩu khóa học của khách được mã hóa **AES-256-GCM** (IV ngẫu nhiên 12 bytes, tag 128-bit) trước khi lưu DB; mỗi lần giải mã đều ghi nhật ký kiểm toán.
- **Ví điện tử & sổ cái giao dịch:** Thanh toán đơn bằng số dư ví nội bộ, nạp ví tự động qua mã `NAP...`, hoàn tiền 100% về ví khi hủy đơn `PENDING` đã thanh toán, lưu sổ cái biến động bất biến (`wallet_transactions`) và Admin điều chỉnh số dư thủ công có khóa dòng chống race condition.
- **Thanh toán VietQR & Webhook SePay:** Tự sinh VietQR Quick Link (`img.vietqr.io`) với tiền tố `SEVQR`, nhận webhook `POST /api/webhooks/vietqr` xác thực `Authorization: Apikey` hoặc `HMAC-SHA256`, lọc giao dịch tiền vào (`transferType == "in"`), chống xử lý trùng theo `sepay_tx_id` (`payment_transactions`), tự động gắn cờ `AMOUNT_MISMATCH` / `PENDING_REFUND` khi sai số tiền và polling trạng thái trên giao diện.
- **Xác thực & Google OAuth2:** Đăng nhập/đăng ký truyền thống (BCrypt cost 12, chặn mật khẩu > 72 byte UTF-8), hỗ trợ **Tiếp tục với Google** qua Spring Security OAuth2/OIDC (bắt buộc `email_verified = true`, tạo tài khoản mặc định `USER`), và luồng quên mật khẩu **OTP 6 số 2 bước** (`/forgot-password` → `/verify-otp` đếm ngược theo DB → `/reset-password`).
- **Phân quyền 3 vai trò (`USER` / `MANAGER` / `ADMIN`):**
  - `USER`: đặt lịch, theo dõi tiến độ/lọc tab động, hủy đơn `PENDING`, thanh toán ví/VietQR, nạp ví, quản lý hồ sơ & upload avatar (`jpg`/`png`/`webp` ≤ 2MB kèm kiểm tra magic bytes).
  - `MANAGER`: xử lý đơn được phân công/đơn mở, cập nhật tiến độ & deadline, giải mã mật khẩu có ghi vết, cấu hình giá mặc định môn học (không được tự xử lý đơn do chính mình đặt).
  - `ADMIN`: duy nhất 1 tài khoản trong hệ thống; quản lý người dùng (tạo/đổi quyền `USER ↔ MANAGER`/khóa tài khoản & hủy session cũ ngay lập tức), điều chỉnh số dư ví, giám sát toàn bộ đơn & giao dịch, và xem/xuất **Audit Log**.
- **Nhật ký kiểm toán (Audit Log) & Xuất CSV:** Ghi vết mọi thao tác nhạy cảm (xem mật khẩu khóa học, cập nhật đơn, xác nhận thanh toán, đổi giá, điều chỉnh ví, đổi quyền/khóa tài khoản) kèm IP/User-Agent; hỗ trợ lọc đa tiêu chí và xuất CSV chuẩn UTF-8 (có BOM, chống CSV Formula Injection).
- **Dashboard & Giao diện:** Phân trang phía server (`Pageable`), bộ lọc khoảng ngày cho tab lịch sử, biểu đồ 7 ngày (Chart.js), thông báo chuông đồng bộ DB theo vai trò, hỗ trợ Light/Dark Mode.

---

## 2. Công nghệ sử dụng

*(Đối chiếu trực tiếp từ `pom.xml` và dependency thực tế khi build)*

| Thành phần | Công nghệ / Phiên bản |
|---|---|
| Ngôn ngữ & Build | Java `17`, Maven |
| Framework | Spring Boot `4.2.1` (Web MVC, Validation, Mail, Data JPA, Jackson `3.1.9`) |
| Bảo mật & Xác thực | Spring Security `7.2.1`, Spring Security OAuth2 Client (`7.2.1`) |
| Embedded Server | Apache Tomcat `11.0.30` |
| ORM & Database | Hibernate `7.4.18.Final`, Microsoft SQL Server (`mssql-jdbc 13.6.3.jre11`) |
| Giao diện | Thymeleaf `3.1.7.RELEASE` (`thymeleaf-extras-springsecurity6 3.1.7.RELEASE`), Bootstrap 5, Bootstrap Icons, Chart.js |
| Kiểm thử | Spring Boot Starter Test / WebMVC Test / Security Test, H2 (`test` scope) |

---

## 3. Hướng dẫn chạy local

### Bước 1: Khởi tạo cơ sở dữ liệu SQL Server
1. Mở **SQL Server Management Studio (SSMS)** và kết nối tới SQL Server local của bạn.
2. Mở file script duy nhất `database/course_booking_db.sql` và nhấn **Execute (F5)** để tạo cơ sở dữ liệu `CourseBookingDB` cùng đầy đủ **9 bảng** (`users`, `password_reset_otps`, `course_orders`, `order_status_history`, `audit_logs`, `system_settings`, `wallet_transactions`, `wallet_topup_requests`, `payment_transactions`), các ràng buộc `CHECK`/`UNIQUE` và dữ liệu cấu hình giá mặc định (`40000` VNĐ).
   - **Lưu ý:** Script bật `spring.jpa.hibernate.ddl-auto=validate` để Hibernate chỉ kiểm tra khớp schema, không tự ý sửa/xóa bảng. Script cũng có mục seed tài khoản `ADMIN` mặc định — hãy đổi mật khẩu ngay sau khi khởi tạo nếu dùng ngoài môi trường thử nghiệm.

### Bước 2: Thiết lập biến môi trường
Tất cả thông tin nhạy cảm đã được tách khỏi `src/main/resources/application.properties`. Khi chạy trên IntelliJ IDEA (`Run → Edit Configurations... → Environment variables`) hoặc terminal, khai báo các biến sau:

| Biến môi trường | Bắt buộc | Mô tả / Giá trị mẫu |
|---|---|---|
| `DB_USERNAME` | Tùy chọn | Tên đăng nhập SQL Server (mặc định `sa`) |
| `DB_PASSWORD` | Có | Mật khẩu SQL Server |
| `MAIL_USERNAME` | Khi bật SMTP | Email gửi OTP qua SMTP (ví dụ Gmail) |
| `MAIL_PASSWORD` | Khi bật SMTP | App Password của tài khoản SMTP |
| `MAIL_FROM` | Tùy chọn | Địa chỉ người gửi hiển thị (mặc định lấy theo `MAIL_USERNAME`) |
| `APP_AES_KEY` | Có | Khóa bí mật **AES-256-GCM** dạng Base64 giải mã ra đúng **32 bytes** (app fail-fast nếu thiếu/sai) |
| `VIETQR_WEBHOOK_SECRET` | Khi nhận webhook | API Key / secret khớp với cấu hình trên SePay (fail-closed nếu rỗng) |
| `VIETQR_ACCOUNT_NO` | Khi dùng VietQR | Số tài khoản ngân hàng nhận chuyển khoản VietQR (mặc định để trống) |
| `VIETQR_ACCOUNT_NAME` | Khi dùng VietQR | Tên chủ tài khoản nhận tiền viết hoa không dấu (mặc định để trống) |
| `VIETQR_BANK_BIN` / `VIETQR_TEMPLATE` | Tùy chọn | Ghi đè mã BIN ngân hàng (mặc định `970415`) và mẫu ảnh QR (mặc định `compact2`) |
| `GOOGLE_CLIENT_ID` | Khi bật Google OAuth2 | Client ID từ Google Cloud Console (bỏ trống sẽ dùng placeholder `not-configured` và tạm khóa nút Google) |
| `GOOGLE_CLIENT_SECRET` | Khi bật Google OAuth2 | Client Secret từ Google Cloud Console |
| `SPRING_OUTPUT_ANSI_ENABLED` | Tùy chọn | Bật/tắt màu log console (ví dụ `ALWAYS` hoặc `DETECT`) |

Lệnh PowerShell sinh `APP_AES_KEY` mới (đúng 32 bytes Base64):
```powershell
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

### Bước 3: Tích hợp webhook SePay & Google OAuth2 khi chạy local
- **Webhook SePay:** Mở tunnel bằng `ngrok http 8080`, sau đó cấu hình URL webhook trên SePay trỏ tới `<ngrok-url>/api/webhooks/vietqr` kèm xác thực API Key khớp `VIETQR_WEBHOOK_SECRET`.
- **Google OAuth2:** Tạo OAuth Client ID (loại *Web application*) trên Google Cloud Console và thêm đúng **Authorized redirect URI**:
  ```text
  http://localhost:8080/login/oauth2/code/google
  ```

### Bước 4: Chạy ứng dụng & Kiểm thử tự động
- **Chạy ứng dụng:** Chạy class `com.coursebooking.CourseBookingApplication` từ IntelliJ IDEA (hoặc `mvn spring-boot:run`), sau đó truy cập `http://localhost:8080`.
- **Chạy toàn bộ Unit & Integration Test** (dùng H2 in-memory cô lập với profile `test`, không chạm SQL Server thật):
  ```powershell
  mvn clean test
  ```

---

## 4. Ghi chú bảo mật & Lộ trình bảo trì

- **Chốt bảo mật đã áp dụng:**
  - Tách secret mặc định ra biến môi trường; `.gitignore` đã chặn `LOCAL_SETUP.md`, `.env*`, `application-local/dev.properties`, `*.key`, `*.pem`, `*.p12`, `*.jks`, `*.bak`, `uploads/`, `target/`.
  - CSRF bật toàn cục (chỉ miễn `/api/webhooks/vietqr`), cookie phiên `HttpOnly` + `SameSite=Lax`, security headers (`X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, CSP `default-src 'self'`).
  - Rate limit theo IP và cặp `(IP, email)` cho `POST /login` cùng các endpoint `/register`, `/forgot-password`, `/verify-otp`; không tin trực tiếp header `X-Forwarded-For` chưa qua proxy tin cậy.
  - Khóa `PESSIMISTIC_WRITE` chống race condition trên ví/đơn/OTP; khóa sửa giá đơn đã `PAID`; allowlist chuyển trạng thái đơn (`OrderStatus.canTransitionTo`); cấm `MANAGER` tự xử lý đơn của chính mình; tự hủy session cũ khi Admin khóa tài khoản hoặc đổi/đặt lại mật khẩu.
- **Checklist trước khi deploy HTTPS (Production):**
  - Bật `server.servlet.session.cookie.secure=true` (qua biến môi trường `SESSION_COOKIE_SECURE` khi cấu hình tương ứng) để cookie phiên chỉ gửi qua HTTPS và kích hoạt HSTS.
  - Đặt `FORWARD_HEADERS_STRATEGY=web-server` **chỉ khi** đứng sau reverse proxy tin cậy (không cho phép traffic đi thẳng bỏ qua proxy). *(Ánh xạ tới `server.request.header.forwarded.strategy`, enum `ForwardedHeaderStrategy.WEB_SERVER`; Spring Boot relaxed binding chấp nhận cả `web-server` và `web_server`, không dùng giá trị `native` cũ.)*
  - Bỏ `trustServerCertificate=true` khỏi `spring.datasource.url` và dùng chứng chỉ TLS hợp lệ trên SQL Server.
  - Xoay vòng định kỳ `APP_AES_KEY`, `MAIL_PASSWORD`, `VIETQR_WEBHOOK_SECRET` và chỉ cấp quyền DB tối thiểu thay vì `sa`.
- **Lộ trình bảo trì:**
  - Theo dõi và cập nhật các bản vá patch định kỳ trên nhánh `Spring Boot 4.2.x` để duy trì vá bảo mật cho Tomcat, `mssql-jdbc` và các thư viện transitive.
  - Chuyển `RateLimiterService` (hiện in-memory single-instance) sang Redis/Bucket4j nếu mở rộng chạy nhiều instance.

---

## 5. Giới hạn đã biết (Known Limitations)

- **Rate limiting lưu trong bộ nhớ (`RateLimiterService`):** dùng `ConcurrentHashMap` in-memory (trần `10,000` key) — phù hợp 1 instance; bộ đếm mất khi khởi động lại và không đồng bộ giữa nhiều node (cần Redis/Bucket4j khi scale ngang).
- **Quản lý schema DB thủ công (`database/course_booking_db.sql`):** chưa tích hợp Flyway/Liquibase; mọi thay đổi bảng/ràng buộc chạy tay trên SSMS và được Hibernate kiểm tra bằng `ddl-auto=validate`.
- **Chưa có tác vụ dọn nền (`@Scheduled`):** `wallet_topup_requests` và đơn VietQR `UNPAID` bỏ dở hiện chỉ kiểm tra hết hạn theo kiểu lazy khi polling hoặc nhận webhook; mật khẩu khóa học mã hóa chưa tự xóa định kỳ sau khi đóng đơn.
- **Lưu ảnh đại diện trên đĩa cục bộ (`uploads/avatars/`):** không tự đồng bộ khi chạy nhiều server (cần chuyển sang Object Storage như S3/R2 khi mở rộng).
- **Khác biệt H2 test vs SQL Server thật:** bộ test tự động chạy trên H2 (`create-drop`) nên không kiểm chứng trực tiếp filtered unique index (`UX_payment_tx_sepay_tx_id`, `UX_wallet_tx_reference_code`) và các ràng buộc `CHECK` T-SQL; cần kiểm tra lại trên SQL Server thật mỗi khi đổi schema.
