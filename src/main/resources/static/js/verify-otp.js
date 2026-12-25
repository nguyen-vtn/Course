/**
 * Trang /verify-otp:
 * 1. Đồng bộ 6 ô nhập OTP (hỗ trợ tự nhảy ô, Backspace và dán 6 số liền lúc) với input hidden #otpCode.
 * 2. Đồng hồ đếm ngược thời gian hết hạn OTP dựa trên mốc thời gian thực từ Server (F5 không bị reset).
 */
document.addEventListener("DOMContentLoaded", function () {
    const hiddenOtp = document.getElementById("otpCode");
    const digitInputs = Array.from(document.querySelectorAll(".cb-otp-digit"));
    const errorEl = document.getElementById("otpCodeError");
    const otpForm = hiddenOtp ? hiddenOtp.closest("form") : null;

    function syncHidden() {
        if (!hiddenOtp) {
            return;
        }
        hiddenOtp.value = digitInputs.map(function (el) {
            return el.value.replace(/\D/g, "").slice(0, 1);
        }).join("");
    }

    function clearOtpError() {
        digitInputs.forEach(function (el) {
            el.classList.remove("is-invalid");
        });
        if (errorEl) {
            errorEl.textContent = "";
            errorEl.classList.remove("d-block");
        }
    }

    function fillDigitsFromString(raw) {
        const digits = String(raw || "").replace(/\D/g, "").slice(0, 6);
        for (let i = 0; i < digitInputs.length; i++) {
            digitInputs[i].value = digits[i] || "";
        }
        syncHidden();
        if (digits.length > 0) {
            clearOtpError();
            const focusIdx = Math.min(digits.length, digitInputs.length - 1);
            digitInputs[focusIdx].focus();
        }
    }

    if (digitInputs.length === 6 && hiddenOtp) {
        // Khôi phục giá trị cũ nếu backend trả lại trang sau khi validate lỗi
        if (hiddenOtp.value) {
            const preset = hiddenOtp.value.replace(/\D/g, "").slice(0, 6);
            for (let i = 0; i < digitInputs.length; i++) {
                digitInputs[i].value = preset[i] || "";
            }
        }

        digitInputs.forEach(function (input, idx) {
            input.addEventListener("input", function () {
                const cleaned = input.value.replace(/\D/g, "");
                if (cleaned.length > 1) {
                    fillDigitsFromString(cleaned);
                    return;
                }
                input.value = cleaned;
                clearOtpError();
                syncHidden();
                if (cleaned && idx < digitInputs.length - 1) {
                    digitInputs[idx + 1].focus();
                }
            });

            input.addEventListener("keydown", function (e) {
                if (e.key === "Backspace" && !input.value && idx > 0) {
                    digitInputs[idx - 1].value = "";
                    digitInputs[idx - 1].focus();
                    syncHidden();
                } else if (e.key === "ArrowLeft" && idx > 0) {
                    digitInputs[idx - 1].focus();
                } else if (e.key === "ArrowRight" && idx < digitInputs.length - 1) {
                    digitInputs[idx + 1].focus();
                }
            });

            input.addEventListener("paste", function (e) {
                const pasted = (e.clipboardData || window.clipboardData).getData("text");
                if (pasted) {
                    e.preventDefault();
                    fillDigitsFromString(pasted);
                }
            });
        });

        if (otpForm) {
            otpForm.addEventListener("submit", function (e) {
                syncHidden();
                if (!/^\d{6}$/.test(hiddenOtp.value)) {
                    e.preventDefault();
                    digitInputs.forEach(function (el) {
                        el.classList.add("is-invalid");
                    });
                    if (errorEl) {
                        errorEl.textContent = "Mã OTP phải gồm đúng 6 chữ số.";
                        errorEl.classList.add("d-block");
                    }
                    const firstEmpty = digitInputs.find(function (el) {
                        return !el.value;
                    });
                    (firstEmpty || digitInputs[0]).focus();
                }
            }, true);
        }
    }

    // Đồng hồ đếm ngược thời gian hết hạn OTP
    const wrapper = document.getElementById("otpCountdownWrapper");
    const labelEl = document.getElementById("otpCountdownLabel");
    const timerEl = document.getElementById("otpCountdownTimer");
    const submitBtn = document.getElementById("btnVerifyOtp");
    const resendLink = document.getElementById("linkResendOtp");

    if (!wrapper || !labelEl || !timerEl) {
        return;
    }

    const expiresAt = Number(wrapper.getAttribute("data-expires-at") || "0");
    let intervalId = null;

    function markExpired() {
        if (intervalId !== null) {
            clearInterval(intervalId);
            intervalId = null;
        }
        wrapper.classList.remove("text-secondary");
        wrapper.classList.add("text-danger", "fw-medium");
        labelEl.textContent = "Mã OTP đã hết hạn. Vui lòng gửi lại mã mới.";
        timerEl.textContent = "";
        if (submitBtn) {
            submitBtn.disabled = true;
        }
        if (resendLink) {
            resendLink.classList.add("btn", "btn-outline-primary", "btn-sm", "fw-semibold");
        }
    }

    function tick() {
        const remainingMs = expiresAt - Date.now();
        if (!Number.isFinite(expiresAt) || expiresAt <= 0 || remainingMs <= 0) {
            markExpired();
            return;
        }

        const totalSeconds = Math.ceil(remainingMs / 1000);
        const minutes = Math.floor(totalSeconds / 60);
        const seconds = totalSeconds % 60;
        timerEl.textContent =
            String(minutes).padStart(2, "0") + ":" + String(seconds).padStart(2, "0");

        if (totalSeconds < 60) {
            wrapper.classList.remove("text-secondary");
            wrapper.classList.add("text-danger");
        } else {
            wrapper.classList.remove("text-danger");
            wrapper.classList.add("text-secondary");
        }
    }

    tick();
    if (expiresAt > Date.now()) {
        intervalId = setInterval(tick, 1000);
    }
});
