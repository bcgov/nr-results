# E-mail notifications

How RESULTS sends the legacy e-mails (migration plan Q11). Legacy specs: `docs/legacy/business-rules-java.md`
"I1. Email", `docs/legacy/screens.md` "E-mail notifications", `docs/legacy/plsql-catalog.md`
"RESULTS_601_BATCH_SCRIPT" and "RESULTS_SET_EMAIL_SENT_IND".

## Building blocks (`backend/.../api/notification/`)

| Class | Role |
|---|---|
| `ResultsMailer` / `MailMessage` | Contract: queue one legacy template e-mail to send after the commit. |
| `MailSmtpResultsMailer` | The implementation (JavaMailSender, `spring-boot-starter-mail`). Also `sendAfterCommit(message, Consumer<Boolean> outcome)`. |
| `MailTemplates` | Loads `src/main/resources/mail/<name>.txt` (verbatim copies of the legacy files) and renders them the legacy way. |
| `MailNotifier` | Port of legacy `biz/EmailNotification`: `toDistrict`, `toHq`, `toFpr`, `toUser`; returns the legacy screen warnings; writes the e-mail outcome to the audit event. Also `today()`, `openingHistoryLink(id)`, `appUrl()`, `openingFacts(id)`. |
| `MailRecipients` | Org unit inbox addresses: `district(orgUnitNo)`, `hq()` (1617), `fpr()` (1610), `orgUnitInbox(n)`, `regionEmail(n)` (batch CC). |
| `MailOpenings` | `facts(openingId)`: `OPENING.ADMIN_DISTRICT_NO` and the prime licence / CP / block, as the legacy tombstone supplied them. |
| `MailUserDirectory` / `MailTokenUserDirectory` | Legacy WebADE `new User(app, userId)`: a user's e-mail and display name. Today only the signed-in user (token claims `email`, `display_name`). |

Use `MailNotifier` from a screen service; use `ResultsMailer` directly only for e-mails with no legacy recipient
rule (the batch). Call it inside the business transaction, after the writes; nothing is sent if the transaction
rolls back. Add the returned `UiMessage`s to the screen's messages in legacy order.

### Configuration

| Property | Env var | Meaning |
|---|---|---|
| `spring.mail.host` / `port` | `SMTP_HOST` / `SMTP_PORT` | BC Gov relay `apps.smtp.gov.bc.ca:25`, no auth, no TLS (legacy `email-host`). |
| `results.mail.from` | `RESULTS_MAIL_FROM` | From address and `X-Mailer` header (legacy `email-from-address`). Blank: nothing is sent (logged). |
| `results.mail.send-enabled` | `EMAIL_SEND_ENABLED` | Kill switch. `false`: the rendered message is logged at INFO instead of sent (outcome = not sent). |
| `results.mail.app-url` | `RESULTS_APP_URL` | This app's public URL for `${LINK}` (legacy `results-url`). Blank: links are relative paths. |
| `spring.mail.properties.mail.smtp.*timeout` | | 10 s caps; the send runs in the request thread after the commit. |
| `management.health.mail.enabled=false` | | The relay never makes the API unhealthy. |

### Rendering (legacy `web/frame/Template`, `TemplateReaderFileSystem`, `EmailNotification.sendEmail`)

- The file is read line by line, each line followed by `\n` (CRLF becomes LF; the last line always ends with `\n`).
- Online templates: subject = text between the first `Subject:` and the next newline, verbatim
  (`standardsProposalEmail` keeps its leading space); body = everything after the first `Body:` (so it starts with `\n`).
- Batch templates (`resultsEmailTemplate`, `batchDistrictAmendSubmitEmail`) have no markers: the whole file is the
  body, and the subject was hard-coded in `batch/EmailByDistrict` ("Results Notification of Overdue Inbox Items",
  "Opening Amendment Submission").
