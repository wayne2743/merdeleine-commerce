package com.merdeleine.production.messaging;

import com.merdeleine.messaging.OrderReservedEvent;
import com.merdeleine.production.entity.BatchCounter;
import com.merdeleine.production.repository.BatchCounterRepository;
import com.merdeleine.production.repository.CounterEventLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
class OrderReservedEventConsumerTest {

    @Mock private BatchCounterRepository batchCounterRepository;
    @Mock private CounterEventLogRepository counterEventLogRepository;
    @Mock private Acknowledgment acknowledgment;

    @Test
    void reachingReservedThresholdShouldOnlyUpdateReservedQuantity() {
        UUID sellWindowId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        BatchCounter counter = new BatchCounter();
        counter.setId(UUID.randomUUID());
        counter.setSellWindowId(sellWindowId);
        counter.setProductId(productId);
        counter.setReservedQty(8);
        counter.setPaidQty(0);
        counter.setThresholdQty(10);

        when(counterEventLogRepository.existsBySourceEventId(any())).thenReturn(false);
        when(batchCounterRepository.findBySellWindowIdAndProductId(sellWindowId, productId))
                .thenReturn(Optional.of(counter));

        new OrderReservedEventConsumer(batchCounterRepository, counterEventLogRepository)
                .onMessage(new OrderReservedEvent(
                        UUID.randomUUID(), "order.reserved.v1", UUID.randomUUID(), sellWindowId, productId, 2,
                        OffsetDateTime.now()
                ), acknowledgment);

        assertThat(counter.getReservedQty()).isEqualTo(10);
        assertThat(counter.getReachedAt()).isNull();
        assertThat(counter.getPaidQty()).isZero();
        verify(counterEventLogRepository).save(any());
        verify(acknowledgment).acknowledge();
    }
}
