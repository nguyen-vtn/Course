package com.coursebooking.service;

import com.coursebooking.config.AppConstants;
import com.coursebooking.config.AppProperties;
import com.coursebooking.dto.WalletTransactionViewDto;
import com.coursebooking.entity.CourseOrder;
import com.coursebooking.entity.OrderStatusHistory;
import com.coursebooking.entity.PaymentTransaction;
import com.coursebooking.entity.User;
import com.coursebooking.entity.WalletTopupRequest;
import com.coursebooking.entity.WalletTransaction;
import com.coursebooking.enums.AuditAction;
import com.coursebooking.enums.OrderStatus;
import com.coursebooking.enums.PaymentStatus;
import com.coursebooking.enums.PaymentTxStatus;
import com.coursebooking.enums.PaymentTxType;
import com.coursebooking.enums.RefundStatus;
import com.coursebooking.enums.TopupStatus;
import com.coursebooking.enums.WalletDirection;
import com.coursebooking.enums.WalletTransactionSource;
import com.coursebooking.exception.AccessDeniedBusinessException;
import com.coursebooking.exception.BusinessException;
import com.coursebooking.exception.ResourceNotFoundException;
import com.coursebooking.repository.CourseOrderRepository;
import com.coursebooking.repository.OrderStatusHistoryRepository;
import com.coursebooking.repository.PaymentTransactionRepository;
import com.coursebooking.repository.UserRepository;
import com.coursebooking.repository.WalletTopupRequestRepository;
import com.coursebooking.repository.WalletTransactionRepository;
import com.coursebooking.security.CustomUserDetails;
import com.coursebooking.util.DisplayFormatHelper;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ sổ cái ví tài khoản (dùng BigDecimal cho mọi phép tính tiền tệ):
 * - Cấp / Điều chỉnh số dư thủ công (CHỈ ROLE_ADMIN).
 * - Cộng tiền idempotent theo reference_code / sepay_tx_id cho webhook VietQR.
 * - Thanh toán đơn hàng đã COMPLETED bằng số dư ví.
 */
