package com.coursebooking.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Điều hướng trang chủ giới thiệu quy trình 3 bước và trang thông báo lỗi phân quyền 403.
 */
@Controller
public class HomeController {

    @GetMapping("/")
    public String index() {
        return "index";
    }

    @RequestMapping("/403")
    public String accessDenied(HttpServletRequest request, HttpServletResponse response, Model model) {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        Object reason = request.getAttribute("deniedReason");
        String message = reason instanceof String s && !s.isBlank()
                ? s
                : "Bạn không có quyền truy cập chức năng hoặc tài nguyên này.";
        model.addAttribute("statusCode", 403);
        model.addAttribute("errorTitle", "Truy cập bị từ chối");
        model.addAttribute("errorMessage", message);
        return "error/error";
    }
}
