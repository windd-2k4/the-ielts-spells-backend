-- Idempotent development/demo seed generated from the Nov 1 Drive sources.
-- Source: attendance sheet "Điểm Danh - NOV 1" and teacher notes "Teachers' notes (nov 1)".
-- The sources contain names and attendance only; no real email, phone, score or
-- per-student activity completion is invented here. Run after Flyway migrations
-- against a local/disposable database, never against production Supabase Auth.

begin;

create temporary table nov1_roster (
    row_no smallint primary key,
    full_name text not null,
    s2 boolean not null, s3 boolean not null, s4 boolean not null, s5 boolean not null,
    s6 boolean not null, s7 boolean not null, s8 boolean not null, s9 boolean not null,
    s10 boolean not null, s11 boolean not null,
    started_session smallint not null default 2,
    note text
) on commit drop;

insert into nov1_roster values
(1,'Bao Chau',true,true,true,true,true,true,false,true,true,true,2,null),
(2,'Mai Anh Thư',true,true,false,false,true,true,true,true,true,true,2,null),
(3,'My Huong',true,false,true,true,true,true,true,true,true,true,2,null),
(4,'Nguyễn Thanh Huyền',true,true,true,true,true,true,false,true,true,true,2,null),
(5,'Phạm Ánh Dương',true,true,false,true,true,true,false,true,true,true,2,null),
(6,'Phương Anh',false,true,true,true,true,true,true,true,true,false,2,null),
(7,'Thư Anh',true,true,true,false,true,true,true,true,true,false,2,null),
(8,'Vũ Mai Anh',true,true,true,true,true,false,true,true,true,false,2,null),
(9,'Wf VN Quỳnh Trâm',true,true,true,true,true,true,true,true,true,true,2,null),
(10,'Ánh Dương',false,true,true,false,true,true,false,true,true,false,2,null),
(11,'Annie Nguyen',true,true,true,true,true,true,true,true,true,true,2,null),
(12,'Chi Lê (Quế Chi)',true,true,true,true,true,false,true,true,true,true,2,null),
(13,'Đặng Kim Chi',false,true,true,false,true,false,true,true,false,false,2,null),
(14,'Đặng Thanh',true,true,true,true,true,true,false,true,true,true,2,null),
(15,'Đức Duy',true,false,true,true,false,true,false,true,false,false,2,null),
(16,'Hà Hải Anh',true,true,true,true,true,true,true,true,true,true,2,null),
(17,'Hạnh Dung',true,true,true,false,true,true,true,true,true,true,2,null),
(18,'Hoàng Dương',true,true,true,false,false,true,true,false,true,true,2,null),
(19,'Hoàng Tuấn Trung',true,true,true,true,true,true,true,true,true,false,2,null),
(20,'Hồng Ngọc',true,true,true,true,false,true,true,true,true,false,2,null),
(21,'Hồng Nhung',false,true,true,true,false,false,false,false,false,false,2,null),
(22,'Ngân Hằng ( off T2)',true,false,false,true,true,true,true,false,true,false,2,'off T2'),
(23,'Nguyễn Thị Ngọc Linh',true,true,true,true,true,false,true,false,true,true,2,null),
(24,'Nguyễn Trúc Ngân',true,false,false,true,true,false,false,true,false,true,2,null),
(25,'Nhật Khánh',true,true,true,true,true,true,true,true,true,true,2,null),
(26,'Quynh Anh',true,true,true,false,true,true,true,true,true,false,2,null),
(27,'Thiên Thiên (Beary)',true,true,true,true,true,true,true,true,true,true,2,null),
(28,'Tr Thảo Duyên',true,true,true,true,true,true,true,true,true,false,2,null),
(29,'Tuyết Nhi',true,true,true,false,false,false,true,false,true,false,2,null),
(30,'Võ Khánh Ly',false,true,true,true,false,true,true,true,true,false,2,null),
(31,'Wf Pđ Xuân Lan Một Năm',true,true,true,true,true,true,true,true,true,true,2,null),
(32,'Phạm Hà Linh',true,true,true,true,true,true,true,true,true,true,2,null),
(33,'Nhật Dương',false,true,true,true,true,true,true,true,true,true,3,'vào từ buổi 3'),
(34,'Thanh Thảo',false,true,true,true,true,true,true,true,true,true,3,'vào từ buổi 3'),
(35,'Gia Linh',false,true,true,true,false,true,false,false,true,false,3,'vào từ buổi 3'),
(36,'Kim Loan',false,false,true,true,true,true,true,true,true,true,4,'vào từ buổi 4'),
(37,'Thu Yến Bùi (HỌC TÀI LIỆU)',true,true,true,false,true,true,true,true,true,false,2,'học tài liệu'),
(38,'Thảo Nguyên',true,true,true,true,true,true,true,true,true,false,2,'vào từ buổi 2'),
(39,'Minh Quân',false,true,false,true,true,false,false,false,false,false,3,'vào từ buổi 3; đã thi');

