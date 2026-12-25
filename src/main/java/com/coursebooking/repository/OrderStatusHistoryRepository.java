package com.coursebooking.repository;

import com.coursebooking.entity.OrderStatusHistory;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository thao tác với bảng [order_status_history].
 */
public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Long> {

    @EntityGraph(attributePaths = {"changedBy"})
    @Query("SELECT h FROM OrderStatusHistory h WHERE h.order.id = :orderId ORDER BY h.changedAt DESC, h.id DESC")
    List<OrderStatusHistory> findByOrderIdOrderByChangedAtDesc(@Param("orderId") Long orderId);

    /**
     * Xóa toàn bộ lịch sử trạng thái gắn với đơn trước khi xóa vĩnh viễn đơn PENDING.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM OrderStatusHistory h WHERE h.order.id = :orderId")
    int deleteByOrderId(@Param("orderId") Long orderId);

    /**
     * Lấy danh sách mốc cập nhật trạng thái gần nhất cho Timeline trên Dashboard theo phạm vi vai trò.
     */
    @EntityGraph(attributePaths = {"order", "changedBy"})
    @Query("""
            SELECT h FROM OrderStatusHistory h
            JOIN h.order o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
            ORDER BY h.changedAt DESC
            """)
    List<OrderStatusHistory> findRecentTimelineScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            Pageable pageable);

    /**
     * Lấy hoạt động trạng thái trong cửa sổ thời gian gần nhất (48 giờ) cho khung Hoạt động mới nhất trên Dashboard.
     */
    @EntityGraph(attributePaths = {"order", "changedBy"})
    @Query("""
            SELECT h FROM OrderStatusHistory h
            JOIN h.order o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND h.changedAt >= :since
            ORDER BY h.changedAt DESC, h.id DESC
            """)
    List<OrderStatusHistory> findRecentTimelineSinceScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("since") LocalDateTime since,
            Pageable pageable);
}
