package com.coursebooking.repository;

import com.coursebooking.entity.PaymentTransaction;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository thao tác với sổ cái giao dịch webhook SePay [payment_transactions].
 */
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    boolean existsBySepayTxId(Long sepayTxId);

    boolean existsByTxCode(String txCode);

    boolean existsByOrderId(Long orderId);

    Optional<PaymentTransaction> findTopByOrderIdOrderByCreatedAtDesc(Long orderId);

    @EntityGraph(attributePaths = {"order"})
    List<PaymentTransaction> findByOrderIdInOrderByCreatedAtDesc(Collection<Long> orderIds);
}
