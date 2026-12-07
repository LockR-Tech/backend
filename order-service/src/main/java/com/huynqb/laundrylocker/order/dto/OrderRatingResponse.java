package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// Đánh giá đơn trả cho khách; `adminReply` / `repliedAt` là câu trả lời của Lock.R (null khi chưa trả lời).
public record OrderRatingResponse(Long id, Long orderId, Long userId, Integer rating, String comment,
                                  LocalDateTime createdAt, String adminReply, LocalDateTime repliedAt) {
}