- `${NAME}` is replaced literally, every occurrence, body only (the subject is never substituted). Unknown
  placeholders stay in the text. `${TO_EMAIL}` = the To address, `${TO_RECIPIENT}` = recipient name (district
  `"<code> - <name>"`, or the user's display name). `MailNotifier` fills both.
- Value keys: `OPENING_ID` or `${OPENING_ID}`. `MailMessage` uses `Map.copyOf`/`List.copyOf`, so **null values or
  null addresses throw**; pass `""` (`MailNotifier` converts null to `""`).
- Message: `multipart/mixed` with one `text/plain` UTF-8 part, From = `results.mail.from`, `X-Mailer` = from,
  sent date set, To = the address(es), CC with blanks dropped.

### Recipients and warnings (legacy `EmailNotification`)

| Method | Address | Missing address |
|---|---|---|
| `toDistrict(orgUnitNo, …)` | `RESULTS_DISTRICT_PROFILE.INBOX_NOTIFIER_EMAIL_ADDRESS` of the org unit (RESULTS515), only if `ORG_UNIT` is unexpired | INFO `results.web.error.noDistrictEmail` with `"<code> - <name>"` |
| `toHq(…)` | same, org unit **1617** (HFPSP Silviculture Practices Section) | same |
| `toFpr(…)` | same, org unit **1610** (HFP Forest Practices Branch) | same |
| `toUser(userId, …, auditEventId[, afterSend])` | `MailUserDirectory` | unknown user: INFO `results.web.submittedBy.email.notfound` with the user id, audit untouched; user without an address: same key with the display name, and the audit event is set `EMAIL_SENT_IND='N'` |

`toUser` with an audit event id writes the outcome after the send, in its own transaction
(`RESULTS_SET_EMAIL_SENT_IND`): `EMAIL_SENT_IND` = Y/N, `USER_ID` = the recipient's **display name** (shown as
"Sent To" on RESULTS610), truncated to 30 characters. A missing template is ERROR
`results.web.error.templateNotFound`. A send failure is logged only.

## Templates

`TO_RECIPIENT` is in every online template and is filled by `MailNotifier`. "Status" = wired in this app or not.

