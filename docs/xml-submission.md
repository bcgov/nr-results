# XML submission (ESF replacement)

Phase 9 infrastructure: upload, storage, orchestration, XSD, GML, security, status, e-mail and UI for RESULTS XML/GML
submissions, which ESF and the `nr-resultsvc` ResultsAgent used to handle. Legacy behaviour:
[legacy/esf-submissions.md](legacy/esf-submissions.md) (cited as §n below). The business areas (opening, standards,
activities) are documented in `xml-submission-<area>.md`.

## Architecture

```
React /submission/xml ── POST /api/v1/results/xml-submissions (multipart: file, validationOnly)
                           │ UploadGuard (empty, 100 MB U1, ClamAV) → XSD (classpath:xsd) → schema name/version
                           │ → pre-parse role check (§12.3) → client resolution (§12.4, S1)
                           │ → id (ShedLock) → object storage: original.xml, submission.json, index row (SUB)
                           ▼
              XmlSubmissionDispatcher (bounded pool, 1 worker by default) ── sweep (ShedLock) every 5 min
                           │ cluster lock results-xml-submission-<id>
                           ▼
              XmlSubmissionProcessor.attempt  (record → PRO)
                 one DB transaction (REQUIRES_NEW) for the file:
                   district → ORG_UNIT_NO (fatal for the file, §3.1)
                   per rst:Opening: XmlOpeningOrchestrator (savepoint, areas in legacy order)
                 commit → outcome.json, record ACC/PTL/REJ, index, e-mail
                 exception → rollback all → SUB + backoff (or REJ after the last attempt)
```

| Class (`backend/.../api/xml/`) | Legacy |
|---|---|
| `XmlSchemaValidator` | ESF XSD validation (§2.6) |
| `XmlDocumentParser`, `XmlSubmissionDocument`, `XmlNs` | SAX extraction (DOM with line numbers) |
| `XmlGmlParser`, `XmlGmlGeometryReader` (implements `pipeline.XmlGeometryReader`), `XmlSpatialFixDao` | `GMLGeometryExtractor`, `ExtentOfExtractor`, `OpeningProcessor.validateAndFixGeometry`, `RESULTS_SPATIAL_UTIL.validate_and_fix_geometry`/`format_error` (§2.5) |
| `XmlFeatureKeys` | `ErrorKeyGenerator` |
| `XmlMessageRenderer`, `XmlErrorReferenceDao`, `XmlHelpUrlProcessor` | `RESULTS_XML_ERRORS` formats, WebADE `messages`, `HelpUrlProcessor` (§3.5, §5, C.1) |
| `XmlStatusAgent` | `ResultsStatusAgent` (§3.4, §3.5) |
| `XmlSecurity`, `XmlSecurityDao`, `XmlGrant` | `ResultsSecurityManager` (§12) + the existing write fence (`OpeningAccessRules.canUpdate` = `USER_CAN_UPDATE_OPENING`) |
| `XmlOpeningOrchestrator` | `OpeningProcessor.processOpening`, `OpeningCOP`, `PROCESS_XML_SUBMISSION` C.2 |
| `XmlSubmissionProcessor` | `ResultsAgent.handleMessage`, `ResultsSubmissionMetadataProcessor`, AQ retry |
| `XmlSubmissionDispatcher` | AQ dequeue / redelivery |
| `XmlSubmissionStore`, `XmlSubmissionIdAllocator`, `XmlLocks`, `XmlShedLockConfiguration` | ESF tables and submission id |
| `XmlSubmissionUploadService`, `XmlSubmissionQueryService`, `controller/v1/XmlSubmissionController` | ESF web front end |
| `XmlSubmissionMailer` + `mail/xmlSubmissionOutcomeEmail.txt` | ESF submitter e-mail (§13) |

The three areas are injected through `ObjectProvider`, so the context starts without them; processing without them
is an infrastructure error (retried, then rejected).

## API