insert into auth.users (id)
select md5('nov1:user:' || row_no::text)::uuid from nov1_roster
on conflict (id) do nothing;

insert into public.profiles (id, full_name, email, is_active)
select md5('nov1:user:' || row_no::text)::uuid,
       full_name,
       'nov1-' || lpad(row_no::text, 3, '0') || '@seed.theieltsspells.local',
       true
from nov1_roster
on conflict (id) do update set full_name = excluded.full_name,
    email = excluded.email, is_active = true, updated_at = now();

insert into public.user_roles (user_id, role)
select md5('nov1:user:' || row_no::text)::uuid, 'STUDENT'::public.app_role
from nov1_roster
on conflict do nothing;

insert into public.student_profiles (user_id, student_code, emergency_contact, joined_at, notes)
select md5('nov1:user:' || row_no::text)::uuid,
       'NOV1-2026-' || lpad(row_no::text, 3, '0'),
       '{}'::jsonb,
       '2026-11-02'::date,
       'Imported from Nov 1 attendance sheet.' || coalesce(' ' || note, '')
from nov1_roster
on conflict (user_id) do update set student_code = excluded.student_code,
    joined_at = excluded.joined_at, notes = excluded.notes;

insert into public.course_programs (id, code, name, description, level, target_band, total_sessions, is_public, is_active)
values ('b1000000-0000-4000-8000-000000000001', 'NOV1-PROGRAM-LR',
        'IELTS Listening & Reading - Nov 1',
        'Curriculum imported from Teachers'' notes (nov 1).', 'Foundation', 6.5, 10, false, true)
on conflict (code) do update set name = excluded.name, description = excluded.description,
    level = excluded.level, target_band = excluded.target_band,
    total_sessions = excluded.total_sessions, is_active = true, updated_at = now();

insert into public.courses (id, program_id, code, name, description, level, skill_pair,
                            target_band, total_sessions, is_public, is_active,
                            starts_on, ends_on, capacity, status)
values ('b1000000-0000-4000-8000-000000000002',
        'b1000000-0000-4000-8000-000000000001', 'NOV1-LR-2026',
        'IELTS Listening & Reading - Nov 1',
        'Imported from Google Drive attendance and teacher notes.', 'Foundation',
        'LISTENING_READING', 6.5, 15, false, true,
        '2026-11-10', '2026-12-29', 50, 'COMPLETED')
on conflict (code) do update set program_id = excluded.program_id,
    name = excluded.name, description = excluded.description, level = excluded.level,
    skill_pair = excluded.skill_pair, target_band = excluded.target_band,
    total_sessions = excluded.total_sessions, starts_on = excluded.starts_on,
    ends_on = excluded.ends_on, capacity = excluded.capacity,
    status = excluded.status, is_active = true, updated_at = now();

insert into public.enrollments (id, course_id, student_id, status, enrolled_at, started_on, notes)
select md5('nov1:enrollment:' || row_no::text)::uuid,
       'b1000000-0000-4000-8000-000000000002',
       md5('nov1:user:' || row_no::text)::uuid,
       case when note like '%đã thi%' then 'COMPLETED'::public.enrollment_status else 'COMPLETED'::public.enrollment_status end,
       '2026-11-02T00:00:00+07'::timestamptz,
       ('2026-11-0' || started_session::text)::date,
       'Imported from Nov 1 attendance sheet.' || coalesce(' ' || note, '')
from nov1_roster
on conflict (course_id, student_id) do update set status = excluded.status,
    started_on = excluded.started_on, notes = excluded.notes;

insert into public.course_sessions (id, course_id, session_no, title, starts_at, ends_at, status, phase_name, content)
select md5('nov1:session:' || session_no::text)::uuid,
       'b1000000-0000-4000-8000-000000000002', session_no, title,
       ('2026-11-' || lpad(session_no::text, 2, '0') || ' 18:30:00+07')::timestamptz,
       ('2026-11-' || lpad(session_no::text, 2, '0') || ' 20:30:00+07')::timestamptz,
       'COMPLETED', 'Nov 1 import', content
from (values
 (2,'Multiple Choice strategy','Analyze the question, identify the focus, compare options, listen, then analyze the transcript.'),
 (3,'Linwood Apartment Complex','Listening Section 2 multiple choice and paraphrase analysis.'),
 (4,'Storm Clean Up','Listening Section 2: public information and distractors.'),
 (5,'Bankside Cultural Complex','Listening Section 2: multiple-answer questions.'),
 (6,'Foot Injuries among Sports Players','Listening Section 3: treatment techniques and rehabilitation.'),
 (7,'Vacuum Cleaner','Listening Section 2: multiple choice and detail listening.'),
 (8,'Rivermead School facilities','Listening Section 2: main aim and programme details.'),
 (9,'Reading practice 1','Reading passage practice and evidence location.'),
 (10,'Reading practice 2','Reading question types and paraphrase recognition.'),
 (11,'Review and homework','Review teacher notes, transcript analysis and homework.')
) as v(session_no,title,content)
on conflict (course_id, session_no) do update set title = excluded.title,
    starts_at = excluded.starts_at, ends_at = excluded.ends_at,
    status = excluded.status, phase_name = excluded.phase_name,
    content = excluded.content;

