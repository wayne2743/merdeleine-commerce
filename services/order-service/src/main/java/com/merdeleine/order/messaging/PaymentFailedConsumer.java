package com.merdeleine.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.OrderStatus;
import com.merdeleine.enums.PaymentProvider;
import com.merdeleine.messaging.PaymentFailedEvent;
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

import java.time.OffsetDateTime;
import java.util.UUID;

@Component
public class PaymentFailedConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentFailedConsumer.class);

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String paymentRequestedTopic;

    public PaymentFailedConsumer(OrderRepository orderRepository,
                                 OutboxEventRepository outboxEventRepository,
                                 ObjectMapper objectMapper,
                                 @Value("${app.kafka.topic.payment-requested-events}") String paymentRequestedTopic) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.paymentRequestedTopic = paymentRequestedTopic;
    }

    @KafkaListener(
            topics = "${app.kafka.topic.payment-failed-events}",
            groupId = "${app.kafka.consumer.group-id}"
    )
    @Transactional
    public void onMessage(PaymentFailedEvent event, Acknowledgment ack) {
        Order order = orderRepository.findById(event.orderId())
                .orElseThrow(() -> new IllegalStateException("Order not found: " + event.orderId()));

        if (order.getStatus() != OrderStatus.PAYMENT_REQUESTED) {
            log.info("[PaymentFailed] order no longer accepts payment retry, orderId={}, status={}",
                    order.getId(), order.getStatus());
            acknowledgeAfterCommit(ack);
            return;
        }

        String failureMarker = event.paymentId() + ":" + event.paymentStatus();
        if (failureMarker.equals(order.getLastPaymentError())) {
            log.info("[PaymentFailed] duplicate event, paymentId={}", event.paymentId());
            acknowledgeAfterCommit(ack);
            return;
        }

        int failedCount = order.getPaymentFailedCount() == null ? 0 : order.getPaymentFailedCount();
        order.setPaymentFailedCount(failedCount + 1);
        order.setLastPaymentError(failureMarker);

        OffsetDateTime dueAt = order.getPaymentDueAt();
        if (dueAt == null || !dueAt.isAfter(OffsetDateTime.now())) {
            log.info("[PaymentFailed] retry window expired, orderId={}, dueAt={}", order.getId(), dueAt);
            acknowledgeAfterCommit(ack);
            return;
        }

        PaymentRequestedEvent retry = new PaymentRequestedEvent(
                UUID.randomUUID(),
                paymentRequestedTopic,
                order.getId(),
                order.getCustomerId(),
                order.getTotalAmountCents(),
                order.getCurrency(),
                dueAt,
                PaymentProvider.NewebPay
        );
        writeOutbox("Order", order.getId(), paymentRequestedTopic, retry);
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
