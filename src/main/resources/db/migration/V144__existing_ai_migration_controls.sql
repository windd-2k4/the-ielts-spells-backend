-- AI-only controls. Existing rollout, credentials, histories and business grades are preserved.
create table public.ai_feature_rollouts (
    feature text primary key references public.ai_feature_access_policies(feature),
    enabled boolean not null default false,
    revision bigint not null default 0
);
insert into public.ai_feature_rollouts(feature)
select feature from public.ai_feature_access_policies
where feature not in ('CONNECTION_TEST','TUTOR','MISTAKE_EXPLANATION');

create table public.ai_model_data_capabilities (
    provider text not null references public.ai_access_provider_approvals(provider),
    model text not null,
    task text not null,
    data_class text not null check (data_class in ('CHAT','LEARNING_TEXT','ESSAY','TRANSCRIPT','AUDIO','IMAGE')),
    enabled boolean not null default false,
    evidence_url text not null,
    reviewed_at timestamptz not null default now(),
    primary key(provider,model,task,data_class)
);
-- No model or media capability is approved by this migration.
create table public.ai_learning_data_consents (
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    feature text not null references public.ai_feature_access_policies(feature),
    provider text not null references public.ai_access_provider_approvals(provider),
    data_class text not null check (data_class in ('CHAT','LEARNING_TEXT','ESSAY','TRANSCRIPT','AUDIO','IMAGE')),
    consent_version text not null check (consent_version='learning-ai-v2'),
    approval_revision bigint not null,
    credential_version bigint not null,
    consent_at timestamptz not null default now(),
    expires_at timestamptz not null,
    primary key(owner_id,feature,provider,data_class),
    check (expires_at>consent_at and expires_at<=consent_at+interval '30 days')
);

-- Staff operational accounting uses real profiles; personal connections remain student-only.
alter table public.ai_usage_owner_locks drop constraint ai_usage_owner_locks_owner_id_fkey;
alter table public.ai_usage_owner_locks add constraint ai_usage_owner_locks_owner_id_fkey
    foreign key(owner_id) references public.profiles(id) on delete cascade;
alter table public.ai_usage_requests drop constraint ai_usage_requests_owner_id_fkey;
alter table public.ai_usage_requests add constraint ai_usage_requests_owner_id_fkey
    foreign key(owner_id) references public.profiles(id) on delete cascade;
alter table public.ai_usage_requests add column business_request_id uuid;
alter table public.ai_usage_requests add column inference_sequence integer check (inference_sequence>0);
create index ai_usage_business_idx on public.ai_usage_requests(owner_id,business_request_id,inference_sequence);
create table public.ai_business_executions (
    owner_id uuid not null references public.profiles(id) on delete cascade,
    feature text not null references public.ai_feature_access_policies(feature),
    business_request_id uuid not null,
    created_at timestamptz not null default now(),
    primary key(owner_id,feature,business_request_id)
);

do $$ declare t text; begin
    foreach t in array array['ai_feature_rollouts','ai_model_data_capabilities','ai_learning_data_consents','ai_business_executions'] loop
        execute format('alter table public.%I enable row level security',t);
        execute format('revoke all on public.%I from anon, authenticated',t);
    end loop;
end $$;
