package com.coursebooking.dto;

/**
 * DTO hiển thị lịch sử biến động số dư ví dạng JSON cho modal quản trị của Admin.
 */
public record WalletTransactionViewDto(
        Long id,
        String createdAtFormatted,
        String sourceLabel,
        String direction,
        String signedAmountFormatted,
        String balanceAfterFormatted,
        String note,
        String orderCode,
        String orderUrl,
        String createdByName
) {
}
