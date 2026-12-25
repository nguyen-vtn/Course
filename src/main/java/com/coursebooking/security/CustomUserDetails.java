package com.coursebooking.security;

import com.coursebooking.entity.User;
import com.coursebooking.enums.Role;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Đối tượng thông tin xác thực người dùng lưu trong SecurityContext cho cả đăng nhập thường và Google OAuth2.
 * Luôn map getName() / getUsername() về đúng email để đồng bộ toàn bộ Controller, Audit Log và Ví.
 */
public class CustomUserDetails implements UserDetails, OidcUser {

    private final Long id;
    private final String fullName;
    private final String email;
    private final String passwordHash;
    private final Role role;
    private final String avatarPath;
    private final String phone;
    private final boolean active;
    private final OidcIdToken idToken;
    private final OidcUserInfo userInfo;
    private final Map<String, Object> attributes;

    public CustomUserDetails(User user) {
        this(user, null, null, Map.of("email", user.getEmail()));
    }

    public CustomUserDetails(User user, OidcIdToken idToken, OidcUserInfo userInfo, Map<String, Object> attributes) {
        this.id = user.getId();
        this.fullName = user.getFullName();
        this.email = user.getEmail();
        this.passwordHash = user.getPasswordHash();
        this.role = user.getRole();
        this.avatarPath = user.getAvatarPath();
        this.phone = user.getPhone();
        this.active = user.isActive();
        this.idToken = idToken;
        this.userInfo = userInfo;
        this.attributes = attributes != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(attributes))
                : Map.of("email", user.getEmail());
    }

    public Long getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public Role getRole() {
        return role;
    }

    public String getAvatarPath() {
        return avatarPath;
    }

    public String getPhone() {
        return phone;
    }

    /**
     * Lấy chữ cái đầu in hoa của họ tên làm ảnh đại diện mặc định khi chưa upload avatar.
     */
    public String getInitials() {
        if (fullName == null || fullName.isBlank()) {
            return "U";
        }
        String trimmed = fullName.trim();
        return String.valueOf(Character.toUpperCase(trimmed.charAt(0)));
    }

    public boolean isStaff() {
        return role == Role.MANAGER || role == Role.ADMIN;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.getAuthority()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return active;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }

    @Override
    public String getName() {
        // Bắt buộc trả về email (không để numeric Google sub)
        return email;
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Map<String, Object> getClaims() {
        return idToken != null ? idToken.getClaims() : attributes;
    }

    @Override
    public OidcUserInfo getUserInfo() {
        return userInfo;
    }

    @Override
    public OidcIdToken getIdToken() {
        return idToken;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CustomUserDetails that)) {
            return false;
        }
        return id != null && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
