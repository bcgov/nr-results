# Inbox (RESULTS201 / 202) and the amendment workflow core

Spec: [legacy/screens.md "RESULTS201 Inbox Search" and "RESULTS202"](legacy/screens.md),
[legacy/plsql-catalog.md "RESULTS_201_INBOX_SRCH" and "RESULTS_INBOX_PREVIEW_PKG"](legacy/plsql-catalog.md).
Backend: `backend/.../api/inbox/`; frontend: `frontend/src/pages/inbox/` (`/inbox`, `/inbox/standards/:regimeId`,
`/inbox/amalgamations/:amalgamationId`).

## Endpoints (`/api/v1/results/inbox`)

| Endpoint | Gate (WebADE action) | Legacy |
|---|---|---|
| `GET /defaults` | `RESULTS201INBOXSRCHACTION` | `setDefaultValues` |
| `POST /search` | `…/Search` | `handleGet` + `MAINLINE('GET')`: all rows, legacy sort, per-row button flags |
| `POST /accept` | `…/Accept` | ACCEPT of a DFT opening (legacy's popup posted Approve: fixed) |
| `POST /approve` | `…/Approve` | `handleApprove` by type |
| `POST /approve-selected` | `…/Approve Selected` | `handleBatchApprove`: one transaction per item, failures collected |
| `POST /reject` | `…/Not Approve` | REJECT (Amendment); RESULTS210 reject (Amalgamate); RESULTS205 reject (Standards, `StandardsRegimeDecisions.reject`); RESULTS108 reject (Relief, `ReliefApproval.reject`) |
| `POST /pre-approve` | `…/Pre-Approve` | `RESULTS_INBOX_PREVIEW_PKG.SAVE` (ADD) |
| `POST /submit` | `…/Submit` | SUBMIT (Amendment) |
| `POST /delete` | `…/Delete` | REMOVE (DFT opening) |
| `GET /previews/{ripId}` | `RESULTS202PREVIEWCOMMENTACTION` | RESULTS202 comment |

Row actions take an `Inbox201Item` (type, keys, `opRevisionCount` as searched); everything else is re-read. They
return `{messages, items}`; the screen then re-runs the last search, as legacy did.

## Workflow core (`AmendmentWorkflow`, reusable)

Each method joins the caller's transaction, throws `BusinessRuleException` with the legacy keys and returns the
legacy screen messages (success first, then e-mail warnings from `MailNotifier`).

| Method | Does |
|---|---|
| `approveAmendment(openingId, expectedRevision, user)` | APP event; auditing off; `prepare_for_copy`, `copy_amendment` (`AmendmentCopy`: gone SUs removed, SU add/change, per-SU nested MIL event around `UPDATE_SU_MILESTONES` + `DELETE_EMPTY_EVENT`, geometry/ecology/layers/species copy, rationale comments, `archive_stocking_standard` 'AMD'), `recalc_standards_from_geom` (a no-op: `calculate_su` returns NULL), `delete_stocking_amendment`, RIP delete; auditing back on; OAH approved, OPENING → APP; compliance-date rule → per-SU milestone reconcile; "approved" e-mail |
| `rejectAmendment(openingId, expectedRevision, note, user)` | note validators; REJ event with the note; RIP delete; OAH touch; OPENING SUB → AMD at the revision; "rejected" e-mail |
| `submitAmendment(openingId, expectedRevision, user)` | RESULTS310's `Ssu310Service.submitAmendment` (AMD → SUB), which also sends the district and licensee e-mails |
| `approveAmendmentRows(openingId, amd, user)` | The bare APPROVE_AMENDMENT under the caller's event (no checks, event or e-mail); RESULTS108 uses it through `ReliefAmendmentAdapter` (with `Ssu310Service.submitAmendmentRows` for SUBMIT_AMENDMENT) |
| `acceptDraft(openingId, expectedRevision, systemAdmin, user)` | APP event; OPENING DFT → APP at the revision |
| `removeDraft(openingId, expectedRevision, user)` | DEL "Opening deleted." + `OpeningDeleteCascade` (no VERIFY_DELETE, unlike 301) |

`InboxPreApproval` (contract) is implemented by `PreviewPreApprovalService` (`preApprove`, `find`; `byId` for 202).
Other approvals go through the `inbox/approval` contracts (`AmalgamationApprover`, `StandardsApprover`,
`ReliefApprover`).

## Server-side checks legacy only had in the UI

- S1 search: a licensee is always limited to their own client; no client = no rows.
- S2 every opening write: `USER_CAN_UPDATE_OPENING` (`OpeningWriteSupport.begin`).
- S3 current status: SUB for approve/reject, AMD for submit, DFT for accept and delete.
- S4 approve: the searched revision must match (legacy approve_amendment ignored it).
- S5 accept: system admin or the opening's district (`getAcceptIsEnabled`).
- S6 pre-approve: not an approver, item SUB/AMG, one of its districts is the user's org unit.
- S7 type checks: each action only for the row types legacy showed it on.
