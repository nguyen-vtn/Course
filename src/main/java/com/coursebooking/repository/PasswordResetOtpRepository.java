package com.coursebooking.repository;

import com.coursebooking.entity.PasswordResetOtp;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

/**
 * Repository thao tác với bảng [password_reset_otps].
 */
public interface PasswordResetOtpRepository extends JpaRepository<PasswordResetOtp, Long> {

    Optional<PasswordResetOtp> findTopByUserIdAndUsedFalseOrderByCreatedAtDesc(Long userId);

    /**
     * Vô hiệu hóa toàn bộ các mã OTP cũ chưa dùng của người dùng trước khi cấp mã mới.
     */
    @Modifying
    @Query("UPDATE PasswordResetOtp o SET o.used = true WHERE o.user.id = :userId AND o.used = false")
    int invalidateActiveOtpsByUserId(@Param("userId") Long userId);

    /**
     * Xóa sạch token/OTP của tài khoản sau khi hoàn tất đặt lại mật khẩu.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM PasswordResetOtp o WHERE o.user.id = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
