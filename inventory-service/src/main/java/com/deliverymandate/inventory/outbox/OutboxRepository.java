package com.deliverymandate.inventory.outbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Pessimistic-locked read of unsent rows, oldest first. The lock means that
     * if this service is ever scaled to multiple instances, two instances
     * polling at the same time won't both pick up and publish the same row.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OutboxEvent o where o.sentAt is null order by o.createdAt asc")
    List<OutboxEvent> findUnsentForUpdate(Pageable pageable);

    @Modifying
    @Query("delete from OutboxEvent o where o.sentAt is not null and o.sentAt < :cutoff")
    int deleteSentBefore(@Param("cutoff") Instant cutoff);
}
