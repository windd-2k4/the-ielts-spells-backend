# System test assignments

Administrators/managers with global `test.assignment.manage` may create a version-pinned check for every active student account. Eligibility is evaluated when listing/starting; students registered during the open window need no enrollment or recipient backfill.

The existing course and session assignment APIs keep their required course and enrollment checks. Global checks use `test_assignments.audience = SYSTEM`, a null course/session, and optional plain-text instructions. V131 defaults all existing rows to COURSE and enforces the course/scope relationship. Existing course-activity triggers do not run for these session-free rows. No finance schema, payment configuration or subscription behavior changes.

## Contract

- `POST /api/v1/admin/system-test-assignments`: `testVersionId`, `opensAt` (nullable/immediate), required future `closesAt`, `maxAttempts` (1–32767; 32767 means unlimited), `mode` (PRACTICE/EXAM), optional `durationSeconds`, `showResultAfterSubmit`, `instructions` (up to 2000 characters). Only the currently published version can be newly assigned.
- `GET /api/v1/admin/system-test-assignments`: global check history including scheduled, closed and archived checks.
- `DELETE /api/v1/admin/system-test-assignments/{id}`: archive; retain existing attempts/results and stop new starts.
- `GET /api/v1/admin/system-test-assignments/{id}/results?page=0&size=50`: paginated students with submitted attempts only (including submitted ungraded attempts). Attempts/average use submitted attempts; details use the highest score, then shortest duration, then earliest submission/UUID. Includes student code, averageScore, attemptNo, startedAt/submittedAt, durationSeconds, sections (sectionNo/score/maxScore), wrongQuestions (incorrect or unanswered). Unfinished attempts and students with no submission are excluded. No enrollment is needed.
- `GET /api/v1/admin/system-test-assignments/{id}/results.xlsx`: real XLSX export of all report pages, using the same selection/scoring rules; grouped headers, shaded best-attempt columns, numeric scores, full wrong-question lists. Same admin/manager authorization. No new migration or environment variable.
- `GET /api/v1/student/system-test-assignments?skill=READING`: open checks for the signed-in active student.
- `GET /api/v1/student/practice-tests`: the normal paginated catalog now includes nullable `systemTest` metadata. Open checks sort ahead of ordinary tests before pagination. It selects the pinned version and its existing cover/question types, uses assignment-specific progress/counts and does not duplicate the ordinary card. Normal search/type/progress filters still apply. Once closed/archived, the normal published catalog card remains without priority/aura.
- The normal `POST /api/v1/student/{skill}/assignments/{id}/attempts` endpoint starts/resumes the check for each of the four IELTS skills. Course-less access is granted only after checking SYSTEM scope and the active STUDENT account. Course assignments still require active enrollment. Ownership checks remain unchanged.

The parent assignment is locked by the existing start transaction. Repeat requests resume the same active attempt; new attempts enforce the configured limit. Existing delivery clamps the attempt expiry to the check deadline. Results/explanations and student marks use the existing attempt services and privacy setting.

## Local verification and rollout

`SystemTestAssignmentIntegrationTests` uses the existing NonFinancialIntegrationApplication with an isolated PostgreSQL container, applies V131 and exercises HTTP security and real delivery. `StudentPracticeCatalogServiceTests` covers catalog metadata. Browser tests use isolated local API fixtures, separately from database authorization tests.

Backend and V131 must be available before the new management UI creates checks. Do not point a local verification startup at an operational database: tests explicitly override the datasource and do not load `.env`. V131 has not been applied to the operational database by this task. Keep V131/data on rollback; archive checks before reverting to a backend that only understands course assignments. No destructive rollback or data reset is needed.

Management history receives coverImage resolved from the immutable published version through PublishedTestCover. The existing student learning-insights attempt detail endpoint renders the selected highest attempt in the management review workspace; its existing student.profile.read permission remains enforced. Report/Excel reads do not change grades or attempts.

## Mandatory exam interface for system checks

Global creation always persists EXAM, including requests from older clients sending PRACTICE. Global history/catalog expose EXAM. Reading/Listening assignment/attempt projections resolve legacy SYSTEM assignment modes to EXAM and return examInterfaceRequired=true on course-less assignment attempts (the audience constraint permits these only for SYSTEM). No grade, response, deadline, existing assignment row or course assignment mode is rewritten. Main-web players enforce exam interface on direct entry/resume and cannot switch these attempts to practice. No migration is required for this behavior.
