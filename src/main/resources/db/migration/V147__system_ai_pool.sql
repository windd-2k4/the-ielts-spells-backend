-- Internal capacity accounting only. Does not provision, fund or activate a provider account.
create table public.ai_system_pool (
    id integer primary key check(id=1),
    enabled boolean not null default false,
    daily_requests integer not null default 1000 check(daily_requests between 1 and 1000000),
    daily_tokens bigint not null default 2000000 check(daily_tokens between 128 and 1000000000),
    concurrent_requests integer not null default 10 check(concurrent_requests between 1 and 100),
    assessment_reserved_requests integer not null default 100 check(assessment_reserved_requests>=0 and assessment_reserved_requests<daily_requests),
    assessment_reserved_tokens bigint not null default 200000 check(assessment_reserved_tokens>=0 and assessment_reserved_tokens<daily_tokens),
    revision bigint not null default 0
);
insert into public.ai_system_pool(id) values(1);
alter table public.ai_system_pool enable row level security;
revoke all on public.ai_system_pool from anon, authenticated;

update public.ai_feature_access_policies set max_output_tokens=4000
where feature in ('ASSIGNMENT_EVALUATION','OFFICIAL_PLACEMENT') and max_output_tokens=2048 and revision=0;
update public.ai_feature_access_policies set max_output_tokens=8192
where feature='MANAGEMENT_IMPORT' and max_output_tokens=2048 and revision=0;
