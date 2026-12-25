package com.coursebooking.controller;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.entity.User;
import com.coursebooking.enums.Role;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.security.CustomUserDetails;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Kiểm thử tích hợp cho trang Hồ sơ cá nhân (/profile), đổi mật khẩu,
 * upload/xóa avatar an toàn và giao diện Dashboard mới (stats strip + status tabs).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProfileIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AppProperties appProperties;

    private User testUser;
    private CustomUserDetails userDetails;
    private Path avatarDir;

    @BeforeEach
    void setup() throws Exception {
        avatarDir = Paths.get(appProperties.getUpload().getAvatarDir()).toAbsolutePath().normalize();
        cleanAvatarDir();

        User u = new User();
        u.setFullName("Nguyễn Văn Test");
        u.setEmail("profile.test@gmail.com");
        u.setPasswordHash(passwordEncoder.encode("Initial@123"));
        u.setRole(Role.USER);
        u.setActive(true);
        testUser = userRepository.save(u);
        userDetails = new CustomUserDetails(testUser);
    }

    @AfterEach
    void cleanup() throws Exception {
        cleanAvatarDir();
    }

    private void cleanAvatarDir() throws Exception {
        if (Files.exists(avatarDir)) {
            try (Stream<Path> walk = Files.walk(avatarDir)) {
                walk.sorted(Comparator.reverseOrder())
                        .filter(p -> !p.equals(avatarDir))
                        .forEach(p -> {
                            try {
                                Files.deleteIfExists(p);
                            } catch (Exception ignored) {
                            }
                        });
            }
        }
    }

    @Test
    void profileRequiresAuthAndUpdateIgnoresTamperedEmail() throws Exception {
        mockMvc.perform(get("/profile"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(get("/profile").with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("profile.test@gmail.com")));

        // Cố tình gửi thêm tham số email giả mạo -> Backend phải bỏ qua, chỉ sửa fullName và phone
        mockMvc.perform(post("/profile/update")
                        .with(user(userDetails))
                        .with(csrf())
                        .param("fullName", "Trần Đã Đổi Tên")
                        .param("phone", "0912345678")
                        .param("email", "hacker@gmail.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        User reloaded = userRepository.findById(testUser.getId()).orElseThrow();
        assertThat(reloaded.getFullName()).isEqualTo("Trần Đã Đổi Tên");
        assertThat(reloaded.getPhone()).isEqualTo("0912345678");
        assertThat(reloaded.getEmail()).isEqualTo("profile.test@gmail.com");
    }

    @Test
    void changePasswordValidatesOldPasswordAndPreventsReuse() throws Exception {
        // Sai mật khẩu hiện tại
        mockMvc.perform(post("/profile/change-password")
                        .with(user(userDetails))
                        .with(csrf())
                        .param("currentPassword", "WrongPass@123")
                        .param("newPassword", "NewStrong@123")
                        .param("confirmPassword", "NewStrong@123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Mật khẩu hiện tại không chính xác")));

        // Trùng mật khẩu cũ
        mockMvc.perform(post("/profile/change-password")
                        .with(user(userDetails))
                        .with(csrf())
                        .param("currentPassword", "Initial@123")
                        .param("newPassword", "Initial@123")
                        .param("confirmPassword", "Initial@123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("không được trùng")));

        // Đổi mật khẩu hợp lệ
        mockMvc.perform(post("/profile/change-password")
                        .with(user(userDetails))
                        .with(csrf())
                        .param("currentPassword", "Initial@123")
                        .param("newPassword", "BrandNew@456")
                        .param("confirmPassword", "BrandNew@456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        User reloaded = userRepository.findById(testUser.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("BrandNew@456", reloaded.getPasswordHash())).isTrue();
    }

    @Test
    void uploadAvatarValidatesMagicBytesSizeAndDeletesOldFile() throws Exception {
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00};
        MockMultipartFile pngFile = new MockMultipartFile(
                "avatarFile", "../evil.png", "image/png", validPng);

        mockMvc.perform(multipart("/profile/avatar")
                        .file(pngFile)
                        .with(user(userDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        User afterFirstUpload = userRepository.findById(testUser.getId()).orElseThrow();
        String firstAvatarPath = afterFirstUpload.getAvatarPath();
        assertThat(firstAvatarPath).startsWith(AppConstants.AVATAR_URL_PREFIX).endsWith(".png");
        String firstFileName = firstAvatarPath.substring(AppConstants.AVATAR_URL_PREFIX.length());
        assertThat(Files.exists(avatarDir.resolve(firstFileName))).isTrue();

        // Đảm bảo ảnh đại diện được phục vụ qua URL /uploads/avatars/**
        mockMvc.perform(get(firstAvatarPath).with(user(userDetails)))
                .andExpect(status().isOk());

        // Upload ảnh JPEG mới -> phải xóa file PNG cũ
        byte[] validJpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
        MockMultipartFile jpgFile = new MockMultipartFile(
                "avatarFile", "avatar.jpg", "image/jpeg", validJpeg);

        mockMvc.perform(multipart("/profile/avatar")
                        .file(jpgFile)
                        .with(user(userDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("successMessage"));

        User afterSecondUpload = userRepository.findById(testUser.getId()).orElseThrow();
        String secondAvatarPath = afterSecondUpload.getAvatarPath();
        assertThat(secondAvatarPath).endsWith(".jpg");
        assertThat(Files.exists(avatarDir.resolve(firstFileName))).isFalse();

        // Từ chối tệp giả mạo magic bytes (ví dụ HTML/JS đổi đuôi .png)
        MockMultipartFile spoofed = new MockMultipartFile(
                "avatarFile", "fake.png", "image/png", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/profile/avatar")
                        .file(spoofed)
                        .with(user(userDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));

        // Từ chối tệp vượt quá 2MB
        byte[] oversized = new byte[(int) AppConstants.MAX_AVATAR_BYTES + 100];
        oversized[0] = (byte) 0x89;
        oversized[1] = 0x50;
        oversized[2] = 0x4E;
        oversized[3] = 0x47;
        MockMultipartFile bigFile = new MockMultipartFile(
                "avatarFile", "big.png", "image/png", oversized);
        mockMvc.perform(multipart("/profile/avatar")
                        .file(bigFile)
                        .with(user(userDetails))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("errorMessage"));

        assertThat(userRepository.findById(testUser.getId()).orElseThrow().getAvatarPath())
                .isEqualTo(secondAvatarPath);
    }

    @Test
    void dashboardRendersMinimalUserEmptyStateAndManagerCollapsibleStats() throws Exception {
        // Khách hàng chưa có đơn nào -> hiển thị giao diện tối giản (4 thẻ tóm tắt + empty state đặt lịch đầu tiên, ẩn biểu đồ 7 ngày)
        mockMvc.perform(get("/dashboard").with(user(userDetails)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bạn chưa có đơn đặt lịch nào")))
                .andExpect(content().string(containsString("Đặt lịch khóa học đầu tiên")))
                .andExpect(content().string(containsString("Số dư hiện tại")))
                .andExpect(content().string(not(containsString("id=\"dashboardTrendChart\""))));

        // Manager vẫn có khối xu hướng 7 ngày có thể thu gọn và đầy đủ 7 tab trạng thái
        User manager = new User();
        manager.setFullName("Manager Test");
        manager.setEmail("manager.dashboard@gmail.com");
        manager.setPasswordHash(passwordEncoder.encode("Initial@123"));
        manager.setRole(Role.MANAGER);
        manager.setActive(true);
        manager = userRepository.save(manager);

        mockMvc.perform(get("/dashboard").with(user(new CustomUserDetails(manager))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("dashboardTrendCollapse")))
                .andExpect(content().string(containsString("btnToggleTrend")))
                .andExpect(content().string(containsString("Tất cả")))
                .andExpect(content().string(containsString("Chờ xử lý")))
                .andExpect(content().string(containsString("Cần OTP")))
                .andExpect(content().string(containsString("Đang làm")))
                .andExpect(content().string(containsString("Hoàn thành")))
                .andExpect(content().string(containsString("Đã hủy")));
    }
}
