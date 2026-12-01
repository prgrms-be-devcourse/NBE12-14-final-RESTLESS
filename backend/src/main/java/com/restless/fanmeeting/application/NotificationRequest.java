package com.restless.fanmeeting.application;

import java.time.Instant;

/** 알림 요청 1건 (transactions.md 11절). type은 WINNER(추첨 당첨) 또는 PROMOTION(승격). */
public record NotificationRequest(String type, Long eventId, Long orderId, Long userId, Instant paymentDeadline,
                                  Instant issuedAt) {

    public static NotificationRequest winner(Long eventId, Long orderId, Long userId, Instant paymentDeadline,
                                             Instant issuedAt) {
        return new NotificationRequest("WINNER", eventId, orderId, userId, paymentDeadline, issuedAt);
    }

    public static NotificationRequest promotion(Long eventId, Long orderId, Long userId, Instant paymentDeadline,
                                                Instant issuedAt) {
        return new NotificationRequest("PROMOTION", eventId, orderId, userId, paymentDeadline, issuedAt);
    }
}
