package com.merdeleine.production.messaging;

import com.merdeleine.messaging.OrderRefundedEvent;
import com.merdeleine.production.entity.BatchCounter;
import com.merdeleine.production.mapper.CounterEventLogMapper;
import com.merdeleine.production.repository.BatchCounterRepository;
import com.merdeleine.production.repository.CounterEventLogRepository;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
public class OrderRefundedEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderRefundedEventConsumer.class);

    private final BatchCounterRepository batchCounterRepository;
    private final CounterEventLogRepository counterEventLogRepository;

    public OrderRefundedEventConsumer(BatchCounterRepository batchCounterRepository,
                                      CounterEventLogRepository counterEventLogRepository) {
        this.batchCounterRepository = batchCounterRepository;
        this.counterEventLogRepository = counterEventLogRepository;
    }

    @KafkaListener(topics = "${app.kafka.topic.order-refunded-events}")
    @Transactional
    public void onMessage(OrderRefundedEvent event, Acknowledgment ack) {
        if (counterEventLogRepository.existsBySourceEventId(event.eventId())) {
            ack.acknowledge();
            return;
        }

        BatchCounter counter = batchCounterRepository
                .findBySellWindowIdAndProductId(event.sellWindowId(), event.productId())
                .orElseThrow(() -> new IllegalStateException(
                        "BatchCounter not found for refunded order " + event.orderId()));

        counterEventLogRepository.save(new CounterEventLogMapper().toRefundEventLog(event, counter));
        int currentPaid = counter.getPaidQty() == null ? 0 : counter.getPaidQty();
        counter.setPaidQty(Math.max(0, currentPaid - event.quantity()));
        log.info("[OrderRefunded] decremented paidQty, orderId={}, paidQty={}",
                event.orderId(), counter.getPaidQty());
        ack.acknowledge();
    }
}
