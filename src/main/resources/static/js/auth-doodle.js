/**
 * Hỗ trợ thao tác phím tắt (Enter/Space) cho công tắc lật 3D và đồng bộ URL /login <-> /register.
 */
document.addEventListener("DOMContentLoaded", function () {
    const flipToggle = document.getElementById("doodle-flip");
    const switchLabel = document.querySelector(".doodle-switch-label");
    if (!flipToggle) {
        return;
    }

    if (switchLabel) {
        switchLabel.addEventListener("keydown", function (e) {
            if (e.key === "Enter" || e.key === " ") {
                e.preventDefault();
                flipToggle.checked = !flipToggle.checked;
                flipToggle.dispatchEvent(new Event("change"));
            }
        });
    }

    flipToggle.addEventListener("change", function () {
        const isRegister = flipToggle.checked;
        if (window.history && typeof window.history.replaceState === "function") {
            window.history.replaceState(null, "", isRegister ? "/register" : "/login");
        }
        document.title = (isRegister ? "Đăng ký tài khoản" : "Đăng nhập") + " | CourseBook";
    });
});
