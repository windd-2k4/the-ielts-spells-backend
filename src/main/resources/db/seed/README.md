# Database seed scripts

## Supabase demo seed (current schema)

`seed_supabase_demo.sql` is the recommended, small idempotent seed for a
Supabase project that has already applied the backend Flyway migrations.
It creates a representative operations dataset: two courses, four sessions,
two learning resources, one exercise, one Reading-builder draft, and two leads.

It uses an existing active application administrator from `public.profiles`
and `public.user_roles` (`role = 'ADMIN'`). It deliberately does **not** create
or modify `auth.users`, profiles, roles, staff records, student records,
enrollments, or attendance.

Open `seed_supabase_demo.sql` in **Supabase Dashboard → SQL Editor** and run it
as the database-admin role. The script is safe to re-run because it updates the
same records through stable codes and IDs. Sessions have no teacher account;
leads are assigned to the existing administrator.

Because it has no student Auth users, it intentionally does not create
enrollments or attendance. Create real student accounts and enroll them through
the management portal when that data is needed.

### Reading UI fixture

`seed_reading_ui_demo.sql` creates 16 published, self-practice Reading tests:
one test for every supported Reading question type. Each test contains one
passage, one question group, five questions, and one type only. It is intended
for checking the student catalog and Reading attempt UI without creating
assignments or student accounts.

Run it against a local or disposable demo database after Flyway migrations:

```powershell
psql $env:DATABASE_URL -v ON_ERROR_STOP=1 -f src/main/resources/db/seed/seed_reading_ui_demo.sql
```

The tests are visible through the authenticated student practice catalog and
can be started as self-practice attempts. The seed uses an existing active
administrator as publisher and does not modify Auth users or profiles.

### Course workspace demo

`seed_course_workspace_demo.sql` enriches the existing `SEED-LR-2609` course
with 12 sessions, attendance sheets/records for its current enrollment roster,
and Listening/Reading activities with varied verified results. It is intended
for testing the schedule, attendance, progress, and activity-matrix tabs after
`seed_supabase_demo.sql` and real student enrollments already exist.

The script is idempotent and does not create or modify user accounts. Run it
against a local or disposable demo database:

```powershell
psql $env:DATABASE_URL -v ON_ERROR_STOP=1 -f src/main/resources/db/seed/seed_course_workspace_demo.sql
```

You can confirm that the existing administrator is available before running:

```sql
select p.id, p.email, r.role
from public.profiles p
join public.user_roles r on r.user_id = p.id
where p.is_active = true
  and r.role = 'ADMIN';
```

### K26 Speaking & Writing workspace demo

`seed_k26_course_workspace_demo.sql` populates course
`6347839e-6c4f-49db-a63a-de654bba1855` with every active existing student,
20 sessions, nine attendance sheets, attendance records, and verified
Speaking/Writing results. It also aligns the course skill pair with its name.
The script is deterministic, idempotent, and does not create user accounts.

Run it against the configured development database:

```powershell
psql $env:DATABASE_URL -v ON_ERROR_STOP=1 -f src/main/resources/db/seed/seed_k26_course_workspace_demo.sql
```

## Legacy JUNE cohort seed

`seed_june_cohorts.sql` is an idempotent development/demo seed generated from:

- `THEO DÕI TIẾN ĐỘ - JUNE 1.xlsx`
- `Điểm Danh - JUNE 1.xlsx`
- `Theo dõi tiến độ - JUNE 2.xlsx`
- `Điểm Danh - JUNE 2.xlsx`

It creates one shared Listening/Reading Foundation course, two classes, 48 cohort-scoped student records, enrollments, 25 completed class sessions, 600 attendance records, and starter curriculum modules derived from the progress workbook sheet groups.

The workbooks contain student names but no verified email addresses or phone numbers. The seed therefore uses non-deliverable `@seed.theieltsspells.local` aliases and leaves phone numbers empty. Duplicate names across cohorts remain separate records because the source has no stable identifier that proves they are the same person.

Run only in a local or disposable demo database after Flyway migrations:

```powershell
psql $env:DATABASE_URL -v ON_ERROR_STOP=1 -f src/main/resources/db/seed/seed_june_cohorts.sql
```

Do not execute this file against production Supabase Auth. Real student accounts must be created through the approved account/invitation workflow.

## NOV 1 cohort seed

`seed_nov1_cohort.sql` imports the Nov 1 Drive attendance sheet and teacher
notes into one Listening/Reading course with 39 named roster records, 10
sessions, attendance sheets/records, and curriculum activities. The source has
no per-student scores or activity-completion data, so the seed does not invent
learning results; activity attempts remain absent until verified results are
entered. Student identities use non-deliverable `@seed.theieltsspells.local`
aliases and are for local/disposable databases only.

`seed_nov1_progress.sql` is the follow-up import for the companion BTVN
progress workbook. It imports 105 scored Listening/Reading activities and only
the 1,353 numeric student results present in the workbook. Finish with
`fix_nov1_schedule.sql`: it uses the dated progress sequence as the official
timetable, corrects the duplicated Listening `SESSION 2` label, and leaves
review blocks without a source date unscheduled.

```powershell
psql $env:DATABASE_URL -v ON_ERROR_STOP=1 -f src/main/resources/db/seed/seed_nov1_cohort.sql
```
