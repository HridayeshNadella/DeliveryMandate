package com.deliverymandate.order.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false)
    private BigDecimal totalAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 12)
    private OrderType orderType = OrderType.TAKEAWAY;
    @Column(name = "platform_fee", nullable = false)
    private BigDecimal platformFee = BigDecimal.ZERO;
    @Column(nullable = false)
    private boolean paid;
    @Column(name = "pickup_code", length = 6)
    private String pickupCode;
    @Column(name = "released_at")
    private Instant releasedAt;
    @Column(name = "served_at")
    private Instant servedAt;
    @Column(name = "shop_id")
    private UUID shopId;
    @Column(name = "owner_id")
    private UUID ownerId;
    @Column(length = 20)
    private String seat;
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private final List<OrderItem> items = new ArrayList<>();

    protected Order() {
        // JPA
    }

    private Order(UUID customerId) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.status = OrderStatus.CREATED;
        this.createdAt = Instant.now();
        this.totalAmount = BigDecimal.ZERO;
    }

    public static Order create(UUID customerId, List<OrderItem> newItems) {
        if (newItems == null || newItems.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one item");
        }
        Order order = new Order(customerId);
        for (OrderItem item : newItems) {
            order.addItem(item);
        }
        order.status = OrderStatus.AWAITING_INVENTORY;
        return order;
    }

    private void addItem(OrderItem item) {
        item.assignTo(this);
        items.add(item);
        totalAmount = totalAmount.add(item.lineTotal());
    }

    /** Idempotent: only an order still awaiting inventory can transition; redelivered events are no-ops. */
    public boolean confirm() {
        return transitionFromAwaiting(OrderStatus.CONFIRMED);
    }

    public boolean markOutOfStock() {
        return transitionFromAwaiting(OrderStatus.OUT_OF_STOCK);
    }

    /**
     * Cancels an order that is still awaiting inventory or already confirmed. Returns false if it was already
     * cancelled (idempotent). An OUT_OF_STOCK order has nothing to cancel.
     */
    public boolean cancel() {
        if (status == OrderStatus.CANCELLED) {
            return false;
        }
        if (status == OrderStatus.ACCEPTED || status == OrderStatus.READY || status == OrderStatus.SERVED) {
            throw new IllegalOrderStateException("This order is already with the shop and can't be cancelled");
        }
        if (status == OrderStatus.OUT_OF_STOCK) {
            throw new IllegalOrderStateException("Order " + id + " is out of stock and cannot be cancelled");
        }
        status = OrderStatus.CANCELLED;
        return true;
    }

    public void markPaid(OrderType type, BigDecimal fee) {
        this.orderType = type;
        this.platformFee = fee;
        this.paid = true;
    }

    /** Hands a paid, confirmed order to the shop. Returns false if it is in any other state. */
    public boolean release(String code) {
        if (status != OrderStatus.CONFIRMED || !paid) {
            return false;
        }
        status = OrderStatus.ACCEPTED;
        pickupCode = code;
        releasedAt = Instant.now();
        return true;
    }

    public void markReady() {
        if (status != OrderStatus.ACCEPTED) {
            throw new IllegalOrderStateException("Only an order that is being prepared can be marked ready");
        }
        status = OrderStatus.READY;
    }

    public void serve() {
        if (status != OrderStatus.READY) {
            throw new IllegalOrderStateException(status == OrderStatus.SERVED
                    ? "This order was already served" : "This order is not ready to be served");
        }
        status = OrderStatus.SERVED;
        servedAt = Instant.now();
    }

    public void assignShop(UUID shopId, UUID ownerId, String seat) {
        this.shopId = shopId;
        this.ownerId = ownerId;
        this.seat = seat;
    }

    public UUID getShopId() {
        return shopId;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getSeat() {
        return seat;
    }

    public OrderType getOrderType() {
        return orderType;
    }

    public BigDecimal getPlatformFee() {
        return platformFee;
    }

    public boolean isPaid() {
        return paid;
    }

    public String getPickupCode() {
        return pickupCode;
    }

    private boolean transitionFromAwaiting(OrderStatus target) {
        if (status != OrderStatus.AWAITING_INVENTORY) {
            return false;
        }
        status = target;
        return true;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<OrderItem> getItems() {
        return List.copyOf(items);
    }
}
