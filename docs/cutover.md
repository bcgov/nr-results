# Cutover runbook (phase 12)

Hard cutover (decision D8) from legacy RESULTS (`nr-results`, Struts/WebADE) and its ESF submission service
(`nr-resultsvc` agents on Oracle AQ) to this app. Legacy is switched off at go-live. Both apps read and write
the same `THE` tables (D2) and the same object-storage bucket (D6, [reference/object-storage.md](reference/object-storage.md)),
so existing data stays readable and legacy can be switched back on (see [Rollback](#6-rollback)).

Rulings that are still open are in [business-decisions.md](business-decisions.md). Register ids (R*, S*, T*, U*, M*,
Q*, D*) refer to [migration-plan.md](migration-plan.md).

Contents: [1 Prerequisites](#1-prerequisites) · [2 Deployment configuration](#2-deployment-configuration-github-environments) ·
[3 Parity gate](#3-parity-gate) · [4 Cutover sequence](#4-cutover-sequence) · [5 Hypercare](#5-hypercare) ·
[6 Rollback](#6-rollback) · [7 Repository gaps found while writing this](#7-repository-gaps-found-while-writing-this)

---

## 1. Prerequisites

Every row must be done (or explicitly waived by the owner) before the T-minus sequence starts. "Who" is the party
that does the work. The project team tracks each item to closure.

### 1.1 Database (DBAs)

| # | Item | Who | Source | Done when |
|---|---|---|---|---|
| P1 | **Application DB user per environment** (TEST, PROD; dev previews may share TEST's). Direct table access, no PL/SQL packages (D2): SELECT/INSERT/UPDATE/DELETE on the RESULTS tables in `THE`, SELECT on the client views `THE.V_CLIENT_PUBLIC` and `THE.CLIENT_ACRONYM` and on `THE.CLIENT_LOCATION` (the app never reads `THE.FOREST_CLIENT` itself, which the TEST proxy user is not granted), `ORG_UNIT` and the FTA tables read by the tombstone and tenure checks, and SELECT on the code tables. `SESSIONS_PER_USER` must cover the pools: Hikari `maximum-pool-size=10` per backend pod, so PROD needs ≥ 30 (3 pods), TEST ≥ 20 (2 pods), plus 10 per open PR preview if dev shares the user. | DBAs | Q4; `application.properties` (Hikari) | The user connects over TCPS port 1543 from the namespace and the read parity run (§3) passes |
| P2 | **Sequence grants** (SELECT on each sequence). The backend calls `NEXTVAL` on these 28 `THE` sequences: `ATU_SEQ`, `CUT_BLOCK_OPEN_ADMIN_SEQ`, `FCLR_SEQ`, `FC_SEQ`, `FR_SEQ`, `OAMALG_SEQ`, `OA_SEQ`, `O_SEQ`, `PROJ_SEQ`, `RAD_SEQ`, `RAE_SEQ`, `RESULTS_FRPA_ATTACHMENT_ID_SEQ`, `RIP_SEQ`, `SAS_SEQ`, `SAX_SEQ`, `SEH_SEQ`, `SE_SEQ`, `SILVC_SEQ`, `SL_SEQ`, `SRAR_SEQ`, `SRATTACH_SEQ`, `SRA_SEQ`, `SRL_SEQ`, `SRSS_SEQ`, `SR_SEQ`, `SSU_SEQ`, `TREGA_SEQ`, `TREG_SEQ` (from `grep -ri nextval backend/src/main/java`). Some numbers are MAX+1 without a sequence (R8, R58, `PLANTING_RSLT.PLANT_RSLT_SEQ_NO`); those need no grant. | DBAs | Q4 | Write-parity scenarios (§3) pass |
| P3 | **`THE.RESULTS_SHEDLOCK`** (Q14, blocker). Without it every XML upload fails (submission ids are allocated under the lock), the retry sweep logs warnings and the notification batch never runs. Table name from `results.shedlock.table` (default `THE.RESULTS_SHEDLOCK`, `XmlShedLockConfiguration`); columns are ShedLock's `JdbcTemplateLockProvider` defaults, as nr-mof-db's `FSPTS_SHEDLOCK`. DDL below. | DBAs (DDL in `nr-mof-db`) | Q14; [xml-submission.md](xml-submission.md) "Locks"; [batch.md](batch.md) | A validation-only XML upload on TEST gets an id |
| P4 | **`RESULTS_ACCUMU_STANDARDS_TEMP` still exists** with SELECT/INSERT/DELETE for the app user. `MilestoneDeclaration` and the XML pipeline read it (`the.results_accumu_standards_temp`). It must not be dropped with the legacy PL/SQL. | DBAs | [legacy/esf-submissions.md](legacy/esf-submissions.md) (temp table columns) | Milestone declaration write-parity passes |
| P5 | **BCGS grid access** (Q15): SELECT on `WHSE_BASEMAPPING.BCGS_20K_GRID` (`results.xml.bcgs-grid-table`, columns `MAP_TILE` and `GEOMETRY`) through the app datasource, and its SRID confirmed. Without it, every new opening with geometry in an XML upload fails "handleMapsheetInfo failed". `SDO_UTIL.TO_GEOJSON` (live maps) needs Oracle 12.2 or later. | DBAs / Spatial | Q15 | An XML upload that creates an opening with geometry is accepted on TEST |
| P6 | **S3 version of the legacy packages in PROD.** nr-mof-db `V202610091457.*` moves attachments and map images from BLOBs to S3 GUIDs and drops `FOREST_COVER_MAP_IMAGE_CONTENT`. The new app reads attachments and map-image objects **only** by GUID from object storage. Confirm the scripts and the BLOB-to-object migration ran in PROD (the October 2023 production dump predates them) and that every attachment row has an object. | DBAs + bucket owner | [legacy/plsql-catalog.md](legacy/plsql-catalog.md) "Production dump" and "S3 drift" | A sample of PROD attachment GUIDs (401, 108, 505) all resolve in the bucket |
| P7 | **Production `ACTION_LNK` / `ACTION`** exported and compared with `backend/src/main/resources/security/webade-action-grants.csv` (the repo copy is a DML extract). | DBAs, then the team | S7, Q5 | Differences are zero, or the CSV is updated in a release |
| P8 | **Production NLS date format** of the legacy connections, and the format of existing `RESULTS_AUDIT_DETAIL` values for `ATU_START_DATE` (the default `dd-MMM-yy` is assumed). | DBAs | Q4; [audit.md](audit.md) "Open"; R84 | The value is confirmed (see gap G4 on how to change it) |

`THE.RESULTS_SHEDLOCK` DDL (P3):

```sql
CREATE TABLE THE.RESULTS_SHEDLOCK (
  NAME       VARCHAR2(64)  NOT NULL,
  LOCK_UNTIL TIMESTAMP(3)  NOT NULL,
  LOCKED_AT  TIMESTAMP(3)  NOT NULL,
  LOCKED_BY  VARCHAR2(255) NOT NULL,
  CONSTRAINT RESULTS_SHEDLOCK_PK PRIMARY KEY (NAME)
);
GRANT SELECT, INSERT, UPDATE ON THE.RESULTS_SHEDLOCK TO <app user>;
```

Lock names the app uses (all under 64 characters): `results-xml-submission-id`, `results-xml-index`,
`results-xml-submission-<id>`, `results-xml-sweep`, `results601NotificationBatch`. The provider uses database time
(`usingDbTime()`), so pod clocks do not matter.

### 1.2 Identity and access

| # | Item | Who | Source |
|---|---|---|---|
| P9 | **CSS integration** (Q3, exists): check it covers IDIR - MFA and BCeID Business (D3), claim mappers on the access token (`idir_username`, `bceid_username`, `*_user_guid`, `identity_provider`, `display_name`, `client_roles`), redirect URIs for localhost, the PR preview hosts (wildcard), `nr-results-new-test.apps.silver.devops.gov.bc.ca`, the PROD default host and the **PROD vanity host** (sign-in redirect is `<origin>/authCallback`, post-logout is `<origin>`; `frontend/.env.example`). The client id goes in `KEYCLOAK_CLIENT_ID` and is checked as `azp`. | CSS / SSO, team | Q3; [reference/fspts-architecture.md](reference/fspts-architecture.md) §2 |
| P10 | **FAM roles mirror WebADE 1:1** (D4): `RESULTS_SYSTEM_ADMIN`, `RESULTS_APPROVAL`, `RESULTS_PREVIEW`, `RESULTS_DECLARATION`, `RESULTS_UPDATE`, `RESULTS_REPORTING`, `RESULTS_VIEW_ONLY`, `RESULTS_PROJECT_UPDATE`, `RESULTS_PROJECT_VIEW`, created in FAM for the RESULTS application in TEST and PROD (names, descriptions, scopes: [fam-roles.md](fam-roles.md)). | FAM administrators | D4; [fam-roles.md](fam-roles.md) |
| P11 | **Grant every current legacy user**: export the RESULTS role assignments from WebADE (PROD) and recreate each as a FAM grant. Licensee users (BCeID Business) get the role with the `_FOREST_CLIENT-nnnnnnnn` scope of each client they hold in WebADE. Ministry users get their org unit through `_DISTRICT-<code>` (regions `_REGION-<code>`), HQ users unscoped (confirmed, Q2); an IDIR user who also holds a client scope is BCTS-as-client. Who grants: the FAM delegated administrators for RESULTS (ministry roles by the business area's FAM admin, licensee roles by each licensee's FAM delegated admin, or bulk-loaded by FAM support from the export). | FAM administrators, business area | D4, Q2; [fam-roles.md](fam-roles.md) §4 |
| P12 | **IDIR MFA** is required (D3). Ministry users not yet enrolled must enrol before go-live (communications, §4). | Users, communications | D3 |
| P13 | *(Dropped: the new app uses its own bucket, P14.)* | – | – |

### 1.3 Platform and integrations

| # | Item | Who | Source |
|---|---|---|---|
| P14 | **BC Gov object storage**: each environment uses **a new bucket, not legacy's** (Q7). Endpoint, bucket and key pair go in the GitHub secrets `S3_ENDPOINT`, `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY` for dev (repository level, PR previews), test and prod; `scripts/setup-environments.sh` checks them and, with `--apply`, prompts for the missing ones. The key needs get/put/delete on the bucket. **Copy legacy's attachment objects into the new bucket with their keys unchanged** (flat uppercase-GUID keys at the bucket root; the GUIDs on the DB rows then resolve as before): a bulk copy (e.g. `rclone copy` / `mc mirror`) before the parity gate on TEST, and a final delta copy after legacy is switched off in PROD (§4, T-1 h). Legacy map images need not be copied (live maps, Q12). XML submission records go under `xml-submissions/`. | Object storage / bucket owner | D6, Q7; [reference/object-storage.md](reference/object-storage.md); [xml-submission.md](xml-submission.md) "Storage layout" |
| P15 | **ClamAV** (Q6): clamd in the tools namespace, its host in `CLAMAV_HOST` (e.g. `clamav.<tools-ns>.svc.cluster.local`), port 3310, and an **ingress NetworkPolicy in the tools namespace** admitting this namespace's backend pods on TCP 3310 (applied manually, as FSPTS: [reference/fspts-architecture.md](reference/fspts-architecture.md) §4.4). clamd `StreamMaxLength` must be ≥ 100 MB (the upload cap, U1); clamd's default is 25 MB. The backend's own egress policy already allows all egress (`backend/openshift.deploy.yml`). | Platform | Q6 |
| P16 | **SMTP relay** `apps.smtp.gov.bc.ca:25` (no auth, no TLS) must accept mail from the namespace's egress. Confirm the source-IP allow-listing (as FSPTS), then send a test from TEST. A blank `RESULTS_MAIL_FROM` sends nothing. | Platform / messaging | Q11; [notifications.md](notifications.md) |
| P17 | **User directory for e-mail** (Q13): decision e-mails to someone other than the signed-in user (submitter, s.108 applicant) are not sent until `notification.MailUserDirectory` is backed by a lookup. Either implement it before go-live or accept the gap (business-decisions.md). | Team | Q13 |
| P18 | **ESF texts** (Q9) and **WebADE ESF preferences** (Q16: submitter/declarer/admin role lists, schema versions, help URL). Defaults are in place; confirm or adjust. | ESF team, team | Q9, Q16 |
| P19 | **DataBC basemap licence** for the live maps (Q12 is decided; the licence is still to confirm). | Team | Q12; [maps.md](maps.md) |
| P20 | **Vanity host**: choose the PROD hostname, create its DNS record pointing at the Silver router, set the repository variable `ROUTE_HOST`, and run `.github/workflows/cert-keeper.yml` (`workflow_dispatch`) once. It creates Route `nr-results-new-vanity-url` → Service `nr-results-new-frontend-prod` with a public certificate and renews it daily. Never add cert-keeper to `pr-open.yml`, `merge.yml` or `release.yml` (AGENTS.md). Check the vanity Route has the 300 s HAProxy timeout the default Route sets (`frontend/openshift.route.yml`), or large uploads may get a 504. | Team (DNS: hosting / DNS owner) | AGENTS.md; [spike-2928-vanity-tls.md](spike-2928-vanity-tls.md) |
| P21 | **Legacy URL redirect**: the hosting team that runs legacy `nr-results` prepares a redirect (or a static page) from the legacy URL to the new host, to switch on at go-live. | Legacy hosting | D8 |

---

## 2. Deployment configuration (GitHub environments)

`reusable-deploy.yml` reads these from the job's environment (`dev` for PR previews, `test` on merge, `prod` on
release). Values are applied **at deploy time**: changing a variable needs a new deploy (re-run the workflow) to take
effect. Settings are set by a person on the team (AGENTS.md: agents must not change repository settings;
`scripts/setup.sh` previews without `--apply`).

Hosts below assume the repository name `nr-results-new` (the templates' `NAME` is the repository name).

### 2.1 Secrets (per environment)

| Secret | dev (PR previews) | test | prod |
|---|---|---|---|
| `OC_NAMESPACE` | `<plate>-dev` | `<plate>-test` | `<plate>-prod` |
| `OC_TOKEN` | Service-account token of the dev namespace | test namespace | prod namespace |
| `DATABASE_HOST` | Oracle host of the shared TEST `THE` database (TCPS, port 1543 is fixed) | TEST | PROD |
| `DATABASE_SERVICE_NAME` | TEST service name | TEST | PROD |
| `DATABASE_USER` / `DATABASE_PASSWORD` | App user (P1) | App user (P1) | App user (P1) |
| `KEYSTORE_SECRET` | Random strong password; protects the truststore the init container builds on the `/cert` PVC | same | same |
| `CLAMAV_HOST` | clamd host, or blank with `CLAMAV_ENABLED=false` (P15) | clamd host | clamd host |
| `S3_ENDPOINT` / `S3_BUCKET` | dev bucket | new TEST bucket (P14) | **new PROD bucket** (Q7; legacy attachments copied in, P14) |
| `S3_ACCESS_KEY_ID` / `S3_SECRET_ACCESS_KEY` | dev bucket's keys | TEST keys (P14) | PROD keys (P14) |

Other secrets: `SYSDIG_API_TOKEN` (prod environment, `release.yml` monitoring), `E2E_IDIR_USER`,
`E2E_IDIR_PASSWORD`, `E2E_IDIR_TOTP_SECRET` (repository level, `reusable-tests.yml`; without them only the public e2e
project runs), `sonar_token_backend` / `sonar_token_frontend` (`analysis.yml`).

### 2.2 Variables (per environment)

| Variable | Default when unset (workflow) | dev | test | prod |
|---|---|---|---|---|
| `OC_SERVER` | – | Silver API (repository level) | – | – |
| `KEYCLOAK_ISSUER_URI` | – (required) | `https://dev.loginproxy.gov.bc.ca/auth/realms/standard` | `https://test.loginproxy.gov.bc.ca/auth/realms/standard` | `https://loginproxy.gov.bc.ca/auth/realms/standard` |
| `KEYCLOAK_CLIENT_ID` | – (required; also the SPA's client id) | CSS client id (P9) | same | same |
| `CLAMAV_ENABLED` | `true` | `true` | `true` | `true` |
| `CLAMAV_PORT` | `3310` | – | – | – |
| `CLAMAV_FAIL_OPEN` | `false` | `true` (previews may not reach clamd) | `false` | `false` |
| `EMAIL_SEND_ENABLED` | **`true` for prod, else `false`** | **`false`** (previews share TEST data and would mail real districts) | `true` only with a TEST from-address and recipients that are safe; otherwise `false` | `true` |
| `RESULTS_MAIL_FROM` | blank (nothing sent) | blank | a TEST sender | `NRSApplications@gov.bc.ca` (legacy `batch.email.from`) or the sender the business chooses |
| `RESULTS_APP_URL` | blank (relative links in e-mails) | blank | `https://nr-results-new-test.apps.silver.devops.gov.bc.ca` | `https://<vanity host>` (P20) |
| `OPENING_SUMMARY_REPORT_URL` | blank (screen says not configured) | – | TEST JCRS opening summary report URL (legacy `results.opening.summary.report.url`) | PROD JCRS URL |
| `RESULTS_BATCH_ENABLED` | **`true` for prod, else `false`** | **`false`** | `false` until the batch is tested, then `true` only if TEST mail is safe | **`false` at go-live**; `true` at step T+1 (§4) after the R84 ruling |
| `RESULTS_BATCH_CRON` | `0 0 8 * * *` | – | – | – (08:00 Pacific, as legacy) |
| `RESULTS_BATCH_ZONE` | `America/Vancouver` | – | – | – |
| `RESULTS_BATCH_OVERDUE_DAY_OF_WEEK` | `1` (Sunday) | – | – | `1` (legacy value) |
| `VITE_API_BASE_URL` | `/api` | – | – | – |
| `VITE_SUPPORT_EMAIL` | blank (link hidden) | – | support mailbox | support mailbox |
| `VITE_ACCESS_REQUEST_EMAIL` | blank (neutral text) | – | access-request mailbox | access-request mailbox |
| `VITE_JCRS_REPORTS_URL` | blank | – | TEST JCRS base (`…&folderUri=/JCRS/RESULTS/Reports` is appended) | PROD JCRS (Q16) |
| `VITE_FSPTS_URL` | blank (FSP ids as text) | – | FSPTS TEST URL | FSPTS PROD URL |
| `VITE_BASEMAP_URL` | blank (public BC Gov web-mercator tile cache) | – | – | – (unless the licence check P19 says otherwise) |
| `VITE_MAPVIEW_URL` | blank (Map View link hidden) | – | – | `https://arcmaps.gov.bc.ca/ess/hm/mapview/?runWorkflow=Startup&layerTheme=1` (legacy PROD) |
| `ROUTE_HOST` (repository) | unset (cert-keeper does nothing) | – | – | vanity host (P20) |

Fixed in the templates, not in GitHub: `TZ=America/Vancouver` on the backend (date rules use the app clock;
Q16 asks to confirm Pacific in every environment, which the template already does), `SMTP_HOST`/`SMTP_PORT`
(application defaults `apps.smtp.gov.bc.ca:25`), Oracle port 1543, replicas (dev 1/1, TEST 2/2, PROD 3/3).

---

## 3. Parity gate

Go-live needs all four, run on TEST against production-like data. How to run them:
[parity-testing.md](parity-testing.md).

1. **SQL check clean**: every SQL statement of the app parses and binds against the TEST `THE` schema (no missing
   table, column, grant or sequence).
2. **Read parity**: the new read endpoints match legacy's reads on the same data, with only the differences the
   register expects (for example R21 ordering, R83 maps, the fixed defects marked ✅).
3. **Write-parity scenarios clean**: each scenario's rows and audit rows match the legacy procedure's on the same
   input, in transactions that are always rolled back.
4. **E2E smoke green on TEST**: the Playwright public and signed-in projects pass on the TEST deployment.

Plus, outside the automated gate: P1–P8 done; a validation-only and a real XML upload accepted on TEST (proves P3,
P5, P14, P15, P16); one e-mail received from TEST.

---

## 4. Cutover sequence

Times are relative to go-live (T). The go/no-go owner is the business lead with the project lead.

| When | Step | Who |
|---|---|---|
| T-4 weeks | **Business sign-off** on every ruling in [business-decisions.md](business-decisions.md) "Business" (at least R1, R2, R3, R25, R57, R78, R84, Q17), or an explicit "go with the current implementation". Any change ships in a release before T-1 week. | Business |
| T-4 weeks | Prerequisites §1 closed; §2 values set in the `test` and `prod` environments (with `RESULTS_BATCH_ENABLED=false` in prod). Bulk copy of legacy's attachment objects into the new TEST and PROD buckets, keys unchanged (P14). | Team, DBAs, platform, bucket owner |
| T-3 weeks | **Communications** to districts, regions, HQ and licensees: the new URL, the go-live date and the freeze window; IDIR MFA enrolment; BCeID Business sign-in; that XML submissions move **from ESF to the new XML upload screen** (`/submission/xml`, same XML schema, validation-only now works: T1), that a client the submitter does not hold is now refused (S1), and that the submitter's e-mail is the file's `esf:emailAddress`, else their sign-in e-mail. Tell software vendors that produce RESULTS XML. | Business, communications |
| T-2 weeks | Parity gate (§3) green on TEST; go/no-go 1. | Team, business |
| T-1 week | FAM grants loaded in PROD (P11). Cut the release candidate. | FAM admins, team |
| T-2 days | **Release deploy to PROD** (GitHub release → `release.yml`, 3+3 pods) with `RESULTS_BATCH_ENABLED=false`. The app is reachable only on its default host; nothing announces it. Team smoke test with read-only checks (see T+0). Users with FAM grants could already sign in, so the URL is not shared until T. | Team |
| T-1 day | **Freeze** announced: legacy writes and ESF submissions stop at the freeze time. | Business |
| T-12 h | **ESF switch-off, step 1**: the ESF team stops accepting RESULTS submissions (no new `FileMessage` enqueued on `RESULTS_Q`). Record the last ESF submission id they issued. | ESF team |
| T-12 h → T-2 h | **Drain the queues**: let `RESULTS_AGENT` empty `RESULTS_Q`, then let `RESULTS_RENDERING_AG` and `RESULTS_SEA_AGENT` empty `RESULTS_RENDERING_Q` and `RESULTS_SEA_Q` ([legacy/esf-submissions.md](legacy/esf-submissions.md) §1). Legacy retries recoverable failures without limit, so a message that keeps failing never leaves the queue: list each stuck submission (id, submitter), tell the submitter it was not processed and must be re-sent through the new upload, then remove it. Map-image rows still `P` (pending render) when the render agent stops stay pending; the live maps do not use them. | ESF team, legacy support |
| T-2 h | **ESF switch-off, step 2**: stop the `nr-resultsvc` agents (Results, Render, SEA) and disable their AQ subscribers. Confirm `SELECT MAX(RESULTS_SUBMISSION_ID) FROM THE.RESULTS_ELECTRONIC_SUBMISSION` is ≤ the last ESF id. The new app allocates `max(that, next-id.json, results.xml.submission-id.floor) + 1`, so ids continue above ESF's; if ESF ids that never posted an opening are higher than the table's max, set the floor (gap G3). | ESF team, team |
| T-1 h | **Legacy off**: stop the `nr-results` application (this also stops its daily batch, `BatchMain`/`RESULTS_601_BATCH_SCRIPT`). Legacy has no read-only mode; it is off, not read-only. Keep the deployment intact for rollback. Switch the legacy URL to the redirect (P21). | Legacy hosting |
| T-1 h | **Final attachment copy**: copy the objects legacy wrote since the bulk copy from legacy's bucket into the new PROD bucket (keys unchanged, existing keys skipped), and check the count of attachment GUIDs in `THE` against the objects in the new bucket. | Team, bucket owner |
| T | **Vanity route live**: `ROUTE_HOST` set, `cert-keeper.yml` run, DNS resolves to Silver, certificate valid. Re-run the PROD deploy if `RESULTS_APP_URL` changed. | Team |
| T+0 | **Smoke tests on PROD** (one IDIR user per role and one BCeID licensee): sign-in and sign-out; SIL56 opening search (licensee sees only own client, S3); open an opening and each tab; download an **existing legacy attachment** (proves the bucket and P6); a live map (335) on an old and a new opening; code lists; inbox search; RESULTS610 event tracking; Reports page links; a **validation-only XML upload** of a known file (proves ShedLock P3, ClamAV P15, object storage P14 and the outcome e-mail P16; validation-only writes nothing to `THE`); logs show clamd PONG and no `ORA-` errors. No test writes to real PROD openings. | Team |
| T+0 | **Go/no-go 2**: announce go-live (URL, XML upload location, support contact). | Business |
| T+1 day | **Enable the batch** if R84 is ruled "send": set `RESULTS_BATCH_ENABLED=true` in prod and re-run the PROD deploy. The first run is the next 08:00 Pacific; the overdue digest runs on Sundays. There is no duplicate risk with legacy's last run: the submitted-amendment notice only takes events not yet marked `EMAIL_SENT_IND='Y'` ([batch.md](batch.md)). | Team, business |

---

## 5. Hypercare

Two weeks after go-live, or until the exit criteria hold.

- Daily: backend logs for `ORA-` errors, `record.modified2` spikes (stale-save fixes R7 now surface messages legacy
  swallowed), ClamAV `UNAVAILABLE` verdicts, mail "address not found" (Q13), XML submissions in `REJ` after
  retries (infrastructure errors) and anything left in `PRO`.
- Weekly: the batch ran once per day (one pod, ShedLock) and districts received the notices.
- Triage owner and support mailbox (`VITE_SUPPORT_EMAIL`) staffed by the team; DBAs on call for grants.
- Exit: no severity-1 defects open for five business days, XML upload volume back to the pre-cutover ESF rate,
  rollback window formally closed by the business.
- After exit: decommission legacy `nr-results` and `nr-resultsvc`, the AQ queues and subscribers, and the legacy
  batch; revoke the legacy DB proxy users; remove the legacy URL redirect when traffic stops.

---

## 6. Rollback

### 6.1 What can be rolled back

Rollback = switch legacy `nr-results` and the ESF path back on, and scale this app to zero (or remove its FAM grants).
It is possible because the new app writes the **same `THE` tables with the same columns, sequences and audit
rows** (D2, D10, D11), and keeps legacy's object-key convention for attachments (flat uppercase GUIDs, D6). The
audit triggers stay silent while this app runs (it never sets the `RESULTS_GLOBALS` gate); legacy sets the gate
itself, so its triggers resume.

Data the new app writes that legacy does not know about, or writes differently, and what a rollback means for each:

| Data | Effect after rollback |
|---|---|
| **XML submission records** in object storage (`xml-submissions/index.json`, `next-id.json`, `<id>/original.xml`, `submission.json`, `outcome.json`) | Not in ESF's tables: legacy and ESF have no history or status for submissions made during the new app's life. The business rows they posted are in `THE` with their `RESULTS_SUBMISSION_ID` and a `RESULTS_ELECTRONIC_SUBMISSION` row, as ESF wrote them. Keep the bucket objects for audit. |
| **Submission ids** | ESF resumes from its own counter, which may be below ids the new app used: an ESF submission could then hit an existing `RESULTS_ELECTRONIC_SUBMISSION` key. Before switching ESF back on, have the ESF team move its counter above `MAX(RESULTS_SUBMISSION_ID)`. |
| **No map images for new data** | The new app never creates `OPENING_MAP_IMAGE`, `FOREST_COVER_MAP_IMAGE` or `ACTIVITY_TU_MAP_IMAGE` rows (live maps, Q12). Legacy 335/336/337/342 show "Map image could not be found." for openings submitted or changed through the new app, the map indicators on 301/315/316/317 stay blank, and the JCRS opening report's "Include Map Image" has nothing to include. The render agent does not back-fill them. |
| **Attachments** (401, 108, 505) | Same key convention, but **in the new bucket** (Q7): attachments uploaded through the new app are not in legacy's bucket until copied back (6.4 step 4). The new app sets the real `Content-Type` and `Content-Disposition`; legacy reads them as before. Replacement files get a new key and the old object is deleted after commit (R37). |
| **Rows deleted by fixed cascades** | Opening deletes also removed attachments and s.108 applications and their objects (R4/R32). Not reversible, but legacy never needs them. |
| **Stale-save rollbacks and server-side checks** (R7, S9–S18) | Nothing to undo: they only refused writes legacy would have done. |
| **`EMAIL_SENT_IND`** | The new batch marks only notified events (R84). Legacy's batch reads the flag the same way. |
| **Audit rows** | Same tables and column rules; events reused within the same second, as production legacy (D11). |
| **Amalgamation approvals** | If `results.amalgamation.delete-children-on-approve` was turned on (R3), child openings were deleted, which legacy never did. Not reversible. |

### 6.2 What cannot be rolled back

Everything users entered in the new app stays (there is no point-in-time restore of `THE`: the schema is shared with
other applications). E-mails sent cannot be recalled. FAM grants and the vanity route can stay in place.

### 6.3 Decision criteria

Roll back only for a defect that **corrupts data or stops a core business process with no workaround**, when a fix
cannot be released within one business day:

- writes that store wrong values (failed write-parity in production, wrong audit rows), or a security failure
  (users seeing or changing openings they should not);
- XML uploads failing for every user for more than one business day with no fix in sight (ESF can be resumed alone,
  see 6.4);
- sign-in failing for a whole identity provider (IDIR or BCeID) beyond CSS's normal recovery.

Not rollback reasons: a single screen defect with a workaround, message wording, performance that is slower but
working, or e-mail gaps already accepted (Q13). Fix forward through a release.

Decision owner: business lead with the project lead, the DBAs consulted. Window: the hypercare period.

### 6.4 Rollback steps

1. Announce a freeze; set `RESULTS_BATCH_ENABLED=false` and `EMAIL_SEND_ENABLED=false` in prod and re-run the
   deploy, then scale the backend to zero (or remove the users' FAM grants).
2. Wait for XML submissions in `SUB`/`PRO` to finish, or list them for the submitters to re-send through ESF.
3. ESF team moves its id counter above `MAX(RESULTS_SUBMISSION_ID)` (6.1), re-enables the AQ subscribers and starts
   the `nr-resultsvc` agents, then resumes accepting RESULTS submissions.
4. Copy the attachment objects created during the new app's life from the new bucket back into legacy's (keys unchanged,
   existing keys skipped; leave `xml-submissions/` behind). Start legacy `nr-results`; remove the legacy URL redirect.
5. Communicate the rollback; record the defect and the data written during the new app's life (the submissions in
   `xml-submissions/index.json`, openings without map images).

---

## 7. Repository gaps found while writing this

Checked: `application.properties` and every `@Value` against `backend/openshift.deploy.yml` and
`reusable-deploy.yml`; `VITE_*` in `frontend/openshift.deploy.yml`, `docker-entrypoint.sh` and
`reusable-deploy.yml`. These need a code or workflow change by the team (this document changes none).

| # | Gap | Impact | Suggested fix |
|---|---|---|---|
| G1 | `reusable-deploy.yml` defaults `RESULTS_BATCH_ENABLED` and `EMAIL_SEND_ENABLED` to `'true'` when the variable is unset, in every environment including dev PR previews. | A preview or PROD deployed before the variables exist sends real district e-mails (from previews: once per day, ShedLock lets one pod run it). | **Fixed**: both now default to `'true'` only for target `prod`; PR previews and TEST send nothing unless the variable is set. |
| G2 | `frontend/openshift.route.yml` and `frontend/openshift.deploy.yml` say PROD gets no default Route and only `frontend/openshift.vanity-route.yml`, gated in `reusable-deploy.yml`. That file does not exist, and the "Default Route" step runs in every environment (no `if:`). | PROD also has `nr-results-new-prod.apps.silver.devops.gov.bc.ca`. Harmless if registered in CSS (P9), but the comments mislead. | **Fixed** (comments): the Route template is applied in every environment; cert-keeper adds PROD's vanity host. |
| G3 | `results.xml.submission-id.floor` (ESF cut-over floor) has no env var in the templates. | Cannot be set per environment without a code change. | **Fixed**: `RESULTS_XML_SUBMISSION_ID_FLOOR` is wired (template, workflow, `application.properties`). |
| G4 | Not wired to the template (application defaults only): `RESULTS_AUDIT_NLS_DATE_FORMAT` (P8), `SMTP_HOST`/`SMTP_PORT`, `S3_REGION`, `DATABASE_PORT`, `CLAMAV_CONNECT_TIMEOUT`/`CLAMAV_READ_TIMEOUT`, and the `results.xml.*` settings (role lists Q16, help URL, BCGS table Q15, retries) and `results.amalgamation.delete-children-on-approve` (R3). | Changing any of them (e.g. after the P8 or R3 ruling) needs a code change and release. | **Partly fixed**: `RESULTS_AUDIT_NLS_DATE_FORMAT` and `RESULTS_AMALGAMATION_DELETE_CHILDREN` (R3) are now wired; the others keep application defaults until a ruling needs them. |
| G5 | `CLAMAV_HOST` is `required: true` in the backend template even when `CLAMAV_ENABLED=false`. | Every environment must have the secret, or `oc process` fails. | **Fixed**: `CLAMAV_HOST` is optional (blank allowed when scanning is off). |
| G6 | [reference/object-storage.md](reference/object-storage.md) says submission files go under `submissions/<id>/`; the code and [xml-submission.md](xml-submission.md) use `xml-submissions/<id>/`. | Documentation only. | **Fixed**: object-storage.md now says `xml-submissions/<id>/`. |
| G7 | `VITE_APP_NAME` and `VITE_BASE_PATH` are not passed by the workflow; the template and entrypoint defaults apply. | None (defaults are right). | – |
| G8 | [batch.md](batch.md) and [xml-submission.md](xml-submission.md) still say the ShedLock table is missing (Q14). | Correct until P3 is done. | Update after the DDL lands. |
