package com.deliverymandate.inventory.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/** Deletes outbox rows that were published long enough ago that nobody will need them for debugging. */
@Component
public class OutboxCleaner {

    private static final Logger log = LoggerFactory.getLogger(OutboxCleaner.class);

    private final OutboxRepository repository;
    private final Duration retention;

    public OutboxCleaner(OutboxRepository repository, @Value("${app.outbox.retention-days:7}") long retentionDays) {
        this.repository = repository;
        this.retention = Duration.ofDays(retentionDays);
    }

    @Scheduled(cron = "${app.outbox.cleanup-cron:0 0 3 * * *}")
    @Transactional
    public void cleanup() {
        purgeOlderThan(Instant.now().minus(retention));
    }

    @Transactional
    public int purgeOlderThan(Instant cutoff) {
        int n = repository.deleteSentBefore(cutoff);
        if (n > 0) {
            log.info("Outbox cleanup removed {} sent row(s)", n);
        }
        return n;
    }
}
