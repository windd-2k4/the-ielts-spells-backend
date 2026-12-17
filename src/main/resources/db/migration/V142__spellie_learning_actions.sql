-- Learning-only action orchestration. Financial schemas and existing applied migrations are untouched.
alter table ai_generations add column tool_calling_enabled boolean not null default false;
alter table ai_generations add column tool_consent_version text;
alter table ai_generations add column tool_consent_provider text;
alter table ai_generations add constraint ai_generation_tool_consent_check
    check (not tool_calling_enabled or (tool_consent_version is not null and tool_consent_provider is not null));
create unique index ai_conversation_owner_identity on ai_conversations(id,owner_id);
create unique index ai_generation_owner_identity on ai_generations(id,conversation_id,owner_id);

create table ai_tool_actions (
    id uuid primary key,
    owner_id uuid not null references student_profiles(user_id) on delete cascade,
    conversation_id uuid,
    generation_id uuid,
    call_key varchar(200) not null,
    tool_name varchar(80) not null,
    schema_version integer not null check (schema_version=1),
    classification text not null check (classification in ('READ','WRITE')),
    arguments jsonb not null check (jsonb_typeof(arguments)='object' and octet_length(arguments::text)<=8192),
    arguments_digest varchar(64) not null,
    source_snapshots jsonb not null default '[]'::jsonb
        check (jsonb_typeof(source_snapshots)='array' and jsonb_array_length(source_snapshots)<=8 and octet_length(source_snapshots::text)<=14000),
    prepared jsonb check (prepared is null or (jsonb_typeof(prepared)='object' and octet_length(prepared::text)<=16384)),
    preview jsonb check (preview is null or (jsonb_typeof(preview)='object' and octet_length(preview::text)<=8192)),
    resource_revision varchar(64),
    status text not null check (status in ('AWAITING_CONFIRMATION','EXECUTING','SUCCEEDED','FAILED','CANCELLED','EXPIRED','REQUIRES_RECONCILIATION')),
    revision bigint not null default 0 check (revision>=0),
    source text check (source in ('SYSTEM','PERSONAL')),
    provider text,
    model text,
    feature text not null,
    credential_id uuid,
    credential_version bigint,
    confirmation_request_id uuid,
    confirmed_at timestamptz,
    execution_token uuid,
    lease_until timestamptz,
    result jsonb check (result is null or (jsonb_typeof(result)='object' and octet_length(result::text)<=8192)),
    resource_kind text check (resource_kind in ('VOCABULARY_CARD','READING_PRACTICE')),
    resource_id uuid,
    error_code varchar(80),
    expires_at timestamptz not null,
    finished_at timestamptz,
    created_at timestamptz not null default now(),
    supersedes_id uuid references ai_tool_actions(id) on delete set null,
    foreign key(conversation_id,owner_id) references ai_conversations(id,owner_id) on delete set null(conversation_id),
    foreign key(generation_id,conversation_id,owner_id) references ai_generations(id,conversation_id,owner_id) on delete set null(generation_id),
    unique(generation_id,call_key),
    check ((tool_name in ('save_vocabulary','create_flashcard','create_practice_session','create_mistake_review')) = (classification='WRITE')),
    check (classification='READ' or status not in ('EXECUTING','SUCCEEDED') or confirmed_at is not null),
    check (status<>'SUCCEEDED' or result is not null),
    check (status<>'EXECUTING' or (execution_token is not null and lease_until is not null))
);
create index ai_tool_generation_idx on ai_tool_actions(generation_id,created_at,id);
create index ai_tool_owner_created_idx on ai_tool_actions(owner_id,created_at desc);
create index ai_tool_expiry_idx on ai_tool_actions(status,expires_at,lease_until);
create unique index ai_tool_confirmation_identity on ai_tool_actions(owner_id,confirmation_request_id)
    where confirmation_request_id is not null;
create unique index ai_tool_write_identity on ai_tool_actions(generation_id,tool_name,arguments_digest)
    where classification='WRITE' and status in ('AWAITING_CONFIRMATION','EXECUTING','SUCCEEDED');
create unique index test_attempt_tutor_proposal_identity on test_attempts(student_id,(metadata->>'tutorProposalId'))
    where metadata->>'tutorProposalId' is not null;

create table ai_tool_action_audit (
    id bigint generated always as identity primary key,
    action_id uuid not null references ai_tool_actions(id) on delete cascade,
    event text not null,
    error_code varchar(80),
    duration_ms bigint check (duration_ms>=0),
    created_at timestamptz not null default now()
);
create index ai_tool_action_audit_idx on ai_tool_action_audit(action_id,id);
create table ai_tool_inferences (
    generation_id uuid not null references ai_generations(id) on delete cascade,
    round integer not null check (round between 0 and 2),
    usage_request_id uuid not null references ai_usage_requests(id),
    input_tokens bigint check (input_tokens>=0),
    output_tokens bigint check (output_tokens>=0),
    created_at timestamptz not null default now(),
    primary key(generation_id,round),
    unique(usage_request_id)
);
alter table ai_tool_actions enable row level security;
alter table ai_tool_action_audit enable row level security;
alter table ai_tool_inferences enable row level security;
revoke all on ai_tool_actions,ai_tool_action_audit,ai_tool_inferences from anon,authenticated;
