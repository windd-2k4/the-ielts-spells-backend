# Staff invitation delivery

## Findings — 2026-12-14

Supabase Admin generate_link creates an activation link; the backend delivers
its branded message separately. Local shared SMTP pointed at Mailpit:1025.
Mailpit accepts and captures messages locally, so success did not mean Gmail
received the invitation. Supabase custom SMTP was also disabled when inspected.
Production API health was UP, but SSH port 22 timed out. Production SMTP logs
and configuration remain unverified. No production deployment was performed.

## Dedicated staff SMTP

StaffInvitationEmailService now owns a private JavaMailSenderImpl, configured by
app.staff-invitation-mail. It is NOT a JavaMailSender bean and does not replace
shared transport. Existing MAIL_* settings, financial mail, payments and invoices
are unchanged. No database migration is required.

Configure independently in each environment:

```dotenv
STAFF_INVITATION_MAIL_HOST=smtp.gmail.com
STAFF_INVITATION_MAIL_PORT=587
STAFF_INVITATION_MAIL_USERNAME=your-sender@gmail.com
STAFF_INVITATION_MAIL_PASSWORD=
STAFF_INVITATION_MAIL_FROM=your-sender@gmail.com
STAFF_INVITATION_MAIL_AUTH=true
STAFF_INVITATION_MAIL_STARTTLS=true
STAFF_INVITATION_MAIL_SSL=false
```

For Gmail, enable 2-Step Verification and create an App Password:
https://support.google.com/mail/answer/185833
Enter it locally with ./scripts/set-staff-mail-password.ps1. Input is hidden;
the script updates only STAFF_INVITATION_MAIL_PASSWORD in ignored .env.local.
Never paste credentials into chat, logs or source control. Restart the backend
after changing configuration. Production needs its own secure secret setup and
deployment; local .env.local changes do not update production.

Missing configuration, capture-only hosts, missing authentication credentials
and unencrypted authenticated SMTP are rejected before creating invitation/Auth
records. TLS server identity is checked; connection/read/write timeouts are
bounded. Failures return actionable Vietnamese errors and log only the category:
SMTP_AUTHENTICATION, SMTP_CONNECTION, SMTP_TIMEOUT, SMTP_TLS or SMTP_DELIVERY.
Raw exceptions, credentials and activation links are not logged by this sender.
SMTP acceptance alone does not prove inbox delivery; check inbox/spam and provider
status when testing real mail.

## Resend a pending invitation

The staff page now has a “Gửi lại” action:
POST /api/v1/admin/staff/invitations/{id}/resend.
It requires existing permission identity.staff.manage, has no request body and
returns the existing InvitationResponse. Missing invitations return 404;
non-pending or already activated staff return 409. Configuration/transport
failures use the existing business-error response.

The service locks the invitation, generates a fresh link for the same Auth user,
sends it, then refreshes invitedAt/expiresAt (48 hours). Staff and Auth IDs are
preserved. SMTP failure does not delete the account or update expiry. Generating
a fresh link may supersede the earlier link even if delivery fails; retry the
same pending invitation after resolving SMTP. No activation or role change
happens during resend. Do not delete/recreate a real account to retry delivery.

## Verification and remaining limits

Focused backend verify passed 26 tests covering invitation/directory logic,
resend lifecycle/failures, mail formatting/errors, shared sender isolation and
module boundaries and resend endpoint authorization. Build output was ../build/staff-mail/target to avoid changing
an IDE runtime classpath. Full frontend workspace typecheck and production build passed. The new resend button was inspected on the live staff page without sending mail.

The earlier loopback template check used a synthetic example.invalid recipient
captured by Mailpit. This is not evidence of external delivery. After local App Password entry, the backend was restarted onto the verified jar
on port 8081 with its previous runtime environment preserved. Health returned UP
with no startup errors. A standalone probe instantiated the actual staff mail
service/transport using the same local configuration, authenticated with Gmail
and sent one explicitly identified SMTP test message to the sender mailbox.
Gmail confirmed the exact test token in INBOX (not only SENT). Evidence is in
../build/staff-mail/live-smtp-results.json. No new staff account, invitation API
mutation, activation link or financial transaction was created. This verifies
staff SMTP transport and inbox delivery; invitation activation remains untested.
Production configuration/deployment is still pending server access.
