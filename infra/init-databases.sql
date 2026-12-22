-- Runs once when the Postgres container is first created.
-- Each microservice gets its own database so no service can accidentally
-- read or write another service's tables.
CREATE DATABASE auth_db;
CREATE DATABASE product_db;
CREATE DATABASE order_db;
CREATE DATABASE inventory_db;
CREATE DATABASE notification_db;
