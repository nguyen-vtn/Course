/**
 * Xử lý sao chép nhanh (mã đơn, VietQR, email, mật khẩu) với phản hồi trực quan
 * và giải mã mật khẩu khóa học cho Manager/Admin qua AJAX POST kèm CSRF token.
 */
document.addEventListener("DOMContentLoaded", function () {
    function setButtonIconAndText(button, iconClass, text) {
        button.textContent = "";
        const icon = document.createElement("i");
        icon.className = iconClass;
        button.appendChild(icon);
        if (text) {
            button.appendChild(document.createTextNode(" " + text));
        }
    }

    async function copyTextWithFeedback(text, button, label, fallbackInput) {
        if (!text) {
            return;
        }
        let copied = false;
        if (navigator.clipboard && navigator.clipboard.writeText) {
            try {
                await navigator.clipboard.writeText(text);
                copied = true;
            } catch (ignored) {
                copied = false;
            }
        }
        if (!copied && fallbackInput) {
            const prevType = fallbackInput.type;
            fallbackInput.type = "text";
            fallbackInput.select();
            try {
                copied = document.execCommand("copy");
            } catch (ignored) {
                copied = false;
            }
            fallbackInput.type = prevType;
        }

        if (copied && button) {
            const prevNodes = Array.from(button.childNodes).map(function (n) {
                return n.cloneNode(true);
            });
            setButtonIconAndText(button, "bi bi-check-lg text-success", "Đã sao chép!");
            if (typeof window.cbShowToast === "function") {
                window.cbShowToast("Đã sao chép " + (label || "nội dung") + "!", "success");
            }
            setTimeout(function () {
                button.textContent = "";
                prevNodes.forEach(function (node) {
                    button.appendChild(node);
                });
            }, 1800);
        }
    }

    // 1. Gắn sự kiện sao chép cho toàn bộ nút [data-copy-text] (kể cả khi user là khách hàng)
    document.querySelectorAll("[data-copy-text]").forEach(function (btn) {
        btn.addEventListener("click", function () {
            const text = btn.getAttribute("data-copy-text") || "";
            const label = btn.getAttribute("data-copy-label") || "thông tin";
            copyTextWithFeedback(text, btn, label);
        });
    });

    const csrfTokenMeta = document.querySelector('meta[name="_csrf"]');
    const csrfHeaderMeta = document.querySelector('meta[name="_csrf_header"]');

    // 1b. Polling tự động trạng thái thanh toán VietQR (mỗi 2.5 giây) + đồng hồ đếm hạn QR
    const qrSection = document.getElementById("vietqrSection");
    const pollCode = qrSection ? (qrSection.getAttribute("data-poll-code") || "").trim() : "";
    const qrExpiresAt = qrSection ? Number(qrSection.getAttribute("data-qr-expires-at") || "0") : 0;
    const paidBanner = document.getElementById("vietqrPaidBanner");
    const mismatchBanner = document.getElementById("vietqrMismatchBanner");
    const mismatchTxCodeEl = document.getElementById("mismatchTxCode");
    const mismatchTxCopyBtn = document.getElementById("btnCopyMismatchTxCode");
    const mismatchReceivedEl = document.getElementById("mismatchReceivedAmount");
    const mismatchExpectedEl = document.getElementById("mismatchExpectedAmount");
    const pendingContent = document.getElementById("vietqrPendingContent");
    const qrTimerEl = document.getElementById("qrCountdownTimer");
    const qrStatusText = document.getElementById("qrPollStatusText");
    const reloadBtn = document.getElementById("btnReloadAfterPaid");
    const simulateBtn = document.getElementById("btnSimulateVietQr");

    let pollIntervalId = null;
    let countdownIntervalId = null;

    function stopQrTimers() {
        if (pollIntervalId !== null) {
            clearInterval(pollIntervalId);
            pollIntervalId = null;
        }
        if (countdownIntervalId !== null) {
            clearInterval(countdownIntervalId);
            countdownIntervalId = null;
        }
    }

    function showPaidSuccessUi() {
        stopQrTimers();
        if (pendingContent) {
            pendingContent.classList.add("d-none");
        }
        if (paidBanner) {
            paidBanner.classList.remove("d-none");
            paidBanner.classList.add("cb-reveal");
        }
        if (typeof window.cbShowToast === "function") {
            window.cbShowToast("Đã nhận thanh toán VietQR! Đơn đã chuyển vào hàng đợi xử lý.", "success");
        }
    }

    function showMismatchUi(data) {
        stopQrTimers();
        if (pendingContent) {
            pendingContent.classList.add("d-none");
        }
        if (mismatchBanner) {
            mismatchBanner.classList.remove("d-none");
            mismatchBanner.classList.add("cb-reveal");
        }
        if (mismatchTxCodeEl && data.mismatchTxCode) {
            mismatchTxCodeEl.textContent = data.mismatchTxCode;
        }
        if (mismatchTxCopyBtn && data.mismatchTxCode) {
            mismatchTxCopyBtn.setAttribute("data-copy-text", data.mismatchTxCode);
        }
        if (mismatchReceivedEl && data.mismatchReceivedAmount) {
            mismatchReceivedEl.textContent = data.mismatchReceivedAmount;
        }
        if (mismatchExpectedEl && data.mismatchExpectedAmount) {
            mismatchExpectedEl.textContent = data.mismatchExpectedAmount;
        }
        if (typeof window.cbShowToast === "function") {
            window.cbShowToast("Sai số tiền — đơn chưa được xác nhận, vui lòng chờ admin hoàn tiền.", "danger");
        }
    }

    async function checkPaymentStatus() {
        if (!pollCode) {
            return;
        }
        try {
            const res = await fetch("/api/orders/" + encodeURIComponent(pollCode) + "/payment-status", {
                headers: { "Accept": "application/json" }
            });
            if (!res.ok) {
                return;
            }
            const data = await res.json();
            if (data && data.paid === true) {
                showPaidSuccessUi();
            } else if (data && data.amountMismatch === true) {
                showMismatchUi(data);
            }
        } catch (ignored) {
            // Bỏ qua lỗi mạng tạm thời ở lần poll này
        }
    }

    if (pollCode) {
        pollIntervalId = setInterval(checkPaymentStatus, 2500);
        if (reloadBtn) {
            reloadBtn.addEventListener("click", function () {
                window.location.reload();
            });
        }
        if (qrTimerEl && qrExpiresAt > 0) {
            function tickQrTimer() {
                const remainingMs = qrExpiresAt - Date.now();
                if (remainingMs <= 0) {
                    qrTimerEl.textContent = "Hết hạn";
                    qrTimerEl.classList.add("text-danger");
                    if (qrStatusText) {
                        qrStatusText.textContent = "QR đã quá hạn hiển thị (vẫn tự duyệt nếu chuyển khoản)";
                    }
                    if (countdownIntervalId !== null) {
                        clearInterval(countdownIntervalId);
                        countdownIntervalId = null;
                    }
                    return;
                }
                const totalSeconds = Math.ceil(remainingMs / 1000);
                const mins = Math.floor(totalSeconds / 60);
                const secs = totalSeconds % 60;
                qrTimerEl.textContent = String(mins).padStart(2, "0") + ":" + String(secs).padStart(2, "0");
            }
            tickQrTimer();
            countdownIntervalId = setInterval(tickQrTimer, 1000);
        }
    }

    if (simulateBtn) {
        simulateBtn.addEventListener("click", async function () {
            const orderId = simulateBtn.getAttribute("data-order-id");
            if (!orderId) {
                return;
            }
            const restoreSimulateBtn = typeof window.cbSetButtonLoading === "function"
                ? window.cbSetButtonLoading(simulateBtn, "Đang giả lập...")
                : (function () { simulateBtn.disabled = true; return function () { simulateBtn.disabled = false; }; })();
            try {
                const headers = {
                    "Accept": "application/json",
                    "Content-Type": "application/x-www-form-urlencoded"
                };
                if (csrfTokenMeta && csrfHeaderMeta) {
                    headers[csrfHeaderMeta.getAttribute("content")] = csrfTokenMeta.getAttribute("content");
                }
                const res = await fetch("/api/dev/vietqr/simulate", {
                    method: "POST",
                    headers: headers,
                    body: "orderId=" + encodeURIComponent(orderId)
                });
                const data = await res.json();
                if (!res.ok) {
                    throw new Error(data.error || "Không thể giả lập nhận tiền.");
                }
                showPaidSuccessUi();
            } catch (err) {
                restoreSimulateBtn();
                if (typeof window.cbShowToast === "function") {
                    window.cbShowToast(err.message, "danger");
                }
            }
        });
    }

    // 2. Xử lý giải mã mật khẩu cho Manager/Admin
    const revealBtn = document.getElementById("btnRevealCredential");
    const resultBox = document.getElementById("credentialResultBox");
    const errorBox = document.getElementById("credentialErrorBox");
    const emailEl = document.getElementById("revealedEmail");
    const passwordInput = document.getElementById("revealedPassword");
    const auditTimeEl = document.getElementById("revealedAuditTime");
    const toggleBtn = document.getElementById("btnTogglePassword");
    const copyEmailBtn = document.getElementById("btnCopyEmail");
    const copyBtn = document.getElementById("btnCopyPassword");

    if (!revealBtn) {
        return;
    }

    revealBtn.addEventListener("click", async function () {
        const orderId = revealBtn.getAttribute("data-order-id");
        if (!orderId) {
            return;
        }

        revealBtn.disabled = true;
        const prevNodes = Array.from(revealBtn.childNodes).map(function (n) {
            return n.cloneNode(true);
        });
        revealBtn.textContent = "";
        const spinner = document.createElement("span");
        spinner.className = "spinner-border spinner-border-sm me-1";
        revealBtn.appendChild(spinner);
        revealBtn.appendChild(document.createTextNode("Đang giải mã..."));
        errorBox.classList.add("d-none");

        try {
            const headers = {
                "Accept": "application/json",
                "X-Requested-With": "XMLHttpRequest"
            };
            if (csrfTokenMeta && csrfHeaderMeta) {
                headers[csrfHeaderMeta.getAttribute("content")] = csrfTokenMeta.getAttribute("content");
            }

            const response = await fetch("/orders/" + encodeURIComponent(orderId) + "/reveal-credentials", {
                method: "POST",
                headers: headers
            });

            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || data.error || "Không thể giải mã thông tin đăng nhập.");
            }

            emailEl.textContent = data.courseEmail || "";
            passwordInput.value = data.coursePassword || "";
            passwordInput.type = "password";
            auditTimeEl.textContent = data.auditedAt || "";
            resultBox.classList.remove("d-none");
            resultBox.classList.add("cb-reveal");
            setButtonIconAndText(revealBtn, "bi bi-shield-check", "Đã giải mã (có ghi Audit Log)");
        } catch (err) {
            errorBox.textContent = err.message;
            errorBox.classList.remove("d-none");
            revealBtn.disabled = false;
            revealBtn.textContent = "";
            prevNodes.forEach(function (node) {
                revealBtn.appendChild(node);
            });
        }
    });

    if (toggleBtn && passwordInput) {
        toggleBtn.addEventListener("click", function () {
            const isHidden = passwordInput.type === "password";
            passwordInput.type = isHidden ? "text" : "password";
            setButtonIconAndText(toggleBtn, isHidden ? "bi bi-eye-slash" : "bi bi-eye");
        });
    }

    if (copyEmailBtn && emailEl) {
        copyEmailBtn.addEventListener("click", function () {
            copyTextWithFeedback(emailEl.textContent || "", copyEmailBtn, "email khóa học");
        });
    }

    if (copyBtn && passwordInput) {
        copyBtn.addEventListener("click", function () {
            copyTextWithFeedback(passwordInput.value, copyBtn, "mật khẩu", passwordInput);
        });
    }
});
