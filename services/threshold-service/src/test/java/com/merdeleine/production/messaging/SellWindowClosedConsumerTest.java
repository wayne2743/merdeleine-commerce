package com.merdeleine.production.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.messaging.SellWindowClosedEvent;
import com.merdeleine.production.entity.BatchCounter;
import com.merdeleine.production.entity.OutboxEvent;
import com.merdeleine.production.enums.CounterStatus;
import com.merdeleine.production.repository.BatchCounterRepository;
import com.merdeleine.production.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SellWindowClosedConsumerTest {

    @Mock private BatchCounterRepository counterRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private Acknowledgment acknowledgment;

    @Test
    void paidQuantityBelowThresholdShouldEmitCampaignFailed() {
        UUID sellWindowId = UUID.randomUUID();
        BatchCounter counter = new BatchCounter();
        counter.setId(UUID.randomUUID());
        counter.setSellWindowId(sellWindowId);
        counter.setProductId(UUID.randomUUID());
        counter.setPaidQty(5);
        counter.setThresholdQty(10);
        when(counterRepository.findBySellWindowId(sellWindowId)).thenReturn(List.of(counter));

        SellWindowClosedConsumer consumer = new SellWindowClosedConsumer(
                counterRepository,
                outboxEventRepository,
                new ObjectMapper().findAndRegisterModules(),
                "campaign.failed.v1"
        );
        consumer.onMessage(new SellWindowClosedEvent(
                UUID.randomUUID(), "sell-window.closed.v1", sellWindowId, null, OffsetDateTime.now()
        ), acknowledgment);

        assertThat(counter.getStatus()).isEqualTo(CounterStatus.FINALIZED);
        assertThat(counter.getFinalPaidQty()).isEqualTo(5);
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo("campaign.failed.v1");
        verify(acknowledgment).acknowledge();
    }
}
