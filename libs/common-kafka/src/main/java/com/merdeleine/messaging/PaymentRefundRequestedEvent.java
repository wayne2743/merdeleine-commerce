package com.merdeleine.messaging;

import java.util.UUID;

public record PaymentRefundRequestedEvent(
        UUID eventId,
        String eventType,
        UUID orderId,
        String reason
) {
}
