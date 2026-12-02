# Notification batch (RESULTS_601)

The port of the legacy scheduled e-mail job: `tasks.xml` `notification-task` → `batch/NotificationTask` →
`BatchMain` → `DBProcTask` (`RESULTS_601_BATCH_SCRIPT`) + `EmailByDistrict`. Legacy specs:
`docs/legacy/business-rules-java.md` "Batch and scheduled jobs" (B1-B3) and "Database access inventory" §1.1 item 9,
`docs/legacy/plsql-catalog.md` "RESULTS_601_BATCH_SCRIPT" and "RESULTS_SET_EMAIL_SENT_IND",
`docs/legacy/esf-submissions.md` §13. The mail building blocks are in [notifications.md](notifications.md).

The job only sends e-mails and sets `RESULTS_AUDIT_EVENT.EMAIL_SENT_IND`. It changes no status, date or other row.

## Code (`backend/.../api/batch/`)

| Class | Role |
|---|---|
| `NotificationBatchJob` | The `@Scheduled` + `@SchedulerLock` entry point; kill switch, day check, extraction, send, mark. |
| `Batch601Dao` | The five cursors as direct SQL (no PL/SQL), the client-name lookup, the `EMAIL_SENT_IND` update. |
| `Batch601Composer` | `EmailByDistrict`: grouping by org unit in first-seen order, item text, template values. |
| `Batch601Item`, `Batch601ItemType`, `Batch601DistrictNotice` | Cursor row, list kind (label and template slot), one district's e-mails. |
| `Batch601SchedulingConfiguration` | `@EnableScheduling` and `@EnableSchedulerLock` (ShedLock method proxy). |

## Schedule and lock

- Legacy ran the task once per application start (`start-time` 08:00 -08:00, one occurrence) and relied on a daily
  restart. Here a cron runs it: default `0 0 8 * * *` in `America/Vancouver` (08:00 Pacific every day).
- Every pod schedules the job; ShedLock lock **`results601NotificationBatch`** lets exactly one run it.
  `lockAtMostFor` PT1H (a crashed pod frees the lock after an hour), `lockAtLeastFor` PT5M (a pod whose clock is a
  little behind cannot run it a second time after a quick first run).
- The lock uses the JDBC `LockProvider` from `config/ShedLockConfiguration` (the batch is its only user), table
  `results.shedlock.table` = `THE.RESULTS_SHEDLOCK`. **The table does not exist yet** (migration plan Q14, DBAs):
  until it does, each scheduled attempt fails to take the lock, logs an error, and nothing is sent.
- Day check (`BatchMain`): `java.util.Calendar` numbering, 1 = Sunday … 7 = Saturday, in the configured zone. On
  `results.batch.overdue-day-of-week` (default 1, as legacy `batch.email.results.overdue.dayofweek=1`) it reads the
  four overdue lists **and** the submitted amendments (`MAINLINE('GET_OVERDUE_AMLG_OPNS')` also ran
  `GET_SUBMITTED_AMENDMENTS`). Other days: the submitted amendments only.
- No manual trigger endpoint was added.

## Properties and deploy variables

| Property | Env var (for `backend/openshift.deploy.yml`) | Default | Meaning |
|---|---|---|---|
| `results.batch.enabled` | `RESULTS_BATCH_ENABLED` | `true` | Kill switch for the job (set `false` in PR previews if they share TEST data). |
| `results.batch.cron` | `RESULTS_BATCH_CRON` | `0 0 8 * * *` | Spring cron (6 fields); `-` disables scheduling. |
| `results.batch.zone` | `RESULTS_BATCH_ZONE` | `America/Vancouver` | Zone of the cron and of the day check. |
| `results.batch.overdue-day-of-week` | `RESULTS_BATCH_OVERDUE_DAY_OF_WEEK` | `1` | Weekly overdue day, 1 = Sunday … 7 = Saturday. Other values stop the app at start-up. |
| `results.batch.lock-at-most-for` / `-at-least-for` | | `PT1H` / `PT5M` | ShedLock durations. |
| `results.mail.send-enabled` | `EMAIL_SEND_ENABLED` | `true` | Mail kill switch: e-mails are logged, not sent, and no event is marked. |
| `results.mail.from` | `RESULTS_MAIL_FROM` | | From and `X-Mailer` (legacy `batch.email.from=NRSApplications@gov.bc.ca`). |
| `results.mail.app-url` | `RESULTS_APP_URL` | | Base of the RESULTS610 link (legacy `batch.email.results.url`). |

Legacy `batch.email.smtp.server.*` maps to `spring.mail.host`/`SMTP_HOST`; there is no SMTP authentication (as legacy).

## What it reads (SQL in `Batch601Dao`, unverified against Oracle)

Every row: id, `SUBMITTED_DATE` (`YYYY-MM-DD`), submitter, `DAYS_OVERDUE` = `TRUNC(SYSDATE - submitted_date)` (total
days since submission, as legacy), `ORG_UNIT_NO`, district name, district inbox address. Only rows whose org unit has
a `RESULTS_DISTRICT_PROFILE` row are returned (legacy inner join).