All endpoints: `@PreAuthorize(hasRole('RESULTS_UPDATE'))` (data entry and above; legacy had no WebADE action, ESF gated
the upload). Rows are the caller's own (`submittedBy`), all rows for a ministry administrator (RESULTS_SYSTEM_ADMIN
without a client scope).

| Method | Path | |
|---|---|---|
| POST | `/api/v1/results/xml-submissions` (multipart `file`, `validationOnly`) | 202 + summary (status SUB). 422 with one sub-error per XSD problem (`Line l, column c: ...`), client mismatch (S1), role pre-check; 503 when the id lock is busy |
| GET | `/api/v1/results/xml-submissions?status=&from=&to=` | list, newest first |
| GET | `/api/v1/results/xml-submissions/{id}` | summary + outcome (null until processed) + `helpBaseUrl` |
| GET | `/api/v1/results/xml-submissions/{id}/file` | the original file (attachment, nosniff) |

Validation-only = the file's `validationIndicator` **or** the screen's checkbox.

## Storage layout (object storage only; no DDL — binding decision)

```
xml-submissions/index.json            [XmlSubmissionSummary] — list screen and retry sweep (no bucket listing in ObjectStore)
xml-submissions/next-id.json          {"lastId": n} — id high-water mark
xml-submissions/<id>/original.xml     uploaded bytes
xml-submissions/<id>/submission.json  XmlSubmissionRecord: id, status, validationOnly, submitter (DIRECTORY\ACCOUNT,
                                      name, e-mails, IDIR flag, FAM grants, default org unit), resolved client,
                                      district, file name/size, opening count, timestamps, attempts, next attempt
xml-submissions/<id>/outcome.json     XmlSubmissionOutcome: status, legacy status text (+ ESF HTML form), file-level
                                      messages, per opening: id, label, message key/text, accepted, rendered
                                      messages (GML / VALIDATION / PROCESSING), wouldRender (§11.1)
```

`RESULTS_ELECTRONIC_SUBMISSION` and `RESULTS_SUBMISSION_ID` on business rows are still written by the areas (C.3).

### Submission id

Under the ShedLock lock `results-xml-submission-id`: `max(MAX(RESULTS_ELECTRONIC_SUBMISSION.RESULTS_SUBMISSION_ID),
next-id.json, results.xml.submission-id.floor) + 1` (never 0, ROSC), skipping ids that already have a
`submission.json`; the new high-water mark is written before the lock is released.

Residual risks: the 60 s lock lease expiring during an allocation (two pods could then read the same mark); ESF
still issuing ids during the cut-over (stop ESF first or set `results.xml.submission-id.floor` above its range);
`RESULTS_ELECTRONIC_SUBMISSION` rows inserted outside this app with higher ids (C.3 would hit the key, a retried
infrastructure error). The index is rewritten under the lock `results-xml-index`; a lost index loses the list
screen but not the submissions (records stay under their ids).

## Lifecycle

| Status | Meaning |
|---|---|
| SUB | Accepted for processing, or waiting for a retry (`nextAttemptAt`) |
| PRO | An attempt is running (or a pod died during one: the sweep resumes it after the lease) |
| ACC | No message anywhere (validation-only included: register T1) |
| PTL | Messages, and at least one opening had none |
| REJ | Messages and every opening failed, or a file-level failure (unknown district, retries exhausted) |

Statuses, message keys and the status text are `ResultsStatusAgent`'s (§3.4, §3.5): `Outcome of submission: <id>:`,
then per opening the `ErrorKeyGenerator` label, the message-key text, and GML, validation, then application
messages. ESF received the text with `\n` → `<BR>` and help-URL replacement (`statusHtml`); the UI renders the raw
messages itself (line breaks, help tokens as links, never innerHTML).

## Transaction model and retry (§3.2, §10)

- One transaction per file (`TransactionTemplate`, REQUIRES_NEW), a savepoint per opening
  (`TransactionStatus.createSavepoint/rollbackToSavepoint/releaseSavepoint`).
