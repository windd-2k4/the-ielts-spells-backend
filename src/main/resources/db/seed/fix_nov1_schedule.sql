-- Correct the NOV 1 timetable from the dated progress-sheet sequence.
-- The Listening workbook repeats the SESSION 2 label on 17/11; the dated
-- sequence makes that block session 3. Review blocks without a source date
-- remain unscheduled instead of receiving an invented date.
begin;

update public.courses
set total_sessions = 15,
    starts_on = '2026-11-10',
    ends_on = '2026-12-29',
    updated_at = now()
where code = 'NOV1-LR-2026';

insert into public.course_sessions (
    id, course_id, session_no, title, starts_at, ends_at, status, phase_name, content
)
select
    md5('nov1:session:' || v.session_no::text)::uuid,
    c.id,
    v.session_no,
    'Session ' || lpad(v.session_no::text, 2, '0'),
    (v.session_date::text || ' 18:30:00 Asia/Saigon')::timestamptz,
    (v.session_date::text || ' 20:30:00 Asia/Saigon')::timestamptz,
    case when v.session_date <= date '2026-12-17' then 'COMPLETED' else 'SCHEDULED' end::public.session_status,
    'Nov 1 progress-sheet schedule',
    'Official date from Sheet theo dõi tiến độ BTVN - NOV 1.'
from public.courses c
cross join (values
    (1,  date '2026-11-10'),
    (2,  date '2026-11-13'),
    (3,  date '2026-11-17'),
    (4,  date '2026-11-20'),
    (5,  date '2026-11-24'),
    (6,  date '2026-11-27'),
    (7,  date '2026-12-01'),
    (8,  date '2026-12-04'),
    (9,  date '2026-12-08'),
    (10, date '2026-12-11'),
    (11, date '2026-12-15'),
    (12, date '2026-12-18'),
    (13, date '2026-12-22'),
    (14, date '2026-12-25'),
    (15, date '2026-12-29')
) as v(session_no, session_date)
where c.code = 'NOV1-LR-2026'
on conflict (course_id, session_no) do update set
    title = excluded.title,
    starts_at = excluded.starts_at,
    ends_at = excluded.ends_at,
    status = excluded.status,
    phase_name = excluded.phase_name,
    content = excluded.content;

-- No dated source exists for the review-only blocks after session 14.
update public.course_activities ca
set session_id = null,
    updated_at = now()
from public.learning_activities la
where ca.activity_id = la.id
  and ca.course_id = (select id from public.courses where code = 'NOV1-LR-2026')
  and la.configuration ->> 'source' = 'Sheet theo dõi tiến độ BTVN - NOV 1'
  and (
      (la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int >= 579)
  );

-- Map every dated progress block by its row range. This deliberately uses
-- chronological blocks, not the duplicated SESSION label in the source.
update public.course_activities ca
set session_id = s.id,
    updated_at = now()
from public.learning_activities la, public.course_sessions s
where s.course_id = ca.course_id
  and s.session_no = case
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 54 then 1
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 90 then 2
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 133 then 3
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 169 then 4
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 205 then 5
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 241 then 6
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 270 then 7
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 313 then 8
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 356 then 9
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 399 then 10
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 442 then 11
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 471 then 12
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 514 then 13
    when la.skill = 'LISTENING' and (la.configuration ->> 'sourceRow')::int < 543 then 14
    when la.skill = 'LISTENING' then 15
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 33 then 1
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 62 then 2
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 91 then 3
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 120 then 4
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 149 then 5
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 178 then 6
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 228 then 7
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 257 then 8
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 286 then 9
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 316 then 10
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 346 then 11
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 376 then 12
    when la.skill = 'READING' and (la.configuration ->> 'sourceRow')::int < 406 then 13
    when la.skill = 'READING' then 14
  end
  and ca.activity_id = la.id
  and ca.course_id = (select id from public.courses where code = 'NOV1-LR-2026')
  and la.configuration ->> 'source' = 'Sheet theo dõi tiến độ BTVN - NOV 1'
  and ca.session_id is distinct from s.id;

delete from public.course_sessions
where course_id = (select id from public.courses where code = 'NOV1-LR-2026')
  and session_no in (16, 17, 18);

commit;
