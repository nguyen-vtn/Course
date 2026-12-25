/**
 * Điều khiển form Đặt lịch làm khóa học:
 * - Cả COURSE_ACCOUNT và GOOGLE_ACCOUNT đều hiển thị ô Email + Mật khẩu.
 * - Khi chọn GOOGLE_ACCOUNT, hiện thêm nhóm Zalo / Facebook để liên hệ lấy mã 2FA.
 */
document.addEventListener("DOMContentLoaded", function () {
    const methodRadios = document.querySelectorAll('input[name="loginMethod"]');
    const googlePanel = document.getElementById("panelGoogleAccount");
    const cardCourse = document.getElementById("cardCourseAccount");
    const cardGoogle = document.getElementById("cardGoogleAccount");
    const accountPanelTitle = document.getElementById("accountPanelTitle");
    const emailInput = document.getElementById("courseEmail");
    const emailHint = document.getElementById("courseEmailHint");

    if (!methodRadios.length || !googlePanel) {
        return;
    }

    function syncPanels() {
        const selected = document.querySelector('input[name="loginMethod"]:checked');
        const value = selected ? selected.value : "COURSE_ACCOUNT";
        const isGoogle = value === "GOOGLE_ACCOUNT";

        const wasHidden = googlePanel.classList.contains("d-none");
        googlePanel.classList.toggle("d-none", !isGoogle);
        if (isGoogle && wasHidden) {
            googlePanel.classList.remove("cb-reveal");
            void googlePanel.offsetWidth;
            googlePanel.classList.add("cb-reveal");
        }

        if (cardCourse) {
            cardCourse.classList.toggle("selected", !isGoogle);
        }
        if (cardGoogle) {
            cardGoogle.classList.toggle("selected", isGoogle);
        }
        if (accountPanelTitle) {
            accountPanelTitle.textContent = isGoogle
                ? "Thông tin đăng nhập Tài khoản Google"
                : "Thông tin đăng nhập Tài khoản Course";
        }
        if (emailInput) {
            emailInput.placeholder = isGoogle
                ? "example@gmail.com (bắt buộc @gmail.com)"
                : "example@fpt.edu.vn hoặc @gmail.com";
        }
        if (emailHint) {
            emailHint.textContent = isGoogle
                ? "Bắt buộc dùng địa chỉ @gmail.com."
                : "Chấp nhận @gmail.com hoặc @fpt.edu.vn.";
        }
    }

    methodRadios.forEach(function (radio) {
        radio.addEventListener("change", syncPanels);
    });

    syncPanels();

    // Điều khiển card radio phương thức thanh toán (WALLET / VIETQR) và chặn đặt bằng ví khi thiếu số dư
    const payRadios = document.querySelectorAll('input[name="paymentMethod"]');
    const cardWallet = document.getElementById("cardPayWallet");
    const cardVietQr = document.getElementById("cardPayVietQr");
    const payGroup = document.getElementById("paymentMethodGroup");
    const submitBtn = document.getElementById("btnSubmitBooking");
    const bookingForm = payGroup ? payGroup.closest("form") : null;

    if (payRadios.length && payGroup) {
        const balance = Number(payGroup.getAttribute("data-balance") || "0");
        const price = Number(payGroup.getAttribute("data-price") || "0");
        const walletEnough = balance >= price;

        function syncPayCards() {
            const selected = document.querySelector('input[name="paymentMethod"]:checked');
            const isWallet = selected && selected.value === "WALLET";
            if (cardWallet) {
                cardWallet.classList.toggle("selected", Boolean(isWallet));
            }
            if (cardVietQr) {
                cardVietQr.classList.toggle("selected", !isWallet);
            }
            if (submitBtn) {
                submitBtn.disabled = Boolean(isWallet && !walletEnough);
            }
        }

        payRadios.forEach(function (radio) {
            radio.addEventListener("change", syncPayCards);
        });

        if (bookingForm) {
            bookingForm.addEventListener("submit", function (e) {
                const selected = document.querySelector('input[name="paymentMethod"]:checked');
                if (selected && selected.value === "WALLET" && !walletEnough) {
                    e.preventDefault();
                    syncPayCards();
                }
            });
        }

        syncPayCards();
    }
});
