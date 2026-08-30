-- Keep the first instance for any legacy duplicate recurrence pair and clear
-- the metadata from later rows.  The ledger rows remain intact; only the
-- invalid duplicate link is removed so the uniqueness constraint can be
-- introduced without shifting or deleting user data.
UPDATE transactions duplicate
SET recurrence_id = NULL, recurrence_date = NULL
WHERE duplicate.recurrence_id IS NOT NULL
  AND duplicate.recurrence_date IS NOT NULL
  AND EXISTS (
      SELECT 1
      FROM transactions keeper
      WHERE keeper.recurrence_id = duplicate.recurrence_id
        AND keeper.recurrence_date = duplicate.recurrence_date
        AND keeper.id < duplicate.id
  );

CREATE UNIQUE INDEX IF NOT EXISTS uq_transactions_recurrence_pair
    ON transactions(recurrence_id, recurrence_date);
