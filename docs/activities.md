# Activities core (phase 5+): the `RESULTS_ATU` port

The shared core for every write to `ACTIVITY_TREATMENT_UNIT` (ATU): screens 315 (list/delete), 316 (disturbance), 317
(maintain activity, every silviculture base), 531 (copy a treatment regime as planned activities), and later the
ESF/XML submission (phase 9) and 108/525. It ports the legacy package `RESULTS_ATU` table by table (D2) and the pieces it
called. Spec: [legacy/plsql-catalog.md](legacy/plsql-catalog.md) §2.3 "RESULTS_ATU"; source of truth: nr-mof-db
`PACKAGE_BODIES/V9.00850__RESULTS_ATU.sql`.

Backend package: `ca.bc.gov.nrs.results.api.opening.activity`. There is no controller here; screens add their own and
call these classes from their `@Transactional` service.

## 1. Classes and the legacy routine each one ports

| Class | Legacy | Notes |
|---|---|---|
| `AtuRecord` | `RESULTS_ATU.get` | Every ATU column, in table order. `isActual()`, `pa(AtuPa)` (= `get_pa_*`), `value(AtuColumn)`, `fromRow(Map)` |
| `AtuDraft` | the package state: `init`, `init(id)`, the setters, `gb_*` flags, `g_project_id`, `r_previous`, `GET_SILV_BASE_CODE`, `GET_RESULTS_IND`, `activity_is_*` | One per activity per request (no session state, S4) |
| `AtuColumn` / `AtuPa` | the 54 columns `change` writes; the 10 planned/actual pairs | `AtuColumn.routed()` columns have no public setter (legacy made them private) |
| `AtuValidator.validate` | `validate` (all ten sub-procedures, legacy order, errors accumulate) | also runs `reconcile_planned_vs_actual` and loads `r_previous`, as legacy did |
| `AtuValidator.validateRemove` | `validate_remove` → `validate_ri` (+ `activity_dn_allow_del`, `activity_count`) | |
| `AtuStore.add` | `add(p_activity_treatment_unit_id)` | defaults (UOM, planned cost, project unit, seq no), INSERT, audit, post-save, milestones |
| `AtuStore.change` | `change` | only the set columns, optimistic lock, audit, post-save, milestones |
| `AtuStore.remove` | `remove` | children, ATU, milestones, CBOA roll-up; returns map-image object keys |
| `AtuStore.refreshActualPlanted` | `RESULTS_PLANTING_RSLT.post_update_processing` (both overloads) | for the plant-stock writes (317, ESF) |
| `AtuPostSave` | `post_save_processing` | planned→actual plant stock copy, `ACT_PLANTED_NO`, derived project status |
| `AtuProjects` | `RESULTS_SILVICULTURE_PROJECT.get_key(project_id)`, `get_project_id`, `init`+status, `get_next_project_unit_id`, `get_project_status`, `update_derived_project_status`, `setup_audit` | |
| `AtuAudit` | `setup_audit`; the UPD / DEL events of 316/317/315 | exact action codes and texts |
| `AtuTolerance` | `RESULTS_ACTIVITY.is_treated_area_in_tolerance`, `is_trees_planted_in_tolerance` | 316 `edit_disturbance` rule 14b passes the real category |
| `AtuDao` | the table SQL; `RESULTS_GET_ACT_XREF_ID`, `RESULTS_GET_BASE_OBJ_COUNT`, `RESULTS_VALID_BASE_FUND`, `RESULTS_ACTIVITY.get_unit_of_measure`, `RESULTS_FOREST_COVER_EXIST_IND`, `RESULTS_DIST_RECORD_COUNT`, `RESULTS_GET_COMMENT`, `RESULTS_PLANTING_RSLT.get_actual_number_planted`, `RESULTS_SILVICULTURE_COMMENT.remove_all(atu)` | |
| `AtuReader` | `init(id)`/`get`; the 315/316/317 GET indicator functions | `find`, `listForOpening`, `forestCoverExists`, `disturbanceCount`, `hasComments`, `mapRenderInd`, `hasGeometry`, `actualNumberPlanted`, `projectIdOf`, `projectStatusOf` |
| `AtuLegacyErrors` | `PackageErrorMessageParser` | the validator builds legacy `key:args;` text and parses it, so legacy quirks in that text stay visible |
| `opening.milestone.MilestoneRecalc` | `RESULTS_MILESTONES.UPDATE_OPENING_MILESTONES`, `RECONCILE_SU_MILESTONES`, `CALCULATE_DATA`, `UPDATE_CUTBLOCK_STATUS` | extracted from `opening.delete.DeleteMilestoneRecalc` (which now delegates); 316 calls `updateCutblockStatus` directly |

