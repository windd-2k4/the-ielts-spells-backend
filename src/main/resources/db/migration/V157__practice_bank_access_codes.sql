create table public.practice_bank_access_codes (
  id uuid primary key default gen_random_uuid(),
  code_hash char(64) not null unique,
  code_prefix varchar(12) not null,
  class_name varchar(160) not null,
  kind varchar(16) not null check (kind in ('CLASS', 'INTERNAL')),
  duration_months integer,
  max_users integer not null check (max_users between 1 and 10000),
  first_activated_at timestamptz,
  expires_at timestamptz,
  created_by uuid references public.profiles(id) on delete set null,
  created_at timestamptz not null default now(),
  check (
    (kind = 'CLASS' and duration_months between 1 and 24)
    or (kind = 'INTERNAL' and duration_months is null and expires_at is null)
  ),
  check (
    (first_activated_at is null and expires_at is null)
    or (first_activated_at is not null and (kind = 'INTERNAL' or expires_at > first_activated_at))
  )
);

create table public.practice_bank_access_grants (
  code_id uuid not null references public.practice_bank_access_codes(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  redeemed_at timestamptz not null default now(),
  revoked_at timestamptz,
  primary key (code_id, user_id)
);

create index idx_practice_bank_grants_active_user
  on public.practice_bank_access_grants (user_id, code_id)
  where revoked_at is null;
create index idx_practice_bank_grants_active_code
  on public.practice_bank_access_grants (code_id)
  where revoked_at is null;
create index idx_practice_bank_codes_created_at
  on public.practice_bank_access_codes (created_at desc);
