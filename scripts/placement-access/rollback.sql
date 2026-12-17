-- Run from the same working directory used for revoke.sql.
-- Restores only the grants captured before revocation. Does not invent grants.
\set ON_ERROR_STOP on
BEGIN;
\i placement-write-grants-before.sql
COMMIT;
