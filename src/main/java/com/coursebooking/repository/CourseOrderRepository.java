package com.coursebooking.repository;

import com.coursebooking.entity.CourseOrder;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository thao tác với bảng [course_orders], hỗ trợ phân quyền dữ liệu 3 vai trò (USER / MANAGER / ADMIN).
 */
public interface CourseOrderRepository extends JpaRepository<CourseOrder, Long> {

    boolean existsByOrderCode(String orderCode);

    boolean existsByTransferCode(String transferCode);

    @EntityGraph(attributePaths = {"user", "assignedManager"})
    Optional<CourseOrder> findWithDetailsById(Long id);

    @EntityGraph(attributePaths = {"user", "assignedManager"})
    Optional<CourseOrder> findByOrderCodeIgnoreCase(String orderCode);

    @EntityGraph(attributePaths = {"user", "assignedManager"})
    Optional<CourseOrder> findByTransferCodeIgnoreCase(String transferCode);

    // Khóa ghi bi quan để chống race condition thanh toán / hủy / webhook đồng thời
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM CourseOrder o JOIN FETCH o.user LEFT JOIN FETCH o.assignedManager WHERE o.id = :id")
    Optional<CourseOrder> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM CourseOrder o JOIN FETCH o.user LEFT JOIN FETCH o.assignedManager WHERE UPPER(o.transferCode) = UPPER(:transferCode)")
    Optional<CourseOrder> findByTransferCodeForUpdate(@Param("transferCode") String transferCode);

