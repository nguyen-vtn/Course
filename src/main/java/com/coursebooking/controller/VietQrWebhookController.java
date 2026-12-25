package com.coursebooking.controller;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.WalletTopupRequest;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.service.OrderService;
import com.coursebooking.service.WalletService;
import com.coursebooking.service.WalletService.WebhookProcessResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Webhook tự động xác nhận chuyển khoản VietQR (tương thích SePay / VietinBank / Casso / PayOS),
 * endpoint polling trạng thái thanh toán và nút giả lập an toàn cho Dev/Admin.
 */
@RestController
public class VietQrWebhookController {

    private static final Logger log = LoggerFactory.getLogger(VietQrWebhookController.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final WalletService walletService;
    private final OrderService orderService;
    private final AppProperties appProperties;
    private final Environment environment;
    private final ObjectMapper objectMapper;

    public VietQrWebhookController(
            WalletService walletService,
            OrderService orderService,
            AppProperties appProperties,
            Environment environment,
            ObjectMapper objectMapper) {
        this.walletService = walletService;
        this.orderService = orderService;
        this.appProperties = appProperties;
        this.environment = environment;
        this.objectMapper = objectMapper;
    }

    /**
     * Endpoint nhận webhook tiền vào từ SePay (VietinBank) hoặc cổng thanh toán khác.
     * Miễn CSRF nhưng BẮT BUỘC xác thực API Key hoặc HMAC-SHA256 từ biến môi trường VIETQR_WEBHOOK_SECRET.
     */
    @PostMapping("/api/webhooks/vietqr")
    public ResponseEntity<Map<String, Object>> receiveVietQrWebhook(
            @RequestBody(required = false) String rawBody,
            HttpServletRequest request) {
        if (!isAuthorizedWebhook(request, rawBody)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("success", false, "ok", false, "error", "Unauthorized webhook signature"));
        }
        if (rawBody == null || rawBody.isBlank()) {
            return badRequest("Payload trống");
        }

        Map<String, Object> payload;
        try {
            payload = objectMapper.readValue(rawBody, MAP_TYPE);
        } catch (Exception ex) {
            return badRequest("JSON payload không hợp lệ");
        }
        if (payload == null || payload.isEmpty()) {
            return badRequest("Payload trống");
        }

        // Chỉ xử lý giao dịch tiền vào (SePay gửi transferType = "in" / "out")
        Object transferType = payload.get("transferType");
        if (transferType != null && !"in".equalsIgnoreCase(String.valueOf(transferType).trim())) {
            return ResponseEntity.ok(Map.of("success", true, "ok", true, "status", "IGNORED_OUTGOING"));
        }

        // Kiểm tra số tài khoản nhận tiền khớp cấu hình (tránh tự duyệt nhầm tài khoản khác trên SePay)
        String rawAccountNumber = firstNonBlank(payload, "accountNumber", "accountNo");
        String expectedAccountNo = normalizeDigits(appProperties.getVietqr().getAccountNo());
        if (rawAccountNumber != null && !expectedAccountNo.isEmpty()
                && !normalizeDigits(rawAccountNumber).equals(expectedAccountNo)) {
            log.warn("Webhook VietQR bỏ qua do sai accountNumber: nhận [{}], gateway=[{}], id=[{}]",
                    rawAccountNumber, firstNonBlank(payload, "gateway"), firstNonBlank(payload, "id", "referenceCode"));
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "ok", true,
                    "status", "IGNORED_ACCOUNT_MISMATCH",
                    "message", "Tài khoản nhận tiền không khớp cấu hình hệ thống."
            ));
        }

        // SePay gửi "id" kiểu số làm sepay_tx_id chống trùng lặp, "referenceCode" làm bank_ref_code
        Long sepayTxId = parseLongId(payload.get("id"));
        String bankRefCode = firstNonBlank(payload, "referenceCode", "referenceNumber", "tid");
        String rawTransferCode = firstNonBlank(payload, "code", "transferCode", "orderCode");
        String rawContent = joinNonBlank(payload, "content", "description", "addInfo");
        BigDecimal amount = parseAmount(firstPresent(payload, "transferAmount", "amount"));

        WebhookProcessResult result;
        try {
            result = walletService.processIncomingVietQrWebhook(
                    sepayTxId, bankRefCode, rawTransferCode, amount, rawContent, rawBody);
        } catch (DataIntegrityViolationException ex) {
            if (sepayTxId != null && walletService.isSepayTxProcessed(sepayTxId)) {
                return ResponseEntity.ok(Map.of(
                        "success", true,
                        "ok", true,
                        "status", "ALREADY_PROCESSED",
                        "message", "Giao dịch SePay đã được xử lý trước đó.",
                        "orderCode", "",
                        "txCode", "",
                        "excessCredited", BigDecimal.ZERO
                ));
            }
            throw ex;
        }

        // Luôn trả HTTP 200 kèm {"success": true} để SePay không retry vô ích (kể cả trùng id, sai số tiền, không khớp)
        return ResponseEntity.ok(Map.of(
                "success", true,
                "ok", true,
                "status", result.status(),
                "message", result.message(),
                "orderCode", result.orderCode() != null ? result.orderCode() : "",
                "txCode", result.txCode() != null ? result.txCode() : "",
                "excessCredited", result.excessCredited()
        ));
    }

    /**
     * Tạo (hoặc tái sử dụng) mã nạp ví tự động SEVQR NAP... và trả URL Quick Link VietQR.
     * Không nhận số tiền từ client; webhook SePay sẽ cộng đúng transferAmount thực nhận.
     */
    @PostMapping("/api/wallet/topup/create")
    public Map<String, Object> createWalletTopup(
            @RequestParam(defaultValue = "false") boolean forceNew,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        WalletTopupRequest req = walletService.getOrCreateActiveTopupRequest(currentUser.getId(), forceNew);
        AppProperties.VietQr qr = appProperties.getVietqr();
        long expiresAtEpochMs = req.getExpiresAt()
                .atZone(AppConstants.APP_ZONE)
                .toInstant()
                .toEpochMilli();
        return Map.of(
                "transferCode", req.getTransferCode(),
                "addInfo", "SEVQR " + req.getTransferCode(),
                "qrUrl", walletService.buildTopupVietQrUrl(req),
                "bankName", qr.getBankDisplayLabel(),
                "accountNo", qr.getAccountNo(),
                "accountName", qr.getAccountName(),
                "expiresAtEpochMs", expiresAtEpochMs
        );
    }

    /**
     * Polling trạng thái nạp ví theo mã NAP... (chống IDOR: chỉ chủ yêu cầu được xem).
     */
    @GetMapping("/api/wallet/topup/{code}/status")
    public Map<String, Object> pollWalletTopupStatus(
            @PathVariable String code,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return walletService.getTopupStatusView(code, currentUser);
    }

    /**
     * Endpoint polling trạng thái thanh toán theo mã đơn (có kiểm tra đúng chủ đơn / staff chống IDOR).
     */
    @GetMapping("/api/orders/{code}/payment-status")
    public Map<String, Object> pollPaymentStatus(
            @PathVariable String code,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        return orderService.getPaymentStatusView(code, currentUser);
    }

    /**
     * Giả lập nhận tiền VietQR để test trọn vòng lặp polling trên localhost.
     * CHỈ cho phép tài khoản có vai trò ADMIN (chặn 403 với USER/MANAGER kể cả khi bật profile dev).
     */
    @PostMapping("/api/dev/vietqr/simulate")
    public ResponseEntity<Map<String, Object>> simulateIncomingTransfer(
            @RequestParam Long orderId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        if (currentUser == null || !currentUser.isAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("ok", false, "error", "Chỉ Admin mới được phép giả lập thanh toán."));
        }

        CourseOrder order = orderService.getOrderDetail(orderId, currentUser);
        String transferCode = orderService.resolveTransferCode(order);
        BigDecimal amount = order.getPriceAmount() != null ? order.getPriceAmount() : BigDecimal.ZERO;
        String fakeRef = "SIM-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        WebhookProcessResult result = walletService.processIncomingVietQrWebhook(
                transferCode, amount, fakeRef, "Gia lap thanh toan " + transferCode);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "ok", true,
                "status", result.status(),
                "message", result.message(),
                "referenceCode", fakeRef
        ));
    }

    private ResponseEntity<Map<String, Object>> badRequest(String error) {
        return ResponseEntity.badRequest().body(Map.of("success", false, "ok", false, "error", error));
    }

    private boolean isAuthorizedWebhook(HttpServletRequest request, String rawBody) {
        String configuredSecret = appProperties.getVietqr().getWebhookSecret();
        if (configuredSecret == null || configuredSecret.isBlank()) {
            return false;
        }
        String secret = configuredSecret.trim();

        // 1. Hỗ trợ xác thực HMAC-SHA256 qua header X-Webhook-Signature / X-Signature
        String sigHeader = request.getHeader("X-Webhook-Signature");
        if (sigHeader == null || sigHeader.isBlank()) {
            sigHeader = request.getHeader("X-Signature");
        }
        if (sigHeader != null && !sigHeader.isBlank() && rawBody != null) {
            String provided = sigHeader.trim();
            if (provided.regionMatches(true, 0, "sha256=", 0, 7)) {
                provided = provided.substring(7).trim();
            }
            String expected = hmacSha256Hex(secret, rawBody);
            if (expected != null && MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    provided.toLowerCase().getBytes(StandardCharsets.UTF_8))) {
                return true;
            }
        }

        // 2. Hỗ trợ API Key header chuẩn SePay ("Authorization: Apikey <key>"), Bearer, X-Webhook-Secret, secure-token
        String candidate = request.getHeader("X-Webhook-Secret");
        if (candidate == null || candidate.isBlank()) {
            candidate = request.getHeader("secure-token");
        }
        if (candidate == null || candidate.isBlank()) {
            String auth = request.getHeader("Authorization");
            if (auth != null) {
                String trimmed = auth.trim();
                if (trimmed.regionMatches(true, 0, "Apikey ", 0, 7)) {
                    candidate = trimmed.substring(7).trim();
                } else if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
                    candidate = trimmed.substring(7).trim();
                }
            }
        }
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                secret.getBytes(StandardCharsets.UTF_8),
                candidate.trim().getBytes(StandardCharsets.UTF_8));
    }

    private String hmacSha256Hex(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            return null;
        }
    }

    private String normalizeDigits(String raw) {
        return raw == null ? "" : raw.replaceAll("[^0-9]", "");
    }

    private String firstNonBlank(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            Object val = payload.get(key);
            if (val != null) {
                String s = String.valueOf(val).trim();
                if (!s.isEmpty()) {
                    return s;
                }
            }
        }
        return null;
    }

    private String joinNonBlank(Map<String, Object> payload, String... keys) {
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            Object val = payload.get(key);
            if (val != null) {
                String s = String.valueOf(val).trim();
                if (!s.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append(' ');
                    }
                    sb.append(s);
                }
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private Object firstPresent(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            if (payload.get(key) != null) {
                return payload.get(key);
            }
        }
        return null;
    }

    private Long parseLongId(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number n) {
            return n.longValue();
        }
        String digits = String.valueOf(raw).trim();
        if (digits.matches("^\\d+$")) {
            try {
                return Long.parseLong(digits);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public BigDecimal parseAmount(Object raw) {
        if (raw == null) {
            return null;
        }
        BigDecimal parsed;
        try {
            if (raw instanceof BigDecimal bd) {
                parsed = bd;
            } else if (raw instanceof Number n) {
                parsed = new BigDecimal(n.toString().trim());
            } else {
                String text = String.valueOf(raw).trim();
                if (text.isEmpty()) {
                    return null;
                }
                parsed = new BigDecimal(text);
            }
        } catch (NumberFormatException ex) {
            return null;
        }
        if (parsed.compareTo(BigDecimal.ZERO) <= 0 || parsed.stripTrailingZeros().scale() > 0) {
            return null;
        }
        try {
            return BigDecimal.valueOf(parsed.longValueExact());
        } catch (ArithmeticException ex) {
            return null;
        }
    }
}
