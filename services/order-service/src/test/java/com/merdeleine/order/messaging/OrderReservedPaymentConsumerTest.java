package com.merdeleine.order.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.OrderStatus;
import com.merdeleine.messaging.OrderReservedEvent;
import com.merdeleine.order.entity.Order;
import com.merdeleine.order.entity.OutboxEvent;
import com.merdeleine.order.repository.OrderRepository;
import com.merdeleine.order.repository.OutboxEventRepository;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderReservedPaymentConsumerTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private Acknowledgment acknowledgment;

    @Test
    void reservedOrderShouldMoveToPaymentRequestedAndWriteOutbox() {
        UUID orderId = UUID.randomUUID();
        Order order = order(orderId, OrderStatus.RESERVED);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        OrderReservedPaymentConsumer consumer = new OrderReservedPaymentConsumer(
                orderRepository, outboxEventRepository, new ObjectMapper().findAndRegisterModules(), "payment.requested.v1"
        );
        consumer.onMessage(new OrderReservedEvent(
                UUID.randomUUID(), "order.reserved.v1", orderId, UUID.randomUUID(), UUID.randomUUID(), 2,
                OffsetDateTime.parse("2026-08-16T12:00:00+08:00")
        ), acknowledgment);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAYMENT_REQUESTED);
        assertThat(order.getPaymentDueAt()).isEqualTo(OffsetDateTime.parse("2026-08-19T00:00:00+08:00"));

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo("payment.requested.v1");
        verify(acknowledgment).acknowledge();
    }

    @Test
    void duplicateReservationAfterPaymentRequestedShouldNotWriteAnotherPaymentRequest() {
        UUID orderId = UUID.randomUUID();
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order(orderId, OrderStatus.PAYMENT_REQUESTED)));

        OrderReservedPaymentConsumer consumer = new OrderReservedPaymentConsumer(
                orderRepository, outboxEventRepository, new ObjectMapper().findAndRegisterModules(), "payment.requested.v1"
        );
        consumer.onMessage(new OrderReservedEvent(
                UUID.randomUUID(), "order.reserved.v1", orderId, UUID.randomUUID(), UUID.randomUUID(), 1,
                OffsetDateTime.now()
        ), acknowledgment);

        verify(outboxEventRepository, never()).save(org.mockito.ArgumentMatchers.any());
        verify(acknowledgment).acknowledge();
    }

    private static Order order(UUID id, OrderStatus status) {
        Order order = new Order();
        order.setId(id);
        order.setCustomerId(UUID.randomUUID());
        order.setSellWindowId(UUID.randomUUID());
        order.setStatus(status);
        order.setTotalAmountCents(540);
        order.setCurrency("TWD");
        return order;
    }
}
