
-- Add columns for durable PROCESSING state and fencing token.
-- processing_started_at: timestamp for staleness measurement.
-- processing_token: UUID fencing token for ownership verification.

ALTER TABLE notifications
    ADD COLUMN processing_started_at TIMESTAMP(6) NULL;

ALTER TABLE notifications
    ADD COLUMN processing_token BINARY(16) NULL;

-- Index for efficient stale PROCESSING lookup.
CREATE INDEX idx_notifications_stale_processing
    ON notifications (status, processing_started_at);

-- Recover legacy PROCESSING rows.
-- The recovery process will assign a fresh processing token.
UPDATE notifications
SET processing_started_at = request_timestamp
WHERE status = 'PROCESSING'
  AND processing_started_at IS NULL;
