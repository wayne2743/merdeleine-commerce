package com.merdeleine.payment.messaging;

import com.merdeleine.messaging.PaymentRefundRequestedEvent;
import com.merdeleine.payment.service.NewebPayRefundService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.util.UUID;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentRefundRequestedConsumerTest {

    @Mock private NewebPayRefundService refundService;
    @Mock private Acknowledgment acknowledgment;

    @Test
    void failedCampaignShouldRefundRemainingBalanceWithStableIdempotencyKey() {
        UUID orderId = UUID.randomUUID();
        PaymentRefundRequestedEvent event = new PaymentRefundRequestedEvent(
                UUID.randomUUID(), "payment.refund.requested.v1", orderId, "CAMPAIGN_THRESHOLD_NOT_REACHED"
        );

        new PaymentRefundRequestedConsumer(refundService).onMessage(event, acknowledgment);

        verify(refundService).refundRemainingByOrderId(orderId, "campaign-failed:" + orderId);
        verify(acknowledgment).acknowledge();
    }
}
