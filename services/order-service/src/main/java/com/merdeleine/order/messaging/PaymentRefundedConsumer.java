package com.merdeleine.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.OrderStatus;
import com.merdeleine.messaging.OrderRefundedEvent;
import com.merdeleine.messaging.PaymentRefundedEvent;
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

import java.time.OffsetDateTime;
import java.util.UUID;

@Component
public class PaymentRefundedConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentRefundedConsumer.class);

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String orderRefundedTopic;

    public PaymentRefundedConsumer(OrderRepository orderRepository,
                                   OutboxEventRepository outboxEventRepository,
                                   ObjectMapper objectMapper,
                                   @Value("${app.kafka.topic.order-refunded-events}") String orderRefundedTopic) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.orderRefundedTopic = orderRefundedTopic;
    }

    @KafkaListener(
            topics = "${app.kafka.topic.payment-refunded-events}",
            groupId = "${app.kafka.consumer.group-id}"
    )
    @Transactional
    public void onMessage(PaymentRefundedEvent event, Acknowledgment ack) {
        if (!event.fullyRefunded()) {
            acknowledgeAfterCommit(ack);
            return;
        }

        Order order = orderRepository.findById(event.orderId())
                .orElseThrow(() -> new IllegalStateException("Order not found: " + event.orderId()));
        if (order.getStatus() == OrderStatus.REFUNDED) {
            acknowledgeAfterCommit(ack);
            return;
        }
        if (order.getStatus() != OrderStatus.PAID) {
            log.warn("[PaymentRefunded] full refund received for non-paid order, orderId={}, status={}",
                    order.getId(), order.getStatus());
            acknowledgeAfterCommit(ack);
            return;
        }
        if (order.getItem() == null) {
            throw new IllegalStateException("Order item missing for refunded order: " + order.getId());
        }

        order.setStatus(OrderStatus.REFUNDED);
        OrderRefundedEvent refunded = new OrderRefundedEvent(
                UUID.randomUUID(),
                orderRefundedTopic,
                order.getId(),
                order.getCustomerId(),
                order.getSellWindowId(),
                order.getItem().getProductId(),
                order.getItem().getQuantity(),
                OffsetDateTime.now()
        );
        writeOutbox("Order", order.getId(), orderRefundedTopic, refunded);
        acknowledgeAfterCommit(ack);
    }

    private void writeOutbox(String aggregateType, UUID aggregateId, String eventType, Object payload) {
        OutboxEvent outbox = new OutboxEvent();
        outbox.setId(UUID.randomUUID());
        outbox.setAggregateType(aggregateType);
        outbox.setAggregateId(aggregateId);
        outbox.setEventType(eventType);
        outbox.setPayload(objectMapper.valueToTree(payload));
        outbox.setStatus(OutboxEventStatus.NEW);
        outboxEventRepository.save(outbox);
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
