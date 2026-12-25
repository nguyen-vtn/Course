package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.AdminCreateUserRequest;
import com.coursebooking.dto.AdminUserStatsDto;
import com.coursebooking.entity.User;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.Role;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.exception.ResourceNotFoundException;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.security.WebSecurityConfig;
import java.nio.charset.StandardCharsets;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ quản trị tài khoản dành riêng cho ADMIN.
 * Áp dụng quy tắc BẮT BUỘC: Toàn hệ thống chỉ tồn tại duy nhất 1 tài khoản ADMIN.
 * - Chỉ được tạo tài khoản mới với role USER hoặc MANAGER.
 * - Chỉ được đổi role giữa USER <-> MANAGER.
 * - Tuyệt đối cấm tạo thêm ADMIN, nâng quyền lên ADMIN, hạ quyền hoặc khóa ADMIN hiện tại.
 */
@Service
public class AdminUserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final SessionRegistry sessionRegistry;
    private final AppProperties appProperties;

    public AdminUserService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuditLogService auditLogService,
            SessionRegistry sessionRegistry,
            AppProperties appProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
        this.sessionRegistry = sessionRegistry;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public Page<User> searchUsers(Role role, Boolean active, String keyword, int page) {
        int pageSize = Math.min(appProperties.getPagination().getDefaultSize(), AppConstants.MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        Pageable pageable = PageRequest.of(safePage, pageSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        String cleanKeyword = keyword == null ? null : keyword.trim();
        return userRepository.searchUsers(role, active, cleanKeyword, pageable);
    }

    /**
     * Lấy nhóm tài khoản theo vai trò cụ thể (phục vụ hiển thị tách 3 khối ở tab Tất cả).
     */
    @Transactional(readOnly = true)
    public Page<User> searchUsersGroup(Role role, Boolean active, String keyword, int size) {
        int safeSize = Math.min(Math.max(size, 1), 50);
        Pageable pageable = PageRequest.of(0, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        String cleanKeyword = keyword == null ? null : keyword.trim();
        return userRepository.searchUsers(role, active, cleanKeyword, pageable);
    }

    /**
     * Thống kê tổng số tài khoản theo từng vai trò và số tài khoản đang bị khóa từ DB thật.
     */
    @Transactional(readOnly = true)
    public AdminUserStatsDto getUserStats() {
        long total = userRepository.count();
        long admins = userRepository.countByRole(Role.ADMIN);
        long managers = userRepository.countByRole(Role.MANAGER);
        long customers = userRepository.countByRole(Role.USER);
        long lockedTotal = userRepository.countByActiveFalse();
        long lockedManagers = userRepository.countByRoleAndActiveFalse(Role.MANAGER);
        long lockedCustomers = userRepository.countByRoleAndActiveFalse(Role.USER);
        return new AdminUserStatsDto(total, admins, managers, customers, lockedTotal, lockedManagers, lockedCustomers);
    }

    /**
     * Admin tạo mới tài khoản USER hoặc MANAGER (cấm tạo thêm ADMIN).
     */
    @Transactional
    public User createUser(AdminCreateUserRequest request, CustomUserDetails currentAdmin,
                           String ipAddress, String userAgent) {
        if (request.getRole() == Role.ADMIN) {
            throw new BusinessException("Hệ thống chỉ cho phép duy nhất 1 tài khoản ADMIN. Chỉ được tạo tài khoản MANAGER hoặc USER.");
        }
        if (request.getPassword() != null
                && request.getPassword().getBytes(StandardCharsets.UTF_8).length > AppConstants.MAX_PASSWORD_UTF8_BYTES) {
            throw new BusinessException("Mật khẩu không được vượt quá 72 byte (UTF-8).");
        }

        String email = request.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException("Email " + email + " đã tồn tại trong hệ thống.");
        }

        User newUser = new User();
        newUser.setFullName(request.getFullName().trim());
        newUser.setEmail(email);
        newUser.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        newUser.setRole(request.getRole());
        newUser.setActive(true);
        User saved = userRepository.save(newUser);

        User actor = getUser(currentAdmin.getId());
        auditLogService.log(actor, null, AuditAction.CREATE_USER, ipAddress, userAgent,
                "Tạo tài khoản " + saved.getEmail() + " với vai trò " + saved.getRole().name());
        return saved;
    }

    /**
     * Đổi vai trò qua lại giữa USER <-> MANAGER. Cấm đụng tới ADMIN hoặc nâng lên ADMIN.
     */
    @Transactional
    public void updateUserRole(Long targetUserId, Role newRole, CustomUserDetails currentAdmin,
                               String ipAddress, String userAgent) {
        User target = getUser(targetUserId);
        Role oldRole = target.getRole();

        if (oldRole == Role.ADMIN) {
            throw new BusinessException("Không được phép thay đổi vai trò của tài khoản ADMIN duy nhất.");
        }
        if (newRole == Role.ADMIN) {
            throw new BusinessException("Không được phép nâng quyền tài khoản khác lên ADMIN (chỉ tồn tại 1 ADMIN duy nhất).");
        }
        if (oldRole == newRole) {
            return;
        }

        target.setRole(newRole);
        userRepository.save(target);

        User actor = getUser(currentAdmin.getId());
        auditLogService.log(actor, null, AuditAction.UPDATE_USER_ROLE, ipAddress, userAgent,
                "Đổi quyền tài khoản " + target.getEmail() + ": " + oldRole.name() + " -> " + newRole.name());
    }

    /**
     * Khóa hoặc mở khóa tài khoản USER / MANAGER (cấm khóa tài khoản ADMIN).
     */
    @Transactional
    public boolean toggleUserStatus(Long targetUserId, CustomUserDetails currentAdmin,
                                    String ipAddress, String userAgent) {
        User target = getUser(targetUserId);
        if (target.getRole() == Role.ADMIN || targetUserId.equals(currentAdmin.getId())) {
            throw new BusinessException("Không được phép khóa tài khoản Quản trị viên duy nhất.");
        }

        boolean nextStatus = !target.isActive();
        target.setActive(nextStatus);
        userRepository.save(target);

        if (!nextStatus) {
            // Khóa tài khoản -> vô hiệu hóa ngay mọi phiên đang đăng nhập của tài khoản đó
            WebSecurityConfig.expireUserSessions(sessionRegistry, target.getId(), null);
        }

        User actor = getUser(currentAdmin.getId());
        String detail = (nextStatus ? "Mở khóa" : "Khóa") + " tài khoản " + target.getEmail();
        auditLogService.log(actor, null, AuditAction.TOGGLE_USER_STATUS, ipAddress, userAgent, detail);
        return nextStatus;
    }

    private User getUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + id));
    }
}