@Service
public class WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletService.class);
    public static final BigDecimal MAX_WALLET_AMOUNT = new BigDecimal("999999999999");

    // Tìm mã NAP... hoặc CB... ở bất kỳ đâu trong content (kể cả khi VietinBank chèn dãy số phía trước)
    private static final Pattern SHORT_TRANSFER_CODE_PATTERN =
            Pattern.compile("(?<![A-Z0-9])(NAP|CB)([A-Z0-9]{8,14})(?![A-Z0-9])");
    private static final Pattern LEGACY_DASHED_CODE_PATTERN =
            Pattern.compile("(?<![A-Z0-9])CB[\\s-]*(\\d{8})[\\s-]*([A-Z0-9]{4})(?![A-Z0-9])");
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final DateTimeFormatter TX_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int USER_HISTORY_PAGE_SIZE = 10;
    private static final int ADMIN_MODAL_LIMIT = 25;
    private static final Pattern THOUSAND_DOT_PATTERN = Pattern.compile("^\\d{1,3}(\\.\\d{3})+$");
    private static final DateTimeFormatter VIEW_TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public record WebhookProcessResult(
            String status,
            String message,
            String orderCode,
            String txCode,
            BigDecimal excessCredited) {
    }

    private final UserRepository userRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final WalletTopupRequestRepository topupRequestRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final CourseOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final AuditLogService auditLogService;
    private final DisplayFormatHelper displayFormatHelper;
    private final AppProperties appProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public WalletService(
            UserRepository userRepository,
            WalletTransactionRepository walletTransactionRepository,
            WalletTopupRequestRepository topupRequestRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            CourseOrderRepository orderRepository,
            OrderStatusHistoryRepository historyRepository,
            AuditLogService auditLogService,
            DisplayFormatHelper displayFormatHelper,
            AppProperties appProperties) {
        this.userRepository = userRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.topupRequestRepository = topupRequestRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.auditLogService = auditLogService;
        this.displayFormatHelper = displayFormatHelper;
        this.appProperties = appProperties;
    }

    /**
     * Tạo yêu cầu nạp ví tự động với mã NAP + 8 ký tự in hoa/số duy nhất ở server.
     * Không nhận số tiền từ frontend; khi có webhook SePay sẽ cộng đúng transferAmount thực nhận.
     */
    @Transactional
    public WalletTopupRequest createTopupRequest(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + userId));
        String code = generateUniqueCode("NAP", 8);
        WalletTopupRequest req = new WalletTopupRequest();
        req.setUser(user);
        req.setTransferCode(code);
        req.setStatus(TopupStatus.PENDING);
        int expMinutes = Math.max(5, appProperties.getVietqr().getQrExpirationMinutes());
        req.setExpiresAt(LocalDateTime.now(AppConstants.APP_ZONE).plusMinutes(expMinutes));
        return topupRequestRepository.save(req);
    }

    /**
     * Tái sử dụng mã nạp ví còn hạn tối thiểu 3 phút để tránh sinh mã rác khi mở/đóng modal nhiều lần.
     */
    @Transactional
    public WalletTopupRequest getOrCreateActiveTopupRequest(Long userId, boolean forceNew) {
        if (!forceNew) {
            LocalDateTime minExpiresAt = LocalDateTime.now(AppConstants.APP_ZONE).plusMinutes(3);
            Optional<WalletTopupRequest> existing = topupRequestRepository
                    .findTopByUserIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(userId, TopupStatus.PENDING, minExpiresAt);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        return createTopupRequest(userId);
    }

    /**
     * Trả về trạng thái yêu cầu nạp ví cho cơ chế polling modal (chống IDOR).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getTopupStatusView(String code, CustomUserDetails currentUser) {
        if (currentUser == null) {
            throw new AccessDeniedBusinessException("Vui lòng đăng nhập để kiểm tra trạng thái nạp ví.");
        }
        String normalized = code == null ? "" : code.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        WalletTopupRequest req = topupRequestRepository.findByTransferCodeIgnoreCase(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mã nạp ví " + normalized));
        if (!req.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedBusinessException("Bạn không có quyền xem yêu cầu nạp ví của người khác.");
        }
        LocalDateTime now = LocalDateTime.now(AppConstants.APP_ZONE);
        boolean completed = req.getStatus() == TopupStatus.COMPLETED;
        boolean expired = req.getStatus() == TopupStatus.EXPIRED
                || (req.getStatus() == TopupStatus.PENDING && req.getExpiresAt() != null && req.getExpiresAt().isBefore(now));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("transferCode", req.getTransferCode());
        payload.put("addInfo", "SEVQR " + req.getTransferCode());
        payload.put("status", req.getStatus().name());
        payload.put("completed", completed);
        payload.put("expired", expired);
        if (completed && req.getReceivedAmount() != null) {
            payload.put("receivedAmount", displayFormatHelper.formatVnd(BigDecimal.valueOf(req.getReceivedAmount())));
        }
        payload.put("newBalance", displayFormatHelper.formatVnd(safeBalance(req.getUser().getBalance())));
        return payload;
    }

    /**
     * Sinh VietQR Quick Link cho yêu cầu nạp ví (không gắn amount cố định, bắt buộc tiền tố SEVQR ).
     */
    public String buildTopupVietQrUrl(WalletTopupRequest req) {
        AppProperties.VietQr qr = appProperties.getVietqr();
        String template = (qr.getTemplate() == null || qr.getTemplate().isBlank()) ? "compact2" : qr.getTemplate().trim();
        String addInfo = URLEncoder.encode("SEVQR " + req.getTransferCode(), StandardCharsets.UTF_8).replace("+", "%20");
        String accountName = URLEncoder.encode(qr.getAccountName() == null ? "" : qr.getAccountName().trim(), StandardCharsets.UTF_8).replace("+", "%20");
        return String.format(
                "https://img.vietqr.io/image/%s-%s-%s.png?addInfo=%s&accountName=%s",
                qr.getBankId().trim(), qr.getAccountNo().trim(), template, addInfo, accountName
        );
    }

    @Transactional(readOnly = true)
    public boolean isSepayTxProcessed(Long sepayTxId) {
        return sepayTxId != null && paymentTransactionRepository.existsBySepayTxId(sepayTxId);
    }

    @Transactional(readOnly = true)
    public PaymentTransaction findLatestPaymentTxForOrder(Long orderId) {
        return paymentTransactionRepository.findTopByOrderIdOrderByCreatedAtDesc(orderId).orElse(null);
    }

    @Transactional(readOnly = true)
    public Map<Long, PaymentTransaction> findLatestPaymentTxMapForOrders(List<Long> orderIds) {
        Map<Long, PaymentTransaction> map = new LinkedHashMap<>();
        if (orderIds == null || orderIds.isEmpty()) {
            return map;
        }
        for (PaymentTransaction tx : paymentTransactionRepository.findByOrderIdInOrderByCreatedAtDesc(orderIds)) {
            if (tx.getOrder() != null) {
                map.putIfAbsent(tx.getOrder().getId(), tx);
            }
        }
        return map;
    }

    /**
     * Admin cộng hoặc trừ số dư ví thủ công; khóa bản ghi User để tránh bấm đúp / race condition.
     */
    @Transactional
    public WalletTransaction adjustBalanceByAdmin(
            Long targetUserId,
            WalletDirection direction,
            BigDecimal amount,
            String note,
            CustomUserDetails adminUser,
            String ipAddress,
            String userAgent) {
        if (adminUser == null || !adminUser.isAdmin()) {
            throw new AccessDeniedBusinessException("Chỉ Quản trị viên mới được phép điều chỉnh số dư ví.");
        }
        if (direction == null) {
            throw new BusinessException("Vui lòng chọn loại điều chỉnh (Cộng tiền hoặc Trừ tiền).");
        }
        validatePositiveAmount(amount);
        String cleanNote = requireNote(note, "Vui lòng nhập lý do điều chỉnh số dư.");

        User target = userRepository.findByIdForUpdate(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + targetUserId));
        User actor = userRepository.findById(adminUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản quản trị #" + adminUser.getId()));

        BigDecimal before = safeBalance(target.getBalance());
        BigDecimal after;
        if (direction == WalletDirection.DEBIT) {
            if (before.compareTo(amount) < 0) {
                throw new BusinessException("Số dư không đủ để trừ.");
            }
            after = before.subtract(amount);
        } else {
            after = before.add(amount);
        }

        target.setBalance(after);
        userRepository.save(target);

        WalletTransaction saved = recordWalletTx(
                target, amount, direction, WalletTransactionSource.MANUAL_ADMIN,
                before, after, null, null, cleanNote, actor);

        String sign = direction == WalletDirection.CREDIT ? "+" : "-";
        String detail = String.format("Điều chỉnh ví %s: %s%s (%s → %s) · Lý do: %s",
                target.getEmail(),
                sign,
                displayFormatHelper.formatVnd(amount),
                displayFormatHelper.formatVnd(before),
                displayFormatHelper.formatVnd(after),
                cleanNote);
        auditLogService.log(actor, null, AuditAction.ADJUST_WALLET_BALANCE, ipAddress, userAgent, detail);
        return saved;
    }

    /**
     * Method nội bộ chuẩn bị sẵn cho webhook nạp tiền tự động VietQR (chưa mở endpoint công khai).
     * Chống cộng trùng 2 lớp: kiểm tra trước/trong khóa PESSIMISTIC_WRITE + filtered unique index ở DB.
     */
    @Transactional
    public Optional<WalletTransaction> creditFromExternalDeposit(
            Long userId,
            BigDecimal amount,
            String referenceCode,
            String note) {
        validatePositiveAmount(amount);
        if (referenceCode == null || referenceCode.trim().isEmpty()) {
            throw new BusinessException("Mã giao dịch tham chiếu (referenceCode) không được để trống.");
        }
        String cleanRef = referenceCode.trim();
        if (cleanRef.length() > 100) {
            throw new BusinessException("Mã giao dịch tham chiếu vượt quá 100 ký tự.");
        }
        String cleanNote = requireNote(note, "Ghi chú nạp tiền tự động không được để trống.");

        if (walletTransactionRepository.existsByReferenceCode(cleanRef)) {
            return Optional.empty();
        }

        User target = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + userId));

        if (walletTransactionRepository.existsByReferenceCode(cleanRef)) {
            return Optional.empty();
        }

        BigDecimal before = safeBalance(target.getBalance());
        BigDecimal after = before.add(amount);
        target.setBalance(after);
        userRepository.save(target);

        return Optional.of(recordWalletTx(
                target, amount, WalletDirection.CREDIT, WalletTransactionSource.AUTO_VIETQR,
                before, after, cleanRef, null, cleanNote, null));
    }

    /**
     * Overload tiện lợi dùng cho endpoint giả lập Dev/Admin.
     */
    @Transactional
    public WebhookProcessResult processIncomingVietQrWebhook(
            String rawTransferCode,
            BigDecimal receivedAmount,
            String rawReferenceCode,
            String rawDescription) {
        return processIncomingVietQrWebhook(null, rawReferenceCode, rawTransferCode, receivedAmount, rawDescription, rawDescription);
    }

    /**
     * Xử lý webhook SePay tiền vào (transferType == "in"):
     * - Ghi 1 dòng bất biến vào [payment_transactions] kèm mã nội bộ tx_code (TXN-yyyyMMdd-XXXXXX).
     * - Chống xử lý lặp theo sepay_tx_id (UNIQUE filtered index).
     * - NAP...: cộng đúng transferAmount từ SePay vào ví (bỏ qua số tiền phía client).
     * - CB...: chỉ duyệt PAID khi transferAmount == expected_amount lưu trong DB; sai số tiền -> AMOUNT_MISMATCH + PENDING_REFUND.
     * - Hết hạn/đã thanh toán/không tìm thấy mã -> lưu EXPIRED_OR_PAID hoặc UNMATCHED + PENDING_REFUND để admin tra soát.
     */
    @Transactional
    public WebhookProcessResult processIncomingVietQrWebhook(
            Long sepayTxId,
            String bankRefCode,
            String rawTransferCode,
            BigDecimal receivedAmount,
            String rawContent,
            String rawPayload) {
        long receivedLong = receivedAmount == null ? 0L : receivedAmount.longValue();
        if (receivedLong <= 0) {
            return new WebhookProcessResult("INVALID_AMOUNT", "Số tiền giao dịch phải lớn hơn 0 VNĐ.", null, null, BigDecimal.ZERO);
        }

        String cleanBankRef = truncate(bankRefCode, 100);
        if (cleanBankRef == null && sepayTxId != null) {
            cleanBankRef = String.valueOf(sepayTxId);
        }

        // 1. Chống xử lý lặp theo sepay_tx_id (và fallback bankRefCode khi không có sepayTxId)
        if (sepayTxId != null && paymentTransactionRepository.existsBySepayTxId(sepayTxId)) {
            return new WebhookProcessResult("ALREADY_PROCESSED", "Giao dịch SePay đã được xử lý trước đó.", null, null, BigDecimal.ZERO);
        }
        if (sepayTxId == null && cleanBankRef != null && walletTransactionRepository.existsByReferenceCode(cleanBankRef)) {
            return new WebhookProcessResult("ALREADY_PROCESSED", "Giao dịch đã được xử lý trước đó.", null, null, BigDecimal.ZERO);
        }

        String txCode = generateUniqueTxCode();
        String extractedCode = extractTransferCode(rawTransferCode, rawContent);
        String cleanContent = truncate(rawContent, 1000);
        String cleanPayload = truncate(rawPayload, 4000);
        LocalDateTime now = LocalDateTime.now(AppConstants.APP_ZONE);

        // 2. Không tìm thấy mã CB.../NAP... -> ghi UNMATCHED + PENDING_REFUND
        if (extractedCode == null) {
            savePaymentTx(txCode, sepayTxId, cleanBankRef, null, PaymentTxType.UNMATCHED,
                    null, null, null, null, receivedLong,
                    PaymentTxStatus.UNMATCHED, RefundStatus.PENDING_REFUND, cleanContent, cleanPayload);
            log.warn("Webhook VietQR không tìm thấy mã CB/NAP (txCode={}, sepayId={}, amount={})", txCode, sepayTxId, receivedLong);
            return new WebhookProcessResult("UNMATCHED", "Không tìm thấy mã đơn/nạp ví trong nội dung chuyển khoản.", null, txCode, BigDecimal.ZERO);
        }

        // 3. Nhánh Nạp Ví (NAP...)
        if (extractedCode.startsWith("NAP")) {
            return handleTopupWebhook(txCode, sepayTxId, cleanBankRef, extractedCode,
                    receivedLong, cleanContent, cleanPayload, now);
        }

        // 4. Nhánh Thanh toán đơn khóa học (CB...)
        return handleOrderWebhook(txCode, sepayTxId, cleanBankRef, extractedCode,
                receivedLong, cleanContent, cleanPayload, now);
    }

    private WebhookProcessResult handleTopupWebhook(
            String txCode, Long sepayTxId, String cleanBankRef, String extractedCode,
            long receivedLong, String cleanContent, String cleanPayload, LocalDateTime now) {
        Optional<WalletTopupRequest> reqOpt = topupRequestRepository.findByTransferCodeForUpdate(extractedCode);
        if (reqOpt.isEmpty()) {
            savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.UNMATCHED,
                    null, null, null, null, receivedLong,
                    PaymentTxStatus.UNMATCHED, RefundStatus.PENDING_REFUND, cleanContent, cleanPayload);
            return new WebhookProcessResult("UNMATCHED", "Không tìm thấy lệnh nạp ví " + extractedCode, null, txCode, BigDecimal.ZERO);
        }
        WalletTopupRequest topup = reqOpt.get();
        if (topup.getStatus() != TopupStatus.PENDING || (topup.getExpiresAt() != null && topup.getExpiresAt().isBefore(now))) {
            if (topup.getStatus() == TopupStatus.PENDING) {
                topup.setStatus(TopupStatus.EXPIRED);
                topupRequestRepository.save(topup);
            }
            savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.WALLET_TOPUP,
                    topup.getUser(), null, topup, null, receivedLong,
                    PaymentTxStatus.EXPIRED_OR_PAID, RefundStatus.PENDING_REFUND, cleanContent, cleanPayload);
            return new WebhookProcessResult("EXPIRED_OR_PAID", "Lệnh nạp ví đã hết hạn hoặc đã xử lý trước đó.", null, txCode, BigDecimal.ZERO);
        }

        User owner = userRepository.findByIdForUpdate(topup.getUser().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + topup.getUser().getId()));
        BigDecimal creditAmount = BigDecimal.valueOf(receivedLong);
        BigDecimal before = safeBalance(owner.getBalance());
        BigDecimal after = before.add(creditAmount);
        owner.setBalance(after);
        userRepository.save(owner);

        recordWalletTx(owner, creditAmount, WalletDirection.CREDIT, WalletTransactionSource.AUTO_VIETQR,
                before, after, sepayTxId != null ? String.valueOf(sepayTxId) : cleanBankRef,
                null, "Nạp ví tự động VietQR (Mã: " + txCode + ", CK: " + extractedCode + ")", null);

        topup.setStatus(TopupStatus.COMPLETED);
        topup.setReceivedAmount(receivedLong);
        topup.setCompletedAt(now);
        topupRequestRepository.save(topup);

        savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.WALLET_TOPUP,
                owner, null, topup, null, receivedLong,
                PaymentTxStatus.SUCCESS, RefundStatus.NONE, cleanContent, cleanPayload);

        return new WebhookProcessResult("SUCCESS",
                "Đã nạp ví tự động +" + displayFormatHelper.formatVnd(creditAmount) + " (Mã: " + txCode + ").",
                null, txCode, BigDecimal.ZERO);
    }

    private WebhookProcessResult handleOrderWebhook(
            String txCode, Long sepayTxId, String cleanBankRef, String extractedCode,
            long receivedLong, String cleanContent, String cleanPayload, LocalDateTime now) {
        Optional<CourseOrder> orderOpt = orderRepository.findByTransferCodeForUpdate(extractedCode);
        if (orderOpt.isEmpty()) {
            String dashedCode = formatDashedOrderCode(extractedCode);
            orderOpt = orderRepository.findByOrderCodeIgnoreCase(dashedCode)
                    .flatMap(found -> orderRepository.findByIdForUpdate(found.getId()));
        }
        if (orderOpt.isEmpty()) {
            savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.UNMATCHED,
                    null, null, null, null, receivedLong,
                    PaymentTxStatus.UNMATCHED, RefundStatus.PENDING_REFUND, cleanContent, cleanPayload);
            log.warn("Webhook VietQR không khớp đơn nào cho mã [{}] (txCode={}, sepayId={})", extractedCode, txCode, sepayTxId);
            return new WebhookProcessResult("UNMATCHED", "Không tìm thấy đơn hàng khớp mã " + extractedCode, null, txCode, BigDecimal.ZERO);
        }

        CourseOrder order = orderOpt.get();
        Long expectedLong = order.getPriceAmount() != null ? order.getPriceAmount().longValue() : null;
        int qrExpireMins = appProperties.getVietqr().getQrExpirationMinutes();
        boolean isPrepaidExpired = order.isAwaitingPrepaidVietQr()
                && order.getCreatedAt() != null
                && order.getCreatedAt().plusMinutes(qrExpireMins).isBefore(now);

        if (order.getPaymentStatus() == PaymentStatus.PAID
                || order.getPaymentStatus() == PaymentStatus.AMOUNT_MISMATCH
                || order.getStatus() == OrderStatus.CANCELLED
                || isPrepaidExpired) {
            savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.COURSE_BOOKING,
                    order.getUser(), order, null, expectedLong, receivedLong,
                    PaymentTxStatus.EXPIRED_OR_PAID, RefundStatus.PENDING_REFUND, cleanContent, cleanPayload);
            return new WebhookProcessResult("EXPIRED_OR_PAID",
                    "Đơn hàng " + order.getOrderCode() + " đã thanh toán, đã hủy, sai tiền trước đó hoặc hết hạn QR.",
                    order.getOrderCode(), txCode, BigDecimal.ZERO);
        }

        if (expectedLong == null || expectedLong <= 0 || receivedLong != expectedLong) {
            // Sai số tiền (thiếu hoặc thừa): KHÔNG duyệt đơn, chuyển AMOUNT_MISMATCH + PENDING_REFUND
            order.setPaymentStatus(PaymentStatus.AMOUNT_MISMATCH);
            orderRepository.save(order);

            savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.COURSE_BOOKING,
                    order.getUser(), order, null, expectedLong, receivedLong,
                    PaymentTxStatus.AMOUNT_MISMATCH, RefundStatus.PENDING_REFUND, cleanContent, cleanPayload);

            String expectedStr = expectedLong != null ? displayFormatHelper.formatVnd(BigDecimal.valueOf(expectedLong)) : "chưa xác định";
            String receivedStr = displayFormatHelper.formatVnd(BigDecimal.valueOf(receivedLong));
            OrderStatusHistory mismatchHistory = new OrderStatusHistory();
            mismatchHistory.setOrder(order);
            mismatchHistory.setOldStatus(order.getStatus());
            mismatchHistory.setNewStatus(order.getStatus());
            mismatchHistory.setChangedBy(order.getUser());
            mismatchHistory.setNote("Sai số tiền chuyển khoản (" + txCode + "): nhận " + receivedStr + ", cần " + expectedStr + ". Chờ admin hoàn tiền.");
            historyRepository.save(mismatchHistory);

            log.warn("Webhook VietQR SAI SỐ TIỀN đơn [{}] (txCode={}, expected={}, received={})",
                    order.getOrderCode(), txCode, expectedLong, receivedLong);
            return new WebhookProcessResult("AMOUNT_MISMATCH",
                    "Sai số tiền — đơn chưa được xác nhận, vui lòng chờ admin hoàn tiền kèm mã " + txCode,
                    order.getOrderCode(), txCode, BigDecimal.ZERO);
        }

        // Khớp đúng 100% số tiền -> khóa User, ghi sổ cái ví kép, duyệt PAID và lưu payment_transactions SUCCESS
        User owner = userRepository.findByIdForUpdate(order.getUser().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + order.getUser().getId()));
        BigDecimal exactAmount = BigDecimal.valueOf(receivedLong);
        BigDecimal before = safeBalance(owner.getBalance());
        BigDecimal afterCredit = before.add(exactAmount);
        BigDecimal finalBalance = afterCredit.subtract(exactAmount);
        String walletRef = sepayTxId != null ? String.valueOf(sepayTxId) : cleanBankRef;

        recordWalletTx(owner, exactAmount, WalletDirection.CREDIT, WalletTransactionSource.AUTO_VIETQR,
                before, afterCredit, walletRef, order,
                "Nhận chuyển khoản VietQR đơn " + order.getOrderCode() + " (Mã: " + txCode + ")", null);

        recordWalletTx(owner, exactAmount, WalletDirection.DEBIT, WalletTransactionSource.ORDER_PAYMENT,
                afterCredit, finalBalance, null, order,
                "Thanh toán đơn hàng " + order.getOrderCode() + " qua VietQR (Mã: " + txCode + ")", null);

        owner.setBalance(finalBalance);
        userRepository.save(owner);

        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPaidAt(now);
        orderRepository.save(order);

        savePaymentTx(txCode, sepayTxId, cleanBankRef, extractedCode, PaymentTxType.COURSE_BOOKING,
                owner, order, null, expectedLong, receivedLong,
                PaymentTxStatus.SUCCESS, RefundStatus.NONE, cleanContent, cleanPayload);

        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrder(order);
        history.setOldStatus(order.getStatus());
        history.setNewStatus(order.getStatus());
        history.setChangedBy(owner);
        history.setNote("Đã nhận thanh toán VietQR tự động (" + displayFormatHelper.formatVnd(exactAmount) + ", Mã: " + txCode + ").");
        historyRepository.save(history);

        auditLogService.log(
                owner,
                order,
                AuditAction.CONFIRM_PAYMENT,
                "webhook",
                "VietQR-Webhook",
                "Webhook VietQR duyệt đơn " + order.getOrderCode() + ": "
                        + displayFormatHelper.formatVnd(exactAmount) + " (txCode: " + txCode + ")");

        return new WebhookProcessResult(
                "PROCESSED",
                "Đã xác nhận thanh toán tự động cho đơn " + order.getOrderCode() + ".",
                order.getOrderCode(),
                txCode,
                BigDecimal.ZERO);
    }

    private WalletTransaction recordWalletTx(
            User user,
            BigDecimal amount,
            WalletDirection direction,
            WalletTransactionSource source,
            BigDecimal balanceBefore,
            BigDecimal balanceAfter,
            String referenceCode,
            CourseOrder order,
            String note,
            User createdBy) {
        WalletTransaction tx = new WalletTransaction();
        tx.setUser(user);
        tx.setAmount(amount);
        tx.setDirection(direction);
        tx.setSource(source);
        tx.setBalanceBefore(balanceBefore);
        tx.setBalanceAfter(balanceAfter);
        tx.setReferenceCode(referenceCode);
        tx.setOrder(order);
        tx.setNote(note);
        tx.setCreatedBy(createdBy);
        return walletTransactionRepository.save(tx);
    }

    private PaymentTransaction savePaymentTx(
            String txCode,
            Long sepayTxId,
            String bankRefCode,
            String transferCode,
            PaymentTxType txType,
            User user,
            CourseOrder order,
            WalletTopupRequest topupRequest,
            Long expectedAmount,
            long receivedAmount,
            PaymentTxStatus status,
            RefundStatus refundStatus,
            String rawContent,
            String rawPayload) {
        PaymentTransaction tx = new PaymentTransaction();
        tx.setTxCode(txCode);
        tx.setSepayTxId(sepayTxId);
        tx.setBankRefCode(bankRefCode);
        tx.setTransferCode(transferCode);
        tx.setTxType(txType);
        tx.setUser(user);
        tx.setOrder(order);
        tx.setTopupRequest(topupRequest);
        tx.setExpectedAmount(expectedAmount);
        tx.setReceivedAmount(receivedAmount);
        tx.setStatus(status);
        tx.setRefundStatus(refundStatus);
        tx.setRawContent(rawContent);
        tx.setRawPayload(rawPayload);
        return paymentTransactionRepository.save(tx);
    }

    private String generateUniqueTxCode() {
        String datePart = LocalDateTime.now(AppConstants.APP_ZONE).format(TX_DATE_FORMAT);
        for (int attempt = 0; attempt < 25; attempt++) {
            String candidate = "TXN-" + datePart + "-" + randomCode(6);
            if (!paymentTransactionRepository.existsByTxCode(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Không thể sinh mã giao dịch tx_code duy nhất.");
    }

    private String generateUniqueCode(String prefix, int randomLen) {
        for (int attempt = 0; attempt < 25; attempt++) {
            String candidate = prefix + randomCode(randomLen);
            boolean exists = "NAP".equals(prefix)
                    ? topupRequestRepository.existsByTransferCode(candidate)
                    : orderRepository.existsByTransferCode(candidate);
            if (!exists) {
                return candidate;
            }
        }
        throw new IllegalStateException("Không thể sinh mã chuyển khoản duy nhất.");
    }

    private String randomCode(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(CODE_ALPHABET.charAt(secureRandom.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private String truncate(String val, int maxLen) {
        if (val == null || val.isBlank()) {
            return null;
        }
        String trimmed = val.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    private String extractTransferCode(String rawTransferCode, String rawDescription) {
        for (String candidate : new String[]{rawTransferCode, rawDescription}) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            String upper = candidate.toUpperCase();
            Matcher legacyMatcher = LEGACY_DASHED_CODE_PATTERN.matcher(upper);
            if (legacyMatcher.find()) {
                return "CB" + legacyMatcher.group(1) + legacyMatcher.group(2);
            }
            Matcher shortMatcher = SHORT_TRANSFER_CODE_PATTERN.matcher(upper);
            if (shortMatcher.find()) {
                return shortMatcher.group(1) + shortMatcher.group(2);
            }
        }
        return null;
    }

    private String formatDashedOrderCode(String compactCode) {
        if (compactCode != null && compactCode.length() == 14 && compactCode.startsWith("CB")) {
            return compactCode.substring(0, 2) + "-" + compactCode.substring(2, 10) + "-" + compactCode.substring(10);
        }
        return compactCode;
    }

    /**
     * Khách hàng tự thanh toán đơn hàng COMPLETED + UNPAID bằng số dư ví trong 1 transaction.
     * Luôn khóa CourseOrder trước rồi mới khóa User để tránh double-charge và deadlock.
     */
    @Transactional
    public WalletTransaction payOrderWithWallet(
            Long orderId,
            CustomUserDetails currentUser,
            String ipAddress,
            String userAgent) {
        if (currentUser == null) {
            throw new AccessDeniedBusinessException("Vui lòng đăng nhập để thanh toán.");
        }

        CourseOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng #" + orderId));
        if (!order.getUser().getId().equals(currentUser.getId())) {
            throw new AccessDeniedBusinessException("Bạn không có quyền thanh toán đơn hàng của người khác.");
        }
        if (order.getStatus() != OrderStatus.COMPLETED) {
            throw new BusinessException("Chỉ có thể thanh toán khi đơn hàng đã Hoàn thành.");
        }
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            throw new BusinessException("Đơn hàng này đã được thanh toán trước đó.");
        }
        BigDecimal price = order.getPriceAmount();
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Đơn hàng chưa có số tiền hợp lệ.");
        }

        User owner = userRepository.findByIdForUpdate(currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản #" + currentUser.getId()));

        BigDecimal before = safeBalance(owner.getBalance());
        if (before.compareTo(price) < 0) {
            throw new BusinessException("Số dư ví không đủ để thanh toán đơn hàng này.");
        }
        BigDecimal after = before.subtract(price);

        owner.setBalance(after);
        userRepository.save(owner);

        WalletTransaction saved = recordWalletTx(
                owner, price, WalletDirection.DEBIT, WalletTransactionSource.ORDER_PAYMENT,
                before, after, null, order, "Thanh toán đơn hàng " + order.getOrderCode(), owner);

        order.setPaymentStatus(PaymentStatus.PAID);
        order.setPaidAt(LocalDateTime.now(AppConstants.APP_ZONE));
        orderRepository.save(order);

        String formattedPrice = displayFormatHelper.formatVnd(price);
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrder(order);
        history.setOldStatus(order.getStatus());
        history.setNewStatus(order.getStatus());
        history.setChangedBy(owner);
        history.setNote("Khách hàng thanh toán bằng số dư ví (" + formattedPrice + ").");
        historyRepository.save(history);

        auditLogService.log(
                owner,
                order,
                AuditAction.CONFIRM_PAYMENT,
                ipAddress,
                userAgent,
                "Thanh toán đơn " + order.getOrderCode() + " bằng số dư ví: " + formattedPrice);
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<WalletTransaction> getUserTransactions(Long userId, int page) {
        return getUserTransactions(userId, page, USER_HISTORY_PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public Page<WalletTransaction> getUserTransactions(Long userId, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 50);
        Pageable pageable = PageRequest.of(Math.max(page, 0), safeSize);
        return walletTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
    }

    @Transactional(readOnly = true)
    public List<WalletTransactionViewDto> getRecentTransactionViews(Long userId) {
        Pageable pageable = PageRequest.of(0, ADMIN_MODAL_LIMIT);
        return walletTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .getContent()
                .stream()
                .map(tx -> {
                    String sign = tx.getDirection() == WalletDirection.CREDIT ? "+" : "-";
                    String orderCode = tx.getOrder() != null ? tx.getOrder().getOrderCode() : null;
                    String orderUrl = tx.getOrder() != null ? "/orders/" + tx.getOrder().getId() : null;
                    String createdByName = tx.getCreatedBy() != null ? tx.getCreatedBy().getFullName() : "Hệ thống tự động";
                    return new WalletTransactionViewDto(
                            tx.getId(),
                            tx.getCreatedAt() != null ? tx.getCreatedAt().format(VIEW_TIME_FORMAT) : "",
                            tx.getSource().getLabel(),
                            tx.getDirection().name(),
                            sign + displayFormatHelper.formatVnd(tx.getAmount()),
                            displayFormatHelper.formatVnd(tx.getBalanceAfter()),
                            tx.getNote(),
                            orderCode,
                            orderUrl,
                            createdByName
                    );
                })
                .toList();
    }

    private BigDecimal safeBalance(BigDecimal balance) {
        return balance == null ? BigDecimal.ZERO : balance;
    }

    /**
     * Chuẩn hóa và kiểm tra chuỗi số tiền nguyên dương VNĐ (chấp nhận dấu phẩy/chấm tách nghìn và khoảng trắng).
     */
    public BigDecimal parsePositiveIntegerVnd(String rawAmount) {
        if (rawAmount == null || rawAmount.trim().isEmpty()) {
            throw new BusinessException("Vui lòng nhập số tiền.");
        }
        String cleaned = rawAmount.trim().replaceAll("\\s+", "").replace(",", "");
        if (THOUSAND_DOT_PATTERN.matcher(cleaned).matches()) {
            cleaned = cleaned.replace(".", "");
        }
        if (cleaned.startsWith("-")) {
            throw new BusinessException("Số tiền phải lớn hơn 0 VNĐ.");
        }
        if (cleaned.contains(".")) {
            throw new BusinessException("Số tiền phải là số nguyên VNĐ, không nhập phần thập phân.");
        }
        if (!cleaned.matches("^\\+?\\d+$")) {
            throw new BusinessException("Số tiền không hợp lệ. Vui lòng chỉ nhập số nguyên dương VNĐ.");
        }
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(cleaned);
        } catch (NumberFormatException ex) {
            throw new BusinessException("Số tiền không hợp lệ. Vui lòng chỉ nhập số nguyên dương VNĐ.");
        }
        validatePositiveAmount(parsed);
        return parsed.setScale(0);
    }

    private void validatePositiveAmount(BigDecimal amount) {
        if (amount == null) {
            throw new BusinessException("Vui lòng nhập số tiền.");
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Số tiền phải lớn hơn 0 VNĐ.");
        }
        if (amount.stripTrailingZeros().scale() > 0) {
            throw new BusinessException("Số tiền phải là số nguyên VNĐ, không nhập phần thập phân.");
        }
        if (amount.compareTo(MAX_WALLET_AMOUNT) > 0) {
            throw new BusinessException("Số tiền không được vượt quá 999,999,999,999 VNĐ.");
        }
    }

    private String requireNote(String note, String errorMessage) {
        String trimmed = note == null ? "" : note.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException(errorMessage);
        }
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500);
    }
}
