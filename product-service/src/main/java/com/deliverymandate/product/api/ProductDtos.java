package com.deliverymandate.product.api;

import com.deliverymandate.product.domain.Product;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class ProductDtos {

    private ProductDtos() {
    }

    public record ProductRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description,
            @NotNull @DecimalMin("0.00") BigDecimal price,
            Boolean active,
            @Size(max = 2000) String imageUrl,
            @Size(max = 60) String category) {
    }

    public record StockRequest(@jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(1000000) int available) {
    }

    public record LookupItem(UUID id, BigDecimal price, UUID shopId, UUID ownerId, boolean shopOpen) {
    }

    public record LookupRequest(@NotEmpty @Size(max = 200) List<UUID> ids) {
    }

    public record ProductResponse(UUID id, String name, String description, BigDecimal price, boolean active, String imageUrl, String category, UUID shopId) {
        public static ProductResponse from(Product p) {
            return new ProductResponse(p.getId(), p.getName(), p.getDescription(), p.getPrice(), p.isActive(), p.getImageUrl(), p.getCategory(), p.getShopId());
        }
    }
}
