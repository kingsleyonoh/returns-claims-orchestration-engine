-- Initial Flyway migration to establish the production migration chain.
-- Domain tables are added by later PRD-tracked DATA migrations.
CREATE EXTENSION IF NOT EXISTS pgcrypto;