Already ported and called from here: `opening.tenure.CboaMaintenance.reconcile` (CBOA disturbance roll-up) and
`.openingGrossArea` (`RESULTS_OPENING.GET_OPENING_GROSS_AREA`). `LandStatusService` is **not** called: no ATU path in
legacy recalculated land status (only `DECLARE_SU_FG` and ESF forest cover did).

## 2. The draft (legacy package state)

```java
AtuDraft d = AtuDraft.create();                    // results_atu.init                 (316 ADD, 317 SAVE, 531 COPY, ESF)
AtuDraft d = AtuDraft.of(reader.find(id).get());   // results_atu.init(id) + get       (316 CHANGE, removes, plant stock)
d.set(AtuColumn.SILV_BASE_CODE, "PL")              // set_silv_base_code   (gb flag: change writes it, NULL included)
 .pa(AtuPa.TECHNIQUE_CODE, "PL")                   // set_pa_technique_code (routed to actual or planned column)
 .projectId("PL2006DCR0005")                       // set_project_id (business key)
 .activityTreatmentUnitId(id)                      // set_activity_treatment_unit_id (317 SAVE updates without a get)
 .revisionCount(screenRevision);                   // set_revision_count
```

- `change` writes only the columns that were set (`DECODE(gb_x,'Y',g_x,x)`); `of(record)` loads values without
  marking them. An empty string is NULL (Oracle).
- Actual = current `RESULTS_IND = 'Y'` or current `ATU_COMPLETION_DATE` not null (loaded or set). The pa values go to
  the actual columns when actual, else to the planned ones; the other pair keeps its DB value (on change) or is NULL
  (on add). Reconcile runs in `validate` and again in `add`/`change` (legacy ran it in each); it is not idempotent
  when an actual activity's completion date is cleared, and that is kept.
- Values: keys `Long`, other numbers `BigDecimal` (Oracle rounds to the column scale), dates `LocalDate`, codes `String`.
  Audit columns are never set by callers: `entry/update_userid` = the `UserContext`, timestamps = `SYSDATE`.

## 3. Transaction and audit contract (callers follow this order)

```java
@Transactional
public Result save(long openingId, Req req, UserContext user) {
  OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);       // 1. key changed (R16), write fence (S10/S13)
  /* screen status locks */                                                     // 2. e.g. 315 Delete: not RET/AMG (S9)
  atuAudit.updateEventIfUpdatable(openingId, op.openingStatusCode(), user.userId()); // 3. 316/317: UPD only for APP/AMD/SUB/AMG/FG
  AtuDraft d = ...;                                                             // 4. init + setters (section 2)
  List<RuleViolation> v = validator.validate(d);                                // 5. RESULTS_ATU.validate (+ the screen's own rules)
  if (!v.isEmpty()) throw new BusinessRuleException(v);                         //    legacy: IF NOT error_raised
  long id = d.activityTreatmentUnitId() == null ? store.add(d, user) : idOf(store::change, d, user); // 6.
  /* screen extras: plant stock, CBOA reconcile (316), cut block status (316), project warning (317) */
  writes.touchOpening(openingId, req.openingRevisionCount(), user);             // 7. only where legacy did (316)
  return load(...);                                                             // 8. fresh data
}
```

Remove (315 / 316 / 317):

