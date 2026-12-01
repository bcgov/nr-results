# Opening screens: shared contracts (phase 3+)

How every opening tab (301-401, then 310-330, 521) plugs into the shared shell and writes data the
legacy way. Backend code: `backend/.../api/opening/{tombstone,write}`; frontend: `frontend/src/{pages/opening,context/opening,context/unsaved,routes/openingTabs.ts}`.

## 1. Reading: the tombstone

| Need | Use |
|---|---|
| Header of an opening (legacy auto-fill on tab open) | `GET /api/v1/results/openings/{id}/tombstone` → `Tombstone` |
| Tombstone Go (criteria) | `POST /api/v1/results/openings/tombstone-search` `{criteria: TombstoneKeys, current: TombstoneKeys\|null}` |
| View security at the top of a screen GET | `TombstoneService.requireViewable(openingId, user)` (each legacy `MAINLINE('GET')` ran `RESULTS_TOMBSTONE.GET` first; it throws the legacy errors) |
| Save-button enable for a licence other than the tombstone's | `TombstoneService.editEnabled(openingId, clientNumber, orgUnitNo, licence, user)` |

Both endpoints accept the entry action of **any** of the nine opening tabs (`OpeningTombstoneController.ANY_OPENING_TAB`):
legacy ran the tombstone inside whichever tab was entered, and the project roles may enter only RESULTS521.

`Tombstone` = `keys` (13 `TombstoneKeys` strings, `""` = empty) + status, client name, the five legacy-formatted areas,
`openCategoryCode`, `openingRevisionCount`, and two flags:

- `editEnabled`: legacy `ResultsForm.getSaveEnabled` steps 2-3 (SYSTEM_ADMIN, else `BaseButtonManager.getOpeningSecurity`).
  A button is enabled when `can('<SCREEN>/<Button>') && editEnabled` and the screen's status rules allow it
  (frontend: `useOpening().saveEnabled(action)`). UI only.
- `canUpdate`: `USER_CAN_UPDATE_OPENING`, the server-side write fence (always re-checked on write).

Legacy outcomes kept: minimum criteria / too many / not found (`results.web.usr.database.no.records.found` with legacy's
comma split, so only the first missing label shows) / `results.error.opening.licensee`.

## 2. Frontend shell

- Routes: `/openings` (criteria only, menu "Openings"), `/openings/:openingId/<slug>/*` with slugs `inquiry`,
  `multi-tenure`, `stocking-standards`, `activities`, `projects`, `forest-cover`, `milestones`, `land-status`,
  `attachments` (`routes/openingTabs.ts`, each gated by its legacy entry action). `/openings/:id` goes to the first
  permitted tab. Anything after the slug is the screen's own sub-route.
- Register a ported tab in `pages/opening/tabScreens.ts`: `'multi-tenure': MultiTenureScreen`.
- `useOpening()` (`context/opening`): `openingId`, `tombstone`, `tab` (its `action` is the screen action),
  `saveEnabled(action)`, `editEnabled`, `canUpdate`, `revisionCount`, `criteriaDirty`, `keyCheck()`, `reload()`.
  The current opening persists across tabs through the URL id (legacy `ResultsBucket`).
- Unsaved changes (legacy `multiformSaveCheck`): `useDirtyForm('<form id>', isDirty)` in each editable form;
  wrap Save with `confirmDiscard(() => save(), '<form id>')` (`context/unsaved/useUnsavedChanges`). Tab switches,
  Go, Clear and History already ask.
- Errors: throw/render `ApiRuleFailure` with `RuleErrorNotification` and `fieldError(failure, field)`.

## 3. Writing: the template

Every opening write (save, delete, retire, ...), in this order:

