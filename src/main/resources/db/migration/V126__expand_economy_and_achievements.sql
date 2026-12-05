-- Expand Shop economy (Double XP, PvP Rank Shield) and claimable Achievement milestones
alter table if exists public.student_wallets
  add column if not exists xp_boost_until timestamptz,
  add column if not exists rank_shields integer not null default 0 check (rank_shields between 0 and 5),
  add column if not exists claimed_achievements jsonb not null default '[]'::jsonb;
