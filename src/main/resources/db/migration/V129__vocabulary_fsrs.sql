-- Additive only: legacy vocabulary, meanings, mastery and timestamps stay untouched.
-- No backfilled memory states or synthetic review history.
create table public.student_vocabulary_memory (
    card_id uuid primary key references public.student_vocabulary(id) on delete cascade,
    state varchar(16) not null check (state in ('LEARNING', 'REVIEW', 'RELEARNING')),
    learning_step integer check (learning_step >= 0),
    stability double precision not null check (stability > 0 and stability < 'Infinity'::float8),
    difficulty double precision not null check (difficulty between 1 and 10),
    due_at timestamptz not null,
    last_review_at timestamptz not null,
    review_count integer not null check (review_count > 0),
    lapse_count integer not null default 0 check (lapse_count >= 0),
    algorithm_version varchar(40) not null,
    desired_retention double precision not null default 0.9 check (desired_retention > 0 and desired_retention < 1),
    check (due_at > last_review_at),
    check ((state = 'REVIEW' and learning_step is null) or (state <> 'REVIEW' and learning_step is not null))
);
create index idx_vocabulary_memory_due on public.student_vocabulary_memory(due_at, card_id);

create table public.student_vocabulary_reviews (
    id uuid primary key,
    card_id uuid not null references public.student_vocabulary(id) on delete cascade,
    student_id uuid not null references public.student_profiles(user_id) on delete cascade,
    rating varchar(8) not null check (rating in ('AGAIN', 'HARD', 'GOOD', 'EASY')),
    previous_review_count integer not null check (previous_review_count >= 0),
    reviewed_at timestamptz not null,
    previous_state varchar(16),
    previous_stability double precision,
    previous_difficulty double precision,
    retrievability double precision check (retrievability between 0 and 1),
    next_state varchar(16) not null,
    next_stability double precision not null,
    next_difficulty double precision not null,
    next_due_at timestamptz not null,
    desired_retention double precision not null,
    algorithm_version varchar(40) not null,
    unique(card_id, previous_review_count)
);
create index idx_vocabulary_reviews_student_day on public.student_vocabulary_reviews(student_id, reviewed_at)
    where previous_review_count = 0;
alter table public.student_vocabulary_memory enable row level security;
alter table public.student_vocabulary_reviews enable row level security;
