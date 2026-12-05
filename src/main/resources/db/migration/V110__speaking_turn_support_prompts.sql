-- Persist bounded examiner support prompts separately from adaptive Part 3 follow-ups.

alter table public.speaking_exam_sessions
  add column if not exists support_prompts_used integer not null default 0
    check (support_prompts_used >= 0);

alter table public.speaking_exam_turns
  add column if not exists support_prompt_type text,
  add column if not exists support_prompt_text text,
  add column if not exists support_prompt_audio_cache_key text,
  add column if not exists support_client_turn_id uuid,
  add column if not exists support_answer_storage_key text
    references public.speaking_audio_assets(storage_key) on delete restrict,
  add column if not exists support_transcript text,
  add column if not exists support_duration_ms integer,
  add column if not exists support_created_at timestamptz,
  add constraint speaking_exam_turn_support_type_check check (
    support_prompt_type is null or support_prompt_type in (
      'SILENCE_REMINDER', 'REPEAT_REQUEST', 'UNCLEAR_RETRY', 'OFF_TOPIC_REDIRECT'
    )
  ),
  add constraint speaking_exam_turn_support_duration_check check (
    support_duration_ms is null or support_duration_ms > 0
  ),
  add constraint speaking_exam_turn_support_complete_check check (
    (support_prompt_type is null and support_prompt_text is null
      and support_prompt_audio_cache_key is null and support_client_turn_id is null
      and support_created_at is null)
    or
    (support_prompt_type is not null and support_prompt_text is not null
      and support_prompt_audio_cache_key is not null and support_client_turn_id is not null
      and support_created_at is not null)
  );

create unique index if not exists uq_speaking_exam_turn_support_client_id
  on public.speaking_exam_turns(session_id, support_client_turn_id)
  where support_client_turn_id is not null;

comment on column public.speaking_exam_sessions.support_prompts_used is
  'Examiner clarification/reminder prompts used in this session; separate from adaptive follow-up quota.';

comment on column public.speaking_exam_turns.support_prompt_type is
  'At most one persisted recovery or redirection prompt for this examiner question.';