    /**
     * Tìm kiếm, lọc trạng thái đơn/thanh toán và phân trang theo đúng phạm vi vai trò:
     * - USER: chỉ thấy đơn của mình (ownerUserId != null).
     * - MANAGER: thấy đơn được phân công hoặc đơn đang mở chưa phân công (managerId != null).
     * - ADMIN: thấy toàn bộ (ownerUserId == null && managerId == null).
     */
    @EntityGraph(attributePaths = {"user", "assignedManager"})
    @Query("""
            SELECT o FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND (:status IS NULL OR o.status = :status)
              AND (:paymentStatus IS NULL OR o.paymentStatus = :paymentStatus)
              AND (:ownerUserId IS NOT NULL OR :status IS NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
              AND (:fromTime IS NULL OR o.createdAt >= :fromTime)
              AND (:toTimeExclusive IS NULL OR o.createdAt < :toTimeExclusive)
              AND (:keyword IS NULL OR :keyword = ''
                   OR LOWER(o.courseName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(o.orderCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(o.user.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(o.user.email) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR (o.courseEmail IS NOT NULL AND LOWER(o.courseEmail) LIKE LOWER(CONCAT('%', :keyword, '%'))))
            """)
    Page<CourseOrder> searchOrdersScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("status") OrderStatus status,
            @Param("paymentStatus") PaymentStatus paymentStatus,
            @Param("keyword") String keyword,
            @Param("fromTime") LocalDateTime fromTime,
            @Param("toTimeExclusive") LocalDateTime toTimeExclusive,
            Pageable pageable);

    /**
     * Danh sách đơn "Đang hoạt động" (chưa khép vòng): loại bỏ CANCELLED và (COMPLETED + PAID).
     * Đơn COMPLETED nhưng UNPAID vẫn được giữ lại để không sót thu tiền.
     */
    @EntityGraph(attributePaths = {"user", "assignedManager"})
    @Query("""
            SELECT o FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND o.status <> com.coursebooking.enums.OrderStatus.CANCELLED
              AND NOT (o.status = com.coursebooking.enums.OrderStatus.COMPLETED
                       AND o.paymentStatus = com.coursebooking.enums.PaymentStatus.PAID)
              AND (:ownerUserId IS NOT NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
              AND (:keyword IS NULL OR :keyword = ''
                   OR LOWER(o.courseName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(o.orderCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(o.user.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(o.user.email) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR (o.courseEmail IS NOT NULL AND LOWER(o.courseEmail) LIKE LOWER(CONCAT('%', :keyword, '%'))))
            """)
    Page<CourseOrder> searchActiveOrdersScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("keyword") String keyword,
            Pageable pageable);

    /**
     * Đếm số đơn đang hoạt động trong phạm vi vai trò.
     */
    @Query("""
            SELECT COUNT(o) FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND o.status <> com.coursebooking.enums.OrderStatus.CANCELLED
              AND NOT (o.status = com.coursebooking.enums.OrderStatus.COMPLETED
                       AND o.paymentStatus = com.coursebooking.enums.PaymentStatus.PAID)
              AND (:ownerUserId IS NOT NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
            """)
    long countActiveOrdersScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId);

    /**
     * Lấy mốc updatedAt mới nhất của đơn thuộc tab để so sánh với dashboard_tab_seen_json.
     */
    @Query("""
            SELECT MAX(o.updatedAt) FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND (:status IS NULL OR o.status = :status)
              AND (:paymentStatus IS NULL OR o.paymentStatus = :paymentStatus)
              AND (:ownerUserId IS NOT NULL OR :status IS NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
            """)
    LocalDateTime findMaxUpdatedAtScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("status") OrderStatus status,
            @Param("paymentStatus") PaymentStatus paymentStatus);

    /**
     * Gom nhóm đếm số lượng đơn theo trạng thái trong phạm vi quyền hạn.
     */
    @Query("""
            SELECT o.status, COUNT(o)
            FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND (:ownerUserId IS NOT NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
            GROUP BY o.status
            """)
    List<Object[]> countByStatusGroupedScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId);

    /**
     * Tổng tiền theo trạng thái thanh toán (PAID / UNPAID) trong phạm vi quyền hạn.
     */
    @Query("""
            SELECT COALESCE(SUM(o.priceAmount), 0)
            FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND o.paymentStatus = :paymentStatus
              AND o.priceAmount IS NOT NULL
            """)
    BigDecimal sumAmountByPaymentStatusScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("paymentStatus") PaymentStatus paymentStatus);

    /**
     * Đếm số đơn đã hoàn thành nhưng chưa thanh toán VietQR (hoặc đã thanh toán).
     */
    @Query("""
            SELECT COUNT(o)
            FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND (:status IS NULL OR o.status = :status)
              AND o.paymentStatus = :paymentStatus
              AND (:ownerUserId IS NOT NULL OR :status IS NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
            """)
    long countByStatusAndPaymentScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("status") OrderStatus status,
            @Param("paymentStatus") PaymentStatus paymentStatus);

    /**
     * Lấy các đơn hàng trong 7 ngày gần nhất để dựng biểu đồ Chart.js đồng nhất trên cả SQL Server và H2.
     */
    @Query("""
            SELECT o FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND o.createdAt >= :since
            ORDER BY o.createdAt ASC
            """)
    List<CourseOrder> findRecentOrdersScoped(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("since") LocalDateTime since);

    /**
     * Lấy nhanh các đơn theo trạng thái đơn & trạng thái thanh toán để hiển thị trong chuông thông báo.
     */
    @EntityGraph(attributePaths = {"user"})
    @Query("""
            SELECT o FROM CourseOrder o
            WHERE (:ownerUserId IS NULL OR o.user.id = :ownerUserId)
              AND (:managerId IS NULL OR o.assignedManager.id = :managerId OR o.assignedManager IS NULL)
              AND (:status IS NULL OR o.status = :status)
              AND (:paymentStatus IS NULL OR o.paymentStatus = :paymentStatus)
              AND (:ownerUserId IS NOT NULL OR :status IS NULL
                   OR o.paymentMethod IS NULL
                   OR NOT (o.status = com.coursebooking.enums.OrderStatus.PENDING
                           AND o.paymentStatus <> com.coursebooking.enums.PaymentStatus.PAID
                           AND o.paymentMethod = com.coursebooking.enums.PaymentMethod.VIETQR))
            ORDER BY o.updatedAt DESC
            """)
    List<CourseOrder> findTopOrdersForNotification(
            @Param("ownerUserId") Long ownerUserId,
            @Param("managerId") Long managerId,
            @Param("status") OrderStatus status,
            @Param("paymentStatus") PaymentStatus paymentStatus,
            Pageable pageable);

    /**
     * Đồng bộ mức giá mới cho các đơn chưa thanh toán (UNPAID) và chưa bị hủy.
     * Tuyệt đối KHÔNG chạm vào các đơn đã PAID để bảo toàn lịch sử giao dịch.
     */
    @Modifying
    @Query("""
            UPDATE CourseOrder o
            SET o.priceAmount = :newPrice
            WHERE o.paymentStatus = com.coursebooking.enums.PaymentStatus.UNPAID
              AND o.status <> com.coursebooking.enums.OrderStatus.CANCELLED
            """)
    int updatePriceForUnpaidOrders(@Param("newPrice") BigDecimal newPrice);
}
