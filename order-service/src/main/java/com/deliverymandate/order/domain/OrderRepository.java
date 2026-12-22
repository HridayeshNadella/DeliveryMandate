package com.deliverymandate.order.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(UUID id);

    @EntityGraph(attributePaths = "items")
    List<Order> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    @EntityGraph(attributePaths = "items")
    List<Order> findTop100ByOwnerIdAndStatusInOrderByCreatedAtDesc(UUID ownerId, List<OrderStatus> statuses);
    @Query("select o.id from Order o where o.status = :status and o.paid = true and o.createdAt <= :cutoff")
    List<UUID> findPaidIdsByStatusCreatedBefore(@Param("status") OrderStatus status, @Param("cutoff") Instant cutoff);
    long countByOwnerIdAndStatusIn(UUID ownerId, List<OrderStatus> statuses);
    @Query("select o.shopId, count(o), sum(o.totalAmount), sum(o.platformFee) from Order o "
            + "where o.paid = true and o.shopId is not null and o.status in :statuses group by o.shopId")
    List<Object[]> shopTotals(@Param("statuses") List<OrderStatus> statuses);
    /** Row lock so a cancel and an inventory result for the same order can't interleave. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForUpdateById(@Param("id") UUID id);

    @Query("select o.id from Order o where o.status = :status and o.createdAt < :cutoff")
    List<UUID> findIdsByStatusCreatedBefore(@Param("status") OrderStatus status, @Param("cutoff") Instant cutoff);
}
