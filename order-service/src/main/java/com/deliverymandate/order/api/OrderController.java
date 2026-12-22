package com.deliverymandate.order.api;

import com.deliverymandate.order.domain.Order;
import com.deliverymandate.order.service.OrderNotFoundException;
import com.deliverymandate.order.service.OrderService;
import com.deliverymandate.web.GatewayHeaders;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * The caller's identity comes from gateway-set headers. A customer only ever sees their own orders; someone else's
 * order is reported as 404 (not 403) so order ids can't be probed. ADMIN may access any order.
 */
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    private final long windowSeconds;
    public OrderController(OrderService orderService,
                           @org.springframework.beans.factory.annotation.Value("${app.orders.cancel-window-seconds:180}") long windowSeconds) {
        this.orderService = orderService;
        this.windowSeconds = windowSeconds;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> create(@RequestHeader(GatewayHeaders.USER_ID) UUID userId,
                                                @Valid @RequestBody CreateOrderRequest request) {
        Order order = orderService.placeOrder(userId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(order.getId()).toUri();
        return ResponseEntity.created(location).body(OrderResponse.from(order, windowSeconds, true));
    }

    @GetMapping
    public List<OrderResponse> mine(@RequestHeader(GatewayHeaders.USER_ID) UUID userId) {
        return orderService.listOrders(userId).stream().map(o -> OrderResponse.from(o, windowSeconds, true)).toList();
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable("id") UUID id,
                             @RequestHeader(GatewayHeaders.USER_ID) UUID userId,
                             @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        Order order = visibleTo(orderService.getOrder(id), userId, role);
        return OrderResponse.from(order, windowSeconds, order.getCustomerId().equals(userId));
    }

    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@PathVariable("id") UUID id,
                                @RequestHeader(GatewayHeaders.USER_ID) UUID userId,
                                @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        visibleTo(orderService.getOrder(id), userId, role);
        orderService.cancelByCustomer(id);
        return OrderResponse.from(orderService.getOrder(id), windowSeconds, false); // re-read: items are fetched eagerly there
    }

    private static Order visibleTo(Order order, UUID userId, String role) {
        if (!order.getCustomerId().equals(userId) && !"ADMIN".equals(role)) {
            throw new OrderNotFoundException(order.getId());
        }
        return order;
    }
}
