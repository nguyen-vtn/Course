/**
 * Xử lý tương tác trang Nhật ký kiểm toán hệ thống:
 * - Sao chép nhanh địa chỉ IP khi bấm vào.
 * - Nạp thông tin vào Offcanvas Drawer chi tiết (dùng textContent để chống XSS).
 */
document.addEventListener("DOMContentLoaded", function () {
    // 1. Copy nhanh địa chỉ IP
    document.querySelectorAll("[data-copy-ip]").forEach(function (btn) {
        btn.addEventListener("click", function () {
            const ip = btn.getAttribute("data-copy-ip");
            if (!ip) {
                return;
            }
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(ip).then(function () {
                    if (window.cbShowToast) {
                        window.cbShowToast("Đã sao chép IP: " + ip, "success");
                    }
                });
            }
        });
    });

    // 1b. Phản hồi toast + khóa bấm đúp ngắn cho nút Xuất CSV
    document.querySelectorAll('a[href*="/admin/audit-logs/export"]').forEach(function (link) {
        link.addEventListener("click", function (event) {
            if (link.getAttribute("data-exporting") === "true") {
                event.preventDefault();
                return;
            }
            link.setAttribute("data-exporting", "true");
            link.classList.add("disabled");
            link.setAttribute("aria-busy", "true");
            if (window.cbShowToast) {
                window.cbShowToast("Đang xuất tệp CSV...", "info");
            }
            setTimeout(function () {
                link.removeAttribute("data-exporting");
                link.classList.remove("disabled");
                link.removeAttribute("aria-busy");
            }, 1500);
        });
    });

    // 2. Điền dữ liệu vào Drawer chi tiết sự kiện
    const drawerLogId = document.getElementById("drawerLogId");
    const drawerActionBadge = document.getElementById("drawerActionBadge");
    const drawerTime = document.getElementById("drawerTime");
    const drawerRisk = document.getElementById("drawerRisk");
    const drawerActorName = document.getElementById("drawerActorName");
    const drawerActorEmail = document.getElementById("drawerActorEmail");
    const drawerActorRole = document.getElementById("drawerActorRole");
    const drawerTargetLink = document.getElementById("drawerTargetLink");
    const drawerTargetText = document.getElementById("drawerTargetText");
    const drawerIp = document.getElementById("drawerIp");
    const drawerUa = document.getElementById("drawerUa");
    const drawerDetail = document.getElementById("drawerDetail");
    const drawerRaw = document.getElementById("drawerRaw");

    document.querySelectorAll(".cb-open-audit-drawer").forEach(function (btn) {
        btn.addEventListener("click", function () {
            if (drawerLogId) drawerLogId.textContent = "Mã log #" + (btn.getAttribute("data-log-id") || "");
            if (drawerActionBadge) {
                drawerActionBadge.textContent = btn.getAttribute("data-log-action") || "";
                drawerActionBadge.className = "cb-badge " + (btn.getAttribute("data-log-badge-class") || "cb-audit-blue");
            }
            if (drawerTime) drawerTime.textContent = btn.getAttribute("data-log-time") || "-";
            if (drawerRisk) drawerRisk.textContent = btn.getAttribute("data-log-risk") || "-";
            if (drawerActorName) drawerActorName.textContent = btn.getAttribute("data-log-actor-name") || "-";
            if (drawerActorEmail) drawerActorEmail.textContent = btn.getAttribute("data-log-actor-email") || "-";
            if (drawerActorRole) drawerActorRole.textContent = btn.getAttribute("data-log-actor-role") || "-";
            if (drawerIp) drawerIp.textContent = btn.getAttribute("data-log-ip") || "Không rõ";
            if (drawerUa) drawerUa.textContent = btn.getAttribute("data-log-ua") || "Không có thông tin";
            if (drawerDetail) drawerDetail.textContent = btn.getAttribute("data-log-detail") || "-";
            if (drawerRaw) drawerRaw.textContent = btn.getAttribute("data-log-raw") || "(trống)";

            const target = btn.getAttribute("data-log-target") || "-";
            const orderUrl = btn.getAttribute("data-log-order-url") || "";
            if (drawerTargetLink && drawerTargetText) {
                if (orderUrl) {
                    drawerTargetLink.setAttribute("href", orderUrl);
                    drawerTargetLink.textContent = target;
                    drawerTargetLink.classList.remove("d-none");
                    drawerTargetText.classList.add("d-none");
                } else {
                    drawerTargetText.textContent = target;
                    drawerTargetText.classList.remove("d-none");
                    drawerTargetLink.classList.add("d-none");
                }
            }
        });
    });
});
