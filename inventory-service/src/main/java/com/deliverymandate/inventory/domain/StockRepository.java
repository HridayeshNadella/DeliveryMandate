package com.deliverymandate.inventory.domain;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface StockRepository extends JpaRepository<Stock, UUID> {

    /**
     * Atomic conditional decrement: only succeeds if enough stock remains, so
     * concurrent orders can never oversell. Returns rows updated (1 = reserved, 0 = insufficient/unknown).
     */
    @Modifying(clearAutomatically = true)
    @Query("update Stock s set s.available = s.available - :qty, s.updatedAt = current_timestamp "
            + "where s.productId = :productId and s.available >= :qty")
    int tryReserve(@Param("productId") UUID productId, @Param("qty") int qty);

    /** Compensation: give back a reservation made earlier for an order that failed as a whole. */
    @Modifying(clearAutomatically = true)
    @Query("update Stock s set s.available = s.available + :qty, s.updatedAt = current_timestamp where s.productId = :productId")
    int release(@Param("productId") UUID productId, @Param("qty") int qty);

    @Query("select s.available from Stock s where s.productId = :productId")
    Integer findAvailable(@Param("productId") UUID productId);
}
