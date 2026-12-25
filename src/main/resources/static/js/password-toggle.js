/**
 * Hàm dùng chung xử lý nút mắt Ẩn / Hiện mật khẩu cho toàn bộ ô input[type="password"]
 * có gắn thuộc tính data-password-toggle="<inputId>".
 */
document.addEventListener("DOMContentLoaded", function () {
    document.querySelectorAll("[data-password-toggle]").forEach(function (toggleBtn) {
        toggleBtn.addEventListener("click", function () {
            const targetId = toggleBtn.getAttribute("data-password-toggle");
            const input = targetId ? document.getElementById(targetId) : null;
            if (!input) {
                return;
            }

            const isHidden = input.type === "password";
            input.type = isHidden ? "text" : "password";

            const icon = toggleBtn.querySelector("i");
            if (icon) {
                icon.className = isHidden ? "bi bi-eye-slash" : "bi bi-eye";
            }
            toggleBtn.setAttribute("aria-pressed", String(isHidden));
            toggleBtn.setAttribute("aria-label", isHidden ? "Ẩn mật khẩu" : "Hiện mật khẩu");
        });
    });
});
