-- Browser speech synthesis needs text, not a generated server audio asset.
-- Keep support identity, text and timestamp atomic; existing asset references remain intact.
alter table public.speaking_exam_turns
  drop constraint speaking_exam_turn_support_complete_check;

alter table public.speaking_exam_turns
  add constraint speaking_exam_turn_support_complete_check check (
    (support_prompt_type is null and support_prompt_text is null
      and support_prompt_audio_cache_key is null and support_client_turn_id is null
      and support_created_at is null)
    or
    (support_prompt_type is not null and support_prompt_text is not null
      and support_client_turn_id is not null and support_created_at is not null)
  );

comment on column public.speaking_exam_turns.support_prompt_audio_cache_key is
  'Optional server audio cache key; browser speech playback uses support_prompt_text directly.';
