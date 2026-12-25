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

    // 2b. Khởi tạo glider trượt GPU (chỉ transform, cache tọa độ để không gây reflow khi bấm)
    function initGliderTabs() {
        const groups = Array.from(document.querySelectorAll(".cb-glider-tabs"));
        if (!groups.length) {
            return;
        }

        const motionQuery = window.matchMedia ? window.matchMedia("(prefers-reduced-motion: reduce)") : null;
        const states = [];
        let resizeRaf = null;

        function setActiveTab(state, index) {
            state.tabs.forEach(function (el, i) {
                el.classList.toggle("active", i === index);
            });
            state.currentIndex = index;
        }

        function positionGlider(state, index, animate) {
            const m = state.metrics[index];
            if (!m) {
                return;
            }
            state.glider.classList.toggle("cb-glider-animated", Boolean(animate));
            const scaleX = m.width / state.baseWidth;
            state.glider.style.transform = "translate3d(" + m.left + "px, 0, 0) scaleX(" + scaleX.toFixed(4) + ")";
        }

        function measureGroup(state) {
            // Đọc toàn bộ tọa độ trong 1 batch trước khi ghi style để tránh forced reflow lặp lại
            let totalWidth = 0;
            const metrics = state.tabs.map(function (tab) {
                const w = tab.offsetWidth;
                totalWidth += w;
                return { left: tab.offsetLeft, width: w };
            });
            if (!metrics.length || totalWidth <= 0) {
                return;
            }
            state.metrics = metrics;
            state.baseWidth = Math.max(1, totalWidth / metrics.length);
            state.glider.style.width = state.baseWidth.toFixed(2) + "px";
            positionGlider(state, state.currentIndex, false);
            state.group.classList.add("cb-glider-ready");
        }

        groups.forEach(function (group) {
            const glider = group.querySelector(".cb-glider");
            const tabs = Array.from(group.querySelectorAll(".cb-glider-tab"));
            if (!glider || !tabs.length) {
                return;
            }

            let initialIndex = tabs.findIndex(function (tab) {
                return tab.classList.contains("active");
            });
            if (initialIndex < 0) {
                initialIndex = 0;
            }

            const state = {
                group: group,
                glider: glider,
                tabs: tabs,
                metrics: [],
                baseWidth: 1,
                initialIndex: initialIndex,
                currentIndex: initialIndex,
                navTimer: null
            };
            states.push(state);
            measureGroup(state);

            tabs.forEach(function (tab, idx) {
                tab.addEventListener("click", function (e) {
                    if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0 || tab.target === "_blank") {
                        return;
                    }
                    const href = tab.getAttribute("href") || "";
                    const reducedMotion = Boolean(motionQuery && motionQuery.matches);

                    if (href.startsWith("#")) {
                        setActiveTab(state, idx);
                        positionGlider(state, idx, !reducedMotion);
                        return;
                    }
                    if (!href || reducedMotion) {
                        return;
                    }

                    // Đang ở đúng tab ban đầu và không có điều hướng chờ: giữ nguyên hành vi mặc định
                    if (idx === state.currentIndex && state.navTimer === null) {
                        return;
                    }
                    e.preventDefault();
                    // Bấm lặp lại vào đúng tab đang trượt tới: bỏ qua để không reset timer
                    if (idx === state.currentIndex && state.navTimer !== null) {
                        return;
                    }
                    if (state.navTimer !== null) {
                        clearTimeout(state.navTimer);
                        state.navTimer = null;
                    }

                    setActiveTab(state, idx);
                    positionGlider(state, idx, true);

                    // Bấm ngược về tab ban đầu trong lúc đang trượt: chỉ hủy điều hướng và trượt lại
                    if (idx === state.initialIndex) {
                        return;
                    }
                    state.navTimer = setTimeout(function () {
                        state.navTimer = null;
                        window.location.assign(href);
                    }, 195);
                });
            });
        });

        window.addEventListener("pageshow", function () {
            states.forEach(function (state) {
                if (state.navTimer !== null) {
                    clearTimeout(state.navTimer);
                    state.navTimer = null;
                }
                setActiveTab(state, state.initialIndex);
                measureGroup(state);
            });
        });

        if (document.fonts && document.fonts.ready) {
            document.fonts.ready.then(function () {
                states.forEach(function (state) {
                    if (state.navTimer === null) {
                        measureGroup(state);
                    }
                });
            });
        }

        window.addEventListener("resize", function () {
            if (resizeRaf !== null) {
                return;
            }
            resizeRaf = requestAnimationFrame(function () {
                resizeRaf = null;
                states.forEach(measureGroup);
            });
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
                            topupSuccessBanner.classList.add("cb-reveal");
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
            if (btnTopupNewCode) {
                btnTopupNewCode.disabled = true;
            }
            if (topupErrorBox) {
                topupErrorBox.classList.add("d-none");
            }
            if (topupSuccessBanner) {
                topupSuccessBanner.classList.add("d-none");
                topupSuccessBanner.classList.remove("cb-reveal");
            }
            if (topupContentBox) {
                topupContentBox.classList.add("d-none");
                topupContentBox.classList.remove("cb-reveal");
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
                        topupContentBox.classList.add("cb-reveal");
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
                })
                .finally(function () {
                    if (btnTopupNewCode) {
                        btnTopupNewCode.disabled = false;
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

    // Helper hiển thị Toast mượt: đợi 2 rAF sau show.bs.toast để tránh conflict .showing/.show của Bootstrap
    function showToastSmooth(toastEl, options) {
        if (!toastEl || typeof bootstrap === "undefined" || !bootstrap.Toast) {
            return null;
        }
        const instance = new bootstrap.Toast(toastEl, options);
        toastEl.addEventListener("show.bs.toast", function () {
            toastEl.classList.remove("cb-toast-visible");
            requestAnimationFrame(function () {
                requestAnimationFrame(function () {
                    toastEl.classList.add("cb-toast-visible");
                });
            });
        });
        toastEl.addEventListener("hide.bs.toast", function () {
            toastEl.classList.remove("cb-toast-visible");
        });
        instance.show();
        return instance;
    }

    // 4. Tự động kích hoạt Toast thông báo góc dưới phải (kể cả sau reload từ AJAX modal)
    if (typeof bootstrap !== "undefined" && bootstrap.Toast) {
        document.querySelectorAll('[data-cb-auto-toast="true"]').forEach(function (toastEl) {
            showToastSmooth(toastEl, { autohide: true });
        });
    }

    // Helper bật/tắt trạng thái loading (spinner + giữ nguyên icon/text gốc của nút)
    window.cbSetButtonLoading = function (btn, loadingText) {
        if (!btn) {
            return function () {};
        }
        const prevNodes = Array.from(btn.childNodes).map(function (n) {
            return n.cloneNode(true);
        });
        btn.disabled = true;
        btn.textContent = "";
        const spinner = document.createElement("span");
        spinner.className = "spinner-border spinner-border-sm me-1";
        spinner.setAttribute("aria-hidden", "true");
        const label = document.createElement("span");
        label.textContent = loadingText || "Đang xử lý...";
        btn.appendChild(spinner);
        btn.appendChild(label);
        return function restore() {
            btn.disabled = false;
            btn.textContent = "";
            prevNodes.forEach(function (node) {
                btn.appendChild(node);
            });
        };
    };

    // Hàm tạo Toast động an toàn (dùng textContent, tránh XSS)
    window.cbShowToast = function (message, type) {
        if (!message) {
            return;
        }
        let container = document.getElementById("cbToastContainer");
        if (!container) {
            container = document.createElement("div");
            container.id = "cbToastContainer";
            container.className = "toast-container cb-toast-container position-fixed bottom-0 end-0 p-3";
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
            toastEl.addEventListener("hidden.bs.toast", function () {
                toastEl.remove();
            });
            showToastSmooth(toastEl, { autohide: true, delay: 3200 });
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
            const restoreBtn = window.cbSetButtonLoading(submitBtn, "Đang lưu...");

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
                        restoreBtn();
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
                    restoreBtn();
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
    // 6. Gợi ý tìm kiếm nhanh & lọc tức thì (debounce 200ms, AbortController, render textContent chống XSS)
    function initSearchAutocomplete() {
        const inputs = Array.from(document.querySelectorAll("input[data-suggest-type]"));
        if (!inputs.length) {
            return;
        }

        const menu = document.createElement("div");
        menu.className = "cb-suggest-menu d-none";
        menu.setAttribute("role", "listbox");
        document.body.appendChild(menu);

        const cache = new Map();
        const MAX_CACHE = 30;
        let activeInput = null;
        let currentItems = [];
        let activeIndex = -1;
        let debounceTimer = null;
        let abortController = null;

        function hideMenu() {
            menu.classList.remove("show");
            menu.classList.add("d-none");
            menu.textContent = "";
            if (activeInput) {
                activeInput.setAttribute("aria-expanded", "false");
            }
            currentItems = [];
            activeIndex = -1;
        }

        function positionMenu(inputEl) {
            const anchor = inputEl.closest(".input-group") || inputEl;
            const rect = anchor.getBoundingClientRect();
            const width = Math.max(240, Math.min(Math.max(rect.width, 280), window.innerWidth - 16));
            let left = rect.left;
            if (left + width > window.innerWidth - 8) {
                left = Math.max(8, window.innerWidth - width - 8);
            }
            const spaceBelow = window.innerHeight - rect.bottom - 12;
            menu.style.width = width + "px";
            menu.style.left = left + "px";
            menu.style.top = (spaceBelow >= 140 ? rect.bottom + 8 : Math.max(8, rect.top - Math.min(320, Math.max(120, rect.top - 12)) - 8)) + "px";
        }

        function appendHighlightedText(parent, text, query) {
            const src = text || "";
            const q = (query || "").trim();
            if (!q) {
                parent.textContent = src;
                return;
            }
            const idx = src.toLowerCase().indexOf(q.toLowerCase());
            if (idx < 0) {
                parent.textContent = src;
                return;
            }
            parent.appendChild(document.createTextNode(src.slice(0, idx)));
            const mark = document.createElement("mark");
            mark.className = "cb-suggest-mark";
            mark.textContent = src.slice(idx, idx + q.length);
            parent.appendChild(mark);
            parent.appendChild(document.createTextNode(src.slice(idx + q.length)));
        }

        function selectItem(item) {
            if (!activeInput || !item) {
                return;
            }
            const inputEl = activeInput;
            const action = inputEl.getAttribute("data-suggest-action") || "submit";
            hideMenu();
            if (action === "navigate" && item.url && item.url.startsWith("/")) {
                window.location.assign(item.url);
                return;
            }
            inputEl.value = item.value || "";
            if (inputEl.form) {
                if (typeof inputEl.form.requestSubmit === "function") {
                    inputEl.form.requestSubmit();
                } else {
                    inputEl.form.submit();
                }
            }
        }

        function updateActiveRow() {
            const rows = menu.querySelectorAll(".cb-suggest-item");
            rows.forEach(function (row, i) {
                const isAct = i === activeIndex;
                row.classList.toggle("active", isAct);
                row.setAttribute("aria-selected", String(isAct));
                if (isAct && typeof row.scrollIntoView === "function") {
                    row.scrollIntoView({ block: "nearest" });
                }
            });
        }

        function renderMenu(inputEl, items, query) {
            if (activeInput !== inputEl) {
                return;
            }
            currentItems = items;
            activeIndex = -1;
            menu.textContent = "";

            if (!items.length) {
                const empty = document.createElement("div");
                empty.className = "cb-suggest-empty";
                empty.textContent = "Không có gợi ý khớp với \"" + query + "\"";
                menu.appendChild(empty);
            } else {
                items.forEach(function (item, idx) {
                    const btn = document.createElement("button");
                    btn.type = "button";
                    btn.className = "cb-suggest-item";
                    btn.setAttribute("role", "option");
                    btn.setAttribute("aria-selected", "false");

                    const textWrap = document.createElement("div");
                    textWrap.className = "cb-suggest-text";

                    const labelEl = document.createElement("div");
                    labelEl.className = "cb-suggest-label";
                    appendHighlightedText(labelEl, item.label, query);
                    textWrap.appendChild(labelEl);

                    if (item.sublabel) {
                        const subEl = document.createElement("div");
                        subEl.className = "cb-suggest-sublabel";
                        appendHighlightedText(subEl, item.sublabel, query);
                        textWrap.appendChild(subEl);
                    }
                    btn.appendChild(textWrap);

                    if (item.badge) {
                        const badgeEl = document.createElement("span");
                        const tone = item.badgeTone || "slate";
                        badgeEl.className = "cb-suggest-badge cb-suggest-badge-" + tone;
                        badgeEl.textContent = item.badge;
                        btn.appendChild(badgeEl);
                    }

                    // Dùng mousedown để chạy trước sự kiện blur của ô input
                    btn.addEventListener("mousedown", function (e) {
                        e.preventDefault();
                        selectItem(item);
                    });
                    btn.addEventListener("mouseenter", function () {
                        activeIndex = idx;
                        updateActiveRow();
                    });
                    menu.appendChild(btn);
                });
            }

            positionMenu(inputEl);
            menu.classList.remove("d-none");
            inputEl.setAttribute("aria-expanded", "true");
            requestAnimationFrame(function () {
                menu.classList.add("show");
            });
        }

        function requestSuggestions(inputEl) {
            const q = inputEl.value.trim();
            if (!q) {
                if (abortController) {
                    abortController.abort();
                    abortController = null;
                }
                hideMenu();
                return;
            }

            const type = inputEl.getAttribute("data-suggest-type") || "";
            const scope = inputEl.getAttribute("data-suggest-scope") || "";
            const tab = inputEl.getAttribute("data-suggest-tab") || "";
            const params = new URLSearchParams({ type: type, q: q });
            if (scope) {
                params.set("scope", scope);
            }
            if (tab) {
                params.set("tab", tab);
            }
            const cacheKey = params.toString();
            if (cache.has(cacheKey)) {
                renderMenu(inputEl, cache.get(cacheKey), q);
                return;
            }

            if (abortController) {
                abortController.abort();
            }
            abortController = new AbortController();
            fetch("/api/search/suggestions?" + cacheKey, {
                headers: { "Accept": "application/json" },
                signal: abortController.signal
            })
                .then(function (resp) {
                    if (!resp.ok) {
                        return null;
                    }
                    return resp.json();
                })
                .then(function (data) {
                    if (!Array.isArray(data)) {
                        return;
                    }
                    if (cache.size >= MAX_CACHE) {
                        cache.delete(cache.keys().next().value);
                    }
                    cache.set(cacheKey, data);
                    renderMenu(inputEl, data, q);
                })
                .catch(function (err) {
                    if (err && err.name === "AbortError") {
                        return;
                    }
                    hideMenu();
                });
        }

        inputs.forEach(function (inputEl) {
            inputEl.setAttribute("role", "combobox");
            inputEl.setAttribute("aria-autocomplete", "list");
            inputEl.setAttribute("aria-expanded", "false");

            inputEl.addEventListener("input", function () {
                activeInput = inputEl;
                if (debounceTimer !== null) {
                    clearTimeout(debounceTimer);
                }
                debounceTimer = setTimeout(function () {
                    debounceTimer = null;
                    requestSuggestions(inputEl);
                }, 200);
            });

            inputEl.addEventListener("focus", function () {
                activeInput = inputEl;
                if (inputEl.value.trim()) {
                    requestSuggestions(inputEl);
                }
            });

            inputEl.addEventListener("keydown", function (e) {
                if (menu.classList.contains("d-none") || !currentItems.length) {
                    if (e.key === "Escape") {
                        hideMenu();
                    }
                    return;
                }
                if (e.key === "ArrowDown") {
                    e.preventDefault();
                    activeIndex = (activeIndex + 1) % currentItems.length;
                    updateActiveRow();
                } else if (e.key === "ArrowUp") {
                    e.preventDefault();
                    activeIndex = activeIndex <= 0 ? currentItems.length - 1 : activeIndex - 1;
                    updateActiveRow();
                } else if (e.key === "Enter" && activeIndex >= 0 && currentItems[activeIndex]) {
                    e.preventDefault();
                    selectItem(currentItems[activeIndex]);
                } else if (e.key === "Escape") {
                    e.preventDefault();
                    hideMenu();
                }
            });

            inputEl.addEventListener("blur", function () {
                setTimeout(function () {
                    if (document.activeElement !== inputEl) {
                        hideMenu();
                    }
                }, 120);
            });
        });

        document.addEventListener("mousedown", function (e) {
            if (!activeInput || menu.classList.contains("d-none")) {
                return;
            }
            if (!menu.contains(e.target) && e.target !== activeInput) {
                hideMenu();
            }
        });

        window.addEventListener("resize", function () {
            if (activeInput && !menu.classList.contains("d-none")) {
                positionMenu(activeInput);
            }
        });
        window.addEventListener("scroll", function (e) {
            if (activeInput && !menu.classList.contains("d-none") && e.target !== menu) {
                positionMenu(activeInput);
            }
        }, true);
    }

    initSearchAutocomplete();
});
