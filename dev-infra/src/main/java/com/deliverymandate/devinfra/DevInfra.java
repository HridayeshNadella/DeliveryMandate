package com.deliverymandate.devinfra;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * Docker-free local infra: Postgres on :5433 (user/password dm/dm, one DB per service)
 * and a single-node KRaft Kafka on :9094 (same host port as docker-compose).
 * Data lives in dev-infra/.data and survives restarts. Redis is not started (nothing uses it yet).
 */
public class DevInfra {
    public static void main(String[] args) throws Exception {
        Path data = Path.of("dev-infra-data").toAbsolutePath();
        Files.createDirectories(data);

        EmbeddedPostgres pg = EmbeddedPostgres.builder()
                .setPort(5433)
                .start();
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl("postgres", "postgres"));
             Statement s = c.createStatement()) {
            var rs = s.executeQuery("select 1 from pg_roles where rolname='dm'");
            if (!rs.next()) {
                s.execute("create role dm login superuser password 'dm'");
            }
            for (String db : new String[]{"auth_db", "product_db", "order_db", "inventory_db", "notification_db"}) {
                var r = s.executeQuery("select 1 from pg_database where datname='" + db + "'");
                if (!r.next()) {
                    s.execute("create database " + db + " owner dm");
                }
            }
        }

        EmbeddedKafkaKraftBroker kafka = new EmbeddedKafkaKraftBroker(1, 3);
        kafka.kafkaPorts(9094);
        kafka.brokerProperty("log.dir", data.resolve("kafka").toString());
        kafka.afterPropertiesSet();

        System.out.println("DEV-INFRA READY  postgres=localhost:5433 kafka=" + kafka.getBrokersAsString());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            kafka.destroy();
            try { pg.close(); } catch (Exception ignored) { }
        }));
        Thread.currentThread().join();
    }
}
