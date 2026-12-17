-- Password reset tokens are now stored as a SHA-256 hex digest (64 characters).
-- Links e-mailed before this release are plain UUIDs; they no longer match and expire anyway after 30 minutes.
ALTER TABLE password_reset_tokens ALTER COLUMN token TYPE VARCHAR(64);

-- Each of these indexes repeats the unique constraint on the same columns
-- (uq_lesson_versions_identity / uq_article_versions_identity); a btree is read backwards for DESC order.
DROP INDEX IF EXISTS idx_lesson_versions_history;
DROP INDEX IF EXISTS idx_article_versions_history;
