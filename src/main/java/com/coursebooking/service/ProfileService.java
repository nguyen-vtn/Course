package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.ChangePasswordRequest;
import com.coursebooking.dto.UpdateProfileRequest;
import com.coursebooking.entity.User;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.exception.ResourceNotFoundException;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.security.WebSecurityConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Dịch vụ xử lý Hồ sơ cá nhân (/profile):
 * - Cập nhật họ tên, số điện thoại (tuyệt đối không cho phép sửa email).
 * - Đổi mật khẩu (kiểm tra BCrypt mật khẩu cũ, chống trùng mật khẩu cũ).
 * - Upload ảnh đại diện (kiểm tra MIME + Magic Bytes, giới hạn 2MB, đổi tên UUID, xóa ảnh cũ an toàn).
 */
@Service
public class ProfileService {

    private static final Logger log = LoggerFactory.getLogger(ProfileService.class);

    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp"
    );

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionRegistry sessionRegistry;
    private final AppProperties appProperties;

    public ProfileService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            SessionRegistry sessionRegistry,
            AppProperties appProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionRegistry = sessionRegistry;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public User getCurrentUserEntity(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + userId));
    }

    /**
     * Cập nhật fullName và phone. Trường email bị bỏ qua hoàn toàn để tránh sửa trái phép.
     */
    @Transactional
    public User updateProfile(Long userId, UpdateProfileRequest dto) {
        User user = getCurrentUserEntity(userId);
        user.setFullName(dto.getFullName().trim());
        user.setPhone(trimToNull(dto.getPhone()));

        User saved = userRepository.save(user);
        refreshSecurityContext(saved);
        return saved;
    }

    /**
     * Đổi mật khẩu: xác thực mật khẩu hiện tại, cấm đặt lại mật khẩu cũ, mã hóa BCrypt.
     */
    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest dto) {
        changePassword(userId, dto, null);
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest dto, String currentSessionId) {
        if (!dto.getNewPassword().equals(dto.getConfirmPassword())) {
            throw new BusinessException("Mật khẩu mới và mật khẩu xác nhận không khớp.");
        }
        if (dto.getNewPassword().getBytes(StandardCharsets.UTF_8).length > AppConstants.MAX_PASSWORD_UTF8_BYTES) {
            throw new BusinessException("Mật khẩu không được vượt quá 72 byte (UTF-8).");
        }

        User user = getCurrentUserEntity(userId);
        if (!passwordEncoder.matches(dto.getCurrentPassword(), user.getPasswordHash())) {
            throw new BusinessException("Mật khẩu hiện tại không chính xác.");
        }

        if (passwordEncoder.matches(dto.getNewPassword(), user.getPasswordHash())) {
            throw new BusinessException("Mật khẩu mới không được trùng với mật khẩu hiện tại.");
        }

        user.setPasswordHash(passwordEncoder.encode(dto.getNewPassword()));
        User saved = userRepository.save(user);
        refreshSecurityContext(saved);
        // Hủy các phiên đăng nhập khác trên thiết bị cũ, giữ lại phiên hiện tại nếu có
        WebSecurityConfig.expireUserSessions(sessionRegistry, userId, currentSessionId);
    }

    /**
     * Upload ảnh đại diện mới: kiểm tra kích thước <= 2MB, Content-Type và Magic Bytes thực tế của tệp.
     */
    @Transactional
    public String uploadAvatar(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Vui lòng chọn tệp ảnh đại diện để tải lên.");
        }
        if (file.getSize() > AppConstants.MAX_AVATAR_BYTES) {
            throw new BusinessException("Dung lượng ảnh đại diện tối đa là 2MB.");
        }

        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!ALLOWED_CONTENT_TYPES.containsKey(contentType)) {
            throw new BusinessException("Chỉ chấp nhận ảnh định dạng JPG, PNG hoặc WEBP.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException("Không thể đọc nội dung tệp ảnh đã tải lên.");
        }

        String verifiedExt = detectVerifiedImageExtension(bytes);
        if (verifiedExt == null || !verifiedExt.equals(ALLOWED_CONTENT_TYPES.get(contentType))) {
            throw new BusinessException("Nội dung tệp ảnh không hợp lệ hoặc không khớp định dạng JPG/PNG/WEBP.");
        }

        Path avatarRoot = Paths.get(appProperties.getUpload().getAvatarDir()).toAbsolutePath().normalize();
        String newFileName = UUID.randomUUID() + verifiedExt;
        Path targetPath = avatarRoot.resolve(newFileName).normalize();
        if (!targetPath.startsWith(avatarRoot)) {
            throw new BusinessException("Đường dẫn lưu tệp không hợp lệ.");
        }

        try {
            Files.createDirectories(avatarRoot);
            Files.write(targetPath, bytes);
        } catch (IOException ex) {
            throw new IllegalStateException("Không thể lưu ảnh đại diện lên hệ thống.", ex);
        }

        User user = getCurrentUserEntity(userId);
        String oldAvatarPath = user.getAvatarPath();
        String newAvatarUrl = AppConstants.AVATAR_URL_PREFIX + newFileName;
        user.setAvatarPath(newAvatarUrl);
        User saved = userRepository.save(user);

        deleteOldAvatarSafely(avatarRoot, oldAvatarPath, newFileName);
        refreshSecurityContext(saved);
        return newAvatarUrl;
    }

    /**
     * Kiểm tra Magic Bytes để ngăn giả mạo đuôi tệp hoặc Content-Type.
     */
    private String detectVerifiedImageExtension(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return ".jpg";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return ".png";
        }
        if (bytes.length >= 12) {
            String riff = new String(bytes, 0, 4, StandardCharsets.US_ASCII);
            String webp = new String(bytes, 8, 4, StandardCharsets.US_ASCII);
            if ("RIFF".equals(riff) && "WEBP".equals(webp)) {
                return ".webp";
            }
        }
        return null;
    }

    /**
     * Xóa file avatar cũ trong phạm vi thư mục avatarRoot (chống path traversal / symlink).
     */
    private void deleteOldAvatarSafely(Path avatarRoot, String oldAvatarPath, String newFileName) {
        if (oldAvatarPath == null || !oldAvatarPath.startsWith(AppConstants.AVATAR_URL_PREFIX)) {
            return;
        }
        String oldFileName = oldAvatarPath.substring(AppConstants.AVATAR_URL_PREFIX.length());
        if (oldFileName.isBlank()
                || oldFileName.equals(newFileName)
                || oldFileName.contains("/")
                || oldFileName.contains("\\")
                || oldFileName.contains("..")) {
            return;
        }
        try {
            Path oldTarget = avatarRoot.resolve(oldFileName).normalize();
            if (oldTarget.startsWith(avatarRoot)
                    && !oldTarget.equals(avatarRoot)
                    && !Files.isSymbolicLink(oldTarget)) {
                Files.deleteIfExists(oldTarget);
            }
        } catch (IOException ex) {
            log.warn("Không thể xóa ảnh đại diện cũ [{}]: {}", oldFileName, ex.getMessage());
        }
    }

    /**
     * Đồng bộ lại CustomUserDetails trong SecurityContext để header hiển thị tên & avatar mới ngay lập tức.
     */
    private void refreshSecurityContext(User updatedUser) {
        Authentication currentAuth = SecurityContextHolder.getContext().getAuthentication();
        if (currentAuth == null) {
            return;
        }
        CustomUserDetails updatedDetails = new CustomUserDetails(updatedUser);
        UsernamePasswordAuthenticationToken newAuth = new UsernamePasswordAuthenticationToken(
                updatedDetails,
                currentAuth.getCredentials(),
                updatedDetails.getAuthorities()
        );
        newAuth.setDetails(currentAuth.getDetails());
        SecurityContextHolder.getContext().setAuthentication(newAuth);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
