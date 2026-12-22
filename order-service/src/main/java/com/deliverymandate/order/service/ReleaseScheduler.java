package com.deliverymandate.order.service;

import com.deliverymandate.order.domain.OrderRepository;
import com.deliverymandate.order.domain.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Once the cancel window is over, hands confirmed orders to the shop. Each order is released in its own transaction. */
@Component
public class ReleaseScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReleaseScheduler.class);

    private final OrderRepository orders;
    private final OrderService orderService;
    private final long windowSeconds;

    public ReleaseScheduler(OrderRepository orders, OrderService orderService,
                            @Value("${app.orders.cancel-window-seconds:180}") long windowSeconds) {
        this.orders = orders;
        this.orderService = orderService;
        this.windowSeconds = windowSeconds;
    }

    @Scheduled(fixedDelayString = "${app.orders.release-interval-ms:2000}", initialDelayString = "${app.orders.release-interval-ms:2000}")
    public void releaseDue() {
        for (UUID id : orders.findPaidIdsByStatusCreatedBefore(OrderStatus.CONFIRMED, Instant.now().minusSeconds(windowSeconds))) {
            try {
                orderService.release(id);
            } catch (RuntimeException e) {
                log.warn("Could not release order {}: {}", id, e.toString());
            }
        }
    }
}
