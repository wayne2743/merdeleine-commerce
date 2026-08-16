package com.merdeleine.production.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.messaging.CampaignFailedEvent;
import com.merdeleine.messaging.SellWindowClosedEvent;
import com.merdeleine.production.entity.BatchCounter;
import com.merdeleine.production.entity.OutboxEvent;
import com.merdeleine.production.enums.CounterStatus;
import com.merdeleine.production.enums.OutboxEventStatus;
import com.merdeleine.production.repository.BatchCounterRepository;
import com.merdeleine.production.repository.OutboxEventRepository;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.UUID;

@Component
public class SellWindowClosedConsumer {

    private final BatchCounterRepository counterRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String campaignFailedTopic;

    public SellWindowClosedConsumer(BatchCounterRepository counterRepository,
                                    OutboxEventRepository outboxEventRepository,
                                    ObjectMapper objectMapper,
                                    @Value("${app.kafka.topic.campaign-failed-events}") String campaignFailedTopic) {
        this.counterRepository = counterRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.campaignFailedTopic = campaignFailedTopic;
    }

    @KafkaListener(topics = "${app.kafka.topic.sell-window-closed-events}")
    @Transactional
    public void onMessage(SellWindowClosedEvent event, Acknowledgment ack) {
        for (BatchCounter counter : counterRepository.findBySellWindowId(event.sellWindowId())) {
            if (counter.getFinalizedAt() != null) continue;

            int paid = counter.getPaidQty() == null ? 0 : counter.getPaidQty();
            counter.setFinalPaidQty(paid);
            counter.setFinalizedAt(event.occurredAt() == null ? OffsetDateTime.now() : event.occurredAt());
            counter.setStatus(CounterStatus.FINALIZED);

            if (paid > 0 && paid < counter.getThresholdQty()) {
                CampaignFailedEvent failed = new CampaignFailedEvent(
                        UUID.randomUUID(),
                        campaignFailedTopic,
                        counter.getSellWindowId(),
                        counter.getProductId(),
                        paid,
                        counter.getThresholdQty(),
                        counter.getFinalizedAt()
                );
                writeOutbox("BatchCounter", counter.getId(), campaignFailedTopic, failed);
            }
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
