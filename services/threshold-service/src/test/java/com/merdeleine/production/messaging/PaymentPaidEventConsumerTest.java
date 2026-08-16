package com.merdeleine.production.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.OrderStatus;
import com.merdeleine.messaging.PaymentPaidEvent;
import com.merdeleine.production.entity.BatchCounter;
import com.merdeleine.production.entity.OutboxEvent;
import com.merdeleine.production.repository.BatchCounterRepository;
import com.merdeleine.production.repository.CounterEventLogRepository;
import com.merdeleine.production.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentPaidEventConsumerTest {

    @Mock private BatchCounterRepository batchCounterRepository;
    @Mock private CounterEventLogRepository counterEventLogRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private Acknowledgment acknowledgment;

    @Test
    void paidQuantityReachingThresholdShouldPublishNotificationThenThreshold() {
        UUID sellWindowId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        BatchCounter counter = new BatchCounter();
        counter.setId(UUID.randomUUID());
        counter.setSellWindowId(sellWindowId);
        counter.setProductId(productId);
        counter.setReservedQty(10);
        counter.setPaidQty(8);
        counter.setThresholdQty(10);

        when(counterEventLogRepository.existsBySourceEventId(any())).thenReturn(false);
        when(batchCounterRepository.findBySellWindowIdAndProductId(sellWindowId, productId))
                .thenReturn(Optional.of(counter));

        PaymentPaidEventConsumer consumer = new PaymentPaidEventConsumer(
                batchCounterRepository,
                counterEventLogRepository,
                outboxEventRepository,
                new ObjectMapper().findAndRegisterModules(),
                "threshold.reached.v1",
                "payment.paid.notification.v1"
        );
        consumer.onMessage(new PaymentPaidEvent(
                UUID.randomUUID(), "payment.paid.v1", UUID.randomUUID(), sellWindowId, productId, 2,
                OrderStatus.PAID, OffsetDateTime.now(), UUID.randomUUID()
        ), acknowledgment);

        assertThat(counter.getPaidQty()).isEqualTo(10);
        assertThat(counter.getReachedAt()).isNotNull();

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(OutboxEvent::getEventType)
                .containsExactly("payment.paid.notification.v1", "threshold.reached.v1");
        verify(acknowledgment).acknowledge();
    }
}
