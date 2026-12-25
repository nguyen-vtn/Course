package com.coursebooking.security;

import com.coursebooking.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Tùy biến OidcUserService để ánh xạ tài khoản Google OAuth2 về CustomUserDetails (principal = email).
 * Tuyệt đối không ghi log access token hoặc id token nhạy cảm.
 */
@Service
public class CustomOidcUserService extends OidcUserService {

    private final GoogleOAuthAccountService googleOAuthAccountService;

    public CustomOidcUserService(GoogleOAuthAccountService googleOAuthAccountService) {
        this.googleOAuthAccountService = googleOAuthAccountService;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = super.loadUser(userRequest);
        String email = oidcUser.getEmail();
        Boolean emailVerified = oidcUser.getEmailVerified();
        String fullName = oidcUser.getFullName();
        return buildPrincipalFromOidcClaims(
                email, emailVerified, fullName, oidcUser.getIdToken(), oidcUser.getUserInfo(), oidcUser.getAttributes());
    }

    public CustomUserDetails buildPrincipalFromOidcClaims(
            String email,
            Boolean emailVerified,
            String fullName,
            OidcIdToken idToken,
            OidcUserInfo userInfo) {
        Map<String, Object> attrs = new HashMap<>();
        if (idToken != null && idToken.getClaims() != null) {
            attrs.putAll(idToken.getClaims());
        }
        if (email != null) {
            attrs.putIfAbsent("email", email);
        }
        if (emailVerified != null) {
            attrs.putIfAbsent("email_verified", emailVerified);
        }
        if (fullName != null) {
            attrs.putIfAbsent("name", fullName);
        }
        return buildPrincipalFromOidcClaims(email, emailVerified, fullName, idToken, userInfo, attrs);
    }

    private CustomUserDetails buildPrincipalFromOidcClaims(
            String email,
            Boolean emailVerified,
            String fullName,
            OidcIdToken idToken,
            OidcUserInfo userInfo,
            Map<String, Object> attributes) {
        String ipAddress = null;
        String userAgent = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest req = attrs.getRequest();
            ipAddress = req.getRemoteAddr();
            userAgent = req.getHeader("User-Agent");
        }

        User user = googleOAuthAccountService.resolveOrCreateGoogleUser(
                email, emailVerified, fullName, ipAddress, userAgent);
        return new CustomUserDetails(user, idToken, userInfo, attributes);
    }
}