```java
AtuRecord r = reader.find(atuId).orElseThrow(...);           // legacy SELECT INTO (NO_DATA_FOUND = system error)
atuAudit.updateEventIfUpdatable(...);                        // 316 / 317 only; 315 had no event (ATU delete not audited)
AtuDraft d = AtuDraft.of(r).revisionCount(req.revisionCount());
throwIfAny(validator.validateRemove(d));
List<String> keys = store.remove(d, user);                   // children, ATU, milestones, CBOA roll-up
atuAudit.deleteEvent(r.openingId(), atuId, r.silvBaseCode(), user.userId());  // DEL event AFTER the remove (legacy)
afterCommit(() -> storage.delete(keys));                     // T5: map-image objects after commit
```

- `AtuStore` methods are `@Transactional(propagation = MANDATORY)`: they join the caller's transaction and fail without
  one. Any violation throws `BusinessRuleException` and rolls everything back (R7: never catch it to continue).
- Every row change is passed to `AuditService.record` (ATU, PLANTING_RSLT, ACTIVITY_TU_MAP_IMAGE, SILVICULTURE_PROJECT,
  STOCKING_MILESTONE through `MilestoneRecalc`, CUT_BLOCK_OPEN_ADMIN through `CboaMaintenance`); the trigger gate of the
  current event decides whether details are written, exactly like the legacy triggers.
- **Project status switches the audit event.** When the saved activity has (or had) a Silviculture Project,
  `AtuPostSave` calls `update_derived_project_status`, whose `setup_audit` starts a project `UPD` "Project details
  modified" event that stays current for the rest of the transaction (legacy RESULTS_GLOBALS did the same). Effects
  kept: the following milestone updates and plant-stock writes are not audited (no opening status in that event), and a
  cut block status change is written as a detail of the project event. A caller that needs another event afterwards
  starts it itself.
- 531 COPY created **no** audit event (details went to whatever event the pooled session still held, i.e. normally
  none). Decide on the 531 screen; the faithful choice is no event (nothing audited).

## 4. What each legacy caller did (still the caller's job)

