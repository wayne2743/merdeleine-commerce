package com.merdeleine.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.merdeleine.enums.PaymentProvider;
import com.merdeleine.enums.PaymentStatus;
import com.merdeleine.messaging.PaymentRefundedEvent;
import com.merdeleine.payment.client.NewebPayClient;
import com.merdeleine.payment.dto.NewebPayRefundResponse;
import com.merdeleine.payment.entity.OutboxEvent;
import com.merdeleine.payment.entity.Payment;
import com.merdeleine.payment.entity.PaymentRefund;
import com.merdeleine.payment.entity.PaymentTxn;
import com.merdeleine.payment.enums.PaymentRefundStatus;
import com.merdeleine.payment.enums.OutboxEventStatus;
import com.merdeleine.payment.enums.PaymentTxnAction;
import com.merdeleine.payment.enums.PaymentTxnResult;
import com.merdeleine.payment.repository.PaymentRefundRepository;
import com.merdeleine.payment.repository.OutboxEventRepository;
import com.merdeleine.payment.repository.PaymentRepository;
import com.merdeleine.payment.repository.PaymentTxnRepository;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class NewebPayRefundService {

    private final PaymentRepository paymentRepository;
    private final PaymentRefundRepository refundRepository;
    private final PaymentTxnRepository transactionRepository;
    private final NewebPayClient newebPayClient;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final String paymentRefundedTopic;

    public NewebPayRefundService(PaymentRepository paymentRepository,
                                 PaymentRefundRepository refundRepository,
                                 PaymentTxnRepository transactionRepository,
                                 NewebPayClient newebPayClient,
                                 OutboxEventRepository outboxEventRepository,
                                 ObjectMapper objectMapper,
                                 @Value("${app.kafka.topic.payment-refunded-events}") String paymentRefundedTopic) {
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.transactionRepository = transactionRepository;
        this.newebPayClient = newebPayClient;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.paymentRefundedTopic = paymentRefundedTopic;
    }

    @Transactional
    public NewebPayRefundResponse refund(UUID paymentId, int amountCents, String idempotencyKey) {
        String normalizedIdempotencyKey = validateIdempotencyKey(idempotencyKey);
        newebPayClient.requireConfigured();

        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found: " + paymentId));

        PaymentRefund existing = refundRepository
                .findByPaymentIdAndIdempotencyKey(paymentId, normalizedIdempotencyKey)
                .orElse(null);
        if (existing != null) {
            if (!existing.getAmountCents().equals(amountCents)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Idempotency-Key was already used with a different refund amount"
                );
            }
            return toResponse(existing);
        }

        validatePayment(payment, amountCents);
        if (refundRepository.existsByPaymentIdAndStatus(paymentId, PaymentRefundStatus.UNKNOWN)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment has an UNKNOWN refund that must be reconciled before another refund"
            );
        }
        long refundedAmountCents = refundRepository.sumSucceededAmountCents(paymentId);
        if (refundedAmountCents + amountCents > payment.getAmountCents()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Refund amount exceeds refundable balance");
        }

        PaymentRefund refund = new PaymentRefund();
        refund.setId(UUID.randomUUID());
        refund.setPayment(payment);
        refund.setIdempotencyKey(normalizedIdempotencyKey);
        refund.setAmountCents(amountCents);
        refund.setStatus(PaymentRefundStatus.PENDING);
        refund.setProviderTradeNo(payment.getProviderCaptureId());
        refundRepository.saveAndFlush(refund);

        try {
            NewebPayClient.CloseResult closeResult = newebPayClient.refund(
                    payment.getProviderPaymentId(),
                    payment.getProviderCaptureId(),
                    NewebPayService.toTwdAmount(amountCents, payment.getCurrency())
            );
            refund.setProviderCode(closeResult.status());
            refund.setProviderMessage(closeResult.message());
            refund.setRawResponse(closeResult.rawResponse());

            if (closeResult.success()) {
                refund.setStatus(PaymentRefundStatus.SUCCEEDED);
                long totalRefunded = refundedAmountCents + amountCents;
                payment.setStatus(totalRefunded == payment.getAmountCents()
                        ? PaymentStatus.REFUNDED
                        : PaymentStatus.PARTIALLY_REFUNDED);
                paymentRepository.save(payment);
                saveTransaction(payment, PaymentTxnResult.OK, closeResult.rawResponse());
                writeRefundedOutbox(payment, amountCents, totalRefunded == payment.getAmountCents());
            } else {
                refund.setStatus(PaymentRefundStatus.FAILED);
                saveTransaction(payment, PaymentTxnResult.NG, closeResult.rawResponse());
            }
        } catch (RuntimeException ex) {
            // 藍新可能已收到請求但回應在途中遺失；保留 UNKNOWN 供 Query/人工對帳，禁止自動重送。
            refund.setStatus(PaymentRefundStatus.UNKNOWN);
            refund.setProviderCode("TRANSPORT_OR_VALIDATION_ERROR");
            refund.setProviderMessage(safeMessage(ex));
        }

        return toResponse(refundRepository.save(refund));
    }

    @Transactional
    public void refundRemainingByOrderId(UUID orderId, String idempotencyKey) {
        Payment payment = paymentRepository.findTopByOrderIdOrderByCreatedAtDesc(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Payment not found for orderId: " + orderId));

        if (payment.getStatus() == PaymentStatus.REFUNDED) return;
        if (payment.getStatus() != PaymentStatus.SUCCEEDED
                && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment cannot be automatically refunded in status " + payment.getStatus()
            );
        }

        long refunded = refundRepository.sumSucceededAmountCents(payment.getId());
        long remaining = (long) payment.getAmountCents() - refunded;
        if (remaining <= 0) return;
        if (remaining > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Refund amount is too large");
        }
        refund(payment.getId(), (int) remaining, idempotencyKey);
    }

    private void validatePayment(Payment payment, int amountCents) {
        if (payment.getProvider() != PaymentProvider.NewebPay) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment provider is not NewebPay");
        }
        if (payment.getStatus() != PaymentStatus.SUCCEEDED
                && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment cannot be refunded in status " + payment.getStatus()
            );
        }
        if (payment.getProviderPaymentId() == null || payment.getProviderPaymentId().isBlank()
                || payment.getProviderCaptureId() == null || payment.getProviderCaptureId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is missing NewebPay transaction identifiers");
        }
        NewebPayService.toTwdAmount(amountCents, payment.getCurrency());
    }

    private void saveTransaction(Payment payment, PaymentTxnResult result, String rawResponse) {
        PaymentTxn transaction = new PaymentTxn();
        transaction.setId(UUID.randomUUID());
        transaction.setPayment(payment);
        transaction.setAction(PaymentTxnAction.REFUND);
        transaction.setResult(result);
        transaction.setRawResponse(rawResponse);
        transactionRepository.save(transaction);
    }

    private void writeRefundedOutbox(Payment payment, int amount, boolean fullyRefunded) {
        OutboxEvent outbox = new OutboxEvent();
        outbox.setId(UUID.randomUUID());
        outbox.setAggregateType("PAYMENT");
        outbox.setAggregateId(payment.getId());
        outbox.setEventType(paymentRefundedTopic);
        outbox.setPayload(objectMapper.valueToTree(new PaymentRefundedEvent(
                UUID.randomUUID(),
                paymentRefundedTopic,
                payment.getId(),
                payment.getOrderId(),
                amount,
                fullyRefunded
        )));
        outbox.setStatus(OutboxEventStatus.NEW);
        outboxEventRepository.save(outbox);
    }

    private static String validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key header is required");
        }
        String normalized = idempotencyKey.trim();
        if (normalized.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must not exceed 100 characters");
        }
        return normalized;
    }

    private static String safeMessage(RuntimeException ex) {
        String message = ex.getMessage();
        if (message == null) return ex.getClass().getSimpleName();
        return message.length() <= 500 ? message : message.substring(0, 500);
    }

    private static NewebPayRefundResponse toResponse(PaymentRefund refund) {
        return new NewebPayRefundResponse(
                refund.getId(),
                refund.getPayment().getId(),
                refund.getAmountCents(),
                refund.getStatus(),
                refund.getProviderCode(),
                refund.getProviderMessage(),
                refund.getCreatedAt(),
                refund.getUpdatedAt()
        );
    }
}
