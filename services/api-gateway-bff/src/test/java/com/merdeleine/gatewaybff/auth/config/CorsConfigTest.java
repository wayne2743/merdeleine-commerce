package com.merdeleine.gatewaybff.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.cors.reactive.CorsWebFilter;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class CorsConfigTest {

    private final CorsWebFilter filter = new CorsConfig().corsWebFilter();

    @Test
    void allowsStageNewebPayReturnCallback() {
        assertAllowed(
                "https://ccore.newebpay.com",
                "/api/payment/payments/newebpay/return"
        );
    }

    @Test
    void allowsProductionNewebPayReturnCallback() {
        assertAllowed(
                "https://core.newebpay.com",
                "/api/payment/payments/newebpay/return"
        );
    }

    @Test
    void doesNotAllowNewebPayOriginForOtherApis() {
        MockServerWebExchange exchange = exchange(
                "https://core.newebpay.com",
                "/api/order/orders"
        );
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, ignored -> {
            chainCalled.set(true);
            return Mono.empty();
        }).block();

        assertThat(chainCalled).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    private void assertAllowed(String origin, String path) {
        MockServerWebExchange exchange = exchange(origin, path);
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, ignored -> {
            chainCalled.set(true);
            return Mono.empty();
        }).block();

        assertThat(chainCalled).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
        assertThat(exchange.getResponse().getHeaders().getAccessControlAllowOrigin())
                .isEqualTo(origin);
    }

    private MockServerWebExchange exchange(String origin, String path) {
        return MockServerWebExchange.from(
                MockServerHttpRequest.post("https://merdeleine.com" + path)
                        .header(HttpHeaders.ORIGIN, origin)
                        .build()
        );
    }
}
