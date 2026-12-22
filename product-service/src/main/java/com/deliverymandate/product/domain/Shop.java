package com.deliverymandate.product.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shops")
public class Shop {

    public enum Status { ACTIVE, SUSPENDED }

    @Id
    private UUID id;
    @Column(name = "owner_id", nullable = false, unique = true)
    private UUID ownerId;
    @Column(nullable = false, length = 80)
    private String name;
    @Column(nullable = false, unique = true, length = 80)
    private String slug;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.ACTIVE;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Shop() {
    }

    public Shop(UUID ownerId, String name, String slug) {
        this.id = UUID.randomUUID();
        this.ownerId = ownerId;
        this.name = name;
        this.slug = slug;
        this.createdAt = Instant.now();
    }

    public void setStatus(Status status) { this.status = status; }
    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
    public Status getStatus() { return status; }
    public boolean isOpen() { return status == Status.ACTIVE; }
    public Instant getCreatedAt() { return createdAt; }
}
