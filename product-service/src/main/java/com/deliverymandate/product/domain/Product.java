package com.deliverymandate.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "products")
public class Product {

    @Id
    private UUID id;
    @Column(nullable = false)
    private String name;
    @Column(columnDefinition = "text")
    private String description;
    @Column(nullable = false)
    private BigDecimal price;
    @Column(name = "shop_id")
    private UUID shopId;
    @Column(length = 60)
    private String category;
    @Column(name = "image_url", length = 2000)
    private String imageUrl;
    @Column(nullable = false)
    private boolean active;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Product() {
    }

    public Product(UUID shopId, String name, String description, BigDecimal price, String imageUrl, String category) {
        this.shopId = shopId;
        this.imageUrl = imageUrl;
        this.category = category;
        this.id = UUID.randomUUID();
        this.name = name;
        this.description = description;
        this.price = price;
        this.active = true;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void update(String name, String description, BigDecimal price, String imageUrl, String category, boolean active) {
        this.imageUrl = imageUrl;
        this.category = category;
        this.name = name;
        this.description = description;
        this.price = price;
        this.active = active;
        this.updatedAt = Instant.now();
    }

    public void deactivate() {
        this.active = false;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public BigDecimal getPrice() { return price; }
    public UUID getShopId() { return shopId; }
    public String getCategory() { return category; }
    public String getImageUrl() { return imageUrl; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