| Caller | Before the core | After the core |
|---|---|---|
| 316 SAVE | UPD event if updatable; `edit_disturbance` (not in this core: `RESULTS_ACTIVITY.edit_disturbance`, use `AtuTolerance` for rule 14b with the opening's category); `RESULTS_GET_CBOA_ID`; ADD sets `results_ind='Y'`, `atu_start_date`, `cut_block_open_admin_id`, DN fields; CHANGE: `validate` then `change` **unconditionally** (legacy appended `record.modified:results_316_disturb_rslts,CHANGE,ACTIVITY_TREATMENT_UNIT` to any error) | regardless of errors, `MilestoneRecalc.updateCutblockStatus` when completed = Y; then `CboaMaintenance.reconcile(opening, null)`; then `touchOpening` (opening revision) |
| 316 REMOVE | UPD event if updatable; `AtuDraft.of` + `set_update_userid` | `deleteEvent`; `MilestoneRecalc.updateOpeningMilestones` **again** (legacy ran it twice); `touchOpening` |
| 317 SAVE | project org-unit check (`record.projectId`); UPD event if updatable; `results_ind` from completion date; `ACT_PLANTED_NO` pre-read for actual PL; project status before | project status after (`~W` warning `results.web.warning.project.status.updated`, which in legacy also skipped the plant stock and the opening update); plant stock delete + re-insert (`RESULTS_PLANTING_RSLT` validate/add/change are **not** in this core) then `store.refreshActualPlanted` per actual row; opening `update_userid/revision+1` without revision check (`record.modified` on 0 rows) |
| 317 REMOVE | UPD event if updatable; PL/DS: delete the plant stock first (audited) | `deleteEvent`; opening update as SAVE |
| 315 REMOVE | no event | `deleteEvent` only (no opening update) |
| 531 COPY | per regime activity: `create()`, org unit, opening, base, pa method/technique/objectives, UOM, pa completion = planned date (`c_disturb` rule), pa amount = opening NAR, `results_ind='N'`; `validate`; `add` if valid; errors of all activities accumulate | nothing |
| ESF (phase 9) | `add(d, user, presetId)` with the pre-generated key, or `change` | plant stock via `refreshActualPlanted` |

Screen-level Java checks that legacy ran before the package (form validators, button managers, status locks, the
317 "Activity Base can not be DN" rule, etc.) stay in each screen: see [legacy/screens.md](legacy/screens.md) A315-A317
and [legacy/business-rules-java.md](legacy/business-rules-java.md) §4-§5.

## 5. Behaviour kept from legacy (and what changed)

| Item | Source (V9.00850 unless noted) | Here |
|---|---|---|
| Area tolerance gets an always-NULL category (`g_open_category_code` never assigned) | 38, 1687 | Kept (R2): off for 17 bases |
| Pruning range error has no `;`: the next error is glued into its 3rd argument | 1802 | Kept (`AtuLegacyErrors`) |
| `validate_planned_vs_actual` first disjunct unreachable | 1845-1848 | Kept |
| `validate_planting` never called | 1771 | Kept (not called) |
| `ACTIVITY_TU_SEQ_NO` / project unit = MAX+1 without a lock | 2494-2499, V9.00878 1667 | Kept |
| Changing the project while passing the old `PROJECT_UNIT_ID` keeps the old unit | 2655-2663 | Kept |
| `act_planted_no` update in post-save: no row-count check; package revision stale by one | 2408-2414 | Kept (`AtuDraft.revisionCount()` likewise) |
| `remove_all` deletes the comment links first, so the comments are orphaned | V9.00877 | Kept (R47) |
| `change` stale revision appended `modified2` and carried on; `remove` tested `SQL%ROWCOUNT` of the last statement of the milestone / CBOA calls, so a stale delete usually committed the child deletes and kept the ATU | 2725-2728, 2793-2796 | **Fixed (R7)**: `record.modified2`, full rollback |
| `RESULTS_MILESTONES.RECONCILE_SU_MILESTONES` error appended | V9.00869 1700-1716 | Throws the keyed `record.modified` (R7), as in the opening delete |
| Removing an activity with `ACTIVITY_TREATMENT_GEOMETRY` deleted it (with geometry audit) | 2762-2767 | Same: deleted with the geometry audit (`geometry.GeoAudit`, phase 6; R53 closed) |
| Map-image objects | 2769-2771 | Keys returned; delete after commit (T5) |

## 6. Not in this core

- `RESULTS_PLANTING_RSLT` validate / add / change / remove (seedlot, SPAR request, NAR tolerance): 317 agent; it must
  call `AtuStore.refreshActualPlanted` after each plant-stock write as `post_update_processing` did.
- `RESULTS_ACTIVITY.edit_disturbance` and `is_dup_activity` (316, ESF).
- ATU geometry writes and their audit (`RESULTS_ACTIVITY_TU_GEOMETRY`, `RESULTS_ATUG_AR_IUD_TRG`): phase 6.
- The 315 list cursor columns and order (legacy ordered by a constant): 315 agent, on top of `AtuReader.listForOpening`.

## 7. Open items (register candidates)

| Item | Source | Recommendation |
|---|---|---|
| 317 REMOVE never calls `set_update_userid`, so the milestone rewrite, cut block status and CBOA roll-up inside `RESULTS_ATU.remove` are stamped with the ATU's **previous** `UPDATE_USERID` (loaded by `init(id)`) | `V9.00812__RESULTS_317_MNT_ACT_RSLTS.sql:547-548` | Fix (the core stamps the acting user). To reproduce legacy, the 317 caller passes a `UserContext` with `r.updateUserid()` to `AtuStore.remove` |
| The project `UPD` event of `update_derived_project_status` stays current, so the rest of the save (milestones, plant stock) is not audited and cut block details land on the project event | `V9.00878__RESULTS_SILVICULTURE_PROJECT.sql:1511`, `1800-1808` | Keep (implemented); ask whether the opening event should be restored |
| `update_derived_project_status`: no revision check, row-count error never propagated | `V9.00878:1513-1522` | Keep |
| A stale 315/316 delete committed the map-image and comment-link deletes plus the milestone / CBOA recalculation while keeping the ATU | `V9.00850:2793-2796` | Fixed with R7 (full rollback) |
| Removing an activity that has geometry was refused (R53 interim) | `V9.00850:2762-2767` | Closed in phase 6: deleted with the geometry audit, as legacy |