| Template (subject) | Placeholders | Sent by (legacy) | To | Status |
|---|---|---|---|---|
| `hqOpeningRemovalEmail` (Opening Retired) | OPENING_ID, DATE, LICENSE, CUTTING-PERMIT, BLOCK | RESULTS301 Retire (`Results301OpeningInquiryAction:537`) | HQ 1617 | wired, `OpeningInquiryService.retire` |
| `licenseeOpeningRemovalEmail` (Opening Retired) | as above | RESULTS301 Retire (`:549`) | the retiring user, audit = RET event | wired |
| `illrOpeningRemovalEmail` (Opening Retired) | as above | never sent | | copied only |
| `addressNotFound` (no subject) | TOEMAIL | never sent | | copied only |
| `districtAmendSubmitEmail` (Opening Amendment Submission) | OPENING_ID, OPENING_STATUS (`SUB`), SUBMITTER, SUBMISSION_DATE, LICENSE, CUTTING-PERMIT, BLOCK, LINK (610 history) | RESULTS310 Submit Amendment (`Results310StockingStdsAction:570`); RESULTS201 submit (`:1644`) | district = `OPENING.ADMIN_DISTRICT_NO` | wired for 310, `Ssu310Service.submitAmendment`; 201: INBOX |
| `licenseeAmendSubmitEmail` (Opening Amendment Submission) | as above | 310 (`:582`); 201 (`:1656`) | the submitting user, audit = SUB event | wired for 310; 201: INBOX |
| `licenseeAmendDecisionEmail` (Opening Amendment Decision) | OPENING_ID, OPENING_STATUS (APP / AMD), SUBMITTER, SUBMISSION_DATE, APPROVED_REJECTED, REJECT_NOTE, LICENSE, CUTTING-PERMIT, BLOCK, LINK | RESULTS201 approve/reject (`:1589`) | submitter, audit event | INBOX |
| `licenseeAmalgSubmitEmail` (Opening Amalgamation Submission) | OPENING_ID, SUBMITTER, SUBMISSION_DATE, OPENING_ID_LIST | RESULTS345 (`Results345OpenAmalgAction:437`) | submitting user | `opening.amalgamation.request.Amg345Mail` (phase 9) |
| `districtAmalgSubmitEmail` (Opening Amalgamation Submission) | as above | RESULTS345 (`:451`) | district (the primary opening's admin district) | `opening.amalgamation.request.Amg345Mail` (phase 9) |
| `licenseeAmalgDecisionEmail` (Opening Amalgamation Decision) | OPENING_ID, SUBMITTER, SUBMISSION_DATE, APPROVED_REJECTED, LICENSE, CUTTING-PERMIT, BLOCK, OPENING_ID_LIST, REJECT_NOTE (legacy also passed UPDATED_DELETED, not in the template) | RESULTS210 (`:378`), RESULTS201 (`:1293`); legacy branched on the result (use `toUser(…, afterSend)`) | submitter | AMALGAMATION |
| `standardsProposalEmail` ( Standards Proposal Decision) | STANDARDS_ID, STANDARDS_NAME, APPROVED_REJECTED (`approved`/`rejected`), DISTRICT_MANAGER (deciding user id), REJECT_NOTE | RESULTS505/205 (`Results505StdsProposalAction:1237`), RESULTS201 (`:1383`) | submitter, audit event | STANDARDS |
| `licenseeFrpaSubmitEmail` (FRPA Submission) | OPENING_ID, SUBMITTER, SUBMISSION_DATE, DISTRICT, DISTURBANCE_DESCRIPTION, LICENSEE, LICENSE, CUTTING-PERMIT, BLOCK, LINK (108 screen) | RESULTS108 submit (`Results108FRPAAppAction:975`) | applicant `p_userid`, audit event | RELIEF |
| `districtFrpaSubmitEmail` (FRPA Submission) | as above | 108 (`:983`) | district | RELIEF |
| `hqFrpaSubmitEmail` (FRPA Submission) | as above | 108 (`:991`) | HQ 1617 | RELIEF |
| `licenseeFrpaDecisionEmail` (FRPA Decision) | + APPROVED_REJECTED, REJECT_NOTE | 108 (`:1037`), 201 (`:1459`) | submitter, audit event | RELIEF / INBOX |
| `hqFrpaDecisionEmail` (FRPA Decision) | as above | 108 (`:1045`), 201 (`:1474`) | HQ 1617 (approve and reject) | RELIEF / INBOX |
| `fprFrpaDecisionEmail` (FRPA Decision) | as above | 108 (`:1054`), 201 (`:1490`) | FPR 1610, only Approved with obligation relief `Y` | RELIEF / INBOX |
| `hqFrpaDeleteEmail` (FRPA Deletion) | OPENING_ID, DISTRICT, DISTURBANCE_DESCRIPTION, LICENSEE, LICENSE, CUTTING-PERMIT, BLOCK | 108 Delete (`:885`) | the **district**, despite the name | RELIEF |
| `resultsEmailTemplate` (Results Notification of Overdue Inbox Items) | DISTRICT_EMAIL, REGION_EMAIL, DISTRICT_NAME, OPENING_ITEMS, AMENDMENT_ITEMS, FRPA_ITEMS, STANDARD_REGIME_ITEMS | batch RESULTS_601 weekly (`batch/EmailByDistrict`) | district inbox, CC region inbox | wired, `batch.NotificationBatchJob` (docs/batch.md) |
| `batchDistrictAmendSubmitEmail` (Opening Amendment Submission) | DISTRICT_NAME, SUBMITTED_AMENDMENTS | batch RESULTS_601 daily | district inbox, no CC | wired, `batch.NotificationBatchJob` (docs/batch.md) |
| `xmlSubmissionOutcomeEmail` (RESULTS XML Submission Outcome) — **new** (ESF's template is unknown, Q9) | TO_RECIPIENT, SUBMISSION_ID, FILE_NAME, SUBMITTER, SUBMISSION_DATE, STATUS (`Accepted (ACC)` …), VALIDATION_ONLY, OUTCOME (the legacy status text, help tokens shown as `[n]`), LINK (`/submission/xml/<id>`) | ESF on ACC/PTL/REJ (NOTIFY_NOW), from the agent's status message (esf-submissions.md §3.4, §13) | the file's `esf:emailAddress`, else the uploader's token e-mail; via `ResultsMailer` (kill switch applies) | wired, `xml.XmlSubmissionMailer` |

Legacy value notes for the remaining senders:

- SUBMITTER is the user id (`IDIR\JSMITH`), SUBMISSION_DATE / DATE `yyyy-MM-dd` (`MailNotifier.today()`) unless the
  legacy caller passed a stored date. DISTRICT is `"<code> - <name>"` (`MailRecipients.district(n).name()`).
- LINK: legacy pointed at `results610EventTrackHistAction.do…p_opening_id=<id>` (`MailNotifier.openingHistoryLink`) or,
  for FRPA, `results108FRPAAppAction.do…p_opening_id=<id>` (build it from `MailNotifier.appUrl()` + the 108 route).
- 108 used the key `"${OPENING_ID} "` (trailing space), which consumed the space after the id (register M3, **fix**):
  pass `OPENING_ID`.

## Batch notices (`RESULTS_601_BATCH_SCRIPT`, ported)

Ported in `backend/.../api/batch/` as a scheduled job; schedule, lock, properties, deploy variables and the
legacy differences are in [docs/batch.md](batch.md). In short:

- Weekly (legacy Sunday) overdue digest per district: amalgamations, amendment SSUs, FRPA s.108 applications,
  standards proposals. Items `"<Label>: <id>\nSubmitted By: <name or 'Information is Not Available'>\nSubmitted
  Date: …\nDays Overdue: …\n"`. `resultsEmailTemplate` To the district inbox, CC `MailRecipients.regionEmail`.
- Daily (and on the weekly day too) submitted amendments: SUB audit events of the last 24 h with
  `EMAIL_SENT_IND <> 'Y'`; items `"\n\nOpening ID: …\nSubmitted By: …\nSubmitted Date: …\nLink:\n<610 link>"`
  (`MailNotifier.openingHistoryLink`); `batchDistrictAmendSubmitEmail`, no CC. Because the online 310/201 submit
  sets the SUB event to Y when the submitter's e-mail went out, the district gets this notice only when that
  online e-mail failed or was not sent.
- Sent with `MailSmtpResultsMailer.sendAfterCommit(message, outcome)` directly (the district address comes from
  the cursor's `RESULTS_DISTRICT_PROFILE` join, not `MailNotifier.toDistrict`). A district with no address gets
  nothing. `results.mail.send-enabled=false` logs the e-mails instead of sending them.
- `EMAIL_SENT_IND`: legacy marked **all** SUB events of the last 24 h 'Y' (autonomous commit) before sending;
  the port marks only the events behind a district notice, and only after the relay accepted it. `USER_ID` is not
  touched (legacy did not set it either).
- Groups are keyed by the cursor's `ORG_UNIT_NO` (`OPENING.ORG_UNIT_NO`; for overdue amendments
  `ADMIN_DISTRICT_NO`), the online e-mails by `ADMIN_DISTRICT_NO`.

## Open questions

- A user directory for e-mails to someone other than the caller (decisions to the submitter, 108 applicant):
  legacy looked users up in WebADE/LDAP. `MailTokenUserDirectory` only knows the signed-in user; implement
  `MailUserDirectory` (e.g. CSS IDIR/BCeID lookup API) or these e-mails produce the "not found" warning.
- `RESULTS_APP_URL` (and `RESULTS_MAIL_FROM`) must be set per environment in `backend/openshift.deploy.yml`.
