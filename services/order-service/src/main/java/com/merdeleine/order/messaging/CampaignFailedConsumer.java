package com.merdeleine.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.OrderStatus;
import com.merdeleine.messaging.CampaignFailedEvent;
import com.merdeleine.messaging.PaymentRefundRequestedEvent;
import com.merdeleine.order.entity.Order;
import com.merdeleine.order.entity.OutboxEvent;
import com.merdeleine.order.enums.OutboxEventStatus;
import com.merdeleine.order.repository.OrderRepository;
import com.merdeleine.order.repository.OutboxEventRepository;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Component
public class CampaignFailedConsumer {

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String refundRequestedTopic;

    public CampaignFailedConsumer(OrderRepository orderRepository,
                                  OutboxEventRepository outboxEventRepository,
                                  ObjectMapper objectMapper,
                                  @Value("${app.kafka.topic.payment-refund-requested-events}") String refundRequestedTopic) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.refundRequestedTopic = refundRequestedTopic;
    }

    @KafkaListener(
            topics = "${app.kafka.topic.campaign-failed-events}",
            groupId = "${app.kafka.consumer.group-id}"
    )
    @Transactional
    public void onMessage(CampaignFailedEvent event, Acknowledgment ack) {
        for (Order order : orderRepository.findBySellWindowIdAndStatus(event.sellWindowId(), OrderStatus.PAID)) {
            if (order.getItem() == null || !event.productId().equals(order.getItem().getProductId())) {
                continue;
            }

            PaymentRefundRequestedEvent refund = new PaymentRefundRequestedEvent(
                    UUID.randomUUID(),
                    refundRequestedTopic,
                    order.getId(),
                    "CAMPAIGN_THRESHOLD_NOT_REACHED"
            );
            writeOutbox("Order", order.getId(), refundRequestedTopic, refund);
        }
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
