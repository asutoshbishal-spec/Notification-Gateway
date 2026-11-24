-- NGW schema (local H2). NOTE: this is a local-development schema only.
-- The CMP production database has not been confirmed; production schema
-- selection is pending and must be reviewed before deployment.

-- Add columns for durable PROCESSING state and fencing token.
-- processing_started_at: timestamp for staleness measurement.
-- processing_token: UUID fencing token for ownership verification.
ALTER TABLE notifications ADD COLUMN processing_started_at TIMESTAMP;
ALTER TABLE notifications ADD COLUMN processing_token UUID;

-- Index for efficient stale PROCESSING lookup.
CREATE INDEX idx_notifications_stale_processing
    ON notifications (status, processing_started_at);

-- Legacy PROCESSING rows: any committed PROCESSING under the old code is
-- already stuck (in-flight claims were uncommitted and rolled back).
-- Age them by request_timestamp so the first recovery sweep reclaims them.
-- processing_token stays NULL — the recovery claim stamps a fresh UUID
-- before completion, so no backfill is needed for the token.
UPDATE notifications
SET processing_started_at = request_timestamp
WHERE status = 'PROCESSING'
  AND processing_started_at IS NULL;
