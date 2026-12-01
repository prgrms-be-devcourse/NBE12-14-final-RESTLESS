package com.restless.ticketing.application;

import com.restless.concert.application.ConcertQueryService;
import com.restless.concert.application.dto.TicketNotificationPerformance;
import com.restless.notification.application.NotificationDispatcher;
import com.restless.notification.application.NotificationRequest;
import com.restless.notification.application.NotificationWriter;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class TicketNotificationListener {
    private static final DateTimeFormatter PERFORMANCE_TIME = DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH:mm");

    private final NotificationDispatcher dispatcher;
    private final NotificationWriter writer;
    private final ConcertQueryService concerts;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPerformanceCancelled(TicketPerformanceCancelledEvent event) {
        PerformanceInfoHolder info = new PerformanceInfoHolder(event.performanceId());
        dispatcher.submitMany(event.recipients(), recipient -> "TICKET_CANCELLED:" + recipient.reservationId(), recipient -> {
            TicketNotificationPerformance performance = info.get();
            String body = cancellationBody(performance, recipient.refundReconciliationRequired());
            writer.save(new NotificationRequest(recipient.userId(), "TICKET_CANCELLED", "예매 회차가 취소됐어요", body,
                    "TICKET", recipient.reservationId(), "TICKET_CANCELLED:" + recipient.reservationId(), null,
                    event.cancelledAt()));
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReservationResult(TicketReservationResultEvent event) {
        dispatcher.submit("TICKET:" + event.result() + ":" + event.reservationId(), () -> {
            TicketNotificationPerformance performance = concerts.getTicketNotificationPerformance(event.performanceId());
            String type = "TICKET_" + event.result();
            String key = eventKey(event);
            boolean ticketTarget = switch (event.result()) {
                case CANCELLED, REFUNDED, PAYMENT_CONFIRMED -> true;
                case REFUND_REJECTED, PAYMENT_FAILED, PAYMENT_REFUNDED -> false;
            };
            writer.save(new NotificationRequest(event.userId(), type, title(event.result()), body(event, performance),
                    ticketTarget ? "TICKET" : "ORDER", ticketTarget ? event.reservationId() : event.orderId(), key,
                    null, event.occurredAt()));
        });
    }

    private static String eventKey(TicketReservationResultEvent event) {
        return switch (event.result()) {
            case CANCELLED -> "TICKET_CANCELLED:" + event.reservationId();
            case REFUNDED -> "TICKET_REFUNDED:" + event.reservationId();
            case REFUND_REJECTED -> "TICKET_REFUND_REJECTED:" + event.reservationId() + ":" + epochMicros(event.occurredAt());
            case PAYMENT_CONFIRMED -> "TICKET_PAYMENT_CONFIRMED:" + event.paymentId();
            case PAYMENT_FAILED -> "TICKET_PAYMENT_FAILED:" + event.paymentId();
            case PAYMENT_REFUNDED -> "TICKET_PAYMENT_REFUNDED:" + event.reservationId();
        };
    }

    private static long epochMicros(java.time.Instant instant) {
        var truncated = instant.truncatedTo(ChronoUnit.MICROS);
        return Math.addExact(Math.multiplyExact(truncated.getEpochSecond(), 1_000_000L), truncated.getNano() / 1_000);
    }

    private static String title(TicketReservationResultEvent.Result result) {
        return switch (result) {
            case CANCELLED -> "예매 회차가 취소됐어요";
            case REFUNDED -> "티켓 예매 환불이 완료됐어요";
            case REFUND_REJECTED -> "티켓 예매 환불 확인이 필요해요";
            case PAYMENT_CONFIRMED -> "티켓 결제가 확인됐어요";
            case PAYMENT_FAILED -> "티켓 결제에 실패했어요";
            case PAYMENT_REFUNDED -> "티켓 결제가 환불됐어요";
        };
    }

    private static String body(TicketReservationResultEvent event, TicketNotificationPerformance performance) {
        String prefix = performance.concertTitle() + " " + performanceTime(performance) + " 회차: ";
        return prefix + switch (event.result()) {
            case CANCELLED -> "주최 측 취소로 예매가 취소됐어요. 결제 금액은 전액 환불됩니다.";
            case REFUNDED -> "티켓 예매 환불이 완료됐어요.";
            case REFUND_REJECTED -> "환불이 확정되지 않아 확인이 필요해요. 주문 내역을 확인해 주세요.";
            case PAYMENT_CONFIRMED -> "결제가 확인되어 예매가 확정됐어요.";
            case PAYMENT_FAILED -> event.retryable()
                    ? "결제에 실패했어요. 기한 안에 다시 결제해 주세요."
                    : "결제에 실패해 예매가 완료되지 않았어요.";
            case PAYMENT_REFUNDED -> "결제가 확정되지 않아 자동 환불이 완료됐어요.";
        };
    }

    private static String cancellationBody(TicketNotificationPerformance performance, boolean refundReconciliationRequired) {
        String prefix = performance.concertTitle() + " " + performanceTime(performance) + " 회차가 주최 측 사정으로 취소됐어요. ";
        return prefix + (refundReconciliationRequired
                ? "환불 결과 확인이 필요하므로 주문 내역을 확인해 주세요."
                : "결제 금액은 전액 환불됩니다.");
    }

    private static String performanceTime(TicketNotificationPerformance performance) {
        ZoneId zone = ZoneId.of(performance.venueTimezone());
        return PERFORMANCE_TIME.withZone(zone).format(performance.startsAt()) + " (" + zone.getId() + ")";
    }

    private final class PerformanceInfoHolder {
        private final Long performanceId;
        private boolean attempted;
        private TicketNotificationPerformance value;
        private RuntimeException failure;

        private PerformanceInfoHolder(Long performanceId) { this.performanceId = performanceId; }

        private TicketNotificationPerformance get() {
            if (!attempted) {
                attempted = true;
                try {
                    value = concerts.getTicketNotificationPerformance(performanceId);
                } catch (RuntimeException exception) {
                    failure = exception;
                }
            }
            if (failure != null) throw failure;
            return value;
        }
    }
}
