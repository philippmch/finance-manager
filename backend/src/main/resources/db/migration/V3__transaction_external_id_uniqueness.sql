-- External identifiers are the stable de-duplication key used by CSV
-- imports.  H2 (and other supported relational databases) allow multiple
-- NULLs in a unique index, while non-null identifiers are protected even if
-- two imports race between the service-level existence check and INSERT.
CREATE UNIQUE INDEX IF NOT EXISTS uq_transactions_external_id
    ON transactions(external_id);
