# Open decisions before cutover

Every ruling still open in the [migration plan](migration-plan.md) decision register (R*, S*, T*, U*, M*) and its
open questions (Q*), de-duplicated and grouped by who decides. Each entry says what the question is, what the app does
today, the recommendation, and what changes if the decision goes the other way. "Code change" means a change and a
release; "config" means a deploy variable or property ([cutover.md](cutover.md) §2, §7).

The bar for the rewrite is behavioural parity with legacy, so where nothing is decided the app keeps legacy's
behaviour, except where the register already fixed a defect (✅ in the register).

Sign-off on the business section is step T-4 weeks of the [cutover sequence](cutover.md#4-cutover-sequence).

Contents: [Decided](#decided) · [Business](#business) · [Security](#security) ·
[Team, DBAs and platform](#team-dbas-and-platform)

---

## Decided

Already decided by the product owner; listed so they are not reopened.

| Decision | Ruling | Source |
|---|---|---|
| Map screens (335/336/337/342) | **Live web maps** of the stored geometry over a BC Gov basemap; no rendered images, no render queue. Only the basemap licence is still to confirm (T10). | Q12, [maps.md](maps.md) |
| XML submission records | **Object storage only** (`xml-submissions/` in the bucket); no new tables. Business rows still carry `RESULTS_SUBMISSION_ID` and `RESULTS_ELECTRONIC_SUBMISSION` is still written. | D6, [xml-submission.md](xml-submission.md) "Storage layout" |
| RESULTS326 authorization | **Browser-level token** (per session, sessionStorage); the save must carry `authorized: true`. Accepted 2026-11-30. | S16 |
| Roles | **FAM roles mirror WebADE 1:1**, same names; licensee grants scoped `_FOREST_CLIENT-nnnnnnnn`; screen and button access from the ported `ACTION_LNK` matrix. | D4 |
| Identity | **IDIR - MFA and BCeID Business** through the BC Gov SSO standard realm. | D3 |
| Cutover | **Hard cutover**: legacy switched off at go-live, no concurrent legacy writers. | D8 |
| Audit | **Java writes all audit rows** (`RESULTS_AUDIT_EVENT`, `RESULTS_AUDIT_DETAIL`); the triggers stay silent. Event reuse within the same second, as production. | D10, D11 |
| Direct table access | No legacy PL/SQL packages; the app reads and writes `THE` tables. | D2 |
| E-mail sender | BC Gov SMTP relay, after commit, kill switch `EMAIL_SEND_ENABLED`. | Q11 |

---

## Business

Owner: the RESULTS business lead (Q10). Grouped by area.

### B1. XML submissions ignore the submitted opening category (R1)

**What it is.** In production, the code that reads the opening category from an ESF submission was commented out.
Every opening created by XML submission therefore becomes `FTML`, whatever the file says, and the category rules
(errors 57, 279, 48-56, 181, 58/61) never run for submissions.

**Today.** Kept as production: the category is discarded (`XmlOpeningAccumulator.KEEP_SUBMITTED_CATEGORY = false`;
[xml-submission-opening.md](xml-submission-opening.md) "Kept on purpose").

**Recommendation.** Ask the business, after a query on recent ESF-created openings shows how many are `FTML` that
should not be. Keep until then.

**If decided otherwise.** Code change (flip the constant): the submitted category is stored (upper-cased; FTSBF/FTML
default when blank) and the category rules apply, so some files that are accepted today will be rejected. Openings
already created stay `FTML` unless corrected by hand.

### B2. Activity area-tolerance check is off for 17 activity types (R2, R58)

**What it is.** The check that an activity's treated area is within tolerance of the opening area receives a
category that is always empty, so it never runs for 17 activity types, online or by XML (ESF error 257).

**Today.** Kept: the check stays off for those types, online and in XML (316 passes the real category, as legacy)
([activities.md](activities.md) §5; [xml-submission-activities.md](xml-submission-activities.md)).

**Recommendation.** Ask the business. Keep by default, because fixing it rejects saves and submissions that pass
today.

**If decided otherwise.** Code change in the activities core: the tolerance applies to all types; some online saves
and XML submissions start failing with the tolerance message. Communicate before switching it on.

### B3. Approving an amalgamation never deletes the child openings (R3, R75)

**What it is.** When a district approves an amalgamation, legacy leaves the child (merged) openings in place. The
design intent appears to be that they are deleted.

**Today.** Kept as legacy. The fix is built behind `results.amalgamation.delete-children-on-approve` (default
`false`). When `true`, the children are deleted with the full opening-delete cascade, **including their attachments**
(and the objects). RESULTS210 has no district check on Approve, as legacy (R75).

**Recommendation.** Fix (turn it on) after the business confirms, including whether the children's attachments may
go. Separately, confirm whether Approve should check the approver's district.

**If decided otherwise.** Turning it on is a property change, but the property is not wired to a deploy variable yet
([cutover.md](cutover.md) G4), so it needs a small release. Deletions are not reversible. A district check on Approve
is a code change.

### B4. Adding an activity to a project ignores the project's revision (R25, R81)

**What it is.** In RESULTS525, "Add Activity" never sent the project's revision count, so the project update never
matched, returned "record modified", and the screen ignored it while the activity changes committed.

**Today.** Built as recommended (ruling pending): the revision is sent; if the project changed since it was loaded,
the assignment is rolled back with the "record modified" message ([projects.md](projects.md) "Decisions").

**Recommendation.** Fix (as built), consistent with R7 (stale saves now report "record modified").

**If decided otherwise.** Code change: restore legacy's silent behaviour (activity moved, project update lost). Also
kept as legacy and open to the same ruling: Add Activity writes no audit, does not re-derive project status, and
silently moves activities from other projects.

### B5. A project-linked activity save leaves the project audit event current (R57)

**What it is.** Saving an activity that belongs to a project starts a project "UPD" audit event that stays current
for the rest of the save. Later milestone and planting changes in the same save are not audited, and cut-block
details are filed under the project's event instead of the opening's.

**Today.** Kept as legacy ([activities.md](activities.md) §7).

**Recommendation.** Ask the business whether the opening event should be restored after the project update (likely
yes, for a complete audit trail).

**If decided otherwise.** Code change in `AtuProjects`: the rest of the save is audited under the opening's event.
Audit history from before the change stays as it is.

### B6. XML: planting stock silently dropped for some new planting activities (R78)

**What it is.** A new planting activity submitted with geometry but no objectives, funding source or project is
re-classified as "spatial only" after insert, so its planting stock (species, numbers) is not written. The submitter
is not told.

**Today.** Kept as legacy (`RESULTS_PROCESS_XML` C.6b).

**Recommendation.** Ask the business. Fixing it looks safe (data that was lost is now kept) but changes what is
stored for those submissions.

**If decided otherwise.** Code change in the XML activity area: planting stock is written for those activities.
Earlier submissions are not back-filled.

### B7. Overdue-inbox digests from the daily batch (R84)

**What it is.** The legacy nightly job was meant to e-mail districts a weekly digest of overdue inbox items
(amalgamations, amendments, s.108 applications, standards proposals over 60 days). Because of a date-conversion bug,
the overdue test depended on the database session's date format and probably never matched, so districts may never
have received a digest. It also counted approved amalgamations as overdue, and marked every recent submission as
e-mailed before sending anything.

**Today.** Fixed: the overdue test works (more than 60 days; s.108 at 60 or more), only pending amalgamations count,
and an event is marked e-mailed only after the relay accepted its notice ([batch.md](batch.md)). The daily
submitted-amendment notice is unchanged. The whole job is behind `RESULTS_BATCH_ENABLED`.

**Recommendation.** First check whether production ever sent overdue digests (the legacy connection's
`NLS_DATE_FORMAT`, T3). If it did not, the business confirms that districts want the weekly digest; districts are
told before it starts. PROD goes live with the batch off and enables it the next day ([cutover.md](cutover.md) §4).

**If decided otherwise.** Config: leave `RESULTS_BATCH_ENABLED=false`, which also stops the daily submitted-amendment
notice that legacy did send. Sending only the daily notice without the digest is a code change: there is no
configuration for it, because `RESULTS_BATCH_OVERDUE_DAY_OF_WEEK` only accepts 1–7 (other values stop the app).

### B8. Project-only roles and project comments (Q17)

**What it is.** Users who hold only `RESULTS_PROJECT_UPDATE` or `RESULTS_PROJECT_VIEW` have no grants for Activity
Search (RESULTS105) or comments (131/132) in the legacy matrix. So only System Admin can add an activity to a project,
and project users cannot open project comments.

**Today.** Kept as the legacy matrix. Project comments have no write fence; RESULTS525 save/remove of an activity
does not check `USER_CAN_UPDATE_OPENING`.

**Recommendation.** Ask the business: (a) should project roles get the 105/131/132 grants; (b) should project
comments and 525 activity changes check the opening write rule like other opening writes (S10)?

**If decided otherwise.** (a) is data: add rows to `security/webade-action-grants.csv` (release). (b) is a code change;
project users could then be refused changes they can make today.

### B9. Orphaned comments when standards units or projects are removed (R47)

**What it is.** Removing a standards unit (311) or a project deletes the comment links before the comments, leaving
comment rows nobody can reach.

**Today.** Kept as legacy.

**Recommendation.** Fix (delete the comments with their links). Ask the business; there is no visible change for users.

**If decided otherwise.** Code change; existing orphans are not cleaned up unless the DBAs run a one-off script.

### B10. Smaller screen behaviours to rule on

| Id | Question | Today | Recommendation | If decided otherwise |
|---|---|---|---|---|
| R52 | 312 amendment rationale has no length check: over 2000 characters fails with a database error | Kept | Add the legacy "may not exceed" message | Code change (message only) |
| R34 | 305 Delete tenure trusts the prime-licence indicator sent by the screen | Kept | Read it from the database instead | Code change; a crafted request can no longer misstate it |
| R35 | 305 "badMark" message shows unrelated text ("The activity specified is not unique to the opening.") | Kept | Correct the text (like M2) | Message text change |
| R67 | Forest cover edit (328) has no "Add Veteran" layer: veteran layers come only from loaded data | Kept | Ask whether users need it | Code change (new UI action) |
| R26 | Tombstone "Opening is mandatory." fired whenever opening part 2 was blank, even with an Opening Id | Fixed (proposed): not applied (`TombstoneService.LEGACY_OPENING_REQUIRED = false`), so Opening Id alone works | Confirm the fix | Code change to restore the message |
| R29, R30 | Deleting an opening fails with a database error when other records still refer to its cut blocks or amalgamation | Kept (fails as legacy) | Confirm; the error is rare and the cascade would otherwise delete other applications' data | Code change to refuse with a clear message instead |
| S2 | XML licensee check (`CHECK_LICENSEE`) looks only at the last tenure row | Kept | Keep unless the business wants all tenures checked | Code change; more files may be refused |
| S5 | s.108 Save/Submit use the RESULTS325 permission, so Update-role users see them disabled | Kept | Keep; confirm it matches how districts work | Grant data change (CSV) |
| S8 | RESULTS501 Add New: legacy let View/Reporting users press it (form posted the base action); the matrix grants it only to Update and above | Changed: follows the matrix (hidden for View/Reporting) | Confirm | Grant data change (CSV) |
| R5, R15 | Rules that never fire in legacy (some `edit_standard` rules; validators on 317, 321 edit, 521, 531 duplicate check) | Kept off: turning them on changes what users can save | Informational: the business may ask to turn individual rules on later | Code change per rule |

### B11. Fixes that change what users see: confirm

Already built as fixes of legacy defects. Each changes an observable behaviour, so the business confirms them as a
group. Reverting any one is a code change.

| Id | Change |
|---|---|
| R7 (R49, R55, R66, R68, R71) | Stale saves now stop with "record modified" instead of silently committing nothing or part of the change. R71 adds a revision check on the milestone FG→APP update (confirm). |
| R37 | 401 replacement file: the 4 MB and empty-file checks now apply. |
| R56 | 317 Remove stamps the acting user on milestone, cut block and CBOA updates (legacy carried the previous user). |
| R61 | 317 project-status warning: plant stock is now saved and the warning shown with "Save successful." |
| R62 | 317 CBST: blank grid rows no longer count, so PL/DS saves without stock succeed. |
| S15 | 320 Delete Forest Cover now also checks the opening's revision (stale page refused). |
| S16 | Three new message texts on 325/326: note required, note too long, authorization required. |
| U1 | Uploads are capped at 100 MB (legacy container allowed 250 MB; 401 had 4 MB). |
| T6 | Inbox Accept and Pre-Approve, and the 302/505 confirm popups, now work as designed (legacy: dead or script errors). Confirm the intended behaviour. |
| M1, M2, M3 | New text for 18 missing message keys; corrected labels and arguments; s.108 e-mails show the opening id. Review the new texts in `messages/results.properties`. |
| S1 | XML: a client the submitter does not hold is refused at upload (legacy silently used the user's first client). Part of the communications. |

---

## Security

Owner: the information security contact for RESULTS, with the business lead.

### SEC1. Server-side enforcement of rules legacy applied only in the screens (S9–S18)

**What it is.** Legacy enforced many rules only by disabling buttons; the server actions did not re-check them, so a
crafted request could bypass them. The new API checks them on the server.

**Today.** Enforced (all ✅ in the register): role, district and status locks on 301 Delete/Retire/Save, 305, 401
(S9); the opening write rule `USER_CAN_UPDATE_OPENING` on every opening write including comments and Delete (S10) and
on 310/311/312 writes with the key-changed test (S13); System Admin with Approval limited to own district for
Delete/Retire (S11, kept); 311/312 child writes status checks (S12); 315/317/530/531 locks (S14); 320 Delete only for
System Admin plus the s.108 and status checks (S15); 325/326 role, status and ownership (S16); inbox, 205, 210 and 108
checks (S17); XML upload, 341, 345, 505, 525, 515, 510, 615 checks (S18).

**Recommendation.** Confirm as built. Points that need an explicit yes: S10 for comments (a licensee could comment on
an opening they can only view; now refused; switch `CommentService.ENFORCE_UPDATE_FENCE`); S9 message
`results.error.forbidden` on 305/401 status locks; S11; S17 standards approve/reject from the inbox applying 205's
role/district rule; S18 XML role lists (also T7).

**If decided otherwise.** Code change per rule. Loosening a check restores a legacy bypass.

### SEC2. Production action matrix (S7, Q5)

**What it is.** Screen and button access comes from legacy's `ACTION_LNK` grant matrix, ported to
`security/webade-action-grants.csv` from a repository DML extract, which may differ from production.

**Today.** The CSV from the extract.

**Recommendation.** DBAs export production `THE.ACTION_LNK` / `ACTION` for RESULTS; the team diffs and updates the
CSV before cutover ([cutover.md](cutover.md) P7).

**If decided otherwise.** Skipping it risks users gaining or losing buttons compared with legacy.

### SEC3. Unscoped FAM grants and organisation matching (xml-submission.md "Open questions")

**What it is.** Legacy had roles "not secured by organisation", which matched any organisation. In FAM, a grant
without a scope could be treated the same way.

**Today.** An unscoped grant is **not** treated as a role for a specific organisation (it would bypass
`USER_CAN_UPDATE_OPENING`); it still counts for the XML pre-parse role check, admin, and the "any org unit" checks.

**Recommendation.** Keep (safer).

**If decided otherwise.** Code change in `XmlSecurity`; unscoped users could write to any organisation's openings by
XML.

### SEC4. Ministry org unit and BCTS-as-client through FAM scopes (Q2)

**What it is.** Legacy knew a ministry user's org unit from WebADE. The app assumes FAM `_DISTRICT-<code>` scopes
(regions `_REGION-<code>`), HQ unscoped, and an IDIR user who also holds a client scope behaves as BCTS-as-client.

**Decided.** Confirmed by the FAM administrators: users are scoped this way. Grants are loaded on this model
([cutover.md](cutover.md) P11).

---

## Team, DBAs and platform

| # | Item (register) | Explanation | Today | Recommendation | If not done or decided otherwise |
|---|---|---|---|---|---|
| T1 | DB user and grants (Q4) | Direct table access needs its own user with table, sequence and view grants and enough sessions | SQL assumes `THE.` prefixes and the grants in [cutover.md](cutover.md) P1/P2/P4 | DBAs create it per environment | Nothing works |
| T2 | ShedLock table (Q14) | Cluster lock for XML submission ids, the retry sweep and the daily batch | Code expects `THE.RESULTS_SHEDLOCK` | DDL in nr-mof-db ([cutover.md](cutover.md) P3) | Every XML upload fails; batch never runs |
| T3 | Production NLS date format (Q4, R84) | Legacy's session date format decided the text of one audit value (`ATU_START_DATE`) and whether legacy's overdue digest ever fired | Audit assumes `dd-MMM-yy` | DBAs confirm from existing audit rows and the legacy batch connection | Audit text for that column differs from history; property not wired to a deploy variable (G4) |
| T4 | BCGS grid (Q15) | XML mapsheet lookup reads `WHSE_BASEMAPPING.BCGS_20K_GRID` | Default table name, SRID assumed | DBAs/Spatial grant and confirm SRID | New openings with geometry fail by XML |
| T5 | S3 version of legacy packages in PROD (plsql-catalog "S3 drift") | The app reads attachments and map objects only from object storage | GUID columns, flat keys | Confirm `V202610091457.*` and the BLOB migration ran in PROD ([cutover.md](cutover.md) P6) | Old attachments unreadable |
| T6 | ClamAV (Q6, confirmed: as nr-fsp-new) | Virus scan of every upload | Fail-closed by default | Platform: host, tools-namespace NetworkPolicy, `StreamMaxLength` ≥ 100 MB | Uploads refused ("scanner unavailable") or large files rejected by clamd |
| T7 | ESF preferences (Q16, S18) | WebADE preferences for the ESF agent: submitter/declarer/admin role lists, schema versions, help URL | Submitter = Update and above, declarer = Declaration and above, admin = System Admin; schema version 5; help links off | Team confirms from legacy WebADE preferences | Property change (not wired to deploy variables, G4) |
| T8 | ESF texts (Q9) | ESF-side XSD error texts and the submitter e-mail template lived in ESF | New texts (`results.xml.agent.*`, `xmlSubmissionOutcomeEmail`) | ESF team supplies the originals if wording parity matters | Users see new wording |
| T9 | Spatial repair (Q8) | ESF repaired submitted geometry with `MOF_SPATIAL_VALIDATION`, which is in no repository | Oracle `SDO_UTIL.RECTIFY_GEOMETRY` + validation at 0.0005 m | Spatial team supplies the algorithm and tolerance, or accepts Oracle's | Some geometries legacy repaired may be rejected, or vice versa |
| T10 | Basemap licence (Q12) | Live maps draw over the DataBC web-mercator tiles | Public BC Gov tile cache (`VITE_BASEMAP_URL` blank) | Confirm the licence covers this use | Set `VITE_BASEMAP_URL` to an approved service |
| T11 | User directory for e-mail (Q13) | Decision e-mails go to the submitter, but the app only knows the signed-in user's address | Those e-mails log "address not found" and are not sent | Implement `MailUserDirectory` (e.g. CSS IDIR/BCeID lookup API) before go-live, or the business accepts the gap for hypercare | Submitters are not told of approvals/rejections by e-mail |
| T12 | CSS integration (Q3, exists) | Client, identity providers, claim mappers, redirect URIs | Integration in place | Include the PROD vanity and default hosts ([cutover.md](cutover.md) P9) | Sign-in fails on that host |
| T13 | Object storage per environment (Q7) | A new bucket per environment (not legacy's); endpoint, bucket and keys | GitHub environment config, unset in previews | Set with `scripts/setup-environments.sh`; copy legacy attachments into the new bucket, keys unchanged ([cutover.md](cutover.md) P14) | Old attachments unreadable or uploads fail |
| T14 | Time zone and JCRS URL (Q16) | Date rules use the app clock; the Reports page links JCRS | `TZ=America/Vancouver` in the backend template; JCRS URL blank | Set `VITE_JCRS_REPORTS_URL` and `OPENING_SUMMARY_REPORT_URL` per environment | Reports links hidden / "not configured" |
| T15 | ESF submission ids at cutover (xml-submission.md "Submission id") | New ids continue above `MAX(RESULTS_ELECTRONIC_SUBMISSION.RESULTS_SUBMISSION_ID)`; ESF ids that posted nothing are not in that table | Floor property `results.xml.submission-id.floor` = 0, not wired to a deploy variable (G3) | Stop ESF first and compare its last id ([cutover.md](cutover.md) §4 T-2 h) | Possible id reuse of an ESF id that never posted |
| T16 | SMTP relay | Mail goes to `apps.smtp.gov.bc.ca:25` without auth | Defaults in `application.properties` | Platform confirms the namespace's egress is allow-listed | No e-mail at all |
