/**
 * Khởi tạo theme Sáng / Tối đồng bộ ngay trong <head> trước khi render CSS
 * để tránh nháy màn hình trắng khi tải lại trang hoặc chuyển trang.
 */
(function () {
    try {
        var saved = localStorage.getItem("cb_theme");
        var theme = saved === "dark" ? "dark" : "light";
        document.documentElement.setAttribute("data-theme", theme);
        document.documentElement.setAttribute("data-bs-theme", theme);
    } catch (e) {
        document.documentElement.setAttribute("data-theme", "light");
        document.documentElement.setAttribute("data-bs-theme", "light");
    }
})();
