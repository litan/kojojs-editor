-- For a database made before scalafiddle.accounts existed. Adds one table and changes no other.
-- Run it in the scalafiddle database, before the accounts are turned on:
--   psql -v ON_ERROR_STOP=1 -1 -d scalafiddle -f accounts.sql
-- Undo, which removes all passwords:  DROP TABLE "password_account";

CREATE TABLE "password_account" (
  "user_id"       VARCHAR NOT NULL,
  "name_key"      VARCHAR NOT NULL,
  "password_hash" VARCHAR NOT NULL,
  "temporary"     BOOLEAN NOT NULL,
  "session"       INTEGER NOT NULL,
  "created"       BIGINT  NOT NULL,
  "last_used"     BIGINT  NOT NULL,
  "disabled"      BOOLEAN NOT NULL
);

ALTER TABLE "password_account"
  ADD CONSTRAINT "pk_password_account" PRIMARY KEY ("user_id");

ALTER TABLE "password_account"
  ADD CONSTRAINT "password_account_name" UNIQUE ("name_key");

GRANT ALL ON TABLE "password_account" TO scalafiddle;
