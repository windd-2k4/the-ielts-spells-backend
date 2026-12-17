alter table public.adaptive_learning_events
  add column source text not null default 'PRACTICE'
    check (source in ('PLACEMENT', 'PRACTICE', 'MOCK_TEST'));

-- Rollback: restore the previous application version while retaining this additive
-- column and the backfilled payload/attempt metadata. The old application ignores
-- them. Do not drop the column as that would discard source attribution. Flyway
-- version history should remain intact; a destructive down migration is not safe.

-- Only persisted, owner-matched placement links identify historical placement work.
-- Unknown attempts deliberately retain PRACTICE.
update public.adaptive_learning_events event
set source = 'PLACEMENT',
    payload = jsonb_set(event.payload, '{source}', '"PLACEMENT"'::jsonb, true)
from public.student_placement_tests placement
where placement.reading_attempt_id = event.attempt_id
  and placement.student_id = event.learner_id;

-- Keep the origin with the attempt so a later adaptive refresh classifies it
-- even when the listener did not receive the original grading event.
update public.test_attempts attempt
set metadata = coalesce(attempt.metadata, '{}'::jsonb)
  || '{"adaptiveEvidenceSource":"PLACEMENT"}'::jsonb
from public.student_placement_tests placement
where placement.reading_attempt_id = attempt.id
  and placement.student_id = attempt.student_id;
