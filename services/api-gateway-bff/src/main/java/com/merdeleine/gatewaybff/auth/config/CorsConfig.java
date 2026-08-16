package com.merdeleine.gatewaybff.auth.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.server.ServerWebExchange;

import java.util.List;
import java.util.Set;

@Configuration
public class CorsConfig {

    private static final Set<String> NEWEBPAY_CALLBACK_PATHS = Set.of(
            "/api/payment/payments/newebpay/notify",
            "/api/payment/payments/newebpay/return"
    );

    @Bean
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration newebPayCallbackConfig = corsConfiguration(List.of(
                "https://merdeleine.com",
                "https://ccore.newebpay.com",
                "https://core.newebpay.com"
        ));

        CorsConfiguration applicationConfig = corsConfiguration(List.of(
                "https://merdeleine.com"
        ));

        return new CorsWebFilter(exchange -> isNewebPayCallback(exchange)
                ? newebPayCallbackConfig
                : applicationConfig);
    }

    private static boolean isNewebPayCallback(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        return NEWEBPAY_CALLBACK_PATHS.contains(path);
    }

    private static CorsConfiguration corsConfiguration(List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        return config;
    }
}
