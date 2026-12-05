-- Game-only state. No billing, invoice or payment data is involved.
create table public.mobile_pvp_matches (
  id uuid primary key,
  player_a uuid not null,
  player_b uuid,
  difficulty text not null check (difficulty in ('EASY', 'MEDIUM', 'HARD')),
  ranked boolean not null,
  challenge_id uuid unique references public.pvp_challenges(id),
  questions jsonb not null,
  state_a jsonb not null default '{}',
  state_b jsonb not null default '{}',
  started_at timestamptz,
  expires_at timestamptz not null,
  settled_at timestamptz,
  winner_id uuid,
  constraint mobile_pvp_distinct_players check (player_a <> player_b)
);
create index mobile_pvp_waiting on public.mobile_pvp_matches(difficulty, expires_at)
  where player_b is null and settled_at is null;
create index mobile_pvp_player_a on public.mobile_pvp_matches(player_a, expires_at);
create index mobile_pvp_player_b on public.mobile_pvp_matches(player_b, expires_at);
alter table public.mobile_pvp_matches enable row level security;
-- No client policies: only the JWT-authorized backend owns this state.
-- rank_shields is already defined by V126__expand_economy_and_achievements.sql.
