package com.merdeleine.production.messaging;

import com.merdeleine.messaging.OrderReservedEvent;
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
public class OrderReservedEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderReservedEventConsumer.class);

    private final BatchCounterRepository batchCounterRepository;
    private final CounterEventLogRepository counterEventLogRepository;

    public OrderReservedEventConsumer(BatchCounterRepository batchCounterRepository,
                                      CounterEventLogRepository counterEventLogRepository
    ) {
        this.batchCounterRepository = batchCounterRepository;
        this.counterEventLogRepository = counterEventLogRepository;
    }

    @KafkaListener(topics = "${app.kafka.topic.order-reserved-events}")
    @Transactional
    public void onMessage(OrderReservedEvent orderReservedEvent, Acknowledgment ack) {
        log.info("OrderReservedEvent:" + orderReservedEvent.toString());

        if(counterEventLogRepository.existsBySourceEventId(orderReservedEvent.eventId())){
            log.info("Duplicate event detected, skipping processing for eventId: " + orderReservedEvent.eventId());
            ack.acknowledge();
            return;
        }


        BatchCounter batchCounter = batchCounterRepository
                .findBySellWindowIdAndProductId(orderReservedEvent.sellWindowId(), orderReservedEvent.productId())
                .orElseThrow(() -> new IllegalStateException(
                        String.format(
                            "BatchCounter not found for sellWindowId=%s, productId=%s",
                            orderReservedEvent.sellWindowId(),
                            orderReservedEvent.productId()
                        )
                    )
                );

        counterEventLogRepository
                .save(new CounterEventLogMapper().toCounterEventLog(orderReservedEvent, batchCounter));

        int newReservedQty = batchCounter.getReservedQty() + orderReservedEvent.quantity();
        batchCounter.setReservedQty(newReservedQty);
        // reservedQty 僅供庫存與意願統計；只有 payment.paid.v1 累加的 paidQty 可以觸發開團。
        ack.acknowledge();
    }
}
