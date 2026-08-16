package com.merdeleine.messaging;

import java.time.OffsetDateTime;
import java.util.UUID;

public record OrderRefundedEvent(
        UUID eventId,
        String eventType,
        UUID orderId,
        UUID customerId,
        UUID sellWindowId,
        UUID productId,
        int quantity,
        OffsetDateTime occurredAt
) {
}
