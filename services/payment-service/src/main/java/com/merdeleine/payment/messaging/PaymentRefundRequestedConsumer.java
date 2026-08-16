package com.merdeleine.payment.messaging;

import com.merdeleine.messaging.PaymentRefundRequestedEvent;
import com.merdeleine.payment.service.NewebPayRefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
public class PaymentRefundRequestedConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentRefundRequestedConsumer.class);

    private final NewebPayRefundService refundService;

    public PaymentRefundRequestedConsumer(NewebPayRefundService refundService) {
        this.refundService = refundService;
    }

    @KafkaListener(
            topics = "${app.kafka.topic.payment-refund-requested-events}",
            groupId = "${app.kafka.consumer.group-id}"
    )
    public void onMessage(PaymentRefundRequestedEvent event, Acknowledgment ack) {
        String idempotencyKey = "campaign-failed:" + event.orderId();
        refundService.refundRemainingByOrderId(event.orderId(), idempotencyKey);
        log.info("[PaymentRefundRequested] processed orderId={}, reason={}", event.orderId(), event.reason());
        ack.acknowledge();
    }
}
