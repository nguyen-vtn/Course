-- =============================================================================
-- SCRIPT KHỞI TẠO CƠ SỞ DỮ LIỆU: COURSE SERVICE BOOKING SYSTEM
-- Hệ quản trị: Microsoft SQL Server (T-SQL)
-- Hướng dẫn: Mở file này bằng SQL Server Management Studio (SSMS) và nhấn Execute (F5).
-- =============================================================================

IF DB_ID(N'CourseBookingDB') IS NULL
BEGIN
    CREATE DATABASE CourseBookingDB;
END
GO

USE CourseBookingDB;
GO

-- =============================================================================
-- 1. BẢNG USERS: Lưu tài khoản Khách hàng (USER), Quản lý (MANAGER) và Quản trị (ADMIN)
-- =============================================================================
IF OBJECT_ID(N'dbo.users', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.users (
        id            BIGINT IDENTITY(1,1) NOT NULL,
        full_name     NVARCHAR(120)        NOT NULL,
        email         NVARCHAR(150)        NOT NULL,
        password_hash NVARCHAR(255)        NOT NULL,
        role          NVARCHAR(20)         NOT NULL,
        avatar_path   NVARCHAR(255)        NULL,
        phone         NVARCHAR(20)         NULL,
        balance                     DECIMAL(18,2)  NOT NULL CONSTRAINT DF_users_balance DEFAULT (0),
        notifications_last_seen_at  DATETIME2      NULL,
        dashboard_tab_seen_json     NVARCHAR(500)  NULL,
        is_active                   BIT            NOT NULL CONSTRAINT DF_users_is_active DEFAULT (1),
        created_at    DATETIME2            NOT NULL CONSTRAINT DF_users_created_at DEFAULT (SYSDATETIME()),
        updated_at    DATETIME2            NOT NULL CONSTRAINT DF_users_updated_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_users PRIMARY KEY CLUSTERED (id),
        CONSTRAINT UQ_users_email UNIQUE (email),
        CONSTRAINT CK_users_role CHECK (role IN (N'USER', N'MANAGER', N'ADMIN')),
        CONSTRAINT CK_users_balance CHECK (balance >= 0)
    );

    CREATE NONCLUSTERED INDEX IX_users_role_active
        ON dbo.users (role, is_active)
        INCLUDE (full_name, email);
END
GO

-- Bổ sung an toàn cột hồ sơ cá nhân nếu bảng dbo.users đã tồn tại trước đó
IF COL_LENGTH(N'dbo.users', N'avatar_path') IS NULL
BEGIN
    ALTER TABLE dbo.users ADD avatar_path NVARCHAR(255) NULL;
END
IF COL_LENGTH(N'dbo.users', N'phone') IS NULL
BEGIN
    ALTER TABLE dbo.users ADD phone NVARCHAR(20) NULL;
END
IF COL_LENGTH(N'dbo.users', N'balance') IS NULL
BEGIN
    ALTER TABLE dbo.users ADD balance DECIMAL(18,2) NOT NULL CONSTRAINT DF_users_balance DEFAULT (0);
END
IF OBJECT_ID(N'dbo.CK_users_balance', N'C') IS NULL
BEGIN
    ALTER TABLE dbo.users ADD CONSTRAINT CK_users_balance CHECK (balance >= 0);
END
IF COL_LENGTH(N'dbo.users', N'notifications_last_seen_at') IS NULL
BEGIN
    ALTER TABLE dbo.users ADD notifications_last_seen_at DATETIME2 NULL;
END
IF COL_LENGTH(N'dbo.users', N'dashboard_tab_seen_json') IS NULL
BEGIN
    ALTER TABLE dbo.users ADD dashboard_tab_seen_json NVARCHAR(500) NULL;
END
GO

-- =============================================================================
-- 2. BẢNG PASSWORD_RESET_OTPS: Lưu mã OTP 6 số (dạng hash BCrypt) có thời hạn
-- =============================================================================
IF OBJECT_ID(N'dbo.password_reset_otps', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.password_reset_otps (
        id            BIGINT IDENTITY(1,1) NOT NULL,
        user_id       BIGINT               NOT NULL,
        otp_code      NVARCHAR(255)        NOT NULL,
        attempt_count INT                  NOT NULL CONSTRAINT DF_otp_attempt_count DEFAULT (0),
        expires_at    DATETIME2            NOT NULL,
        is_used       BIT                  NOT NULL CONSTRAINT DF_otp_is_used DEFAULT (0),
        created_at    DATETIME2            NOT NULL CONSTRAINT DF_otp_created_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_password_reset_otps PRIMARY KEY CLUSTERED (id),
        CONSTRAINT FK_otp_user FOREIGN KEY (user_id) REFERENCES dbo.users(id),
        CONSTRAINT CK_otp_attempt_count CHECK (attempt_count >= 0)
    );

    CREATE NONCLUSTERED INDEX IX_otp_user_used_created
        ON dbo.password_reset_otps (user_id, is_used, created_at DESC);
END
GO

-- =============================================================================
-- 3. BẢNG COURSE_ORDERS: Lưu đơn đặt lịch làm thuê khóa học
--    - COURSE_ACCOUNT: lưu email khóa học & mật khẩu mã hóa AES-256-GCM
--    - GOOGLE_ACCOUNT: lưu Zalo hoặc Link Facebook để liên hệ lấy mã xác nhận
-- =============================================================================
IF OBJECT_ID(N'dbo.course_orders', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.course_orders (
        id                        BIGINT IDENTITY(1,1) NOT NULL,
        order_code                NVARCHAR(30)         NOT NULL,
        user_id                   BIGINT               NOT NULL,
        assigned_manager_id       BIGINT               NULL,
        course_name               NVARCHAR(200)        NOT NULL,
        login_method              NVARCHAR(30)         NOT NULL,
        course_email              NVARCHAR(150)        NULL,
        course_password_encrypted NVARCHAR(500)        NULL,
        contact_zalo              NVARCHAR(20)         NULL,
        contact_fb_link           NVARCHAR(300)        NULL,
        status                    NVARCHAR(30)         NOT NULL CONSTRAINT DF_orders_status DEFAULT (N'PENDING'),
        customer_note             NVARCHAR(1000)       NULL,
        manager_note              NVARCHAR(1000)       NULL,
        expected_deadline         DATE                 NULL,
        price_amount              DECIMAL(12,2)        NULL,
        payment_status            NVARCHAR(20)         NOT NULL CONSTRAINT DF_orders_payment_status DEFAULT (N'UNPAID'),
        payment_method            NVARCHAR(20)         NULL,
        transfer_code             NVARCHAR(30)         NULL,
        paid_at                   DATETIME2            NULL,
        created_at                DATETIME2            NOT NULL CONSTRAINT DF_orders_created_at DEFAULT (SYSDATETIME()),
        updated_at                DATETIME2            NOT NULL CONSTRAINT DF_orders_updated_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_course_orders PRIMARY KEY CLUSTERED (id),
        CONSTRAINT UQ_course_orders_order_code UNIQUE (order_code),
        CONSTRAINT FK_orders_user FOREIGN KEY (user_id) REFERENCES dbo.users(id),
        CONSTRAINT FK_orders_assigned_manager FOREIGN KEY (assigned_manager_id) REFERENCES dbo.users(id),
        CONSTRAINT CK_orders_login_method CHECK (login_method IN (N'COURSE_ACCOUNT', N'GOOGLE_ACCOUNT')),
        CONSTRAINT CK_orders_status CHECK (status IN (N'PENDING', N'NEED_OTP', N'IN_PROGRESS', N'COMPLETED', N'CANCELLED')),
        CONSTRAINT CK_orders_payment_status CHECK (payment_status IN (N'UNPAID', N'PAID', N'AMOUNT_MISMATCH')),
        CONSTRAINT CK_orders_payment_method CHECK (payment_method IS NULL OR payment_method IN (N'WALLET', N'VIETQR')),
        CONSTRAINT CK_orders_price_amount CHECK (price_amount IS NULL OR price_amount >= 0),
        -- Cả 2 phương thức đều bắt buộc email + mật khẩu mã hóa; riêng GOOGLE_ACCOUNT cần thêm >= 1 kênh liên hệ 2FA
        CONSTRAINT CK_orders_method_fields CHECK (
            course_email IS NOT NULL AND course_password_encrypted IS NOT NULL
            AND (
                login_method = N'COURSE_ACCOUNT'
                OR (login_method = N'GOOGLE_ACCOUNT' AND (contact_zalo IS NOT NULL OR contact_fb_link IS NOT NULL))
            )
        )
    );

    CREATE NONCLUSTERED INDEX IX_orders_user_status_created
        ON dbo.course_orders (user_id, status, created_at DESC);

    CREATE NONCLUSTERED INDEX IX_orders_status_created
        ON dbo.course_orders (status, created_at DESC)
        INCLUDE (order_code, course_name, expected_deadline);

    CREATE NONCLUSTERED INDEX IX_orders_assigned_manager
        ON dbo.course_orders (assigned_manager_id, status);
END
GO

-- =============================================================================
-- 4. BẢNG ORDER_STATUS_HISTORY: Lịch sử chuyển đổi trạng thái đơn hàng
-- =============================================================================
IF OBJECT_ID(N'dbo.order_status_history', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.order_status_history (
        id         BIGINT IDENTITY(1,1) NOT NULL,
        order_id   BIGINT               NOT NULL,
        old_status NVARCHAR(30)         NULL,
        new_status NVARCHAR(30)         NOT NULL,
        changed_by BIGINT               NOT NULL,
        note       NVARCHAR(500)        NULL,
        changed_at DATETIME2            NOT NULL CONSTRAINT DF_history_changed_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_order_status_history PRIMARY KEY CLUSTERED (id),
        CONSTRAINT FK_history_order FOREIGN KEY (order_id) REFERENCES dbo.course_orders(id),
        CONSTRAINT FK_history_changed_by FOREIGN KEY (changed_by) REFERENCES dbo.users(id),
        CONSTRAINT CK_history_old_status CHECK (old_status IS NULL OR old_status IN (N'PENDING', N'NEED_OTP', N'IN_PROGRESS', N'COMPLETED', N'CANCELLED')),
        CONSTRAINT CK_history_new_status CHECK (new_status IN (N'PENDING', N'NEED_OTP', N'IN_PROGRESS', N'COMPLETED', N'CANCELLED'))
    );

    CREATE NONCLUSTERED INDEX IX_history_order_changed_at
        ON dbo.order_status_history (order_id, changed_at DESC);
END
GO

-- =============================================================================
-- 5. BẢNG AUDIT_LOGS: Nhật ký kiểm toán bảo mật (xem mật khẩu, đổi quyền, xử lý đơn)
-- =============================================================================
IF OBJECT_ID(N'dbo.audit_logs', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.audit_logs (
        id         BIGINT IDENTITY(1,1) NOT NULL,
        actor_id   BIGINT               NOT NULL,
        order_id   BIGINT               NULL,
        action     NVARCHAR(50)         NOT NULL,
        ip_address NVARCHAR(64)         NULL,
        user_agent NVARCHAR(300)        NULL,
        detail     NVARCHAR(500)        NULL,
        created_at DATETIME2            NOT NULL CONSTRAINT DF_audit_created_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_audit_logs PRIMARY KEY CLUSTERED (id),
        CONSTRAINT FK_audit_actor FOREIGN KEY (actor_id) REFERENCES dbo.users(id),
        CONSTRAINT FK_audit_order FOREIGN KEY (order_id) REFERENCES dbo.course_orders(id),
        CONSTRAINT CK_audit_action CHECK (action IN (
            N'VIEW_COURSE_CREDENTIALS',
            N'UPDATE_ORDER_STATUS',
            N'ASSIGN_MANAGER',
            N'CONFIRM_PAYMENT',
            N'ADJUST_WALLET_BALANCE',
            N'UPDATE_COURSE_PRICE',
            N'CREATE_USER',
            N'UPDATE_USER_ROLE',
            N'TOGGLE_USER_STATUS'
        ))
    );

    CREATE NONCLUSTERED INDEX IX_audit_created_at
        ON dbo.audit_logs (created_at DESC);

    CREATE NONCLUSTERED INDEX IX_audit_action_created_at
        ON dbo.audit_logs (action, created_at DESC);

    CREATE NONCLUSTERED INDEX IX_audit_order_id
        ON dbo.audit_logs (order_id);
END
GO

-- =============================================================================
-- 6. BẢNG SYSTEM_SETTINGS: Cấu hình hệ thống (giá mặc định môn Coursera...)
-- =============================================================================
IF OBJECT_ID(N'dbo.system_settings', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.system_settings (
        setting_key   NVARCHAR(100) NOT NULL,
        setting_value NVARCHAR(255) NOT NULL,
        updated_by    BIGINT        NULL,
        updated_at    DATETIME2     NOT NULL CONSTRAINT DF_settings_updated_at DEFAULT (SYSUTCDATETIME()),

        CONSTRAINT PK_system_settings PRIMARY KEY CLUSTERED (setting_key),
        CONSTRAINT FK_settings_updated_by FOREIGN KEY (updated_by) REFERENCES dbo.users(id)
    );
END
GO

-- =============================================================================
-- 6b. BẢNG WALLET_TRANSACTIONS: Sổ cái biến động số dư ví (thủ công & tự động)
-- =============================================================================
IF OBJECT_ID(N'dbo.wallet_transactions', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.wallet_transactions (
        id             BIGINT IDENTITY(1,1) NOT NULL,
        user_id        BIGINT               NOT NULL,
        amount         DECIMAL(18,2)        NOT NULL,
        direction      NVARCHAR(10)         NOT NULL,
        source         NVARCHAR(30)         NOT NULL,
        balance_before DECIMAL(18,2)        NOT NULL,
        balance_after  DECIMAL(18,2)        NOT NULL,
        reference_code NVARCHAR(100)        NULL,
        order_id       BIGINT               NULL,
        note           NVARCHAR(500)        NOT NULL,
        created_by     BIGINT               NULL,
        created_at     DATETIME2            NOT NULL CONSTRAINT DF_wallet_tx_created_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_wallet_transactions PRIMARY KEY CLUSTERED (id),
        CONSTRAINT FK_wallet_tx_user FOREIGN KEY (user_id) REFERENCES dbo.users(id),
        CONSTRAINT FK_wallet_tx_order FOREIGN KEY (order_id) REFERENCES dbo.course_orders(id),
        CONSTRAINT FK_wallet_tx_created_by FOREIGN KEY (created_by) REFERENCES dbo.users(id),
        CONSTRAINT CK_wallet_tx_amount CHECK (amount > 0),
        CONSTRAINT CK_wallet_tx_direction CHECK (direction IN (N'CREDIT', N'DEBIT')),
        CONSTRAINT CK_wallet_tx_source CHECK (source IN (
            N'MANUAL_ADMIN',
            N'AUTO_VIETQR',
            N'ORDER_PAYMENT',
            N'ORDER_REFUND'
        )),
        CONSTRAINT CK_wallet_tx_balance_before CHECK (balance_before >= 0),
        CONSTRAINT CK_wallet_tx_balance_after CHECK (balance_after >= 0)
    );
END
GO

-- Filtered Unique Index cho reference_code (cho phép nhiều NULL, chặn trùng 100% khi có mã webhook)
IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = N'UX_wallet_tx_reference_code'
      AND object_id = OBJECT_ID(N'dbo.wallet_transactions')
)
BEGIN
    CREATE UNIQUE NONCLUSTERED INDEX UX_wallet_tx_reference_code
        ON dbo.wallet_transactions (reference_code)
        WHERE reference_code IS NOT NULL;
END
GO

IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = N'IX_wallet_tx_user_created'
      AND object_id = OBJECT_ID(N'dbo.wallet_transactions')
)
BEGIN
    CREATE NONCLUSTERED INDEX IX_wallet_tx_user_created
        ON dbo.wallet_transactions (user_id, created_at DESC);
END
GO

-- =============================================================================
-- 6c. BẢNG WALLET_TOPUP_REQUESTS: Yêu cầu nạp ví tự động VietQR (mã NAP + 8 ký tự)
-- =============================================================================
IF OBJECT_ID(N'dbo.wallet_topup_requests', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.wallet_topup_requests (
        id              BIGINT IDENTITY(1,1) NOT NULL,
        user_id         BIGINT               NOT NULL,
        transfer_code   NVARCHAR(30)         NOT NULL,
        status          NVARCHAR(20)         NOT NULL CONSTRAINT DF_wallet_topup_status DEFAULT (N'PENDING'),
        received_amount BIGINT               NULL,
        expires_at      DATETIME2            NOT NULL,
        completed_at    DATETIME2            NULL,
        created_at      DATETIME2            NOT NULL CONSTRAINT DF_wallet_topup_created_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_wallet_topup_requests PRIMARY KEY CLUSTERED (id),
        CONSTRAINT UQ_wallet_topup_transfer_code UNIQUE (transfer_code),
        CONSTRAINT FK_wallet_topup_user FOREIGN KEY (user_id) REFERENCES dbo.users(id),
        CONSTRAINT CK_wallet_topup_status CHECK (status IN (N'PENDING', N'COMPLETED', N'EXPIRED')),
        CONSTRAINT CK_wallet_topup_received_amount CHECK (received_amount IS NULL OR received_amount > 0)
    );
END
GO

IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = N'IX_wallet_topup_user_created'
      AND object_id = OBJECT_ID(N'dbo.wallet_topup_requests')
)
BEGIN
    CREATE NONCLUSTERED INDEX IX_wallet_topup_user_created
        ON dbo.wallet_topup_requests (user_id, created_at DESC);
END
GO

-- =============================================================================
-- 6d. BẢNG PAYMENT_TRANSACTIONS: Sổ cái bất biến cho MỌI webhook SePay tiền vào
-- =============================================================================
IF OBJECT_ID(N'dbo.payment_transactions', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.payment_transactions (
        id               BIGINT IDENTITY(1,1) NOT NULL,
        tx_code          NVARCHAR(40)         NOT NULL,
        sepay_tx_id      BIGINT               NULL,
        bank_ref_code    NVARCHAR(100)        NULL,
        transfer_code    NVARCHAR(30)         NULL,
        tx_type          NVARCHAR(30)         NOT NULL,
        user_id          BIGINT               NULL,
        order_id         BIGINT               NULL,
        topup_request_id BIGINT               NULL,
        expected_amount  BIGINT               NULL,
        received_amount  BIGINT               NOT NULL,
        status           NVARCHAR(30)         NOT NULL,
        refund_status    NVARCHAR(20)         NOT NULL CONSTRAINT DF_payment_tx_refund_status DEFAULT (N'NONE'),
        refund_note      NVARCHAR(500)        NULL,
        refunded_at      DATETIME2            NULL,
        refunded_by      BIGINT               NULL,
        raw_content      NVARCHAR(1000)       NULL,
        raw_payload      NVARCHAR(4000)       NULL,
        created_at       DATETIME2            NOT NULL CONSTRAINT DF_payment_tx_created_at DEFAULT (SYSDATETIME()),

        CONSTRAINT PK_payment_transactions PRIMARY KEY CLUSTERED (id),
        CONSTRAINT UQ_payment_tx_tx_code UNIQUE (tx_code),
        CONSTRAINT FK_payment_tx_user FOREIGN KEY (user_id) REFERENCES dbo.users(id),
        CONSTRAINT FK_payment_tx_order FOREIGN KEY (order_id) REFERENCES dbo.course_orders(id),
        CONSTRAINT FK_payment_tx_topup FOREIGN KEY (topup_request_id) REFERENCES dbo.wallet_topup_requests(id),
        CONSTRAINT FK_payment_tx_refunded_by FOREIGN KEY (refunded_by) REFERENCES dbo.users(id),
        CONSTRAINT CK_payment_tx_type CHECK (tx_type IN (N'WALLET_TOPUP', N'COURSE_BOOKING', N'UNMATCHED')),
        CONSTRAINT CK_payment_tx_expected_amount CHECK (expected_amount IS NULL OR expected_amount >= 0),
        CONSTRAINT CK_payment_tx_received_amount CHECK (received_amount > 0),
        CONSTRAINT CK_payment_tx_status CHECK (status IN (N'SUCCESS', N'AMOUNT_MISMATCH', N'EXPIRED_OR_PAID', N'UNMATCHED')),
        CONSTRAINT CK_payment_tx_refund_status CHECK (refund_status IN (N'NONE', N'PENDING_REFUND', N'REFUNDED'))
    );
END
GO

-- Filtered Unique Index cho sepay_tx_id (cho phép nhiều NULL, chặn trùng 100% khi SePay retry)
IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = N'UX_payment_tx_sepay_tx_id'
      AND object_id = OBJECT_ID(N'dbo.payment_transactions')
)
BEGIN
    CREATE UNIQUE NONCLUSTERED INDEX UX_payment_tx_sepay_tx_id
        ON dbo.payment_transactions (sepay_tx_id)
        WHERE sepay_tx_id IS NOT NULL;
END
GO

IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = N'IX_payment_tx_order_created'
      AND object_id = OBJECT_ID(N'dbo.payment_transactions')
)
BEGIN
    CREATE NONCLUSTERED INDEX IX_payment_tx_order_created
        ON dbo.payment_transactions (order_id, created_at DESC);
END
GO

IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = N'IX_payment_tx_status_refund'
      AND object_id = OBJECT_ID(N'dbo.payment_transactions')
)
BEGIN
    CREATE NONCLUSTERED INDEX IX_payment_tx_status_refund
        ON dbo.payment_transactions (status, refund_status, created_at DESC);
END
GO

-- =============================================================================
-- 7. NÂNG CẤP AN TOÀN SCHEMA NẾU DATABASE ĐÃ TẠO TỪ TRƯỚC (CHỈ DÙNG 1 FILE DUY NHẤT)
-- =============================================================================
IF OBJECT_ID(N'dbo.course_orders', N'U') IS NOT NULL
BEGIN
    IF COL_LENGTH(N'dbo.course_orders', N'price_amount') IS NULL
        ALTER TABLE dbo.course_orders ADD price_amount DECIMAL(12,2) NULL;

    IF COL_LENGTH(N'dbo.course_orders', N'payment_status') IS NULL
        ALTER TABLE dbo.course_orders ADD payment_status NVARCHAR(20) NOT NULL CONSTRAINT DF_orders_payment_status DEFAULT (N'UNPAID');

    IF COL_LENGTH(N'dbo.course_orders', N'paid_at') IS NULL
        ALTER TABLE dbo.course_orders ADD paid_at DATETIME2 NULL;

    IF COL_LENGTH(N'dbo.course_orders', N'payment_method') IS NULL
        ALTER TABLE dbo.course_orders ADD payment_method NVARCHAR(20) NULL;

    IF COL_LENGTH(N'dbo.course_orders', N'transfer_code') IS NULL
        ALTER TABLE dbo.course_orders ADD transfer_code NVARCHAR(30) NULL;
END
GO

-- Tách batch bằng GO sau khi thêm cột rồi mới tạo constraint/index (tránh lỗi Msg 207)
IF OBJECT_ID(N'dbo.course_orders', N'U') IS NOT NULL
BEGIN
    IF OBJECT_ID(N'dbo.CK_orders_payment_status', N'C') IS NOT NULL
        ALTER TABLE dbo.course_orders DROP CONSTRAINT CK_orders_payment_status;

    ALTER TABLE dbo.course_orders ADD CONSTRAINT CK_orders_payment_status
        CHECK (payment_status IN (N'UNPAID', N'PAID', N'AMOUNT_MISMATCH'));

    IF OBJECT_ID(N'dbo.CK_orders_payment_method', N'C') IS NULL
        ALTER TABLE dbo.course_orders ADD CONSTRAINT CK_orders_payment_method CHECK (payment_method IS NULL OR payment_method IN (N'WALLET', N'VIETQR'));

    IF NOT EXISTS (
        SELECT 1 FROM sys.indexes
        WHERE name = N'UX_orders_transfer_code'
          AND object_id = OBJECT_ID(N'dbo.course_orders')
    )
    BEGIN
        CREATE UNIQUE NONCLUSTERED INDEX UX_orders_transfer_code
            ON dbo.course_orders (transfer_code)
            WHERE transfer_code IS NOT NULL;
    END

    IF OBJECT_ID(N'dbo.CK_orders_price_amount', N'C') IS NULL
        ALTER TABLE dbo.course_orders ADD CONSTRAINT CK_orders_price_amount CHECK (price_amount IS NULL OR price_amount >= 0);

    -- Cập nhật ràng buộc GOOGLE_ACCOUNT bắt buộc có email + mật khẩu + kênh liên hệ 2FA
    IF OBJECT_ID(N'dbo.CK_orders_method_fields', N'C') IS NOT NULL
        ALTER TABLE dbo.course_orders DROP CONSTRAINT CK_orders_method_fields;

    ALTER TABLE dbo.course_orders WITH NOCHECK ADD CONSTRAINT CK_orders_method_fields CHECK (
        course_email IS NOT NULL AND course_password_encrypted IS NOT NULL
        AND (
            login_method = N'COURSE_ACCOUNT'
            OR (login_method = N'GOOGLE_ACCOUNT' AND (contact_zalo IS NOT NULL OR contact_fb_link IS NOT NULL))
        )
    );
END
GO

IF OBJECT_ID(N'dbo.audit_logs', N'U') IS NOT NULL
BEGIN
    IF OBJECT_ID(N'dbo.CK_audit_action', N'C') IS NOT NULL
        ALTER TABLE dbo.audit_logs DROP CONSTRAINT CK_audit_action;

    ALTER TABLE dbo.audit_logs ADD CONSTRAINT CK_audit_action CHECK (action IN (
        N'VIEW_COURSE_CREDENTIALS',
        N'UPDATE_ORDER_STATUS',
        N'ASSIGN_MANAGER',
        N'CONFIRM_PAYMENT',
        N'ADJUST_WALLET_BALANCE',
        N'UPDATE_COURSE_PRICE',
        N'CREATE_USER',
        N'UPDATE_USER_ROLE',
        N'TOGGLE_USER_STATUS'
    ));
END
GO

-- =============================================================================
-- 8. LÀM SẠCH DỮ LIỆU MẪU & CHỈ SEED DUY NHẤT 1 TÀI KHOẢN ADMIN + GIÁ MẶC ĐỊNH
-- - Xóa sạch đơn hàng, lịch sử, audit log, OTP và các tài khoản mẫu cũ.
-- - Tài khoản ADMIN duy nhất: admin@coursebook.local / Admin@123456 (BCrypt cost 12)
-- - Giá mặc định môn Coursera: 40000 VNĐ
-- =============================================================================
DELETE FROM dbo.audit_logs;
DELETE FROM dbo.payment_transactions;
DELETE FROM dbo.wallet_topup_requests;
DELETE FROM dbo.wallet_transactions;
DELETE FROM dbo.order_status_history;
DELETE FROM dbo.course_orders;
DELETE FROM dbo.password_reset_otps;
UPDATE dbo.system_settings SET updated_by = NULL;
DELETE FROM dbo.users WHERE email <> N'admin@coursebook.local';
GO

IF NOT EXISTS (SELECT 1 FROM dbo.users WHERE email = N'admin@coursebook.local')
BEGIN
    INSERT INTO dbo.users (full_name, email, password_hash, role, is_active)
    VALUES (
        N'Quản Trị Viên',
        N'admin@coursebook.local',
        N'$2a$12$.vV6KE2aTsNfOmsDu62KAOccuCzvOaPLJVglo5MZyaCY9Q7.gcMs.',
        N'ADMIN',
        1
    );
END
ELSE
BEGIN
    UPDATE dbo.users
    SET password_hash = N'$2a$12$.vV6KE2aTsNfOmsDu62KAOccuCzvOaPLJVglo5MZyaCY9Q7.gcMs.',
        role = N'ADMIN',
        is_active = 1,
        updated_at = SYSDATETIME()
    WHERE email = N'admin@coursebook.local';
END
GO

IF NOT EXISTS (SELECT 1 FROM dbo.system_settings WHERE setting_key = N'default_course_price')
BEGIN
    INSERT INTO dbo.system_settings (setting_key, setting_value)
    VALUES (N'default_course_price', N'40000');
END
GO