```java
// Controller
@PostMapping("/openings/{openingId}/multi-tenure")
@PreAuthorize("@webade.can('RESULTS305MULTITENUREACTION/Save')")          // 1. legacy button action
public MultiTenure save(@PathVariable long openingId, @RequestBody SaveRequest req) {
  return service.save(openingId, req, users.current());
}

// Service
@Transactional                                                              // 2. one transaction (T3)
public MultiTenure save(long openingId, SaveRequest req, UserContext user) {
  OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);  // 3. key changed (R16), USER_CAN_UPDATE_OPENING
  if (Set.of("RET", "AMG").contains(op.openingStatusCode())) {             // 4. the screen's status locks
    throw new BusinessRuleException(RuleViolation.error("<legacy key>"));
  }
  validate(req);                                                            // 5. legacy rules (one method per rule)
  Map<String, Object> before = writes.lockRow("the.cut_block_open_admin",   // 6. read the row FOR UPDATE
      "cut_block_open_admin_id", req.cboaId());
  audit.startEvent(AuditEventRequest.forOpening(openingId, "UPD",           // 7. audit event where legacy called
      "Opening/related details were modified.", user.userId()));            //    INSERT_AUDIT_EVENT (docs/audit.md)
  LockedWrite.update("the.cut_block_open_admin")                            // 8. DML with optimistic lock
      .set("opening_gross_area", req.grossArea())
      .where("cut_block_open_admin_id", req.cboaId())
      .revision(req.revisionCount())
      .by(user)                                                             //    update_userid / SYSDATE
      .execute(jdbc);
  audit.record("CUT_BLOCK_OPEN_ADMIN", "U", before,                         // 9. audit details per audited table
      writes.readRow("the.cut_block_open_admin", "cut_block_open_admin_id", req.cboaId()));
  writes.touchOpening(openingId, req.openingRevisionCount(), user);         //    only where legacy called UPDATE_AUDIT_INFO
  return load(openingId, user);                                             // 10. fresh data (legacy re-GET)
}
```

Then the frontend calls `useOpening().reload()` so the header shows the new status/areas/revision.

### Helpers (`opening.write`)

| Class | Legacy | Notes |
|---|---|---|
| `OpeningWriteSupport.begin(id, keyCheck, user)` | `performKeyChangedTest` then `USER_CAN_UPDATE_OPENING` | returns `OpeningWriteContext(openingId, openingStatusCode, openingRevisionCount, user)`; a deleted opening is `record.modified2` |
| `KeyChangedGuard` + `TombstoneKeyCheck(openingId, loaded, current)` | `ResultsAction.performKeyChangedTest` | **R16 fixed**: all 13 keys compared; missing check or another opening id = key changed. Frontend: send `useOpening().keyCheck()` |
| `LockedWrite.update/delete(...)…execute(jdbc)` | `UPDATE … WHERE pk AND revision_count = :rc`, `+1` | row count ≠ 1 → `results.web.usr.database.record.modified2`, or `.onConflict(RevisionCheck.modified(pkg, proc, table))` for the keyed legacy variant. `expectAnyRows()` only where legacy had no check |
| `RevisionCheck.requireOneRow(rows)` | `SQL%ROWCOUNT != 1` | for hand-written SQL |
| `AuditColumns` | entry/update userid + `SYSDATE`, `revision_count` 1 / +1 | `INSERT_COLUMNS`, `INSERT_VALUES`, `UPDATE_SET`, `forInsert(user)`, `forUpdate(user)` |
| `OpeningWriteSupport.touchOpening(id, rc, user)` (+ status overload) | `RESULTS_OPENING.UPDATE_AUDIT_INFO` | keyed `record.modified:RESULTS_OPENING,UPDATE_AUDIT_INFO,OPENING`; the status overload gives `results.web.usr.database.opening.status.changed` |
| `OpeningWriteSupport.lockRow / readRow` | – | full row, upper-case columns, for `AuditService.record` |

### Decisions

- **R7 (Fix)**: a stale revision always throws and rolls back the whole transaction; never catch it to continue. Where
  legacy deliberately bumped a parent's revision (ATU, SU, project), bump it too, with `LockedWrite`.
- **R16 (Fix)**: key-changed test compares all 13 keys, raw (legacy compared unformatted values on Save).
- Tombstone Go ignores `TombstoneValidatorSet`'s `requiredInd=true` "Opening is mandatory." (it fired whenever opening
  part 2 was blank, even with an Opening Id): `TombstoneService.LEGACY_OPENING_REQUIRED = false`, register R26.
- The tombstone is gated on any opening tab's entry action (see §1). Per-button Go/Clear/searchClient/searchTenure/History
  grants are applied in the UI with the shown tab's action.
- `editEnabled` covers getSaveEnabled steps 2-3; step 1 (the button's action) is the caller's `can(...)`.