| List | Rows | Overdue rule | District |
|---|---|---|---|
| Amalgamations (`Opening Id: `) | DISTINCT `OPENING_AMALGAMATION` × `OPENING` | new opening still `AMG`, `TRUNC(SYSDATE) - TRUNC(submitted_date) > 60` | `OPENING.ORG_UNIT_NO` |
| Amendments (`STOCKING STANDARD UNIT ID: `) | one per `STOCKING_STANDARD_UNIT_AMD` row; latest unapproved `OPENING_AMENDMENT_HISTORY` | opening `SUB`, `> 60` on the OAH submitted date | name: `ADMIN_DISTRICT_NO`; address: profile of `ORG_UNIT_NO` (legacy) |
| FRPA s.108 (`SILV RELIEF APPLICATION ID: `) | `SILV_RELIEF_APPLICATION` → ATU → `OPENING` | status `SUB`, **`>= 60`** | `OPENING.ORG_UNIT_NO` |
| Standards proposals (`STANDARD REGIME ID: `) | one per `STANDARDS_REGIME_ORG_UNIT` | status `SUB`, `> 60` | the regime org unit |
| Submitted amendments (`Opening ID: `) | openings with a `SUB` audit event of the last 24 h (`SYSDATE - action_date < 1`), `NOT email_sent_ind = 'Y'` (NULL excluded), an SSU_AMD row and an `AMD` audit event | | `OPENING.ORG_UNIT_NO` |

Submitter: the prime licence's client (`cut_block_client` R, else O, else `forest_file_client` A) named like
`SIL_GET_CLIENT_NAME` (`ClientDao.clientName`); for standards proposals `SIL_GET_CLIENT_NAME(SUBMITTED_BY_USERID)`.
Blank → `Information is Not Available`. A list whose query fails is logged and treated as empty; the others still go.

## What it sends (`Batch601Composer`, `EmailByDistrict`)

- Groups by `ORG_UNIT_NO` in first-seen order over amalgamations, amendments, FRPA, regimes, submitted amendments.
  District name and address come from the group's first row; the region address is `GET_REGION_EMAIL(ORG_UNIT_NO)`
  (`MailRecipients.regionEmail`).
- Per district, in that order: the overdue digest (`resultsEmailTemplate`, subject "Results Notification of Overdue
  Inbox Items", To district, CC region) when the group has an overdue item; then the submitted-amendments notice
  (`batchDistrictAmendSubmitEmail`, subject "Opening Amendment Submission", To district, no CC).
- Templates verbatim (`src/main/resources/mail`), plain text, From/`X-Mailer` = `results.mail.from`. A district with a
  blank address gets nothing (logged). A send failure is logged and the next district goes on.

## Transactions and `EMAIL_SENT_IND`

- Legacy: one privileged connection (`RESULTSBATCHACTION`), no commit. The cursors are reads; the only change that
  persisted was `set_email_sent_ind`, a `PRAGMA AUTONOMOUS_TRANSACTION` that committed
  `EMAIL_SENT_IND = 'Y'` on **every** `SUB` event of the last 24 hours right after the cursor was opened, before any
  e-mail was sent (and whether or not one was). `USER_ID` was not touched. Nothing else was written.
- Port: the reads run in one read-only transaction; the e-mails are sent after it (no transaction, so immediately);
  for each district whose submitted-amendments notice the relay accepted, the `SUB` events behind it are set
  `EMAIL_SENT_IND = 'Y'` in a new transaction (the mailer's outcome callback). `USER_ID` is not touched.
- Consequences: an event whose notice failed, was not sent (mail kill switch, blank district address) or was never
  selected (no SSU_AMD, no AMD event, no district profile) keeps `'N'`, and RESULTS610 shows "No". As legacy, an
  event is only selected within 24 hours of submission, so a failed notice is not retried the next day; it is retried
  if the job runs again within the 24 hours (a cron more frequent than daily).

## Legacy defects

| Defect | Decision |
|---|---|
| `IS_*_OVERDUE` used `CONVERT_TO_DATE(date, 'MM-DD-YYYY')` (2nd argument is the error flag), so the overdue test depended on the session `NLS_DATE_FORMAT` and could never fire (e.g. `DD-MON-RR`). | **Fixed**: the intended whole-day rule `TRUNC(SYSDATE) - TRUNC(date)`. If production never sent overdue digests, districts will start receiving them (open question). |
| `IS_OPENING_AMALG_OVERDUE` had no status test: every amalgamation older than 60 days, approved ones included, forever. | **Fixed**: only pending requests (new opening still `AMG`); approval sets APP, rejection deletes the opening. |
| `set_email_sent_ind` marked all SUB events of the last 24 h before sending, even if nothing was sent. | **Fixed**: only the notified events, after a successful send. |
| `GET_REGION` was called with an org unit number as an opening id. | Moot: `REGION_NAME` was never used; not ported. |
| A NULL value was rendered as the text `null` (e.g. `cc: null` without a region profile). | **Fixed**: empty text. |
| Overdue amendments: district name/key from `ADMIN_DISTRICT_NO`, address from the profile of `ORG_UNIT_NO`. | Kept (parity). |
| Standards proposals: submitter = `SIL_GET_CLIENT_NAME(SUBMITTED_BY_USERID)` (a user id as a client number, so "Information is Not Available"). | Kept (parity). |
| `MAINLINE` overwrote `P_ERROR_MESSAGE` with `'IN PROCEDURE'`; Java logged it at ERROR every run. | Not ported (each query's failure is logged). |
| Ran once per application start; a second restart on the same day re-ran it. | Fixed: cron + cluster lock. |
| No ORDER BY in the cursors. | Rows ordered by org unit and id (deterministic e-mails). |
| `GET_CLIENT_NAME` took the first row of a tier (unordered). | The lowest client number of the tier. |
| `BatchMain` logged the SMTP password at debug level. | Not ported (no SMTP credentials). |
| The 610 link pointed at the legacy Struts URL. | Points at this app's RESULTS610 route (`RESULTS_APP_URL`). |

## Open questions

- The production `NLS_DATE_FORMAT` of the legacy batch connection (did legacy ever send overdue digests?). The
  business should confirm the weekly digest is wanted before `RESULTS_BATCH_ENABLED` is left on in PROD.
- `THE.RESULTS_SHEDLOCK` must be created by the DBAs (Q14) before the job can run anywhere.
