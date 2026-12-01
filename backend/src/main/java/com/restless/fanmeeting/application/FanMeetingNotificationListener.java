package com.restless.fanmeeting.application;

import com.restless.fanmeeting.infrastructure.FanMeetingEventRepository;
import com.restless.notification.application.NotificationDispatcher;
import com.restless.notification.application.NotificationRequest;
import com.restless.notification.application.NotificationWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class FanMeetingNotificationListener {
    private final NotificationDispatcher dispatcher;
    private final NotificationWriter writer;
    private final FanMeetingEventRepository events;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderResult(FanMeetingOrderResultEvent event) {
        dispatcher.submit("FANMEETING:" + event.result() + ":" + event.orderId(), () -> {
            String title = events.findTitleById(event.eventId()).orElseThrow();
            String type = "FANMEETING_" + event.result();
            String key = switch (event.result()) {
                case EXPIRED -> "FANMEETING_EXPIRED:" + event.orderId();
                case PAYMENT_CONFIRMED -> "FANMEETING_PAYMENT_CONFIRMED:" + event.paymentId();
                case PAYMENT_FAILED -> "FANMEETING_PAYMENT_FAILED:" + event.paymentId();
                case REFUNDED -> "FANMEETING_REFUNDED:" + event.orderId();
            };
            String body = switch (event.result()) {
                case EXPIRED -> title + " 결제 기한이 지나 당첨이 취소되었어요.";
                case PAYMENT_CONFIRMED -> title + " 결제가 확인되었어요.";
                case PAYMENT_FAILED -> title + " 결제에 실패했어요. 결제 기한 안에 다시 결제할 수 있어요.";
                case REFUNDED -> title + " 결제가 자동 환불되었어요.";
            };
            writer.save(new NotificationRequest(event.userId(), type, notificationTitle(event.result()), body,
                    "FAN_MEETING", event.eventId(), key, null, event.occurredAt()));
        });
    }

    private static String notificationTitle(FanMeetingOrderResultEvent.Result result) {
        return switch (result) {
            case EXPIRED -> "팬미팅 당첨이 취소되었어요";
            case PAYMENT_CONFIRMED -> "팬미팅 결제가 확인되었어요";
            case PAYMENT_FAILED -> "팬미팅 결제가 실패했어요";
            case REFUNDED -> "팬미팅 결제가 환불되었어요";
        };
    }
}
