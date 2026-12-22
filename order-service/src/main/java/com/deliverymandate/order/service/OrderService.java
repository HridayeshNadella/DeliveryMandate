package com.deliverymandate.order.service;

import com.deliverymandate.events.OrderCancelled;
import com.deliverymandate.events.OrderPlaced;
import com.deliverymandate.order.api.CreateOrderRequest;
import com.deliverymandate.order.client.ProductClient;
import com.deliverymandate.order.domain.Order;
import com.deliverymandate.order.domain.OrderItem;
import com.deliverymandate.order.domain.OrderRepository;
import com.deliverymandate.order.outbox.OutboxEvent;
import com.deliverymandate.order.outbox.OutboxRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.deliverymandate.order.domain.OrderType;
import com.deliverymandate.order.domain.OrderStatus;
import org.springframework.beans.factory.annotation.Value;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final ProductClient productClient;
    private final TransactionTemplate tx;
    private final WalletService wallet;
    private final long windowSeconds;
    private final BigDecimal feePercent;
    private final SecureRandom random = new SecureRandom();

    public OrderService(OrderRepository orderRepository, OutboxRepository outboxRepository, ObjectMapper objectMapper,
                        ProductClient productClient, PlatformTransactionManager txManager, WalletService wallet,
                        @Value("${app.orders.cancel-window-seconds:180}") long windowSeconds,
                        @Value("${app.orders.platform-fee-percent:1}") BigDecimal feePercent) {
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.productClient = productClient;
        this.tx = new TransactionTemplate(txManager);
        this.wallet = wallet;
        this.windowSeconds = windowSeconds;
        this.feePercent = feePercent;
    }

    /**
     * Prices are looked up first, OUTSIDE any database transaction (so a slow product-service never holds a
     * connection), then the order and its outbox row are saved in ONE transaction: either both exist or neither does.
     * Publishing to Kafka is the poller's job, never done here.
     */
    public Order placeOrder(UUID customerId, CreateOrderRequest request) {
        Set<UUID> productIds = new HashSet<>();
        request.items().forEach(i -> productIds.add(i.productId()));
        Map<UUID, ProductClient.ProductInfo> info = productClient.lookup(productIds);
        Set<UUID> missing = new HashSet<>(productIds);
        missing.removeAll(info.keySet());
        info.forEach((id, p) -> { if (p.shopId() == null || p.ownerId() == null) missing.add(id); }); // sold by no shop
        if (!missing.isEmpty()) {
            throw new UnknownProductException(missing);
        }
        if (info.values().stream().map(ProductClient.ProductInfo::shopId).distinct().count() > 1) {
            throw new MixedShopsException();
        }
        ProductClient.ProductInfo shop = info.values().iterator().next();
        if (!shop.shopOpen()) {
            throw new ShopClosedException();
        }
        String seat = request.seat() == null || request.seat().isBlank() ? null : request.seat().trim();

        return tx.execute(status -> {
            List<OrderItem> items = request.items().stream()
                    .map(i -> new OrderItem(i.productId(), i.quantity(), info.get(i.productId()).price()))
                    .toList();
            Order draft = Order.create(customerId, items);
            draft.assignShop(shop.shopId(), shop.ownerId(), seat);
            BigDecimal fee = draft.getTotalAmount().multiply(feePercent).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
            draft.markPaid(request.orderType() == null ? OrderType.TAKEAWAY : request.orderType(), fee);
            wallet.debit(customerId.toString(), draft.getTotalAmount().add(fee));
            Order order = orderRepository.save(draft);
            OrderPlaced event = new OrderPlaced(
                    UUID.randomUUID(), order.getId(), order.getCustomerId(),
                    order.getItems().stream()
                            .map(i -> new OrderPlaced.Item(i.getProductId(), i.getQuantity(), i.getUnitPrice()))
                            .toList(),
                    order.getTotalAmount(), Instant.now());
            enqueue(order.getId(), "OrderPlaced", event);
            return order;
        });
    }

    @Transactional(readOnly = true)
    public Order getOrder(UUID id) {
        return orderRepository.findWithItemsById(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Order> listOrders(UUID customerId) {
        return orderRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
    }

    @Transactional
    public void applyInventoryResult(UUID orderId, boolean inStock) {
        orderRepository.findForUpdateById(orderId).ifPresentOrElse(order -> {
            boolean changed = inStock ? order.confirm() : order.markOutOfStock();
            if (changed && !inStock) {
                refund(order);
            }
            if (!changed) {
                // e.g. CANCELLED: the OrderCancelled event already told inventory to release any reservation.
                log.info("Order {} already {}; inventory result ignored", orderId, order.getStatus());
            }
        }, () -> log.warn("Inventory result for unknown order {}", orderId));
    }

    /** Cancels the order and, in the same transaction, queues OrderCancelled so inventory releases its stock. */
    @Transactional
    public Order cancel(UUID orderId, String reason) {
        Order order = orderRepository.findForUpdateById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (order.cancel()) {
            refund(order);
            enqueue(orderId, "OrderCancelled",
                    new OrderCancelled(UUID.randomUUID(), orderId, order.getCustomerId(), reason, Instant.now()));
        }
        return order;
    }

    /**
     * A cancel asked for by a person: only allowed inside the window. Takes the same row lock as {@link #release}, so for
     * any one order either the refund or the payout happens, never both.
     */
    @Transactional
    public Order cancelByCustomer(UUID orderId) {
        Order order = orderRepository.findForUpdateById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (order.getStatus() != OrderStatus.CANCELLED && !Instant.now().isBefore(order.getCreatedAt().plusSeconds(windowSeconds))) {
            throw new com.deliverymandate.order.domain.IllegalOrderStateException("The time to cancel this order is over");
        }
        return cancel(orderId, "CANCELLED_BY_CUSTOMER");
    }

    /** Gives the order to the shop and pays out: items to the shop, fee to the platform. A no-op if not due. */
    @Transactional
    public void release(UUID orderId) {
        Order order = orderRepository.findForUpdateById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (Instant.now().isBefore(order.getCreatedAt().plusSeconds(windowSeconds))) {
            return;
        }
        if (order.release(String.format("%06d", random.nextInt(1_000_000)))) {
            wallet.credit(order.getOwnerId() == null ? WalletService.SHOP : WalletService.shopAccount(order.getOwnerId()), order.getTotalAmount());
            wallet.credit(WalletService.PLATFORM, order.getPlatformFee());
        }
    }

    /** The order, locked, but only if it belongs to this shop owner. Anyone else's order looks like it doesn't exist. */
    private Order ownedBy(UUID orderId, UUID ownerId) {
        Order order = orderRepository.findForUpdateById(orderId).orElseThrow(() -> new OrderNotFoundException(orderId));
        if (ownerId == null || !ownerId.equals(order.getOwnerId())) {
            throw new OrderNotFoundException(orderId);
        }
        return order;
    }

    @Transactional
    public void markReady(UUID orderId, UUID ownerId) {
        ownedBy(orderId, ownerId).markReady();
    }

    @Transactional
    public void serve(UUID orderId, UUID ownerId, String code) {
        Order order = ownedBy(orderId, ownerId);
        if (order.getStatus() == OrderStatus.READY
                && !MessageDigest.isEqual(order.getPickupCode().getBytes(StandardCharsets.UTF_8), code.trim().getBytes(StandardCharsets.UTF_8))) {
            throw new WrongPickupCodeException();
        }
        order.serve();
    }

    /** What the shop sees: only orders past the cancel window. */
    @Transactional(readOnly = true)
    public List<Order> shopOrders(UUID ownerId) {
        return orderRepository.findTop100ByOwnerIdAndStatusInOrderByCreatedAtDesc(ownerId, List.of(OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.SERVED));
    }

    private void refund(Order order) {
        if (order.isPaid()) {
            wallet.credit(order.getCustomerId().toString(), order.getTotalAmount().add(order.getPlatformFee()));
        }
    }

    private void enqueue(UUID aggregateId, String eventType, Object event) {
        try {
            outboxRepository.save(new OutboxEvent("Order", aggregateId, eventType, objectMapper.writeValueAsString(event)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + eventType, e);
        }
    }
}
