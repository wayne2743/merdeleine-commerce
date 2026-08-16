# Kafka payment and campaign flow

The group-buy flow charges an order before it contributes to the production threshold.
Only successfully paid quantities can emit `threshold.reached.v1`.

## Main flow

```text
order.reserved.v1
  -> payment.requested.v1
  -> payment.created.v1
  -> NewebPay checkout and callback (HTTP)
  -> payment.completed.v1
  -> payment.paid.v1
       -> payment.paid.notification.v1
       -> threshold.reached.v1 (only when cumulative paidQty reaches the threshold)
  -> batch.created.notification.v1
  -> batch.confirmed.v1
```

`order.reserved.v1` is consumed by two different consumer groups:

- order-service changes the order from `RESERVED` to `PAYMENT_REQUESTED` and emits
  `payment.requested.v1`;
- threshold-service records `reservedQty` for reporting only. It does not open a batch.

`batch.confirmed.v1` no longer creates payments or changes paid orders back to
`PAYMENT_REQUESTED`. Batch confirmation only locks the production quantity.

## Failure and retry

```text
payment.failed.v1
  -> order remains PAYMENT_REQUESTED
  -> payment.requested.v1
  -> a new Payment attempt and payment link are created
```

Duplicate failed events are ignored using the failed payment ID stored on the order. A retry is
not created after `paymentDueAt`.

## Expiration

```text
payment.expired.v1
  -> order EXPIRED
  -> release order quota
  -> order.cancelled.v1
  -> decrement reservedQty
```

## Failed campaign and automatic refund

When a sell window closes, threshold-service finalizes its counters. A product with a positive
`paidQty` below `thresholdQty` follows this flow:

```text
sell-window.closed.v1
  -> campaign.failed.v1
  -> payment.refund.requested.v1
  -> NewebPay Close API
  -> payment.refunded.v1
  -> order.refunded.v1
       -> decrement paidQty
       -> send refund email
```

Refund requests use `campaign-failed:{orderId}` as the idempotency key. An uncertain provider
response remains `UNKNOWN` for reconciliation and is not blindly retried.

## Ordering scope

The arrows above are causal application ordering, not a global Kafka ordering guarantee. Kafka
only preserves order within a topic partition. Notification delivery and threshold processing are
independent branches after `payment.paid.v1`; opening a batch never depends on email delivery.
