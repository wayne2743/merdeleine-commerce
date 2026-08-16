package com.merdeleine.messaging;

import java.util.UUID;

public record PaymentRefundedEvent(
        UUID eventId,
        String eventType,
        UUID paymentId,
        UUID orderId,
        int amount,
        boolean fullyRefunded
) {
}
