/**
 * Modal xác nhận trước khi Admin thực hiện Đổi vai trò hoặc Khóa / Mở khóa tài khoản.
 * Toàn bộ nội dung hiển thị dùng textContent để đảm bảo an toàn XSS.
 */
document.addEventListener("DOMContentLoaded", function () {
    // 1. Nạp dữ liệu vào Modal Đổi vai trò (từ menu ⋮)
    const changeRoleForm = document.getElementById("changeRoleForm");
    const changeRoleName = document.getElementById("changeRoleUserName");
    const changeRoleEmail = document.getElementById("changeRoleUserEmail");
    const changeRoleCurrent = document.getElementById("changeRoleCurrentLabel");
    const changeRoleSelect = document.getElementById("changeRoleSelect");

    document.querySelectorAll(".cb-open-change-role").forEach(function (btn) {
        btn.addEventListener("click", function () {
            const userId = btn.getAttribute("data-user-id") || "";
            const currentRole = btn.getAttribute("data-current-role") || "USER";
            if (changeRoleForm) {
                changeRoleForm.setAttribute("action", "/admin/users/" + encodeURIComponent(userId) + "/role");
                if (window.cbFormValidation) {
                    window.cbFormValidation.clearFormErrors(changeRoleForm);
                }
            }
            if (changeRoleName) changeRoleName.textContent = btn.getAttribute("data-user-name") || "";
            if (changeRoleEmail) changeRoleEmail.textContent = btn.getAttribute("data-user-email") || "";
            if (changeRoleCurrent) changeRoleCurrent.textContent = btn.getAttribute("data-current-role-label") || "";
            if (changeRoleSelect) {
                // Mặc định chọn sẵn vai trò đối diện để Admin thao tác nhanh
                changeRoleSelect.value = currentRole === "USER" ? "MANAGER" : "USER";
            }
        });
    });

    // 2. Nạp dữ liệu vào Modal Khóa / Mở khóa tài khoản (từ menu ⋮)
    const toggleStatusForm = document.getElementById("toggleStatusForm");
    const titleEl = document.getElementById("confirmModalTitle");
    const iconEl = document.getElementById("confirmModalIcon");
    const msgEl = document.getElementById("confirmModalMessage");
    const proceedBtn = document.getElementById("confirmModalProceedBtn");

    document.querySelectorAll(".cb-open-toggle-status").forEach(function (btn) {
        btn.addEventListener("click", function () {
            const userId = btn.getAttribute("data-user-id") || "";
            const email = btn.getAttribute("data-user-email") || "";
            const name = btn.getAttribute("data-user-name") || "";
            const isActive = btn.getAttribute("data-is-active") === "true";

            if (toggleStatusForm) {
                toggleStatusForm.setAttribute("action", "/admin/users/" + encodeURIComponent(userId) + "/toggle-status");
            }

            if (isActive) {
                if (titleEl) titleEl.textContent = "Xác nhận khóa tài khoản";
                if (iconEl) iconEl.className = "bi bi-lock-fill text-danger";
                if (msgEl) {
                    msgEl.textContent = "Tài khoản " + name + " (" + email + ") sẽ bị khóa và không thể đăng nhập cho đến khi được mở khóa lại.";
                }
                if (proceedBtn) {
                    proceedBtn.className = "btn btn-danger btn-sm fw-semibold";
                    proceedBtn.textContent = "Khóa tài khoản";
                    proceedBtn.disabled = false;
                }
            } else {
                if (titleEl) titleEl.textContent = "Xác nhận mở khóa tài khoản";
                if (iconEl) iconEl.className = "bi bi-unlock-fill text-success";
                if (msgEl) {
                    msgEl.textContent = "Cho phép tài khoản " + name + " (" + email + ") đăng nhập và sử dụng hệ thống trở lại?";
                }
                if (proceedBtn) {
                    proceedBtn.className = "btn btn-success btn-sm fw-semibold";
                    proceedBtn.textContent = "Mở khóa tài khoản";
                    proceedBtn.disabled = false;
                }
            }
        });
    });

    // 3. Nạp dữ liệu vào Modal Điều chỉnh số dư ví
    const adjustForm = document.getElementById("adjustWalletForm");
    const adjustName = document.getElementById("adjustWalletUserName");
    const adjustEmail = document.getElementById("adjustWalletUserEmail");
    const adjustBalance = document.getElementById("adjustWalletCurrentBalance");
    const adjustAmount = document.getElementById("adjustWalletAmount");
    const adjustNote = document.getElementById("adjustWalletNote");
    const dirCredit = document.getElementById("dirCredit");

    document.querySelectorAll(".cb-open-adjust-wallet").forEach(function (btn) {
        btn.addEventListener("click", function () {
            const userId = btn.getAttribute("data-user-id") || "";
            const rawBalance = btn.getAttribute("data-user-balance-raw") || "0";
            if (adjustForm) {
                adjustForm.setAttribute("action", "/admin/users/" + encodeURIComponent(userId) + "/wallet/adjust");
                if (window.cbFormValidation) {
                    window.cbFormValidation.clearFormErrors(adjustForm);
                }
            }
            if (adjustName) adjustName.textContent = btn.getAttribute("data-user-name") || "";
            if (adjustEmail) adjustEmail.textContent = btn.getAttribute("data-user-email") || "";
            if (adjustBalance) adjustBalance.textContent = btn.getAttribute("data-user-balance") || "0 VNĐ";
            if (adjustAmount) {
                adjustAmount.value = "";
                adjustAmount.setAttribute("data-debit-max", rawBalance);
            }
            if (adjustNote) adjustNote.value = "";
            if (dirCredit) dirCredit.checked = true;
        });
    });

    // Helper submit modal bằng AJAX để giữ nguyên modal & hiển thị fieldErrors chữ đỏ ngay dưới từng ô
    function bindAjaxModalForm(form, fallbackMsg) {
        if (!form) {
            return;
        }
        const modalContainer = form.closest(".modal");
        if (modalContainer) {
            modalContainer.addEventListener("show.bs.modal", function () {
                if (window.cbFormValidation) {
                    window.cbFormValidation.clearFormErrors(form);
                }
            });
        }
        form.addEventListener("submit", function (event) {
            if (event.defaultPrevented) {
                return;
            }
            event.preventDefault();
            const submitBtn = form.querySelector('button[type="submit"]');
            const originalText = submitBtn ? submitBtn.textContent : "";
            if (submitBtn) {
                submitBtn.disabled = true;
                submitBtn.textContent = "Đang xử lý...";
            }
            fetch(form.action, {
                method: "POST",
                body: new FormData(form),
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
                            window.cbFormValidation.applyServerFieldErrors(form, result.data.fieldErrors);
                        } else if (window.cbShowToast) {
                            window.cbShowToast((result.data && result.data.message) || fallbackMsg, "danger");
                        }
                        return;
                    }
                    sessionStorage.setItem("cb_pending_toast", JSON.stringify({
                        message: (result.data && result.data.message) || "Thao tác thành công.",
                        type: "success"
                    }));
                    window.location.href = (result.data && result.data.redirectUrl) || "/admin/users";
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

    bindAjaxModalForm(adjustForm, "Không thể điều chỉnh số dư ví.");
    bindAjaxModalForm(document.getElementById("createUserForm"), "Không thể tạo tài khoản.");

    // 4. Tải & hiển thị Lịch sử biến động số dư (dùng textContent chống XSS)
    const historyMeta = document.getElementById("walletHistoryUserMeta");
    const historyLoading = document.getElementById("walletHistoryLoading");
    const historyEmpty = document.getElementById("walletHistoryEmpty");
    const historyError = document.getElementById("walletHistoryError");
    const historyTableWrap = document.getElementById("walletHistoryTableWrap");
    const historyTbody = document.getElementById("walletHistoryTbody");

    document.querySelectorAll(".cb-open-wallet-history").forEach(function (btn) {
        btn.addEventListener("click", function () {
            const userId = btn.getAttribute("data-user-id") || "";
            const name = btn.getAttribute("data-user-name") || "";
            const email = btn.getAttribute("data-user-email") || "";
            const balance = btn.getAttribute("data-user-balance") || "0 VNĐ";

            if (historyMeta) historyMeta.textContent = name + " (" + email + ") · Số dư hiện tại: " + balance;
            if (historyLoading) historyLoading.classList.remove("d-none");
            if (historyEmpty) historyEmpty.classList.add("d-none");
            if (historyError) historyError.classList.add("d-none");
            if (historyTableWrap) historyTableWrap.classList.add("d-none");
            if (historyTbody) historyTbody.textContent = "";

            fetch("/admin/users/" + encodeURIComponent(userId) + "/wallet-history", {
                headers: { "Accept": "application/json" }
            })
                .then(function (resp) {
                    if (!resp.ok) {
                        throw new Error("Không thể tải lịch sử số dư.");
                    }
                    return resp.json();
                })
                .then(function (items) {
                    if (historyLoading) historyLoading.classList.add("d-none");
                    if (!items || items.length === 0) {
                        if (historyEmpty) historyEmpty.classList.remove("d-none");
                        return;
                    }
                    items.forEach(function (item) {
                        const tr = document.createElement("tr");

                        const tdTime = document.createElement("td");
                        tdTime.className = "ps-3 small text-nowrap cb-num";
                        tdTime.textContent = item.createdAtFormatted || "";

                        const tdSource = document.createElement("td");
                        tdSource.className = "small text-nowrap";
                        tdSource.textContent = item.sourceLabel || "";

                        const tdAmount = document.createElement("td");
                        tdAmount.className = "small fw-bold text-nowrap cb-num "
                                + (item.direction === "CREDIT" ? "cb-price-amount" : "text-danger");
                        tdAmount.textContent = item.signedAmountFormatted || "";

                        const tdAfter = document.createElement("td");
                        tdAfter.className = "small fw-medium text-nowrap cb-num";
                        tdAfter.textContent = item.balanceAfterFormatted || "";

                        const tdNote = document.createElement("td");
                        tdNote.className = "small";
                        tdNote.textContent = item.note || "";
                        if (item.orderCode && item.orderUrl) {
                            tdNote.appendChild(document.createTextNode(" "));
                            const link = document.createElement("a");
                            link.href = item.orderUrl;
                            link.className = "fw-semibold";
                            link.textContent = "(" + item.orderCode + ")";
                            tdNote.appendChild(link);
                        }

                        const tdActor = document.createElement("td");
                        tdActor.className = "pe-3 small text-secondary text-nowrap";
                        tdActor.textContent = item.createdByName || "";

                        tr.appendChild(tdTime);
                        tr.appendChild(tdSource);
                        tr.appendChild(tdAmount);
                        tr.appendChild(tdAfter);
                        tr.appendChild(tdNote);
                        tr.appendChild(tdActor);
                        if (historyTbody) historyTbody.appendChild(tr);
                    });
                    if (historyTableWrap) historyTableWrap.classList.remove("d-none");
                })
                .catch(function (err) {
                    if (historyLoading) historyLoading.classList.add("d-none");
                    if (historyError) {
                        historyError.textContent = err.message || "Đã xảy ra lỗi khi tải lịch sử.";
                        historyError.classList.remove("d-none");
                    }
                });
        });
    });
});
