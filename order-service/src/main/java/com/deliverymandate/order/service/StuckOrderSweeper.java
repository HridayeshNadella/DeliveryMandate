package com.deliverymandate.order.service;

import com.deliverymandate.order.domain.OrderRepository;
import com.deliverymandate.order.domain.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Safety net: if inventory never answers (event dead-lettered, service down for too long), cancel the order instead of
 * leaving it AWAITING_INVENTORY forever. Each cancel goes through {@link OrderService#cancel}, so an OrderCancelled event
 * is queued and inventory releases anything it reserved in the meantime (even if its answer arrives late).
 */
@Component
public class StuckOrderSweeper {

    private static final Logger log = LoggerFactory.getLogger(StuckOrderSweeper.class);

    private final OrderRepository orders;
    private final OrderService orderService;
    private final long timeoutSeconds;

    public StuckOrderSweeper(OrderRepository orders, OrderService orderService,
                             @Value("${app.orders.awaiting-timeout-seconds:600}") long timeoutSeconds) {
        this.orders = orders;
        this.orderService = orderService;
        this.timeoutSeconds = timeoutSeconds;
    }

    @Scheduled(fixedDelayString = "${app.orders.sweep-interval-ms:30000}")
    public void sweep() {
        List<UUID> stuck = orders.findIdsByStatusCreatedBefore(OrderStatus.AWAITING_INVENTORY,
                Instant.now().minusSeconds(timeoutSeconds));
        int cancelled = 0;
        for (UUID id : stuck) {
            try {
                orderService.cancel(id, "TIMEOUT_AWAITING_INVENTORY");
                cancelled++;
            } catch (RuntimeException e) {
                log.warn("Could not cancel stuck order {}: {}", id, e.toString());
            }
        }
        if (cancelled > 0) {
            log.warn("Cancelled {} order(s) stuck in AWAITING_INVENTORY for over {}s", cancelled, timeoutSeconds);
        }
    }
}
