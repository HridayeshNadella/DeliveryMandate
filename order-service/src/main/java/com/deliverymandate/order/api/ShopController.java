package com.deliverymandate.order.api;

import com.deliverymandate.order.domain.OrderRepository;
import com.deliverymandate.order.domain.OrderStatus;
import com.deliverymandate.order.service.OrderService;
import com.deliverymandate.order.service.WalletService;
import com.deliverymandate.web.GatewayHeaders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Shop owner and platform admin views. The gateway enforces the roles; they are checked again here. An owner only ever
 * sees and touches orders of their own shop.
 */
@RestController
public class ShopController {
    private static final List<OrderStatus> PAID_OUT = List.of(OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.SERVED);

    public record ServeRequest(@NotBlank String code) {
    }

    public record EarningsResponse(BigDecimal balance, long orders) {
    }

    /** One shop's totals for the admin. */
    public record ShopStat(UUID shopId, long orders, BigDecimal sales, BigDecimal fees) {
    }

    public record AdminEarnings(BigDecimal balance, long orders, List<ShopStat> shops) {
    }

    private final OrderService orders;
    private final OrderRepository repository;
    private final WalletService wallet;
    private final long windowSeconds;

    public ShopController(OrderService orders, OrderRepository repository, WalletService wallet,
                          @Value("${app.orders.cancel-window-seconds:180}") long windowSeconds) {
        this.orders = orders;
        this.repository = repository;
        this.wallet = wallet;
        this.windowSeconds = windowSeconds;
    }

    @GetMapping("/owner/orders")
    public List<OrderResponse> incoming(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                                        @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        requireOwner(userId, role);
        return orders.shopOrders(userId).stream().map(o -> OrderResponse.from(o, windowSeconds, false)).toList();
    }

    @PostMapping("/owner/orders/{id}/ready")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ready(@PathVariable("id") UUID id,
                      @RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                      @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        requireOwner(userId, role);
        orders.markReady(id, userId);
    }

    @PostMapping("/owner/orders/{id}/serve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void serve(@PathVariable("id") UUID id, @Valid @RequestBody ServeRequest request,
                      @RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                      @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        requireOwner(userId, role);
        orders.serve(id, userId, request.code());
    }

    @GetMapping("/owner/wallet")
    public EarningsResponse shopEarnings(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                                         @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        requireOwner(userId, role);
        return new EarningsResponse(wallet.balance(WalletService.shopAccount(userId)),
                repository.countByOwnerIdAndStatusIn(userId, PAID_OUT));
    }

    @GetMapping("/admin/earnings")
    public AdminEarnings platformEarnings(@RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        if (!"ADMIN".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        List<ShopStat> shops = repository.shopTotals(PAID_OUT).stream()
                .map(r -> new ShopStat((UUID) r[0], (Long) r[1], (BigDecimal) r[2], (BigDecimal) r[3])).toList();
        return new AdminEarnings(wallet.balance(WalletService.PLATFORM), shops.stream().mapToLong(ShopStat::orders).sum(), shops);
    }

    private static void requireOwner(UUID userId, String role) {
        if (userId == null || !"OWNER".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
