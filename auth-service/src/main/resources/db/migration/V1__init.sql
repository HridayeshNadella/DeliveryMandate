CREATE TABLE users (
    id             UUID PRIMARY KEY,
    email          VARCHAR(254) NOT NULL UNIQUE,   -- stored lower-cased
    password_hash  VARCHAR(100) NOT NULL,
    role           VARCHAR(20) NOT NULL,           -- USER | ADMIN
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