- Per opening (`XmlOpeningOrchestrator`): GML extraction (stop unless validation-only) → spatial validate-and-fix
  (stop) → savepoint → `resolve` → security (§12.5) → accumulate (opening + tenure, standards, disturbances,
  milestones, activities + polygons, then amalgamation + mapsheet as legacy's `handleMapsheetInfo` ran after all
  accumulation; stop at the first step that adds a message) →
  validate (opening; forest cover when there are polygons; activities when there are activities or disturbances; all
  run, then stop) → process (every step runs regardless, C.2 step 6, until an area sets
  `XmlOpeningWork.processAborted` (C.3 / C.8 left step 6 early); amalgamation only without messages, step 7;
  `finish`) → roll back on any message or validation-only, else release and record `wouldRender`.
- Areas never throw for business errors. Any exception (database, storage, missing area) rolls back the whole file:
  status SUB, backoff `results.xml.retry.backoff` × 2^(attempt-1) capped at `max-backoff`, retried in-process and by
  the sweep; after `results.xml.retry.max-attempts` the submission is REJ with a file-level message and the e-mail.
  Legacy retried forever on the queue and notified the ESF admin; there is no admin address here (logged at WARN).
- The outcome is written after the commit. If a pod dies in between, a resumed attempt first checks
  `RESULTS_ELECTRONIC_SUBMISSION` for the id: when present the file already committed and is closed as PTL with an
  explanation instead of being applied twice.

## Locks (ShedLock, `XmlShedLockConfiguration`)

`results.shedlock.table` (default `THE.RESULTS_SHEDLOCK`, columns NAME/LOCK_UNTIL/LOCKED_AT/LOCKED_BY as nr-mof-db's
`FSPTS_SHEDLOCK`), database time. **The table does not exist in nr-mof-db yet** (migration plan Q4); without it,
uploads fail (id lock) and the sweep logs a warning. Lock names: `results-xml-submission-id`, `results-xml-index`,
`results-xml-submission-<id>` (lease `results.xml.processing-lease`, 1 h), `results-xml-sweep`.

## Configuration

| Property | Default | |
|---|---|---|
| `results.xml.workers` / `queue-capacity` | 1 / 100 | in-process pool (legacy: one message at a time) |
| `results.xml.processing-lease` | PT1H | per-submission lock lease (resume delay after a pod dies) |
| `results.xml.sweep.enabled` / `interval` / `initial-delay` | true / PT5M / PT30S | resume SUB (due) and PRO |
| `results.xml.retry.max-attempts` / `backoff` / `max-backoff` | 5 / PT1M / PT30M | recoverable errors |
| `results.xml.submission-id.floor` | 0 | minimum id (ESF cut-over) |
| `results.xml.schema-versions` | 5 | accepted `mof-results.xsd` versions |
| `results.xml.roles.submitter` / `declarer` / `admin` | UPDATE and above / DECLARATION and above / SYSTEM_ADMIN | WebADE `submitter-role` etc. (open question) |
| `results.xml.help-url.enabled` / `base` | false / "" | `HelpUrlProcessor`; the UI links tokens only to an http(s) base |
| `results.xml.spatial.db-fix-enabled` | true | Oracle `SDO_UTIL.RECTIFY_GEOMETRY` + `VALIDATE_GEOMETRY_WITH_CONTEXT`; false = JTS validity only |
| `results.shedlock.table` | THE.RESULTS_SHEDLOCK | |

## Decisions

- XSD: the legacy schemas verbatim (`classpath:xsd/MOF`, `xsd/GML-2.12`). Xerces' full schema checking is off:
  `mof-base.xsd:27` violates XSD particle-restriction rules that ESF's parser did not enforce. A failing file is
  refused at upload with every problem and its line; nothing is stored.
- Schema name/version (legacy `checkSchemas` against WebADE `schema-name`/`schema-versions`): the content must be
  `rst:ResultsSubmission`; the bundled schema version (5) must be in `results.xml.schema-versions`.
- Client (S1): a client the user does not hold is refused at upload (legacy silently used the first client, location
  00). Users without client grants submit as ministry (no client).
