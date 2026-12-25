/**
 * Điều khiển các khối thu gọn/mở rộng trên Dashboard (tự thu gọn khối xu hướng/48h khi xem tab lịch sử)
 * và vẽ biểu đồ Chart.js đường mềm màu xanh lá thích ứng cả Light & Dark Mode.
 */
document.addEventListener("DOMContentLoaded", function () {
    function setupCollapsibleSection(options) {
        const collapseEl = document.getElementById(options.collapseId);
        const toggleBtn = document.getElementById(options.btnId);
        const toggleLabel = document.getElementById(options.labelId);
        const toggleIcon = document.getElementById(options.iconId);

        if (!collapseEl || !toggleBtn) {
            return;
        }

        function syncButtonUi(isCollapsed) {
            toggleBtn.setAttribute("aria-expanded", String(!isCollapsed));
            if (toggleLabel) {
                toggleLabel.textContent = isCollapsed ? "Mở rộng" : "Thu gọn";
            }
            if (toggleIcon) {
                toggleIcon.className = isCollapsed ? "bi bi-chevron-down" : "bi bi-chevron-up";
            }
        }

        const defaultCollapsed = collapseEl.getAttribute("data-default-collapsed") === "true";
        let initialCollapsed;
        if (defaultCollapsed) {
            // Ở các tab lịch sử (Hoàn thành / Đã hủy / Tất cả): luôn mặc định thu gọn
            initialCollapsed = true;
        } else {
            initialCollapsed = localStorage.getItem(options.storageKey) === "true";
        }

        if (initialCollapsed) {
            collapseEl.classList.remove("show");
        } else {
            collapseEl.classList.add("show");
        }
        syncButtonUi(initialCollapsed);

        collapseEl.addEventListener("hidden.bs.collapse", function () {
            if (!defaultCollapsed && options.storageKey) {
                localStorage.setItem(options.storageKey, "true");
            }
            syncButtonUi(true);
        });

        collapseEl.addEventListener("shown.bs.collapse", function () {
            if (!defaultCollapsed && options.storageKey) {
                localStorage.setItem(options.storageKey, "false");
            }
            syncButtonUi(false);
            if (typeof options.onShown === "function") {
                options.onShown();
            }
        });
    }

    let chartInstance = null;

    // 1. Thu gọn / Mở rộng khối Tổng quan 3 cột (ADMIN)
    setupCollapsibleSection({
        collapseId: "dashboardStatsCollapse",
        btnId: "btnToggleStats",
        labelId: "btnToggleStatsLabel",
        iconId: "btnToggleStatsIcon",
        storageKey: "cb_dashboard_stats_collapsed"
    });

    // 2. Thu gọn / Mở rộng khối Xu hướng 7 ngày & Hoạt động mới nhất (ADMIN & MANAGER)
    setupCollapsibleSection({
        collapseId: "dashboardTrendCollapse",
        btnId: "btnToggleTrend",
        labelId: "btnToggleTrendLabel",
        iconId: "btnToggleTrendIcon",
        storageKey: "cb_dashboard_trend_collapsed",
        onShown: function () {
            if (chartInstance) {
                chartInstance.resize();
            }
        }
    });

    // 3. Vẽ biểu đồ Chart.js đường mềm màu xanh lá
    const canvas = document.getElementById("dashboardTrendChart");
    if (!canvas || typeof Chart === "undefined") {
        return;
    }

    let labels = [];
    let values = [];
    try {
        labels = JSON.parse(canvas.getAttribute("data-labels") || "[]");
        values = JSON.parse(canvas.getAttribute("data-values") || "[]");
    } catch (e) {
        labels = [];
        values = [];
    }

    const isCurrency = canvas.getAttribute("data-is-currency") === "true";
    const ctx = canvas.getContext("2d");
    const gradient = ctx.createLinearGradient(0, 0, 0, 200);
    gradient.addColorStop(0, "rgba(16, 185, 129, 0.28)");
    gradient.addColorStop(1, "rgba(16, 185, 129, 0.01)");

    function getChartPalette() {
        const isDark = document.documentElement.getAttribute("data-theme") === "dark";
        return {
            tick: isDark ? "#A8A196" : "#665F55",
            grid: isDark ? "rgba(240, 235, 225, 0.10)" : "rgba(45, 42, 38, 0.10)",
            axisBorder: isDark ? "rgba(240, 235, 225, 0.22)" : "rgba(45, 42, 38, 0.25)",
            pointBorder: isDark ? "#262421" : "#FFFDF7"
        };
    }

    const palette = getChartPalette();
    chartInstance = new Chart(ctx, {
        type: "line",
        data: {
            labels: labels,
            datasets: [{
                label: canvas.getAttribute("data-series-label") || "Hoạt động",
                data: values,
                borderColor: "#10B981",
                backgroundColor: gradient,
                borderWidth: 2.5,
                tension: 0.38,
                fill: true,
                pointRadius: 3.5,
                pointHoverRadius: 5.5,
                pointBackgroundColor: "#10B981",
                pointBorderColor: palette.pointBorder,
                pointBorderWidth: 1.5
            }]
        },
        options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: {
                legend: { display: false },
                tooltip: {
                    backgroundColor: "#0F172A",
                    padding: 10,
                    cornerRadius: 8,
                    callbacks: {
                        label: function (context) {
                            const val = context.parsed.y || 0;
                            if (isCurrency) {
                                return " Doanh thu: " + Number(val).toLocaleString("vi-VN") + " VNĐ";
                            }
                            return " Số đơn: " + val;
                        }
                    }
                }
            },
            scales: {
                x: {
                    border: { display: true, color: palette.axisBorder },
                    grid: { display: false },
                    ticks: { color: palette.tick, font: { size: 11 } }
                },
                y: {
                    beginAtZero: true,
                    suggestedMax: isCurrency ? 50000 : 5,
                    border: { display: true, color: palette.axisBorder },
                    ticks: {
                        precision: 0,
                        color: palette.tick,
                        font: { size: 11 },
                        callback: function (value) {
                            return isCurrency ? Number(value).toLocaleString("vi-VN") + "đ" : value;
                        }
                    },
                    grid: { color: palette.grid }
                }
            }
        }
    });

    window.addEventListener("cb-theme-change", function () {
        const nextPalette = getChartPalette();
        chartInstance.options.scales.x.ticks.color = nextPalette.tick;
        chartInstance.options.scales.x.border.color = nextPalette.axisBorder;
        chartInstance.options.scales.y.ticks.color = nextPalette.tick;
        chartInstance.options.scales.y.grid.color = nextPalette.grid;
        chartInstance.options.scales.y.border.color = nextPalette.axisBorder;
        chartInstance.data.datasets[0].pointBorderColor = nextPalette.pointBorder;
        chartInstance.update("none");
    });
});
