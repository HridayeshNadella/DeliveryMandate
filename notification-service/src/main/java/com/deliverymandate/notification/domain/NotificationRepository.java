package com.deliverymandate.notification.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /** Atomic idempotent insert. Returns 1 if this event was new, 0 if it was already handled. */
    @Modifying
    @Query(value = "INSERT INTO notifications (id, event_id, order_id, customer_id, type, message, created_at) "
            + "VALUES (:id, :eventId, :orderId, :customerId, :type, :message, now()) "
            + "ON CONFLICT (event_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("eventId") UUID eventId, @Param("orderId") UUID orderId,
                       @Param("customerId") UUID customerId, @Param("type") String type,
                       @Param("message") String message);

    List<Notification> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<Notification> findByOrderIdOrderByCreatedAtDesc(UUID orderId);
}
