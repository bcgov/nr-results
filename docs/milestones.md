# Milestones core (phase 7+)

Java port of the declaration side of `RESULTS_MILESTONES` and the RESULTS325 / 326 screens.
Spec: [legacy/plsql-catalog.md §2.8](legacy/plsql-catalog.md), [legacy/screens.md "M325 Milestones"](legacy/screens.md),
[legacy/business-rules-java.md §3.4](legacy/business-rules-java.md). SQL is unverified against Oracle.

## Classes (`backend/.../api/opening/milestone/`)

| Class | Legacy | Notes |
|---|---|---|
| `MilestoneDates` | `CALCULATE_DATA` | due dates from the category's compliance-date rule (Oracle `ADD_MONTHS`) |
| `MilestoneRecalc` | `UPDATE_OPENING_MILESTONES`, `RECONCILE_SU_MILESTONES`, `UPDATE_CUTBLOCK_STATUS` | callers: ATU writes, opening delete, 316, 325 Save |
| `MilestoneDeclaration.declareEdits(opening, ssu, type, date, submittedForestCover)` | `DECLARE_EDITS` | returns `DeclareEdit`s: `online()` gives the message key, `esfRef()` / `esfValue()` the XML error 246 / 273. ESF passes `submittedForestCover = SU_HAS_POLYGON OR FOREST_COVER_SUBMITTED`; online passes `false` |
| `MilestoneDeclaration.declare(Declaration, user)` | `RESULTS_325_MILESTONES.CHANGE_ITEM` | DECLARE_EDITS (throws), locked SM update (stale → `record.modified:RESULTS_325_MILESTONES,CHANGE_ITEM,STOCKING_MILESTONE`), optional comment, `declareSuFg` for FG |
| `MilestoneDeclaration.declareSuFg(opening, status\|null, user)` | `DECLARE_SU_FG` | `LandStatusService.updateCurrentLandStatus` (error discarded), then APP → FG when no FG milestone is undeclared; **no revision bump** (R6 Keep); audited under the current event |
| `MilestoneDeclaration.undeclare(opening, ssu, type, note, rc, openingRc\|null, user)` | `UNDECLARE` | its own MIL events (daily "Milestone was modified." + forced "Milestone was undeclared.  SU:…"), comment "UNDECLARE: note", stale → throws (R7), empty forced event deleted, recover, FG → APP (+1, checked against `openingRc` when given) |
| `MilestoneDeclaration.insertComment(ssu, type, text, user)` | `INSERT_COMMENT` | SILVICULTURE_COMMENT (SU / MILSTONE) + STOCKING_MILESTONE_CMT_LINK via `CommentDao` |

`REGEN_NO_REGEN_EDIT` is already in `Su311MilestoneDao` and `Amd312Milestones` (325 never calls it).

## Transaction and audit contract

All methods join the caller's `@Transactional` write and write under the current audit event, like the
package with `RESULTS_GLOBALS`. A screen wraps them as `MAINLINE` did:

```java
AuditContext saved = audit.preserve();
audit.startEvent(AuditEventRequest.forOpening(id, "MIL", "Milestone was modified.", user).withOpeningStatus(status));
declarations.declare(...);              // or undeclare(...)
recalc.updateCutblockStatus(id, user);  // Save only
audit.recover(saved);
// Save only: opening touch, revision-checked (legacy had none): record.modified:RESULTS_325_MILESTONES,MAINLINE,OPENING
audit.stop();
```

## RESULTS325 / 326 API (`Ms325Controller`, package `opening.milestone.screen`)

| Endpoint | Gate | Notes |
|---|---|---|
| `GET /openings/{id}/milestones` | `RESULTS325MILESTONESACTION` | grid (+ comments), compliance date indicator, `saveAllowed`, `declaredDateDisabled`, per-row `updateEnabled` / `undeclareEnabled` (Results325ButtonManager) |
| `POST /openings/{id}/milestones/authorization` | `…325…/Update` and `RESULTS326AUTHORIZATIONCONFIRMACTION/Authorized` | returns the legacy token (opening id, licence, user); the client keeps it in `sessionStorage` for the browser session |
| `PUT /openings/{id}/milestones` | `…325…/Save` | declare; requires `authorized: true`; changed comments saved in the same transaction (T3) |
| `POST /openings/{id}/milestones/undeclare` | `…325…/Undeclare` | reason required, ≤ 1980 characters |

Server-side checks legacy applied only in the buttons: System Admin / Approval / Declaration (403), status APP or FG,
the RESULTS326 confirmation, the Declaration-user ownership rule (Save and Undeclare), Undeclare only of a declared
milestone, the milestone belongs to the opening.
