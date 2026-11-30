# RESULTS modernization plan

Modernizes the legacy RESULTS web app (`nr-results`, Struts/WebADE) and its ESF submission
service (`nr-resultsvc`) into a stateless Spring Boot API and a React SPA, following the
patterns of `nr-fsp-new` (FSPTS). The bar is **behavioural parity**: the new app must apply the
same rules, produce the same data, and show the same messages as legacy, except where a
decision below says otherwise.

## Source material

| Doc | What it holds |
|---|---|
| [legacy/screens.md](legacy/screens.md) | Every legacy screen, popup, field, button, validation and the full WebADE role × action matrix |
| [legacy/business-rules-java.md](legacy/business-rules-java.md) | Rules implemented in Java: validators, ownership, edit locks, calculations, integrations |
| [legacy/plsql-catalog.md](legacy/plsql-catalog.md) | Every PL/SQL routine the apps call, written as a table-level spec; triggers; sequences; audit mechanism |
| [legacy/esf-submissions.md](legacy/esf-submissions.md) | ESF XML submission pipeline: XSD, every validation and error code, XML-to-table mapping |
| [reference/fspts-architecture.md](reference/fspts-architecture.md) | The FSPTS blueprint this repo follows |
| [reference/object-storage.md](reference/object-storage.md) | BC Gov object storage approach (from `nr-fta`) and legacy key conventions |

Where sources disagree, the order of trust is: production DDL in `nr-mof-db` and the Oct-2023 prod
dump (`nr-results/scripts/4.33.0/database-prod`), then `nr-results/database/ddl`, then tech specs.

## Decisions taken

