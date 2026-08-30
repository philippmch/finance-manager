-- Existing files are baselined at version zero. Every ALTER is idempotent so
-- this migration upgrades the original four-column table without rewriting it.
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS account_id BIGINT;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS category_id BIGINT;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS payee VARCHAR(200);
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS notes VARCHAR(4000);
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS tags VARCHAR(2000);
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS status VARCHAR(30) DEFAULT 'CLEARED';
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS recurrence_id BIGINT;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS recurrence_date DATE;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS transfer_group_id VARCHAR(80);
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS deleted BOOLEAN DEFAULT FALSE;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP;
ALTER TABLE transactions ADD COLUMN IF NOT EXISTS external_id VARCHAR(200);

UPDATE transactions SET status = 'CLEARED' WHERE status IS NULL;
UPDATE transactions SET created_at = COALESCE(created_at, date) WHERE created_at IS NULL;
UPDATE transactions SET updated_at = COALESCE(updated_at, date) WHERE updated_at IS NULL;
UPDATE transactions SET version = 0 WHERE version IS NULL;
UPDATE transactions SET deleted = FALSE WHERE deleted IS NULL;

CREATE INDEX IF NOT EXISTS idx_transactions_date ON transactions(date);
CREATE INDEX IF NOT EXISTS idx_transactions_type_date ON transactions(type, date);
CREATE INDEX IF NOT EXISTS idx_transactions_account_date ON transactions(account_id, date);
CREATE INDEX IF NOT EXISTS idx_transactions_category_date ON transactions(category_id, date);
CREATE INDEX IF NOT EXISTS idx_transactions_transfer ON transactions(transfer_group_id);
CREATE INDEX IF NOT EXISTS idx_transactions_recurrence ON transactions(recurrence_id, recurrence_date);
CREATE INDEX IF NOT EXISTS idx_transactions_deleted ON transactions(deleted);
