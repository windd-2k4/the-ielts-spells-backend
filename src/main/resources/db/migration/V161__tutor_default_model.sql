alter table public.ai_user_preferences add column model varchar(160),
    add constraint ai_tutor_model_has_provider check (model is null or
        (feature = 'TUTOR' and provider is not null and length(trim(model)) > 0));
