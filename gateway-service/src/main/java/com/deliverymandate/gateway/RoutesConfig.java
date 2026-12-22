package com.deliverymandate.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RoutesConfig {

    /**
     * Only these paths are reachable from outside. Anything else (inventory's /stock, every /actuator of the services,
     * the internal /products/lookup is admin-only by policy) is simply not routed.
     */
    @Bean
    RouteLocator routes(RouteLocatorBuilder b,
                        @Value("${app.upstream.auth}") String auth,
                        @Value("${app.upstream.product}") String product,
                        @Value("${app.upstream.order}") String order,
                        @Value("${app.upstream.inventory}") String inventory,
                        @Value("${app.upstream.notification}") String notification) {
        return b.routes()
                .route("auth", r -> r.path("/auth/**").uri(auth))
                .route("products", r -> r.path("/products/**").uri(product))
                .route("shops", r -> r.path("/shops", "/shops/**", "/admin/shops", "/admin/shops/**").uri(product))
                .route("orders", r -> r.path("/orders/**").uri(order))
                .route("wallet", r -> r.path("/wallet", "/wallet/**", "/owner/**", "/admin/earnings").uri(order))
                .route("stock-levels", r -> r.path("/stock-levels").filters(f -> f.setPath("/stock")).uri(inventory))
                .route("notifications", r -> r.path("/notifications/**").uri(notification))
                .route("admin-stock", r -> r.path("/admin/stock/**")
                        .filters(f -> f.rewritePath("/admin/stock/(?<segment>.*)", "/stock/${segment}")).uri(inventory))
                .build();
    }
}
