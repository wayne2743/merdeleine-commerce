package com.merdeleine.messaging;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CampaignFailedEvent(
        UUID eventId,
        String eventType,
        UUID sellWindowId,
        UUID productId,
        int paidQuantity,
        int thresholdQuantity,
        OffsetDateTime occurredAt
) {
}
