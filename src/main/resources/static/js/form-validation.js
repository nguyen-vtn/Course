/**
 * Helper inline validation tiếng Việt dùng chung cho toàn bộ form có novalidate:
 * - Tô viền đỏ (.is-invalid) + hiển thị dòng chữ đỏ (.cb-field-error) ngay dưới ô lỗi.
 * - Tự xóa lỗi ngay khi người dùng sửa lại ô (input/change).
 * - Khi submit có nhiều lỗi: hiển thị tất cả và focus vào ô sai đầu tiên.
 * - Chuẩn hóa tiền tệ VNĐ (loại bỏ dấu phẩy/chấm tách nghìn & khoảng trắng) trước khi gửi.
 */
(function () {
    const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
    const THOUSAND_DOT_REGEX = /^\d{1,3}(\.\d{3})+$/;
    const MAX_AVATAR_BYTES = 2 * 1024 * 1024;
    const ALLOWED_AVATAR_TYPES = ["image/jpeg", "image/png", "image/webp"];

    function getFeedbackAnchor(field) {
        return field.closest(".doodle-pw-wrap") || field.closest(".input-group") || field;
    }

    function getExistingFeedback(field) {
        const anchor = getFeedbackAnchor(field);
        const container = anchor.parentElement;
        if (!container) {
            return null;
        }
        const fieldKey = field.name || field.id || "";
        return container.querySelector('.cb-field-error[data-for="' + cssEscape(fieldKey) + '"]')
                || (anchor.nextElementSibling && anchor.nextElementSibling.classList.contains("invalid-feedback")
                        ? anchor.nextElementSibling
                        : (anchor === field ? null : anchor.querySelector(".invalid-feedback")));
    }

    function cssEscape(value) {
        if (window.CSS && typeof window.CSS.escape === "function") {
            return window.CSS.escape(value);
        }
        return String(value).replace(/"/g, '\\"');
    }

    function setFieldError(field, message) {
        if (!field || !message) {
            return;
        }
        field.classList.add("is-invalid");
        field.setAttribute("aria-invalid", "true");

        const anchor = getFeedbackAnchor(field);
        const fieldKey = field.name || field.id || "";
        let feedback = getExistingFeedback(field);

        if (!feedback) {
            feedback = document.createElement("div");
            feedback.className = "invalid-feedback cb-field-error d-block";
            feedback.setAttribute("data-for", fieldKey);
            anchor.insertAdjacentElement("afterend", feedback);
        } else {
            feedback.classList.add("d-block", "cb-field-error");
            feedback.setAttribute("data-for", fieldKey);
        }
        feedback.textContent = message;
    }

    function clearFieldError(field) {
        if (!field) {
            return;
        }
        field.classList.remove("is-invalid");
        field.removeAttribute("aria-invalid");
        const feedback = getExistingFeedback(field);
        if (feedback) {
            feedback.textContent = "";
            feedback.classList.remove("d-block");
            if (feedback.hasAttribute("data-for") && !feedback.hasAttribute("th:errors")) {
                feedback.classList.add("d-none");
            }
        }
    }

    function clearFormErrors(form) {
        if (!form) {
            return;
        }
        form.querySelectorAll(".is-invalid").forEach(function (el) {
            el.classList.remove("is-invalid");
            el.removeAttribute("aria-invalid");
        });
        form.querySelectorAll(".cb-field-error").forEach(function (el) {
            el.textContent = "";
            el.classList.remove("d-block");
            el.classList.add("d-none");
        });
    }

    /**
     * Phân tích chuỗi số tiền nguyên VNĐ: trả về { ok, value, error }.
     * Chấp nhận "2000000", "2,000,000", "2.000.000", "12345".
     */
    function parseMoneyInteger(raw, options) {
        const opts = options || {};
        const allowZero = Boolean(opts.allowZero);
        const min = opts.min != null ? Number(opts.min) : (allowZero ? 0 : 1);
        const max = opts.max != null ? Number(opts.max) : 999999999999;

        const trimmed = (raw || "").trim();
        if (!trimmed) {
            return { ok: false, error: "Vui lòng nhập số tiền." };
        }
        let cleaned = trimmed.replace(/\s+/g, "").replace(/,/g, "");
        if (THOUSAND_DOT_REGEX.test(cleaned)) {
            cleaned = cleaned.replace(/\./g, "");
        }
        if (cleaned.startsWith("-")) {
            return { ok: false, error: allowZero ? "Số tiền không được âm." : "Số tiền phải lớn hơn 0 VNĐ." };
        }
        // Chấp nhận phần thập phân toàn số 0 do DECIMAL(12,2) trả về (ví dụ 40000.00 -> 40000)
        if (/^\d+\.0+$/.test(cleaned)) {
            cleaned = cleaned.replace(/\.0+$/, "");
        }
        if (cleaned.includes(".")) {
            return { ok: false, error: "Số tiền phải là số nguyên VNĐ, không nhập phần thập phân." };
        }
        if (!/^\+?\d+$/.test(cleaned)) {
            return { ok: false, error: "Số tiền không hợp lệ. Vui lòng chỉ nhập số nguyên dương VNĐ." };
        }
        const normalized = cleaned.replace(/^\+/, "");
        const numeric = Number(normalized);
        if (!Number.isFinite(numeric)) {
            return { ok: false, error: "Số tiền không hợp lệ." };
        }
        if (allowZero ? numeric < 0 : numeric <= 0) {
            return { ok: false, error: allowZero ? "Số tiền không được âm." : "Số tiền phải lớn hơn 0 VNĐ." };
        }
        if (numeric < min) {
            return { ok: false, error: "Số tiền phải từ " + min.toLocaleString("en-US") + " VNĐ trở lên." };
        }
        if (numeric > max) {
            return { ok: false, error: "Số tiền không được vượt quá " + max.toLocaleString("en-US") + " VNĐ." };
        }
        return { ok: true, value: normalized, numeric: numeric };
    }

    function isVisibleControl(el) {
        if (!el || el.disabled || el.type === "hidden" || el.type === "submit" || el.type === "button") {
            return false;
        }
        return el.offsetParent !== null || el.type === "file";
    }

    function getFieldLabel(field) {
        if (field.id) {
            const label = document.querySelector('label[for="' + cssEscape(field.id) + '"]');
            if (label) {
                return label.textContent.replace(/\*/g, "").trim();
            }
        }
        return field.getAttribute("aria-label") || "trường này";
    }

    function validateField(field, form) {
        const type = (field.getAttribute("type") || "").toLowerCase();
        const raw = field.value || "";
        const value = type === "password" ? raw : raw.trim();

        // 1. Ô nhập tiền VNĐ (data-money="true")
        if (field.getAttribute("data-money") === "true") {
            if (!value && !field.required) {
                return null;
            }
            const allowZero = field.getAttribute("data-allow-zero") === "true";
            const minAttr = field.getAttribute("data-min");
            const maxAttr = field.getAttribute("data-max");
            const parsed = parseMoneyInteger(raw, {
                allowZero: allowZero,
                min: minAttr ? Number(minAttr) : undefined,
                max: maxAttr ? Number(maxAttr) : undefined
            });
            if (!parsed.ok) {
                return parsed.error;
            }
            // Kiểm tra vượt số dư khi đang chọn Trừ tiền (-) trong modal Điều chỉnh ví
            const debitMaxAttr = field.getAttribute("data-debit-max");
            const debitRadio = form.querySelector('input[name="direction"][value="DEBIT"]');
            if (debitMaxAttr !== null && debitRadio && debitRadio.checked) {
                const debitMax = Number(debitMaxAttr);
                if (Number.isFinite(debitMax) && parsed.numeric > debitMax) {
                    return "Số dư không đủ để trừ.";
                }
            }
            return null;
        }

        // 2. Upload ảnh đại diện
        if (type === "file") {
            if (field.required && (!field.files || field.files.length === 0)) {
                return "Vui lòng chọn ảnh đại diện.";
            }
            if (field.files && field.files.length > 0 && field.id === "avatarFile") {
                const file = field.files[0];
                if (!ALLOWED_AVATAR_TYPES.includes(file.type)) {
                    return "Chỉ chấp nhận ảnh định dạng JPG, PNG hoặc WEBP.";
                }
                if (file.size > MAX_AVATAR_BYTES) {
                    return "Dung lượng ảnh vượt quá giới hạn tối đa 2MB.";
                }
            }
            return null;
        }

        // 3. Bắt buộc nhập
        if (field.required && !value) {
            const label = getFieldLabel(field);
            return "Vui lòng nhập " + label.toLowerCase() + ".";
        }
        if (!value) {
            return null;
        }

        // 4. Định dạng Email
        if (type === "email" && !EMAIL_REGEX.test(value)) {
            return "Định dạng email không hợp lệ.";
        }

        // 5. Định dạng URL
        if (type === "url") {
            try {
                const u = new URL(value);
                if (u.protocol !== "http:" && u.protocol !== "https:") {
                    return "Đường dẫn phải bắt đầu bằng http:// hoặc https://.";
                }
            } catch (e) {
                return "Đường dẫn URL không hợp lệ.";
            }
        }

        // 6. Độ dài tối thiểu / tối đa
        const minLength = field.getAttribute("minlength");
        if (minLength && value.length < Number(minLength)) {
            return "Vui lòng nhập tối thiểu " + minLength + " ký tự.";
        }
        const maxLength = field.getAttribute("maxlength");
        if (maxLength && value.length > Number(maxLength)) {
            return "Vui lòng nhập tối đa " + maxLength + " ký tự.";
        }

        // 7. Xác nhận mật khẩu
        if (field.name === "confirmPassword") {
            const pwField = form.querySelector('input[name="newPassword"], input[name="password"]');
            if (pwField && pwField.value && pwField.value !== value) {
                return "Mật khẩu xác nhận không khớp.";
            }
        }

        // 8. OTP 6 chữ số
        if (field.name === "otpCode" && !/^\d{6}$/.test(value)) {
            return "Mã OTP phải gồm đúng 6 chữ số.";
        }

        return null;
    }

    function normalizeMoneyFields(form) {
        form.querySelectorAll('input[data-money="true"]').forEach(function (field) {
            if (!field.value || !field.value.trim()) {
                return;
            }
            const parsed = parseMoneyInteger(field.value, {
                allowZero: field.getAttribute("data-allow-zero") === "true",
                min: field.getAttribute("data-min") ? Number(field.getAttribute("data-min")) : undefined,
                max: field.getAttribute("data-max") ? Number(field.getAttribute("data-max")) : undefined
            });
            if (parsed.ok) {
                field.value = parsed.value;
            }
        });
    }

    function validateForm(form) {
        if (!form) {
            return true;
        }
        clearFormErrors(form);
        const controls = form.querySelectorAll("input, select, textarea");
        let firstInvalid = null;

        controls.forEach(function (field) {
            if (!isVisibleControl(field)) {
                return;
            }
            const error = validateField(field, form);
            if (error) {
                setFieldError(field, error);
                if (!firstInvalid) {
                    firstInvalid = field;
                }
            }
        });

        // Kiểm tra khoảng ngày trên form lọc Audit Log
        const fromInput = form.querySelector('input[name="fromDate"]');
        const toInput = form.querySelector('input[name="toDate"]');
        if (fromInput && toInput && fromInput.value && toInput.value && fromInput.value > toInput.value) {
            setFieldError(toInput, "Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu.");
            if (!firstInvalid) {
                firstInvalid = toInput;
            }
        }

        if (firstInvalid) {
            firstInvalid.focus();
            return false;
        }

        normalizeMoneyFields(form);
        return true;
    }

    function applyServerFieldErrors(form, fieldErrors) {
        if (!form || !fieldErrors) {
            return;
        }
        clearFormErrors(form);
        let firstInvalid = null;
        Object.keys(fieldErrors).forEach(function (name) {
            const msg = fieldErrors[name];
            const field = form.querySelector('[name="' + cssEscape(name) + '"]')
                    || form.querySelector("#" + cssEscape(name));
            if (field) {
                setFieldError(field, msg);
                if (!firstInvalid) {
                    firstInvalid = field;
                }
            }
        });
        if (firstInvalid) {
            firstInvalid.focus();
        }
    }

    window.cbFormValidation = {
        validateForm: validateForm,
        setFieldError: setFieldError,
        clearFieldError: clearFieldError,
        clearFormErrors: clearFormErrors,
        applyServerFieldErrors: applyServerFieldErrors,
        parseMoneyInteger: parseMoneyInteger
    };

    document.addEventListener("DOMContentLoaded", function () {
        document.querySelectorAll("form").forEach(function (form) {
            if (form.hasAttribute("data-skip-validation")) {
                return;
            }

            // Tự xóa viền đỏ và thông báo lỗi ngay khi người dùng sửa ô
            form.querySelectorAll("input, select, textarea").forEach(function (field) {
                const evtName = (field.tagName === "SELECT" || field.type === "file"
                        || field.type === "radio" || field.type === "checkbox") ? "change" : "input";
                field.addEventListener(evtName, function () {
                    clearFieldError(field);
                    if (field.name === "fromDate") {
                        const toInput = form.querySelector('input[name="toDate"]');
                        if (toInput && (!field.value || !toInput.value || field.value <= toInput.value)) {
                            clearFieldError(toInput);
                        }
                    }
                });
            });

            form.addEventListener("submit", function (event) {
                if (!validateForm(form)) {
                    event.preventDefault();
                }
            });
        });
    });
})();
