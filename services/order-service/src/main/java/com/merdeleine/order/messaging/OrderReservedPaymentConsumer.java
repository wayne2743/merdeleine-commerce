package com.merdeleine.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.OrderStatus;
import com.merdeleine.enums.PaymentProvider;
import com.merdeleine.messaging.OrderReservedEvent;
import com.merdeleine.messaging.PaymentRequestedEvent;
import com.merdeleine.order.entity.Order;
import com.merdeleine.order.entity.OutboxEvent;
import com.merdeleine.order.enums.OutboxEventStatus;
import com.merdeleine.order.repository.OrderRepository;
import com.merdeleine.order.repository.OutboxEventRepository;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

@Component
public class OrderReservedPaymentConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderReservedPaymentConsumer.class);

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String paymentRequestedTopic;

    public OrderReservedPaymentConsumer(OrderRepository orderRepository,
                                        OutboxEventRepository outboxEventRepository,
                                        ObjectMapper objectMapper,
                                        @Value("${app.kafka.topic.payment-requested-events}") String paymentRequestedTopic) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.paymentRequestedTopic = paymentRequestedTopic;
    }

    @KafkaListener(
            topics = "${app.kafka.topic.order-reserved-events}",
            groupId = "${app.kafka.consumer.group-id}-payment-request"
    )
    @Transactional
    public void onMessage(OrderReservedEvent event, Acknowledgment ack) {
        Order order = orderRepository.findById(event.orderId())
                .orElseThrow(() -> new IllegalStateException("Order not found: " + event.orderId()));

        // 同一訂單可能因 Kafka redelivery 再次收到事件；付款已建立或已完成時不可重複發起。
        if (order.getStatus() != OrderStatus.RESERVED) {
            log.info("[OrderReserved] payment already requested or completed, orderId={}, status={}",
                    order.getId(), order.getStatus());
            acknowledgeAfterCommit(ack);
            return;
        }

        OffsetDateTime base = event.occurredAt() == null ? OffsetDateTime.now() : event.occurredAt();
        OffsetDateTime paymentDueAt = base.toLocalDate()
                .atTime(LocalTime.MIDNIGHT)
                .atOffset(base.getOffset())
                .plusDays(3);

        order.setStatus(OrderStatus.PAYMENT_REQUESTED);
        order.setPaymentDueAt(paymentDueAt);

        PaymentRequestedEvent paymentRequested = new PaymentRequestedEvent(
                UUID.randomUUID(),
                paymentRequestedTopic,
                order.getId(),
                order.getCustomerId(),
                order.getTotalAmountCents(),
                order.getCurrency(),
                paymentDueAt,
                PaymentProvider.NewebPay
        );
        writeOutbox("Order", order.getId(), paymentRequestedTopic, paymentRequested);

        log.info("[OrderReserved] payment requested, orderId={}, paymentDueAt={}",
                order.getId(), paymentDueAt);
        acknowledgeAfterCommit(ack);
    }

    private void writeOutbox(String aggregateType, UUID aggregateId, String eventType, Object payload) {
        OutboxEvent event = new OutboxEvent();
        event.setId(UUID.randomUUID());
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(objectMapper.valueToTree(payload));
        event.setStatus(OutboxEventStatus.NEW);
        outboxEventRepository.save(event);
    }

    private static void acknowledgeAfterCommit(Acknowledgment ack) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    ack.acknowledge();
                }
            });
        } else {
            ack.acknowledge();
        }
    }
}
