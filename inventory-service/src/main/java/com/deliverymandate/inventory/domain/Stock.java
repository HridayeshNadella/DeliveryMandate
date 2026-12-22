package com.deliverymandate.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stock")
public class Stock {

    @Id
    @Column(name = "product_id")
    private UUID productId;

    @Column(nullable = false)
    private int available;

    @Column(nullable = false)
    private int capacity;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Stock() {
    }

    public Stock(UUID productId, int available) {
        this.productId = productId;
        this.available = available;
        this.capacity = available;
        this.updatedAt = Instant.now();
    }

    public UUID getProductId() {
        return productId;
    }

    public int getCapacity() {
        return capacity;
    }
    public int getAvailable() {
        return available;
    }
}
