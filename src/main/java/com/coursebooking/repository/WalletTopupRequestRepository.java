package com.coursebooking.repository;

import com.coursebooking.entity.WalletTopupRequest;
import com.coursebooking.enums.TopupStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository quản lý yêu cầu nạp ví tự động VietQR [wallet_topup_requests].
 */
public interface WalletTopupRequestRepository extends JpaRepository<WalletTopupRequest, Long> {

    boolean existsByTransferCode(String transferCode);

    Optional<WalletTopupRequest> findTopByUserIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(
            Long userId, TopupStatus status, LocalDateTime minExpiresAt);

    @EntityGraph(attributePaths = {"user"})
    Optional<WalletTopupRequest> findByTransferCodeIgnoreCase(String transferCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM WalletTopupRequest r JOIN FETCH r.user WHERE UPPER(r.transferCode) = UPPER(:transferCode)")
    Optional<WalletTopupRequest> findByTransferCodeForUpdate(@Param("transferCode") String transferCode);
}
