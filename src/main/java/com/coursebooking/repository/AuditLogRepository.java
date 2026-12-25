package com.coursebooking.repository;

import com.coursebooking.entity.AuditLog;
import com.coursebooking.enums.AuditAction;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository thao tác với bảng [audit_logs] phục vụ tra cứu nhật ký kiểm toán cho Admin.
 */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    /**
     * Xóa các bản ghi Audit Log gắn với đơn khi khách hàng hủy xóa vĩnh viễn đơn PENDING.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM AuditLog a WHERE a.order.id = :orderId")
    int deleteByOrderId(@Param("orderId") Long orderId);

    long countByActionIn(Collection<AuditAction> actions);

    long countByCreatedAtGreaterThanEqual(LocalDateTime startOfDay);

    /**
     * Lọc nhật ký kiểm toán theo loại hành động và từ khóa (email người thao tác, mã đơn, IP, chi tiết).
     */
    @EntityGraph(attributePaths = {"actor", "order"})
    @Query("""
            SELECT a FROM AuditLog a
            LEFT JOIN a.order o
            WHERE (:action IS NULL OR a.action = :action)
              AND (:keyword IS NULL OR :keyword = ''
                   OR LOWER(a.actor.email) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(a.actor.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR (o IS NOT NULL AND LOWER(o.orderCode) LIKE LOWER(CONCAT('%', :keyword, '%')))
                   OR (a.ipAddress IS NOT NULL AND LOWER(a.ipAddress) LIKE LOWER(CONCAT('%', :keyword, '%')))
                   OR (a.detail IS NOT NULL AND LOWER(a.detail) LIKE LOWER(CONCAT('%', :keyword, '%'))))
            """)
    Page<AuditLog> searchLogs(
            @Param("action") AuditAction action,
            @Param("keyword") String keyword,
            Pageable pageable);

    /**
     * Lọc nâng cao Audit Log theo nhóm hành động, loại hành động, từ khóa (bao gồm IP) và khoảng ngày.
     */
    @EntityGraph(attributePaths = {"actor", "order"})
    @Query("""
            SELECT a FROM AuditLog a
            LEFT JOIN a.order o
            WHERE (:action IS NULL OR a.action = :action)
              AND (:filterByGroup = false OR a.action IN :groupActions)
              AND (:fromTime IS NULL OR a.createdAt >= :fromTime)
              AND (:toTimeExclusive IS NULL OR a.createdAt < :toTimeExclusive)
              AND (:keyword IS NULL OR :keyword = ''
                   OR LOWER(a.actor.email) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(a.actor.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR (o IS NOT NULL AND LOWER(o.orderCode) LIKE LOWER(CONCAT('%', :keyword, '%')))
                   OR (a.ipAddress IS NOT NULL AND LOWER(a.ipAddress) LIKE LOWER(CONCAT('%', :keyword, '%')))
                   OR (a.detail IS NOT NULL AND LOWER(a.detail) LIKE LOWER(CONCAT('%', :keyword, '%'))))
            """)
    Page<AuditLog> searchLogsAdvanced(
            @Param("action") AuditAction action,
            @Param("filterByGroup") boolean filterByGroup,
            @Param("groupActions") Collection<AuditAction> groupActions,
            @Param("keyword") String keyword,
            @Param("fromTime") LocalDateTime fromTime,
            @Param("toTimeExclusive") LocalDateTime toTimeExclusive,
            Pageable pageable);

    /**
     * Lấy các sự kiện kiểm toán trong cửa sổ thời gian gần nhất (48 giờ) cho Dashboard Admin.
     */
    @EntityGraph(attributePaths = {"actor", "order"})
    @Query("""
            SELECT a FROM AuditLog a
            WHERE a.createdAt >= :since
            ORDER BY a.createdAt DESC, a.id DESC
            """)
    List<AuditLog> findRecentSince(@Param("since") LocalDateTime since, Pageable pageable);
}