insert into public.attendance_sheets (id, session_id, status, prepared_by, locked_by, locked_at)
select md5('nov1:sheet:' || session_no::text)::uuid,
       id, 'DRAFT', null, null, null
from public.course_sessions
where course_id = 'b1000000-0000-4000-8000-000000000002'
on conflict (session_id) do update set status = excluded.status, updated_at = now();

insert into public.attendance_records (id, session_id, student_id, status, match_method,
                                       match_confidence, is_confirmed, confirmed_at,
                                       adjustment_reason)
select md5('nov1:attendance:' || r.row_no::text || ':' || s.session_no::text)::uuid,
       s.id,
       md5('nov1:user:' || r.row_no::text)::uuid,
       case when a.present then 'PRESENT'::public.attendance_status else 'ABSENT'::public.attendance_status end,
       'exact_name', 1, true, now(), 'Imported from Nov 1 attendance checkbox.'
from nov1_roster r
cross join lateral (values
    (2,r.s2),(3,r.s3),(4,r.s4),(5,r.s5),(6,r.s6),
    (7,r.s7),(8,r.s8),(9,r.s9),(10,r.s10),(11,r.s11)
) as a(session_no,present)
join public.course_sessions s on s.course_id = 'b1000000-0000-4000-8000-000000000002'
                             and s.session_no = a.session_no
where a.session_no >= r.started_session
on conflict (session_id, student_id) do update set status = excluded.status,
    match_method = excluded.match_method, match_confidence = excluded.match_confidence,
    is_confirmed = excluded.is_confirmed, confirmed_at = excluded.confirmed_at,
    adjustment_reason = excluded.adjustment_reason, updated_at = now();

insert into public.course_modules (id, program_id, title, description, skill, display_order, is_required)
values
 ('b1000000-0000-4000-8000-000000000101','b1000000-0000-4000-8000-000000000001','Listening','Teacher notes and Listening practice for Nov 1.','LISTENING',1,true),
 ('b1000000-0000-4000-8000-000000000102','b1000000-0000-4000-8000-000000000001','Reading','Reading practice and transcript/error-analysis routines for Nov 1.','READING',2,true)
on conflict (id) do update set title = excluded.title, description = excluded.description,
    skill = excluded.skill, display_order = excluded.display_order, updated_at = now();

insert into public.learning_activities (id, module_id, title, description, skill, activity_type,
                                       completion_method, display_order, is_required,
                                       requires_error_analysis, requires_comprehension_rating,
                                       configuration)
values
 ('b1000000-0000-4000-8000-000000001001','b1000000-0000-4000-8000-000000000101','Nov 1 Listening practice','Complete the assigned Listening practice and analyze the transcript.','LISTENING','MANUAL_RESULT','WEB_OR_MANUAL',1,true,true,true,jsonb_build_object('source','Teachers'' notes (nov 1)')),
 ('b1000000-0000-4000-8000-000000001002','b1000000-0000-4000-8000-000000000102','Nov 1 Reading practice','Complete the assigned Reading practice and record evidence/paraphrases.','READING','MANUAL_RESULT','WEB_OR_MANUAL',1,true,true,true,jsonb_build_object('source','Teachers'' notes (nov 1)'))
on conflict (id) do update set title = excluded.title, description = excluded.description,
    configuration = excluded.configuration, updated_at = now();

insert into public.course_activities (id, course_id, activity_id, is_published, instructions_override)
values
 ('b1000000-0000-4000-8000-000000002001','b1000000-0000-4000-8000-000000000002','b1000000-0000-4000-8000-000000001001',true,'Imported from Teachers'' notes (nov 1); no per-student completion was present in the source.'),
 ('b1000000-0000-4000-8000-000000002002','b1000000-0000-4000-8000-000000000002','b1000000-0000-4000-8000-000000001002',true,'Imported from Teachers'' notes (nov 1); no per-student completion was present in the source.')
on conflict (id) do update set is_published = excluded.is_published,
    instructions_override = excluded.instructions_override, updated_at = now();

-- The detailed progress seed below replaces these two coarse placeholders.
delete from public.course_activities
where id in ('b1000000-0000-4000-8000-000000002001'::uuid,
             'b1000000-0000-4000-8000-000000002002'::uuid)
  and course_id = 'b1000000-0000-4000-8000-000000000002'::uuid;
delete from public.learning_activities
where id in ('b1000000-0000-4000-8000-000000001001'::uuid,
             'b1000000-0000-4000-8000-000000001002'::uuid);

commit;
