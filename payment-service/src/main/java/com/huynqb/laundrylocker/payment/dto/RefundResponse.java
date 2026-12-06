package com.huynqb.laundrylocker.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record RefundResponse(
        Long id,
        Long paymentId,
        Long orderId,
        Long userId,
        BigDecimal amount,
        String status,
        String reason,
        String transactionId,
        String bankName,
        String bankCode,
        String accountNumber,
        String accountHolderName,
        String rejectionReason,
        String bankTransferRef,
        String proofImageUrl,
        String customerAttachmentUrl,
        Long processedByUserId,
        LocalDateTime requestedAt,
        LocalDateTime processedAt,
        String orderCode,
        BigDecimal orderTotalPrice,
        BigDecimal orderPaidAmount,
        BigDecimal paymentAmount,
        BigDecimal parcelDeclaredValue,
        BigDecimal refundPercentage) {

    public RefundResponse(
            Long id,
            Long paymentId,
            Long orderId,
            Long userId,
            BigDecimal amount,
            String status,
            String reason,
            String transactionId,
            String bankName,
            String bankCode,
            String accountNumber,
            String accountHolderName,
            String rejectionReason,
            String bankTransferRef,
            String proofImageUrl,
            String customerAttachmentUrl,
            Long processedByUserId,
            LocalDateTime requestedAt,
            LocalDateTime processedAt) {
        this(
                id, paymentId, orderId, userId, amount, status, reason, transactionId,
                bankName, bankCode, accountNumber, accountHolderName, rejectionReason,
                bankTransferRef, proofImageUrl, customerAttachmentUrl, processedByUserId,
                requestedAt, processedAt,
                null, null, null, null, null, null);
    }

    public RefundResponse(
            Long id,
            Long paymentId,
            Long orderId,
            BigDecimal amount,
            String status,
            String reason,
            String transactionId,
            Long processedByUserId,
            LocalDateTime requestedAt,
            LocalDateTime processedAt) {
        this(
                id,
                paymentId,
                orderId,
                null,
                amount,
                status,
                reason,
                transactionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                processedByUserId,
                requestedAt,
                processedAt,
                null,
                null,
                null,
                null,
                null,
                null);
    }
}
