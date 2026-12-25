package com.coursebooking.repository;

import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.WalletTransactionSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository thao tác với sổ cái biến động số dư ví [wallet_transactions].
 */
public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {

    boolean existsByReferenceCode(String referenceCode);

    @EntityGraph(attributePaths = {"order", "createdBy"})
    Page<WalletTransaction> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    boolean existsByOrderId(Long orderId);

    boolean existsByOrderIdAndSource(Long orderId, WalletTransactionSource source);
}