| # | Decision | Notes |
|---|---|---|
| D1 | Spring Boot 3.5 / Java 21 API + React 19 / Vite / Carbon SPA, laid out like `nr-fsp-new` | |
| D2 | **No legacy PL/SQL packages.** Read and write `THE` tables directly with `NamedParameterJdbcTemplate` (no ORM) | Each routine is re-implemented from `plsql-catalog.md`. Triggers still fire, so trigger logic is never duplicated (see that doc's trigger section) |
| D3 | Same session and auth model as FSPTS: Keycloak standard realm, IDIR - MFA + BCeID Business, PKCE, tokens in sessionStorage, 25-min idle timeout, stateless JWT resource server, `azp` check | |
| D4 | **Roles mirror legacy WebADE 1:1** as FAM roles: `RESULTS_SYSTEM_ADMIN`, `_APPROVAL`, `_PREVIEW`, `_DECLARATION`, `_UPDATE`, `_REPORTING`, `_VIEW_ONLY`, `_PROJECT_UPDATE`, `_PROJECT_VIEW`. Licensee grants carry `_FOREST_CLIENT-nnnnnnnn` | Legacy hierarchy reproduced for `hasAuthority`; **screen and button access uses the ported `ACTION_LNK` grant matrix** (`backend/src/main/resources/security/webade-action-grants.csv`), exactly as WebADE did |
| D5 | Uploads (ex-ESF) go through the UI: virus scan → XSD + business validation → preview → persist, as FSPTS does | The new app must validate the XSD itself (ESF used to) |
| D6 | **BC Gov object storage** (S3-compatible) following `nr-fta`'s `S3DocumentStore` | Attachments and map images keep legacy's flat uppercase-GUID keys; submission files go under `submissions/` |
| D7 | Deploy like FSPTS: OpenShift templates; PR → dev preview, merge → TEST, release → PROD. PROD vanity route stays with `cert-keeper.yml` | |
| D8 | **Hard cutover**: legacy is switched off at go-live | No concurrency with legacy writers, but existing data and objects must stay readable |
| D9 | Keep ESLint, Vitest and strict TypeScript, plus Playwright | |
| D10 | **Java writes all audit rows** (`RESULTS_AUDIT_EVENT` and `RESULTS_AUDIT_DETAIL`), re-implementing the 25 audit triggers' column rules; the `RESULTS_GLOBALS` gate is never set, so the triggers stay silent | Spec: `plsql-catalog.md` §2.1 |
| D11 | Audit event reuse matches production's actual **same-second** behaviour, not the intended once-per-day | |
| D12 | Business-rule errors use the legacy message keys and the legacy `ApplicationResources` text verbatim (`messages/legacy.properties`) | Returned as 422 with each violation's key, severity and text |

## Porting conventions (per screen)

1. **Spec first.** Read the screen in `screens.md`, its Java rules in `business-rules-java.md`, and
   the PL/SQL it calls in `plsql-catalog.md`. Note any open item in the decision register below.
2. **DAO**: table-level SQL translated from the proc spec. Same columns, same order of writes,
   same sequences; `revision_count` checked and incremented exactly where the proc did; audit
   columns (`ENTRY_USERID` / `UPDATE_USERID` = `IDIR\USER`, `*_TIMESTAMP` = `SYSDATE`).
3. **Rules**: in a service, one method per legacy rule, each with a unit test named after the
   legacy rule and citing its source (`file:line` or doc section). Failures throw
   `BusinessRuleException` with the legacy message key, so the user sees the same text.
4. **Audit**: write `RESULTS_AUDIT_EVENT` / `RESULTS_AUDIT_DETAIL` per D10/D11.
5. **Security**: `@PreAuthorize("@webade.can('<STRUTSPATH>/<button>')")` with the exact legacy
   action name, then `ResultsAccessGuard.assertCanUpdateOpening` (legacy
   `USER_CAN_UPDATE_OPENING`) on every opening write, then the screen's status locks.
6. **Screen**: Carbon components in the FSPTS style; buttons enabled with `useMe().can(action)`
   plus the opening's edit flags, mirroring legacy `getSaveEnabled`.
7. **Tests**: unit tests for every rule; a MockMvc test for every role gate; an `*IT` parity test
   against the TEST Oracle where a legacy proc and the new DAO can be compared on the same data.

## Port order

Ordered so each step stands on the previous one, and the most-used and riskiest paths come early.

| Phase | Scope | Legacy screens |
|---|---|---|
| 0 ✅ | Scaffold: Spring Boot + React shell, auth/session, role model, WebADE action matrix, opening access rules, CI/CD, object-storage config | – |
| 1 | Shared foundations: code lists (`RESULTS_CODE_LISTS`, `SIL_CODE_LISTS_V002`), audit writer (D10/D11), object-storage service, ClamAV upload pipeline, user context from `ORG_UNIT` | – |
| 2 | Searches and lookups | SIL56, RESULTS105, RESULTS110, SIL21, SIL52, SIL67, SIL35, RESULTS120, RESULTS125, RESULTS501 |
| 3 | Opening core: tombstone, inquiry, add, multi-tenure, comments, attachments, land status | RESULTS301, 302, 305, 130–132, 401, 330 |
| 4 | Stocking standards | RESULTS310–314, 506 |
| 5 | Activities and disturbances | RESULTS315, 316, 317 (all base variants), 530/531 copy regime |
| 6 | Forest cover | RESULTS320, 321, 328, 329 |
| 7 | Milestones and declarations | RESULTS325, 326 |
| 8 | Inbox and approvals | RESULTS201, 202, 205, 206, 210, 108 |
| 9 | Data submission: XML upload (ESF replacement), annual accomplishments, amalgamation | ESF / nr-resultsvc, RESULTS341, 345 |
| 10 | Projects, admin, event tracking, maps, reports | RESULTS520/521/525, 501/505, 510, 515, 530/531, 610/615, 335–342, JCRS links |
| 11 | Batch: overdue amalgamations and submitted-amendment notices (ShedLock) | `NotificationTask`, `RESULTS_601_BATCH_SCRIPT` |
| 12 | Parity testing on TEST against production-like data, then cutover | – |

## Decision register: legacy defects (copy or fix?)

Legacy has behaviour that looks unintended. "Works the same as prior" could mean copying it.
Each item needs a ruling; the recommendation is what I'll build unless told otherwise.

Legend: **Keep** = reproduce exactly; **Fix** = correct it in the new app.

### Data and business rules

| # | Legacy behaviour | Source | Recommendation |
|---|---|---|---|
| R1 | ESF-submitted opening category is ignored (code commented out), so ESF openings default to `FTML` and category rules never fire | `esf-submissions.md` risk 1 | **Ask the business.** Confirm with a query on recent ESF openings first |
| R2 | Activity area-tolerance check receives an always-NULL category, so it's off for 17 activity types (also ESF error 257) | `plsql-catalog.md` risky routines | **Ask the business**: fixing it will reject submissions that pass today |
| R3 | Approving an ESF amalgamation never deletes the child openings | `plsql-catalog.md` | **Fix**, after confirming with the business |
| R4 | `RESULTS_DELETE_OPENING` never deletes attachments or s.108 applications, so the delete fails on a foreign key | `plsql-catalog.md` | **Fix**: delete them (and their objects) in the cascade |
| R5 | Several `RESULTS_STANDARDS.edit_standard` rules can never fire (NULL comparisons) | `plsql-catalog.md` | **Keep** (they've never fired); list them for the business |
| R6 | Milestone APP→FG status change doesn't bump the opening's revision count | `plsql-catalog.md` | **Keep** |
| R7 | Optimistic locking often silently ineffective: a stale save commits as a no-op with no error | `plsql-catalog.md` | **Fix**: return the legacy "record modified" message |
| R8 | Opening numbers: MAX+1 per mapsheet, first gap after 9999, no duplicate guard | `esf-submissions.md` risk 8 | **Keep the numbering, add locking** (`SELECT … FOR UPDATE` on the mapsheet) |
| R9 | Stocking-history snapshot reuse within 24 h; the reused-event update changes nothing | `plsql-catalog.md` | **Keep** |
| R10 | 317: "Total Stems/Ha" rule tied to base `PS` though comments say pruning is `PR`; lot numbers padded before validation; NAR caps skipped when NAR is blank | `business-rules-java.md` ambiguities | **Keep** |
| R11 | 325: comment says declared date must be ≥ today, code enforces ≤ today | `business-rules-java.md` | **Keep** the code's behaviour (≤ today) |
| R12 | 311 vs 312 differ in regen-required conditions and rationale limits (1950 vs 2000) | `business-rules-java.md` | **Keep** |
| R13 | 316 compares dates as strings; objective duplicate check case-sensitive on 317 but not 531 | `business-rules-java.md` | **Keep** results; implement with real date comparison where results are identical |
| R14 | Tombstone minimum-criteria check tests opening part 2 twice and never part 3 | `business-rules-java.md` | **Fix** |
| R15 | Validators that never run (317, 321 edit, 521 wrong field names, 531 duplicate check) | `business-rules-java.md` | **Keep them off** (turning them on changes what users can save); list for the business |
| R16 | Key-changed check compares a field with itself (client number, opening part 1) | `ResultsAction.java:250,254` | **Fix** |
| R17 | Some PL/SQL checks run only for ESF submissions, never online | `screens.md` | **Keep** |

### Security and access

| # | Legacy behaviour | Source | Recommendation |
|---|---|---|---|
| S1 | If the submitted client doesn't match the submitter, ESF silently uses the user's first client (location 00) | `esf-submissions.md` risk 7 | **Fix**: reject with an error |
| S2 | `CHECK_LICENSEE` checks only the last tenure row | `esf-submissions.md` | **Keep**, unless the business says otherwise |
| S3 | Licensees not restricted when searching openings by Opening ID in SIL56 | `screens.md` | **Fix**: apply the tombstone view rules |
| S4 | `Results317FieldManager` keeps the user in a static field (cross-user mix-up risk) | `business-rules-java.md` | **Fix** (stateless by construction) |
| S5 | 108 Save/Submit check the 325 permission, so UP users see the buttons disabled | `business-rules-java.md` | **Keep** (it's the observable behaviour); flag to the business |
| S6 | Authorization by exact button label: "Reject" missing from the matrix, 345 labels differ in case, 525 "Save Update" missing | `business-rules-java.md` | **Keep the matrix as data**; map each new button to the legacy action users could actually perform |
| S7 | `ACTION_LNK` in the repo is a DML extract and may differ from production | `screens.md` | **Verify** against production `THE.ACTION_LNK` before cutover |

### Messages, transactions, integrations

| # | Legacy behaviour | Source | Recommendation |
|---|---|---|---|
| M1 | 18 live message keys are missing from the bundle and show "System Error. Contact Support.<key>" (e.g. `results.error.badFile`) | `business-rules-java.md` | **Fix**: add proper text in `messages/results.properties` |
| M2 | Wrong or inverted labels and arguments in some messages (105, Sil001, Sil003, 311/312 "(Freegrow)", 321 ReEntry year) | `business-rules-java.md` | **Fix** the text |
| M3 | Some s.108 e-mails show a literal placeholder instead of the opening ID | `screens.md` | **Fix** |
| T1 | "Validate only" ESF submissions always fail with error 316 | `esf-submissions.md` risk 2 | **Fix**: the new preview step must work |
| T2 | A `~W` warning in a 201 multi-row save rolls the save back | `business-rules-java.md` | **Keep** |
| T3 | 325 can commit a milestone after its comment save failed | `business-rules-java.md` | **Fix**: one transaction |
| T4 | The batch job never commits; the amalgamation JMS message is sent before commit | `business-rules-java.md` | **Fix**: commit; publish after commit |
| T5 | Failed object upload ignored while the DB row commits; forest-cover delete removes images before the DB delete | `business-rules-java.md` | **Fix**: object first, then row (clean up on failure); DB delete first, then object |
| T6 | Inbox "Accept" never reaches its handler; "Pre-Approve" fails on an undefined variable; 302/505 confirm popups throw script errors | `screens.md` | **Fix** (make them work as designed); confirm the intended behaviour with the business |
| T7 | Popups rely on `showModalDialog`, which modern browsers no longer support | `screens.md` | **Replace** with Carbon modals |

## External dependencies and open questions

| # | Needed from | Item |
|---|---|---|
| Q1 | **Security / bucket owner** | Rotate the object-storage credential hard-coded in `nr-resultsvc` `ObjectStorageHandler.java:129-133` (`doesObjectExistTestMethod`: endpoint, access id, bucket and secret together). In git history since `5406ce3` (2024-05-06); removing the line does not remove it from history |
| Q2 | FAM administrators | Confirm ministry users get their org unit through `_DISTRICT-<code>` scopes (regions: `_REGION-`); HQ users unscoped. Confirm the BCTS-as-client case (an IDIR user also holding a client scope) |
| Q3 | CSS / SSO | A RESULTS integration (client id = `azp`) with IDIR - MFA and BCeID Business, claim mappers on the access token, redirect URIs for localhost, the PR preview hosts, TEST and PROD |
| Q4 | DBAs | DB user and grants for direct table access (SELECT/INSERT/UPDATE/DELETE on the RESULTS tables, sequences, `V_CLIENT_PUBLIC`, `ORG_UNIT`, FTA tables read), session limits, a ShedLock table, the production NLS date format |
| Q5 | DBAs | Production `ACTION_LNK` / `ACTION` for RESULTS (S7) |
| Q6 | Platform | ClamAV host in the tools namespace and its ingress NetworkPolicy; clamd `StreamMaxLength` ≥ the largest upload |
| Q7 | Object storage | Bucket name and endpoint per environment (the one legacy uses), and credentials for TEST/PROD |
| Q8 | Spatial | `MOF_SPATIAL_VALIDATION` (external geometry repair used by ESF) is not in any repo; behaviour and tolerances needed |
| Q9 | ESF team | ESF-side XSD error texts and submitter e-mail templates, which lived inside ESF |
| Q10 | Business | Rulings on the decision register above |
