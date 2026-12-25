package com.coursebooking.repository;

import com.coursebooking.entity.User;
import com.coursebooking.enums.Role;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

/**
 * Repository thao tác với bảng [users].
 */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    // Khóa ghi bi quan để chống race condition khi cộng/trừ ví đồng thời
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE User u SET u.notificationsLastSeenAt = :seenAt WHERE u.id = :userId")
    int updateNotificationsLastSeenAt(@Param("userId") Long userId, @Param("seenAt") LocalDateTime seenAt);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE User u SET u.dashboardTabSeenJson = :json WHERE u.id = :userId")
    int updateDashboardTabSeenJson(@Param("userId") Long userId, @Param("json") String json);

    boolean existsByEmailIgnoreCase(String email);

    List<User> findByRoleInAndActiveTrueOrderByFullNameAsc(List<Role> roles);

    long countByRoleAndActiveTrue(Role role);

    long countByRole(Role role);

    long countByActiveFalse();

    long countByRoleAndActiveFalse(Role role);

    /**
     * Tìm kiếm tài khoản có phân trang theo từ khóa (họ tên hoặc email), vai trò và trạng thái hoạt động.
     */
    @Query("""
            SELECT u FROM User u
            WHERE (:role IS NULL OR u.role = :role)
              AND (:active IS NULL OR u.active = :active)
              AND (:keyword IS NULL OR :keyword = ''
                   OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
                   OR LOWER(u.email) LIKE LOWER(CONCAT('%', :keyword, '%')))
            """)
    Page<User> searchUsers(
            @Param("role") Role role,
            @Param("active") Boolean active,
            @Param("keyword") String keyword,
            Pageable pageable);
}
