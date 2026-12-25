package com.coursebooking.controller;

import com.coursebooking.dto.ChangePasswordRequest;
import com.coursebooking.dto.UpdateProfileRequest;
import com.coursebooking.entity.User;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.ProfileService;
import com.coursebooking.service.WalletService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Controller quản lý Hồ sơ cá nhân (/profile): cập nhật tên/SĐT, upload avatar và đổi mật khẩu.
 */
@Controller
@RequestMapping("/profile")
public class ProfileController {

    private static final int PROFILE_WALLET_PREVIEW_SIZE = 4;
    private static final int FULL_WALLET_HISTORY_PAGE_SIZE = 15;

    private final ProfileService profileService;
    private final WalletService walletService;

    public ProfileController(ProfileService profileService, WalletService walletService) {
        this.profileService = profileService;
        this.walletService = walletService;
    }

    @GetMapping
    public String showProfile(
            @RequestParam(defaultValue = "0") int walletPage,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            Model model) {
        User user = profileService.getCurrentUserEntity(currentUser.getId());
        populateProfileModel(model, user);
        return "profile/index";
    }

    @GetMapping("/wallet-history")
    public String showWalletHistory(
            @RequestParam(defaultValue = "0") int page,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            Model model) {
        User user = profileService.getCurrentUserEntity(currentUser.getId());
        model.addAttribute("user", user);
        model.addAttribute("walletTxPage",
                walletService.getUserTransactions(user.getId(), page, FULL_WALLET_HISTORY_PAGE_SIZE));
        return "profile/wallet-history";
    }

    @PostMapping("/update")
    public String updateProfile(
            @Valid @ModelAttribute("profileRequest") UpdateProfileRequest request,
            BindingResult bindingResult,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            Model model,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            User user = profileService.getCurrentUserEntity(currentUser.getId());
            model.addAttribute("user", user);
            model.addAttribute("changePasswordRequest", new ChangePasswordRequest());
            model.addAttribute("walletTxPage",
                    walletService.getUserTransactions(user.getId(), 0, PROFILE_WALLET_PREVIEW_SIZE));
            return "profile/index";
        }

        profileService.updateProfile(currentUser.getId(), request);
        redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật thông tin cá nhân thành công.");
        return "redirect:/profile";
    }

    @PostMapping("/avatar")
    public String uploadAvatar(
            @RequestParam("avatarFile") MultipartFile avatarFile,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            RedirectAttributes redirectAttributes) {
        try {
            profileService.uploadAvatar(currentUser.getId(), avatarFile);
            redirectAttributes.addFlashAttribute("successMessage", "Đã cập nhật ảnh đại diện thành công.");
        } catch (BusinessException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/profile";
    }

    @PostMapping("/change-password")
    public String changePassword(
            @Valid @ModelAttribute("changePasswordRequest") ChangePasswordRequest request,
            BindingResult bindingResult,
            @AuthenticationPrincipal CustomUserDetails currentUser,
            HttpServletRequest httpRequest,
            Model model,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            User user = profileService.getCurrentUserEntity(currentUser.getId());
            model.addAttribute("user", user);
            model.addAttribute("profileRequest", buildProfileDto(user));
            model.addAttribute("walletTxPage",
                    walletService.getUserTransactions(user.getId(), 0, PROFILE_WALLET_PREVIEW_SIZE));
            return "profile/index";
        }

        try {
            HttpSession session = httpRequest.getSession(false);
            profileService.changePassword(currentUser.getId(), request, session != null ? session.getId() : null);
        } catch (BusinessException ex) {
            bindingResult.reject("passwordChangeError", ex.getMessage());
            User user = profileService.getCurrentUserEntity(currentUser.getId());
            model.addAttribute("user", user);
            model.addAttribute("profileRequest", buildProfileDto(user));
            model.addAttribute("walletTxPage",
                    walletService.getUserTransactions(user.getId(), 0, PROFILE_WALLET_PREVIEW_SIZE));
            return "profile/index";
        }

        redirectAttributes.addFlashAttribute("successMessage", "Đổi mật khẩu thành công.");
        return "redirect:/profile";
    }

    private void populateProfileModel(Model model, User user) {
        model.addAttribute("user", user);
        model.addAttribute("walletTxPage",
                walletService.getUserTransactions(user.getId(), 0, PROFILE_WALLET_PREVIEW_SIZE));
        if (!model.containsAttribute("profileRequest")) {
            model.addAttribute("profileRequest", buildProfileDto(user));
        }
        if (!model.containsAttribute("changePasswordRequest")) {
            model.addAttribute("changePasswordRequest", new ChangePasswordRequest());
        }
    }

    private UpdateProfileRequest buildProfileDto(User user) {
        UpdateProfileRequest dto = new UpdateProfileRequest();
        dto.setFullName(user.getFullName());
        dto.setPhone(user.getPhone());
        return dto;
    }
}
