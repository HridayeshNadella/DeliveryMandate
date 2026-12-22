package com.deliverymandate.notification;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.io.IOException;

/** One embedded Postgres per test JVM (random port, no Docker), shared by all integration tests. */
public final class PostgresTestSupport {

    private static EmbeddedPostgres pg;

    private PostgresTestSupport() {
    }

    public static synchronized void register(DynamicPropertyRegistry registry) {
        if (pg == null) {
            try {
                pg = EmbeddedPostgres.start();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        registry.add("spring.datasource.url", () -> pg.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        // No broker in these tests: don't start listeners or try to create topics.
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
        registry.add("spring.kafka.admin.auto-create", () -> "false");
    }
}
