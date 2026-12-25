package com.coursebooking.security;

import com.coursebooking.exception.RateLimitExceededException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Cấu hình bảo mật trung tâm (Spring Security):
 * - Phân quyền 3 vai trò: USER, MANAGER, ADMIN.
 * - Mã hóa mật khẩu người dùng bằng BCrypt (cost = 12).
 * - Bật CSRF và các Security Header chống XSS, Clickjacking, MIME sniffing.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class WebSecurityConfig {

    public static final String SESSION_OAUTH_ERROR = "OAUTH_LOGIN_ERROR";

    @Bean
    public PasswordEncoder passwordEncoder() {
        // Độ mạnh 12 vòng giúp tăng chi phí dò mật khẩu ngoại tuyến
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    /**
     * Đánh dấu hết hạn toàn bộ phiên đang đăng nhập của một tài khoản (trừ keepSessionId nếu có).
     */
    public static void expireUserSessions(SessionRegistry sessionRegistry, Long userId, String keepSessionId) {
        if (sessionRegistry == null || userId == null) {
            return;
        }
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            if (principal instanceof CustomUserDetails details && userId.equals(details.getId())) {
                for (SessionInformation info : sessionRegistry.getAllSessions(principal, false)) {
                    if (keepSessionId == null || !keepSessionId.equals(info.getSessionId())) {
                        info.expireNow();
                    }
                }
            }
        }
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CustomOidcUserService customOidcUserService,
            RateLimiterService rateLimiterService,
            SessionRegistry sessionRegistry) throws Exception {
        OncePerRequestFilter loginRateLimitFilter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                if ("POST".equalsIgnoreCase(request.getMethod())
                        && (request.getContextPath() + "/login").equals(request.getRequestURI())) {
                    try {
                        rateLimiterService.checkLoginAllowed(
                                request.getRemoteAddr(), request.getParameter("email"));
                    } catch (RateLimitExceededException ex) {
                        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                        String accept = request.getHeader("Accept");
                        if (accept != null && accept.contains("application/json")) {
                            response.setContentType("application/json;charset=UTF-8");
                            response.getWriter().write("{\"status\":429,\"error\":\"" + ex.getMessage() + "\"}");
                        } else {
                            response.setContentType("text/plain;charset=UTF-8");
                            response.getWriter().write(ex.getMessage());
                        }
                        return;
                    }
                }
                filterChain.doFilter(request, response);
            }
        };

        http
                .addFilterBefore(loginRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                // Miễn CSRF riêng cho endpoint webhook nhận thông báo chuyển khoản từ cổng SePay/Casso/PayOS (đã xác thực bằng secret header)
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/webhooks/vietqr"))
                .authorizeHttpRequests(auth -> auth
                        // Tài nguyên tĩnh và các trang công khai
                        .requestMatchers("/", "/login", "/register", "/forgot-password", "/verify-otp", "/reset-password",
                                "/oauth2/**", "/login/oauth2/**", "/api/webhooks/vietqr",
                                "/css/**", "/js/**", "/images/**", "/favicon.ico", "/error", "/403")
                        .permitAll()
                        // Khu vực chỉ dành cho Quản trị viên (ADMIN)
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        // Chỉ USER và MANAGER được tạo đơn đặt lịch làm khóa học (chặn tuyệt đối ADMIN)
                        .requestMatchers("/orders/new", "/orders/create").hasAnyRole("USER", "MANAGER")
                        // Thao tác xử lý đơn, cài đặt giá môn, xác nhận thanh toán và giải mã mật khẩu dành cho MANAGER hoặc ADMIN
                        .requestMatchers("/orders/*/update", "/orders/*/reveal-credentials", "/orders/*/confirm-payment", "/settings/**", "/manager/**")
                        .hasAnyRole("MANAGER", "ADMIN")
                        // Mọi đường dẫn nội bộ và tệp upload đều bắt buộc phải đăng nhập
                        .requestMatchers("/dashboard", "/orders/**", "/profile/**", "/uploads/**").authenticated()
                        .anyRequest().authenticated()
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        .usernameParameter("email")
                        .passwordParameter("password")
                        // Luôn về /dashboard sau khi đăng nhập, chỉ giữ SavedRequest khi là link nội bộ hợp lệ
                        .successHandler(customAuthenticationSuccessHandler())
                        .failureUrl("/login?error=true")
                        .permitAll()
                )
                .oauth2Login(oauth2 -> oauth2
                        .loginPage("/login")
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(customOidcUserService))
                        .successHandler(customAuthenticationSuccessHandler())
                        .failureHandler(customOAuth2FailureHandler())
                )
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout=true")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .permitAll()
                )
                .sessionManagement(sm -> sm
                        .maximumSessions(-1)
                        .sessionRegistry(sessionRegistry)
                        .expiredUrl("/login?error=true")
                )
                .exceptionHandling(ex -> ex
                        .accessDeniedHandler(customAccessDeniedHandler())
                )
                // Thiết lập Security Headers: chống clickjacking, MIME sniffing, XSS và tắt cache trình duyệt sau đăng nhập
                .headers(headers -> headers
                        .cacheControl(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .contentTypeOptions(Customizer.withDefaults())
                        .referrerPolicy(ref -> ref.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; "
                                        + "style-src 'self' https://cdn.jsdelivr.net https://fonts.googleapis.com 'unsafe-inline'; "
                                        + "font-src 'self' https://cdn.jsdelivr.net https://fonts.gstatic.com; "
                                        + "script-src 'self' https://cdn.jsdelivr.net; "
                                        + "img-src 'self' data: https://img.vietqr.io; "
                                        + "frame-ancestors 'none'"))
                );

        return http.build();
    }

    /**
     * Điều hướng sau đăng nhập theo vai trò:
     * - USER: Bắt buộc luôn vào thẳng /dashboard (xóa SavedRequest cũ nếu có).
     * - MANAGER / ADMIN: Linh hoạt quay lại SavedRequest hợp lệ (vd: /orders/5, /admin/users);
     *   nếu không có thì vào thẳng /dashboard.
     */
    @Bean
    public AuthenticationSuccessHandler customAuthenticationSuccessHandler() {
        RequestCache requestCache = new HttpSessionRequestCache();
        SavedRequestAwareAuthenticationSuccessHandler handler = new SavedRequestAwareAuthenticationSuccessHandler() {
            @Override
            public void onAuthenticationSuccess(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    Authentication authentication) throws ServletException, IOException {
                SavedRequest saved = requestCache.getRequest(request, response);
                boolean isCustomerUser = authentication != null && authentication.getAuthorities().stream()
                        .anyMatch(auth -> "ROLE_USER".equals(auth.getAuthority()));

                if (isCustomerUser) {
                    // Khách hàng (USER) sau khi đăng nhập luôn vào thẳng /dashboard
                    if (saved != null) {
                        requestCache.removeRequest(request, response);
                    }
                    clearAuthenticationAttributes(request);
                    getRedirectStrategy().sendRedirect(request, response, "/dashboard");
                    return;
                }

                if (saved != null && isValidInternalPageRequest(saved, request.getContextPath())) {
                    super.onAuthenticationSuccess(request, response, authentication);
                    return;
                }
                if (saved != null) {
                    requestCache.removeRequest(request, response);
                }
                clearAuthenticationAttributes(request);
                getRedirectStrategy().sendRedirect(request, response, "/dashboard");
            }
        };
        handler.setRequestCache(requestCache);
        handler.setDefaultTargetUrl("/dashboard");
        handler.setAlwaysUseDefaultTargetUrl(false);
        return handler;
    }

    private boolean isValidInternalPageRequest(SavedRequest saved, String contextPath) {
        if (!"GET".equalsIgnoreCase(saved.getMethod())) {
            return false;
        }
        try {
            String path = URI.create(saved.getRedirectUrl()).getPath();
            if (path == null) {
                return false;
            }
            if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
                path = path.substring(contextPath.length());
            }
            // Loại bỏ các đường dẫn rác/tĩnh như /.well-known/... hoặc endpoint hành động
            if (path.endsWith("/reveal-credentials") || path.endsWith("/update")
                    || path.endsWith("/cancel") || path.endsWith("/confirm-payment")) {
                return false;
            }
            return "/dashboard".equals(path)
                    || "/profile".equals(path)
                    || path.startsWith("/profile/")
                    || path.startsWith("/orders/")
                    || path.startsWith("/admin/")
                    || path.startsWith("/settings/")
                    || path.startsWith("/manager/");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * Xử lý lỗi đăng nhập Google OAuth2 an toàn (không lộ token/chi tiết kỹ thuật ra giao diện).
     */
    @Bean
    public AuthenticationFailureHandler customOAuth2FailureHandler() {
        return (request, response, exception) -> {
            String message = "Đăng nhập Google không thành công. Vui lòng thử lại hoặc đăng nhập bằng email.";
            if (exception instanceof OAuth2AuthenticationException oauthEx
                    && oauthEx.getError() != null
                    && oauthEx.getError().getDescription() != null
                    && !oauthEx.getError().getDescription().isBlank()) {
                String code = oauthEx.getError().getErrorCode();
                if ("email_not_verified".equals(code) || "account_locked".equals(code)) {
                    message = oauthEx.getError().getDescription();
                }
            }
            request.getSession(true).setAttribute(SESSION_OAUTH_ERROR, message);
            response.sendRedirect(request.getContextPath() + "/login?oauthError=true");
        };
    }

    /**
     * Xử lý lỗi 403 tách biệt cho trang HTML và lời gọi AJAX JSON.
     */
    @Bean
    public AccessDeniedHandler customAccessDeniedHandler() {
        return (request, response, accessDeniedException) -> {
            String acceptHeader = request.getHeader("Accept");
            if (acceptHeader != null && acceptHeader.contains("application/json")) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"error\":\"Bạn không có quyền thực hiện thao tác này.\"}");
            } else {
                String uri = request.getRequestURI();
                if (uri != null && (uri.endsWith("/orders/new") || uri.endsWith("/orders/create"))) {
                    request.setAttribute("deniedReason", "Tài khoản Quản trị viên không có chức năng đặt lịch làm khóa học.");
                }
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                request.getRequestDispatcher("/403").forward(request, response);
            }
        };
    }
}
