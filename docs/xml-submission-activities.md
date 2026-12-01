# XML upload: disturbances, activities, planting, forest cover (phase 9, ACTIVITY area)

`ca.bc.gov.nrs.results.api.xml.activity.XmlActivityAreaImpl` implements the `XmlActivityArea` contract
(`xml/pipeline`). Spec: [legacy/esf-submissions.md](legacy/esf-submissions.md) §6 (ACCUMULATE_DISTURBANCE,
_SILVICULTURE, _PLANT, _POLYGON, _NONMAP_AREA, _LAYER, _SPECIES, _DAMAGE), §8 E.0-E.11, §9 C.6 / C.7; PL/SQL source of
truth: the PROD dump `nr-results/scripts/4.33.0/database-prod/pkg` (RESULTS_ACTIVITY_VALIDATION, RESULTS_ACTIVITY,
RESULTS_FOR_COVER_VALIDATION, RESULTS_PROCESS_XML, RESULTS_PLANTING_RSLT). SQL is unverified against Oracle.

## API (called by the orchestrator, in this order)

| Method | Legacy | Class |
|---|---|---|
| `accumulateDisturbances` | ACCUMULATE_DISTURBANCE (each) | `XmlActivityAccumulator` |
| `accumulateActivitiesAndPolygons` | ACCUMULATE_SILVICULTURE + _PLANT, then per polygon _POLYGON, _NONMAP_AREA, _LAYER (+ _SPECIES, _DAMAGE) | `XmlActivityAccumulator`, `XmlForestCoverAccumulator` |
| `validateForestCover` | FOREST_COVER_VALIDATION, only when the opening has polygons (OpeningCOP) | shared `opening.forestcover.FcValidator` + `XmlForestCoverMilestoneValidator` (E.11) |
| `validateActivities` | ACTIVITY_VALIDATION, only with activities or disturbances | `XmlActivityValidator` (validate_activity, validate_disturbance + edit_disturbance submission mode, validate_planting_stock) |
| `processDisturbances` | C.6a process_disturbance (direct SQL, ATU trigger audit, `CboaMaintenance.reconcile`) | `XmlActivityProcessor` |
| `processSilviculture` | C.6b process_silviculture through the RESULTS_ATU core (`AtuStore.add` with the pre-generated id / `change`), planting delete/insert (`Act317Dao`, `AtuStore.refreshActualPlanted`) | `XmlActivityProcessor` |
| `processForestCover` | C.7 process_forest_cover (`FcProcessor`, `ES` audit branch, submitted geometry) then recalc_standards_from_geom (`inbox.AmendmentCopy.recalcStandardsFromGeom`, reused) | `XmlActivityAreaImpl` |

State between the steps (the temp tables) is the work attachment `XmlActivityState`; `spatialActivityIds()` and
`forestCoverSubmitted()` are the phase 10 render targets (§11.1). Messages: validation rules are
`XmlMessage.number(VALIDATION, n, suffix)`; accumulate / process failures are `PROCESSING` literals (the package
handler texts); the forest cover land status error is `XmlMessage.key(..., "Called Package
RESULTS_PROCESS_XML.PROCESS_FOREST_COVER.")`. Process flags: `processedSilvOrDisturbance` for each non-spatial-only
disturbance and every activity row (PX 2393, 2739), `processedForestCover` when the forest cover is not spatial-only
and has polygons (PX 3559), `openingUpdateInd` after each process step when `get_opening_id` found the opening.

Values the contract does not carry are re-derived from the `rst:Opening` DOM exactly as the other accumulate
procedures stored them (`XmlActivityOpening`): opening temp row / gross area, submitted SU net areas, tenure rows
(with the ACCUMULATE_TENURE timber mark lookup), milestone rows; the opening geometry area (rule 255) is read with the
`XmlGeometryReader` into a scratch work. SU labels resolve through `XmlOpeningWork.ssuIdsByLabel`, then
`STOCKING_STANDARD_UNIT`.

## Kept legacy behaviour (register candidates)

| Item | Source |
|---|---|
| 257 gets an always-NULL category (R2): off for 17 bases | AV 458 / 1042 |
| 317 re-raised by the funding check unless the last error was 317; 88 prints the method as the base; 185 (disturbances) shows only the existing count | AV 911-930, 721-731, 1374 |
| validate_disturbance's `sub_cur` is opened before `v_opening_id` is set: without an OpeningDefinition category / org unit are NULL (66 and 256 never fire); with one the opening temp row (category as accumulated, NULL in PROD) wins | AV 1254-1281 |
| Numeric licensee id matched as the ATU id (any base) and replaced by its licensee; fuzzy update fallbacks; activity with any action but U gets a new id, disturbance with an action other than I/U none | XS 2282-2325, 2485-2538 |
| Planting is validated for spatial-only activities, but processing re-tests spatial-only after the activities were inserted, so a new activity with geometry and no objectives / funding / project loses its planting | AV 1411, PX 2906 |
| `validate_trees_tolerance` counts only the current row; DISTINCT planting rows collapse | PLANTING_RSLT 536-547, AV 1439 |
| VALIDATE_MILESTONE runs only when polygons are submitted; 239's text speaks of amalgamation; 170 once per declared row | FV 1943-2077, OpeningCOP |
| 274's category is read after the test (first polygon never), amalgamation branch of RESULTS_DIST_RECORD_COUNT not read (a new opening has no stored category, so 274 cannot fire) | FV 684-702 |
| Disturbance update writes `atu_start_date` and the CBOA id even when NULL | PX 2547-2548 |

## Fixed / changed

| Item | Here |
|---|---|
| E.11 note says 238 always fires for a new opening | `NOT (NULL IN ('APP','FG'))` is NULL: no 238 for a NULL status (code, not the note, is followed) |
| WHEN OTHERS of the packages turned every DB error into a message | Only stale row / duplicate key / NO_DATA_FOUND / TOO_MANY_ROWS map to the package texts; any other database error is rethrown (recoverable, whole file retried) |
| `results_atu` / planting / land status error strings | Rebuilt from the core's `RuleViolation`s as `key[:args];` |
| Temp-column overflow "validations" (WHEN OTHERS on insert) | Not reproduced: the XSD bounds every value |