- Roles: WebADE preference role lists mapped to the RESULTS hierarchy (see table). A FAM grant without scope is not a
  role "for" a specific organisation (legacy's roles not secured by organisation matched any org, which would bypass
  `USER_CAN_UPDATE_OPENING`); it still counts for the pre-parse, admin and P87 any-OrgUnit checks. Region = the
  district's `ORG_UNIT.ROLLUP_REGION_NO` code (legacy `SIL_GET_REGION_NO`/`SIL_GET_ORG_UNIT_CODE` are external).
  `ministryInd` for the fence = matched via TSO or client **and** IDIR, as legacy.
- GML: legacy texts and line numbers (end-tag line). SRS `42102`/`3005` = BC Albers; anything else is reprojected
  with proj4j to EPSG:3005; precision 1 mm. Stored SRID 1000003005. Validate-and-fix in Oracle (Q8).
- Message catalogue: `results.esf.error.<n>` first (as `FcErrorText`), then `RESULTS_ERROR_REFERENCE`.
- E-mail: new template (Q9) to `esf:emailAddress`, else the token e-mail; ACC/PTL/REJ only.
- §11.1: `wouldRender` lists the OPENING / ACTIVITY / FORESTCOVER messages legacy would have queued (kept as built;
  live maps were chosen, Q12).

## Legacy defects (kept or fixed)

| Defect | Decision |
|---|---|
| Validation-only always ended in error 316 (§10) | **Fixed** (T1): validation-only runs everything, rolls each opening back, ACC when clean |
| Silent first-client fallback (§12.4) | **Fixed** (S1): refused at upload |
| `srsName` in URL/URN form rejected (§14.3) | **Fixed**: trailing EPSG number read |
| Geometry with SRID ≠ 42102 after reprojection silently dropped (§14.3) | **Fixed**: always stored as BC Albers |
| Shared `cutBlock` between timber-mark and tenure keys in the opening label (§14.3) | **Fixed** in the label |
| SU geometries validated only when the opening definition had a geometry | **Fixed**: every geometry is validated |
| `USER_SUBMISSION_DATA` ran before `handleClient`, so the client was always null at that point | **Fixed**: the context carries the resolved client |
| `format_error` duplicates the tail of unmapped Oracle errors | Kept (text parity) |
| Absent `siteIndex` printed as -2147483648 in spatial errors | Kept (text parity) |
| `insert_errors` with a key without `:` looked up NULL | Deviation: the whole key is looked up |
| Messages over 2000 characters chopped across status messages | Not applicable: stored whole |
| Recoverable errors retried forever | Changed: bounded retries, then REJ |

## Contract notes for the integrator

- `XmlOpeningWork.hasMilestoneDeclaration` is set by the orchestrator from the DOM before security.
- `accumulateAmalgamationAndMapsheet` runs last in accumulation (legacy mapsheet order); amalgamation candidates are
  therefore staged after activities (staging only).
- Validation-only: each opening runs to the end and is rolled back; the outcome is a validation result
  (`opening-validation-success` / `-failure`, status ACC/PTL/REJ by messages; nothing posted, no `wouldRender`).
- Map rendering is live (Q12): `wouldRender` is kept as built but not extended.

## Open questions

- **Q8** Spatial: `MOF_SPATIAL_VALIDATION.VALIDATE_AND_FIX` (algorithm, tolerance) is in no repo; Oracle's
  rectify/validate at 0.0005 m is used instead. WebADE `destination-csr`, `precision-model`,
  `spatial-validation-flag` values.
- **Q9** ESF texts: XSD error texts, status/e-mail templates, the WebADE `messages` texts (new texts under
  `results.xml.agent.*`), `help-url`.
- WebADE `submitter-role`, `declarer-role`, `admin-role`, `schema-name`, `schema-versions` values.
- Whether unscoped FAM grants should match any organisation (legacy roles not secured by organisation).
- RESULTS ShedLock table DDL in nr-mof-db (Q4).
- SQL is unverified against Oracle (`XmlSpatialFixDao`, `XmlSecurityDao`, `XmlErrorReferenceDao`, id allocation).
