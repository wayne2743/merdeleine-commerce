package com.merdeleine.production.mapper;

import com.merdeleine.messaging.OrderCancelledEvent;
import com.merdeleine.messaging.OrderReservedEvent;
import com.merdeleine.messaging.PaymentPaidEvent;
import com.merdeleine.messaging.OrderRefundedEvent;
import com.merdeleine.production.entity.BatchCounter;
import com.merdeleine.production.entity.CounterEventLog;

import java.util.UUID;

public class CounterEventLogMapper {

    public CounterEventLog toCounterEventLog(OrderReservedEvent orderReservedEvent, BatchCounter batchCounter) {
        return new CounterEventLog(
                UUID.randomUUID(),
                batchCounter,
                orderReservedEvent.eventType(),
                orderReservedEvent.eventId(),
                orderReservedEvent.quantity()
        );
    }

    public CounterEventLog toReverseCounterEventLog(OrderCancelledEvent orderCancelledEvent, BatchCounter batchCounter) {
        return new CounterEventLog(
                UUID.randomUUID(),
                batchCounter,
                orderCancelledEvent.eventType(),
                orderCancelledEvent.eventId(),
                -orderCancelledEvent.quantity()
        );
    }

    public CounterEventLog toCounterEventLog(PaymentPaidEvent paymentPaidEvent, BatchCounter batchCounter) {
        return new CounterEventLog(
                UUID.randomUUID(),
                batchCounter,
                paymentPaidEvent.eventType(),
                paymentPaidEvent.eventId(),
                paymentPaidEvent.quantity()
        );
    }

    public CounterEventLog toRefundEventLog(OrderRefundedEvent event, BatchCounter batchCounter) {
        return new CounterEventLog(
                UUID.randomUUID(),
                batchCounter,
                event.eventType(),
                event.eventId(),
                -event.quantity()
        );
    }

}
