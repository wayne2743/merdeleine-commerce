package com.merdeleine.notification.messaging;

import com.merdeleine.messaging.OrderRefundedEvent;
import com.merdeleine.notification.client.ApiGatewayClient;
import com.merdeleine.notification.dto.UserLookupResponse;
import com.merdeleine.notification.entity.NotificationJob;
import com.merdeleine.notification.enums.NotificationChannel;
import com.merdeleine.notification.enums.NotificationStatus;
import com.merdeleine.notification.repository.NotificationJobRepository;
import com.merdeleine.notification.service.ThymeleafMailService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

@Component
public class OrderRefundedNotificationConsumer {

    private static final String TEMPLATE_KEY = "order-refunded";

    private final ApiGatewayClient apiGatewayClient;
    private final NotificationJobRepository notificationJobRepository;
    private final ThymeleafMailService thymeleafMailService;

    public OrderRefundedNotificationConsumer(ApiGatewayClient apiGatewayClient,
                                             NotificationJobRepository notificationJobRepository,
                                             ThymeleafMailService thymeleafMailService) {
        this.apiGatewayClient = apiGatewayClient;
        this.notificationJobRepository = notificationJobRepository;
        this.thymeleafMailService = thymeleafMailService;
    }

    @KafkaListener(
            topics = "${app.kafka.topic.order-refunded-events}",
            groupId = "${app.kafka.consumer.group-id}"
    )
    @Transactional
    public void onMessage(OrderRefundedEvent event, Acknowledgment ack) {
        if (notificationJobRepository.existsByOrderIdAndTemplateKeyAndChannel(
                event.orderId().toString(), TEMPLATE_KEY, NotificationChannel.EMAIL.name())) {
            ack.acknowledge();
            return;
        }

        UserLookupResponse user = apiGatewayClient.getUserByCustomerId(event.customerId());
        if (user == null || user.email() == null || user.email().isBlank()) {
            ack.acknowledge();
            return;
        }

        String customerName = user.contactName();
        if (customerName == null || customerName.isBlank()) customerName = user.displayName();
        if (customerName == null || customerName.isBlank()) customerName = "顧客";

        Map<String, Object> payload = new HashMap<>();
        payload.put("eventId", event.eventId().toString());
        payload.put("orderId", event.orderId().toString());
        payload.put("customerName", customerName);
        payload.put("occurredAt", event.occurredAt().toString());

        NotificationJob saved = notificationJobRepository.save(new NotificationJob(
                NotificationChannel.EMAIL,
                user.email(),
                TEMPLATE_KEY,
                payload,
                0,
                null
        ));
        try {
            thymeleafMailService.sendHtml(
                    saved.getRecipient(),
                    "【merdeleine】訂單退款完成",
                    TEMPLATE_KEY,
                    saved.getPayload()
            );
            saved.setStatus(NotificationStatus.SENT);
            saved.setSentAt(OffsetDateTime.now());
            notificationJobRepository.save(saved);
            ack.acknowledge();
        } catch (RuntimeException ex) {
            saved.setStatus(NotificationStatus.FAILED);
            saved.setRetryCount(saved.getRetryCount() + 1);
            notificationJobRepository.save(saved);
            throw ex;
        }
    }
}
