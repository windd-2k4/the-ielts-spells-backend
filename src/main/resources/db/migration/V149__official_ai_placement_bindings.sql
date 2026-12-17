-- AI source classification only. No grade, mastery, assessment formula or publication is changed.
-- Preserve the conservative System classification of existing placement references.
create table public.ai_official_placement_bindings (
    attempt_id uuid primary key references public.test_attempts(id) on delete cascade,
    owner_id uuid not null references public.student_profiles(user_id) on delete cascade,
    placement_id uuid references public.student_placement_tests(id) on delete set null,
    bound_at timestamptz not null default now()
);
insert into public.ai_official_placement_bindings(attempt_id,owner_id,placement_id)
select distinct on (v.attempt_id) v.attempt_id,p.student_id,p.id
from public.student_placement_tests p
cross join lateral(values(p.writing_t1_attempt_id),(p.writing_t2_attempt_id),(p.speaking_attempt_id)) v(attempt_id)
join public.test_attempts a on a.id=v.attempt_id and a.student_id=p.student_id
where v.attempt_id is not null order by v.attempt_id,p.created_at,p.id;
create index ai_official_placement_owner_idx on public.ai_official_placement_bindings(owner_id,attempt_id);
alter table public.ai_official_placement_bindings enable row level security;
revoke all on public.ai_official_placement_bindings from anon, authenticated;
