/**
 * Điều khiển nút thu gọn Sidebar trên Desktop và chuyển đổi giao diện Sáng / Tối (Light / Dark Mode).
 */
document.addEventListener("DOMContentLoaded", function () {
    // 1. Thu gọn / Mở rộng Sidebar Desktop
    const SIDEBAR_KEY = "cb_sidebar_collapsed";
    const toggleBtn = document.getElementById("btnSidebarCollapse");

    if (localStorage.getItem(SIDEBAR_KEY) === "true") {
        document.body.classList.add("cb-sidebar-collapsed");
    }

    if (toggleBtn) {
        toggleBtn.addEventListener("click", function () {
            const collapsed = document.body.classList.toggle("cb-sidebar-collapsed");
            localStorage.setItem(SIDEBAR_KEY, String(collapsed));
        });
    }

    // 2. Chuyển đổi Sáng / Tối (hỗ trợ cả công tắc checkbox Galahhad lẫn button cũ)
    const THEME_KEY = "cb_theme";
    const themeToggle = document.getElementById("btnThemeToggle");
    const themeToggleLabel = document.getElementById("btnThemeToggleLabel");
    const themeIcon = document.getElementById("btnThemeToggleIcon");

    function applyTheme(theme) {
        const normalized = theme === "dark" ? "dark" : "light";
        const isDark = normalized === "dark";
        document.documentElement.setAttribute("data-theme", normalized);
        document.documentElement.setAttribute("data-bs-theme", normalized);
        if (themeIcon) {
            themeIcon.className = isDark ? "bi bi-sun-fill text-warning" : "bi bi-moon-stars";
        }
        const titleText = isDark ? "Chuyển sang giao diện Sáng" : "Chuyển sang giao diện Tối";
        if (themeToggle) {
            if (themeToggle.type === "checkbox") {
                themeToggle.checked = isDark;
                themeToggle.setAttribute("aria-checked", String(isDark));
            }
            themeToggle.setAttribute("title", titleText);
        }
        if (themeToggleLabel) {
            themeToggleLabel.setAttribute("title", titleText);
        }
    }

    const currentTheme = document.documentElement.getAttribute("data-theme") || "light";
    applyTheme(currentTheme);

    if (themeToggle) {
        if (themeToggle.type === "checkbox") {
            themeToggle.addEventListener("change", function () {
                const nextTheme = themeToggle.checked ? "dark" : "light";
                localStorage.setItem(THEME_KEY, nextTheme);
                applyTheme(nextTheme);
                window.dispatchEvent(new CustomEvent("cb-theme-change", { detail: { theme: nextTheme } }));
            });
        } else {
            themeToggle.addEventListener("click", function () {
                const isDark = document.documentElement.getAttribute("data-theme") === "dark";
                const nextTheme = isDark ? "light" : "dark";
                localStorage.setItem(THEME_KEY, nextTheme);
                applyTheme(nextTheme);
                window.dispatchEvent(new CustomEvent("cb-theme-change", { detail: { theme: nextTheme } }));
            });
        }
    }

    // 2b. Khởi tạo glider trượt động cho nhóm Segmented Pill Tabs (.cb-glider-tabs)
    function initGliderTabs() {
        const groups = document.querySelectorAll(".cb-glider-tabs");
        if (!groups.length) {
            return;
        }

        function updateGroup(group, animate) {
            const glider = group.querySelector(".cb-glider");
            const activeTab = group.querySelector(".cb-glider-tab.active") || group.querySelector(".cb-glider-tab");
            if (!glider || !activeTab) {
                return;
            }
            if (animate) {
                glider.classList.add("cb-glider-animated");
            } else {
                glider.classList.remove("cb-glider-animated");
            }
            glider.style.width = activeTab.offsetWidth + "px";
            glider.style.transform = "translateX(" + activeTab.offsetLeft + "px)";
        }

        groups.forEach(function (group) {
            updateGroup(group, false);
            group.querySelectorAll(".cb-glider-tab").forEach(function (tab) {
                tab.addEventListener("click", function () {
                    const href = tab.getAttribute("href") || "";
                    if (href.startsWith("#")) {
                        group.querySelectorAll(".cb-glider-tab").forEach(function (el) {
                            el.classList.remove("active");
                        });
                        tab.classList.add("active");
                        updateGroup(group, true);
                    }
                });
            });
        });

        window.addEventListener("load", function () {
            groups.forEach(function (g) { updateGroup(g, false); });
        });
        if (document.fonts && document.fonts.ready) {
            document.fonts.ready.then(function () {
                groups.forEach(function (g) { updateGroup(g, false); });
            });
        }
        window.addEventListener("resize", function () {
            groups.forEach(function (g) { updateGroup(g, false); });
        });
    }

    initGliderTabs();

    // 3. Đóng Offcanvas mobile nếu đang mở trước khi bật Modal Cài đặt giá môn hoặc Modal Nạp ví
    const pricingModal = document.getElementById("pricingModal");
    const walletTopupModal = document.getElementById("walletTopupModal");
    const mobileSidebar = document.getElementById("mobileSidebar");
    [pricingModal, walletTopupModal].forEach(function (modalEl) {
        if (modalEl && mobileSidebar && typeof bootstrap !== "undefined") {
            modalEl.addEventListener("show.bs.modal", function () {
                const offcanvas = bootstrap.Offcanvas.getInstance(mobileSidebar);
                if (offcanvas) {
                    offcanvas.hide();
                }
            });
        }
    });

    // 3a. Modal Nạp tiền vào ví tự động qua VietQR (SEVQR NAP...) + polling trạng thái 2.5s
    if (walletTopupModal) {
        const topupLoadingBox = document.getElementById("topupLoadingBox");
        const topupContentBox = document.getElementById("topupContentBox");
        const topupSuccessBanner = document.getElementById("topupSuccessBanner");
        const topupErrorBox = document.getElementById("topupErrorBox");
        const topupQrImg = document.getElementById("topupQrImg");
        const topupBankName = document.getElementById("topupBankName");
        const topupAccountNo = document.getElementById("topupAccountNo");
        const topupAccountName = document.getElementById("topupAccountName");
        const topupAddInfo = document.getElementById("topupAddInfo");
        const topupTimerEl = document.getElementById("topupCountdownTimer");
        const topupStatusText = document.getElementById("topupPollStatusText");
        const topupReceivedEl = document.getElementById("topupReceivedAmount");
        const topupNewBalanceEl = document.getElementById("topupNewBalance");
        const btnTopupNewCode = document.getElementById("btnTopupNewCode");
        const btnCopyTopupAccount = document.getElementById("btnCopyTopupAccount");
        const btnCopyTopupAddInfo = document.getElementById("btnCopyTopupAddInfo");
        const presetButtons = walletTopupModal.querySelectorAll(".cb-topup-preset");

        let topupBaseQrUrl = "";
        let topupTransferCode = "";
        let topupExpiresAt = 0;
        let topupPollId = null;
        let topupTimerId = null;

        function stopTopupTimers() {
            if (topupPollId !== null) {
                clearInterval(topupPollId);
                topupPollId = null;
            }
            if (topupTimerId !== null) {
                clearInterval(topupTimerId);
                topupTimerId = null;
            }
        }

        function setTopupPreset(amount) {
            presetButtons.forEach(function (btn) {
                const active = (btn.getAttribute("data-amount") || "") === amount;
                btn.classList.toggle("active", active);
                btn.classList.toggle("btn-primary", active);
                btn.classList.toggle("btn-outline-secondary", !active);
            });
            if (!topupBaseQrUrl || !topupQrImg) {
                return;
            }
            topupQrImg.src = amount
                ? topupBaseQrUrl + (topupBaseQrUrl.indexOf("?") >= 0 ? "&" : "?") + "amount=" + encodeURIComponent(amount)
                : topupBaseQrUrl;
        }

        function copyTopupText(text, label) {
            if (!text || !navigator.clipboard || !navigator.clipboard.writeText) {
                return;
            }
            navigator.clipboard.writeText(text).then(function () {
                if (window.cbShowToast) {
                    window.cbShowToast("Đã sao chép " + label + "!", "success");
                }
            }).catch(function () {
                // Bỏ qua nếu trình duyệt chặn clipboard
            });
        }

        function startTopupCountdown() {
            if (!topupTimerEl || topupExpiresAt <= 0) {
                return;
            }
            function tick() {
                const rem = topupExpiresAt - Date.now();
                if (rem <= 0) {
                    topupTimerEl.textContent = "Hết hạn";
                    topupTimerEl.classList.add("text-danger");
                    if (topupStatusText) {
                        topupStatusText.textContent = "Mã đã hết hạn — bấm Tạo mã mới";
                    }
                    stopTopupTimers();
                    return;
                }
                topupTimerEl.classList.remove("text-danger");
                const sec = Math.ceil(rem / 1000);
                topupTimerEl.textContent = String(Math.floor(sec / 60)).padStart(2, "0") + ":" + String(sec % 60).padStart(2, "0");
            }
            tick();
            topupTimerId = setInterval(tick, 1000);
        }

        function pollTopupStatus() {
            if (!topupTransferCode) {
                return;
            }
            fetch("/api/wallet/topup/" + encodeURIComponent(topupTransferCode) + "/status", {
                headers: { "Accept": "application/json" }
            })
                .then(function (resp) {
                    return resp.ok ? resp.json() : null;
                })
                .then(function (data) {
                    if (!data) {
                        return;
                    }
                    if (data.completed === true) {
                        stopTopupTimers();
                        if (topupContentBox) {
                            topupContentBox.classList.add("d-none");
                        }
                        if (topupSuccessBanner) {
                            topupSuccessBanner.classList.remove("d-none");
                        }
                        if (topupReceivedEl && data.receivedAmount) {
                            topupReceivedEl.textContent = data.receivedAmount;
                        }
                        if (topupNewBalanceEl && data.newBalance) {
                            topupNewBalanceEl.textContent = data.newBalance;
                        }
                        if (data.newBalance) {
                            document.querySelectorAll(".cb-balance-amount").forEach(function (el) {
                                el.textContent = data.newBalance;
                            });
                        }
                        if (window.cbShowToast) {
                            window.cbShowToast("Nạp tiền thành công +" + (data.receivedAmount || ""), "success");
                        }
                    } else if (data.expired === true) {
                        stopTopupTimers();
                        if (topupStatusText) {
                            topupStatusText.textContent = "Mã đã hết hạn — bấm Tạo mã mới";
                        }
                    }
                })
                .catch(function () {
                    // Bỏ qua lỗi mạng tạm thời
                });
        }

        function loadTopupCode(forceNew) {
            stopTopupTimers();
            if (topupErrorBox) {
                topupErrorBox.classList.add("d-none");
            }
            if (topupSuccessBanner) {
                topupSuccessBanner.classList.add("d-none");
            }
            if (topupContentBox) {
                topupContentBox.classList.add("d-none");
            }
            if (topupLoadingBox) {
                topupLoadingBox.classList.remove("d-none");
            }
            const headers = {
                "Accept": "application/json",
                "Content-Type": "application/x-www-form-urlencoded"
            };
            const csrfMeta = document.querySelector('meta[name="_csrf"]');
            const csrfHeaderMeta = document.querySelector('meta[name="_csrf_header"]');
            if (csrfMeta && csrfHeaderMeta) {
                headers[csrfHeaderMeta.getAttribute("content")] = csrfMeta.getAttribute("content");
            }
            fetch("/api/wallet/topup/create", {
                method: "POST",
                headers: headers,
                body: "forceNew=" + String(Boolean(forceNew))
            })
                .then(function (resp) {
                    if (!resp.ok) {
                        throw new Error("Không thể tạo mã nạp ví. Vui lòng thử lại.");
                    }
                    return resp.json();
                })
                .then(function (data) {
                    topupTransferCode = data.transferCode || "";
                    topupBaseQrUrl = data.qrUrl || "";
                    topupExpiresAt = Number(data.expiresAtEpochMs || "0");
                    if (topupBankName) {
                        topupBankName.textContent = data.bankName || "";
                    }
                    if (topupAccountNo) {
                        topupAccountNo.textContent = data.accountNo || "";
                    }
                    if (topupAccountName) {
                        topupAccountName.textContent = data.accountName || "";
                    }
                    if (topupAddInfo) {
                        topupAddInfo.textContent = data.addInfo || "";
                    }
                    if (topupStatusText) {
                        topupStatusText.textContent = "Đang chờ xác nhận tự động...";
                    }
                    setTopupPreset("");
                    if (topupLoadingBox) {
                        topupLoadingBox.classList.add("d-none");
                    }
                    if (topupContentBox) {
                        topupContentBox.classList.remove("d-none");
                    }
                    startTopupCountdown();
                    topupPollId = setInterval(pollTopupStatus, 2500);
                })
                .catch(function (err) {
                    if (topupLoadingBox) {
                        topupLoadingBox.classList.add("d-none");
                    }
                    if (topupErrorBox) {
                        topupErrorBox.textContent = err.message || "Không thể tạo mã nạp ví.";
                        topupErrorBox.classList.remove("d-none");
                    }
                });
        }

        walletTopupModal.addEventListener("show.bs.modal", function () {
            loadTopupCode(false);
        });
        walletTopupModal.addEventListener("hidden.bs.modal", function () {
            stopTopupTimers();
        });
        if (btnTopupNewCode) {
            btnTopupNewCode.addEventListener("click", function () {
                loadTopupCode(true);
            });
        }
        presetButtons.forEach(function (btn) {
            btn.addEventListener("click", function () {
                setTopupPreset(btn.getAttribute("data-amount") || "");
            });
        });
        if (btnCopyTopupAccount) {
            btnCopyTopupAccount.addEventListener("click", function () {
                copyTopupText(topupAccountNo ? topupAccountNo.textContent : "", "số tài khoản");
            });
        }
        if (btnCopyTopupAddInfo) {
            btnCopyTopupAddInfo.addEventListener("click", function () {
                copyTopupText(topupAddInfo ? topupAddInfo.textContent : "", "nội dung chuyển khoản");
            });
        }
    }

    // 3b. Khi bấm mở chuông thông báo -> gọi POST /api/notifications/mark-seen (lưu DB, mất badge đỏ kể cả sau F5)
    const notifWrap = document.getElementById("notificationDropdownWrap");
    if (notifWrap) {
        notifWrap.addEventListener("show.bs.dropdown", function () {
            const bellBadge = document.getElementById("notificationBellBadge");
            const headerStatus = document.getElementById("notificationHeaderStatus");
            if (!bellBadge || bellBadge.classList.contains("d-none")) {
                return;
            }
            const csrfMeta = document.querySelector('meta[name="_csrf"]');
            const csrfHeaderMeta = document.querySelector('meta[name="_csrf_header"]');
            const headers = { "Accept": "application/json" };
            if (csrfMeta && csrfHeaderMeta) {
                headers[csrfHeaderMeta.getAttribute("content")] = csrfMeta.getAttribute("content");
            }
            fetch("/api/notifications/mark-seen", {
                method: "POST",
                headers: headers
            })
                .then(function (resp) {
                    if (!resp.ok) {
                        return;
                    }
                    bellBadge.classList.add("d-none");
                    if (headerStatus) {
                        headerStatus.className = "cb-readonly-badge";
                        headerStatus.textContent = "Đã xem tất cả";
                    }
                })
                .catch(function () {
                    // Không xóa badge nếu request thất bại
                });
        });
    }

    // 4. Tự động kích hoạt Toast thông báo góc trên phải (kể cả sau reload từ AJAX modal)
    if (typeof bootstrap !== "undefined" && bootstrap.Toast) {
        document.querySelectorAll('[data-cb-auto-toast="true"]').forEach(function (toastEl) {
            const toast = new bootstrap.Toast(toastEl, { autohide: true });
            toast.show();
        });
    }

    // Hàm tạo Toast động an toàn (dùng textContent, tránh XSS)
    window.cbShowToast = function (message, type) {
        if (!message) {
            return;
        }
        let container = document.getElementById("cbToastContainer");
        if (!container) {
            container = document.createElement("div");
            container.id = "cbToastContainer";
            container.className = "toast-container cb-toast-container position-fixed top-0 end-0 p-3";
            container.setAttribute("aria-live", "polite");
            container.setAttribute("aria-atomic", "true");
            document.body.appendChild(container);
        }

        const tone = type === "danger" ? "danger" : (type === "info" ? "info" : "success");
        const iconClass = tone === "danger"
            ? "bi bi-exclamation-triangle-fill text-danger flex-shrink-0 mt-1"
            : (tone === "info"
                ? "bi bi-info-circle-fill text-primary flex-shrink-0 mt-1"
                : "bi bi-check-circle-fill text-success flex-shrink-0 mt-1");

        const toastEl = document.createElement("div");
        toastEl.className = "toast cb-toast cb-toast-" + tone + " align-items-center";
        toastEl.setAttribute("role", "alert");

        const row = document.createElement("div");
        row.className = "d-flex align-items-start gap-2 p-3";

        const icon = document.createElement("i");
        icon.className = iconClass;

        const body = document.createElement("div");
        body.className = "toast-body p-0 flex-grow-1 small fw-medium";
        body.textContent = message;

        const closeBtn = document.createElement("button");
        closeBtn.type = "button";
        closeBtn.className = "btn-close btn-sm flex-shrink-0";
        closeBtn.setAttribute("data-bs-dismiss", "toast");
        closeBtn.setAttribute("aria-label", "Đóng");

        row.appendChild(icon);
        row.appendChild(body);
        row.appendChild(closeBtn);
        toastEl.appendChild(row);
        container.appendChild(toastEl);

        if (typeof bootstrap !== "undefined" && bootstrap.Toast) {
            const instance = new bootstrap.Toast(toastEl, { autohide: true, delay: 3200 });
            toastEl.addEventListener("hidden.bs.toast", function () {
                toastEl.remove();
            });
            instance.show();
        }
    };

    const pendingToastRaw = sessionStorage.getItem("cb_pending_toast");
    if (pendingToastRaw) {
        sessionStorage.removeItem("cb_pending_toast");
        try {
            const pendingToast = JSON.parse(pendingToastRaw);
            if (pendingToast && pendingToast.message && window.cbShowToast) {
                window.cbShowToast(pendingToast.message, pendingToast.type || "success");
            }
        } catch (ignored) {
            // Bỏ qua dữ liệu toast lỗi định dạng
        }
    }

    // 4b. Gửi Modal Cài đặt giá môn (#pricingModal) bằng AJAX để giữ mở modal & hiện lỗi inline nếu sai
    const pricingForm = pricingModal ? pricingModal.querySelector("form") : null;
    if (pricingModal) {
        pricingModal.addEventListener("show.bs.modal", function () {
            if (pricingForm && window.cbFormValidation) {
                window.cbFormValidation.clearFormErrors(pricingForm);
            }
        });
    }
    if (pricingForm) {
        pricingForm.addEventListener("submit", function (event) {
            if (event.defaultPrevented) {
                return;
            }
            event.preventDefault();
            const submitBtn = pricingForm.querySelector('button[type="submit"]');
            const originalText = submitBtn ? submitBtn.textContent : "";
            if (submitBtn) {
                submitBtn.disabled = true;
                submitBtn.textContent = "Đang lưu...";
            }

            fetch(pricingForm.action, {
                method: "POST",
                body: new FormData(pricingForm),
                headers: { "Accept": "application/json" }
            })
                .then(function (resp) {
                    return resp.json().then(function (data) {
                        return { ok: resp.ok, data: data };
                    });
                })
                .then(function (result) {
                    if (!result.ok) {
                        if (submitBtn) {
                            submitBtn.disabled = false;
                            submitBtn.textContent = originalText;
                        }
                        if (window.cbFormValidation && result.data && result.data.fieldErrors) {
                            window.cbFormValidation.applyServerFieldErrors(pricingForm, result.data.fieldErrors);
                        } else if (window.cbShowToast) {
                            window.cbShowToast((result.data && result.data.message) || "Dữ liệu không hợp lệ.", "danger");
                        }
                        return;
                    }
                    sessionStorage.setItem("cb_pending_toast", JSON.stringify({
                        message: (result.data && result.data.message) || "Đã lưu mức giá mới.",
                        type: "success"
                    }));
                    window.location.href = (result.data && result.data.redirectUrl) || window.location.href;
                })
                .catch(function () {
                    if (submitBtn) {
                        submitBtn.disabled = false;
                        submitBtn.textContent = originalText;
                    }
                    if (window.cbShowToast) {
                        window.cbShowToast("Không thể kết nối máy chủ. Vui lòng thử lại.", "danger");
                    }
                });
        });
    }

    // 5. Xác nhận trước khi gửi & Trạng thái loading nhẹ trên nút bấm khi submit form POST
    document.querySelectorAll('form[method="post"]').forEach(function (form) {
        form.addEventListener("submit", function (event) {
            if (event.defaultPrevented) {
                return;
            }
            const confirmMsg = form.getAttribute("data-confirm");
            if (confirmMsg && !window.confirm(confirmMsg)) {
                event.preventDefault();
                return;
            }
            if (form.hasAttribute("data-no-loading")) {
                return;
            }
            if (typeof form.checkValidity === "function" && !form.hasAttribute("novalidate") && !form.checkValidity()) {
                return;
            }
            const submitBtn = event.submitter || form.querySelector('button[type="submit"]');
            if (!submitBtn || submitBtn.disabled) {
                return;
            }
            const loadingText = submitBtn.getAttribute("data-loading-text") || "Đang xử lý...";
            submitBtn.disabled = true;
            submitBtn.textContent = "";
            const spinner = document.createElement("span");
            spinner.className = "spinner-border spinner-border-sm me-1";
            spinner.setAttribute("aria-hidden", "true");
            const labelSpan = document.createElement("span");
            labelSpan.textContent = loadingText;
            submitBtn.appendChild(spinner);
            submitBtn.appendChild(labelSpan);
        });
    });
});
