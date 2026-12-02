# Forest cover core (phase 6+): the online save and the 320 delete

The shared core for every write to the forest cover tables (`FOREST_COVER`, `FOREST_COVER_LAYER`,
`FOREST_COVER_LAYER_SPECIES`, `FOREST_COVER_NON_MAPPED_AREA`, `FORHEALTH_RSLT`, `FOREST_COVER_GEOMETRY` and the
`*_ARCHIVE` / `*_ARC` history). RESULTS328 (forest cover edit) uses it. It ports legacy `ForestCoverStore.write` (nr-results `data/loader/ForestCoverStore.java`)
and the PL/SQL it drove, **without the temp tables**.

Specs: [legacy/plsql-catalog.md](legacy/plsql-catalog.md) §2.7 "Forest cover" (incl. "Online forest cover save
orchestration", "RESULTS_FOR_COVER_VALIDATION", "RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER") and
"RESULTS_PROCESS_XML.PROCESS_FOREST_COVER (public; ...)"; [legacy/business-rules-java.md](legacy/business-rules-java.md)
§9 and "Forest cover save pipeline"; [legacy/esf-submissions.md](legacy/esf-submissions.md) §6 (accumulate procs) and
Appendix A (error texts). Sources of truth: nr-mof-db `PACKAGE_BODIES/V9.00862` (validation), `V9.00875`
(process), `V9.00904` (accumulate), `V202610091457.23` (320).

Backend package: `ca.bc.gov.nrs.results.api.opening.forestcover` (root package; `view/` and `edit/` are the screens).

## 1. Classes and the legacy routine each one ports

| Class | Legacy | Notes |
|---|---|---|
| `ForestCoverDraft` | the `ForestCover` bean the 321 edit form built | contract with RESULTS328: every polygon of the opening |
| `ForestCoverWriter` / `ForestCoverCoreWriter` | `ForestCoverStore.write` | `@Transactional(MANDATORY)`: accumulate → validate → process |
| `ForestCoverSaveResult` | – | new ids in draft order; `exhibitARequested` |
| `FcAccumulation` | `RESULTS_ACCUMU_POLYGON/NONMAP/LAYER/SPECIES/DAMAGE_TEMP` + `RESULTS_XML_SUBMISSION_TEMP` (`FcContext`) | in memory |
| `FcAccumulator` | `RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON`, `RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON/NONMAP_AREA/LAYER/SPECIES/DAMAGE` | ids, UPPER, SU → SSU id, species order, geometry source |
| `FcValidator` | `RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION` and its helpers (`is_spatial_only`, `is_reserve`, tolerances, `silvi_layer_present`, `is_category_plan`) | returns `FcError`s in legacy order |
| `FcLookups` / `FcCoreDao` | the validation's table reads, `RESULTS_DIST_RECORD_COUNT`, `RESULTS_GET_SPATIAL_RQRD_DATE`, `GET_CUT_BLOCK_GEOMETRY`, the sequences | |
| `FcError` / `FcErrorText` | `INSERT_XML_ERRORS`, `RESULTS_XML_ERRORS.get_formatted_esf_message`, `ForestCoverStore.parseMessage` | catalogue = `results.esf.error.<n>` keys |
| `FcProcessor` | `RESULTS_PROCESS_XML.PROCESS_FOREST_COVER`, `ARCHIVE_FOREST_COVER`, `DELETE_FOREST_COVER`, `RESULTS_FOREST_COVER_ARC_GEOM.ARCHIVE_CURRENT_FOREST_COVER`, `RESULTS_FOREST_COVER_GEOMETRY` add/change/remove | |
| `ForestCoverDeleteService` + `controller/v1/ForestCoverDeleteController` | `Results320ForestCovSummAction.handleDelete`, `RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER` (+ `GET_IMAGE_GUID_LIST`) | `DELETE /api/v1/results/openings/{id}/forest-cover` |

Called from here: `LandStatusService.createLandStatus` (opening.landstatus), `ExhibitASpatial.createForestCoverGeometry`
(geometry), `AuditService`, `StoredObjects`. Not ported: `REMOVE_FC_WITH_LAYERS` (dead code).

## 2. Save: how a screen calls it

```java
@Transactional
public Screen save(long openingId, SaveRequest req, UserContext user) {
  writes.begin(openingId, req.keyCheck(), user);                 // opening write template (docs/opening-writes.md)
  /* screen status locks and form-level field checks (business-rules-java.md "Forest cover (320 / 321 ...)") */
  ForestCoverSaveResult r = forestCover.save(draft, user.userId()); // throws BusinessRuleException on any error
  /* "results.web.warning.save.success", plus ".exhibit.waiting" when r.exhibitARequested() */
  return load(...);
}
```

- Every polygon of the opening goes in the draft: the save replaces the opening's whole forest cover. An **empty
  draft does nothing** (legacy: no polygon, so `v_opening_id` stayed NULL and nothing was archived or deleted; the
  only way to remove all forest cover is the 320 delete).
- `originalForestCoverId` = the polygon's current id (null for a new one). It must be one of the opening's current
  polygons, else `record.modified2` (stale screen, see §5).
- Codes go in as entered; the core upper-cases them where legacy did. Empty strings are NULL.
- Errors: accumulate errors stop at the first one; validation errors all come back, each as
  `results.web.usr.xml-submission.error` = `"{0}."` with the legacy text, e.g.
  `" The polygon area must be included with the submission. Value:  (Polygon: 1)"` (the leading space and double
  spaces are legacy's).
- The opening row is not updated (legacy 321 did not call `UPDATE_AUDIT_INFO`); it is locked `FOR UPDATE` so two
  forest cover saves of one opening serialise.

## 3. Save pipeline (legacy order)

1. **Accumulate** (`FcAccumulator`), per polygon in draft order:
   - geometry source: Exhibit A (`includeExhibitA`: the prime block's `CUT_BLOCK_GEOM`; none →
     `ExhibitA.NoGeometry`, several → `ExhibitA.TooManyRecords`, both stop the save) else the stored geometry of
     `originalForestCoverId`;
   - spatial-only polygon (all attributes blank, spatial present): reuse the existing id by `(opening, polygon no)`
     (several → the legacy ORA-01422 text); otherwise `FC_SEQ`;
   - SU label upper-cased, resolved to the SSU id (submitted standards first, then `STOCKING_STANDARD_UNIT`);
   - polygon codes, NMA / species / damage codes upper-cased; polygon number, NMA id, layer code and the online
     tree species stored as given; numbers rounded to the temp column scale (a value too big for the column = the
     legacy ORA-01438 text);
   - per layer `FCLR_SEQ`, species `species_order` = 1..n in draft order, per damage agent `FR_SEQ`.
2. **Validate** (`FcValidator`): `VALIDATE_FOREST_COVER` (151, 206 or per polygon by id 274, 182, 114, 153, 193, 283,
   115, 116, 117, 118, 302, 152, 204, 119, 120, 324, 121, 123, 124, 125, 126, 127, 128, 130, 131, 158, 205, then 255,
   232) → `VALIDATE_NONMAP_AREA` (202, 200, 201, 203, 130, 131) → `VALIDATE_LAYER` (polygons by number: 329, then per
   layer 301, 135, 129 / 332, 159, 132, 133, 136, 137, 138, 252, 145, 147, 265, 144, 264, 148, 266, 150, 322) →
   `VALIDATE_LAYER_SPECIES` (154, 156, 157, 160, 253, 254, 162, 163, then per layer 155, 161) →
   `VALIDATE_FORHEALTH_RSLT` (164, 165, 166, 167, 168, 192) → `VALIDATE_MILESTONE` (ESF only; not ported, ESF stays).
3. **Process** (`FcProcessor`):
   - spatial-only submission: geometry only;
   - archive when the opening exists and `TRUNC(today) <> TRUNC(MAX(FOREST_COVER.update_timestamp))` (NULL → no
     archive): `FOREST_COVER`, NMA, layers, species, `FORHEALTH_RSLT` (by opening) and the geometry copied with one
     `archive_date = TRUNC(SYSDATE)`, all `INSERT ... SELECT`;
   - insert polygons by id, each after a forced `UPD` audit event "Forest Cover Polygon No. <no> (Id=<id>)" (ESF:
     `ES`, email `Y`, submission id, not forced); `entry_timestamp` = latest land status date (else today),
     `silv_polygon_area = NVL(area, geometry area)`, `net = area - SUM(NMA)`; then NMAs, layers, species
     (renumbered by percent DESC / age / height), damage agents (`observation_date = SYSDATE`);
   - geometry: Exhibit A → `ExhibitASpatial.createForestCoverGeometry`; original → `INSERT ... SELECT` from the old
     row (area / perimeter recomputed, feature class 2067, entry/update = submitter);
   - delete the previous polygons (children, geometry, polygon) and the opening-level damage rows;
   - tree species: leading species of layer I, else 4 / 3 / 2 / 1 (update user/time, revision + 1); then
     `OPENING.prev_tree_spp1_code`;
   - `createLandStatus(opening, submitter)` once; its error rolls the save back.
4. **Exhibit A render**: `ResultsMapImageHandler.processExhibitASpatial(openingId, 0, "FC")` (creates the pending
   `FOREST_COVER_MAP_IMAGE` row via `RESULTS_MAP_IMAGE.InitializeFCImage` and queues the render) is **not done**
   (phase 10). The core only reports `exhibitARequested`.

Audit: no forest cover table has an audit trigger, so the only audit rows are the events (one per polygon on save;
on the 320 delete one per polygon with geometry plus a final one).

## 4. 320 Delete Forest Cover

`DELETE /api/v1/results/openings/{openingId}/forest-cover`, body `{ "keyCheck": TombstoneKeyCheck, "revisionCount":
<OPENING.REVISION_COUNT> }`, 204 on success (legacy then showed `results.web.warning.delete.success`).

Gate: `@webade.can('RESULTS320FORESTCOVSUMMACTION')` (the button has no WebADE grant; legacy enabled it for System
Admin only) and, in the service, `RESULTS_SYSTEM_ADMIN` (403 otherwise, as the 301 Delete). Then, in order:

1. key changed / write fence (`writes.begin`);
2. `revisionCount` (when sent) equals the opening's revision, else `record.modified2`;
3. status not AMG / AMD / DFT / SUB (RESULTS-128) → `results.error.forbidden`;
4. at least one polygon, else `record.modified2` (stale page);
5. s.108: any `SILV_RELIEF_APPLICATION` on the opening's activities → `results.web.warning.delete.fc` (an error);
6. per polygon: damage agents, species, layers, NMAs, geometry (with a `DEL` "Delete forest cover geometry for
   opening id N" event), the polygon; `FOREST_COVER_MAP_IMAGE` and `OPENING_LAND_STATUS` rows of every land status
   day; opening-level `FORHEALTH_RSLT`; `DEL` "Delete forest cover for opening id N". Archives stay;
7. the deleted map images' objects are removed after commit (`StoredObjects.deleteAfterCommit`).

## 5. Kept and fixed behaviour

| Item | Source | Here |
|---|---|---|
| 274 tests the category before reading it: never fires for the first polygon | V9.00862 ~545-560 | Kept |
| `VALIDATE_LAYER` counters not reset per layer: 301 / 135 / 129 repeat per layer, 332 only on layer 1 | V9.00862 ~1240-1320 | Kept |
| 302 prints the re-entry year twice; 150's text names layers it no longer checks | V9.00862; ERR 4.28 | Kept |
| 162 / 163 apply to reserves despite the comment | V9.00862 | Kept |
| `calculate_su` returns NULL (rolled back): 283 always fires on its conditions; no SU derivation on insert | V9.00879 365 | Kept |
| Same-day saves are not archived (`TRUNC(MAX(update_timestamp)) = today`) | V9.00875 3400-3420 | Kept. A second archive on one day cannot hit the archive PKs (`(forest_cover_id, archive_date)` etc.): archived ids are deleted and every save draws new ids, and a same-day save skips the archive |
| Every save renumbers all polygon / layer / damage ids | accumulate procs | Kept |
| Online text shown with its leading space | `parseMessage` | Kept |
| `originalForestCoverId` of another opening / of a polygon replaced by another save: geometry silently copied or lost | 321 ACCUMULATE_POLYGON | **Fixed (R7)**: must be a current polygon of the opening, else `record.modified2` |
| Exhibit A error showed the raw key ("results.web.usr.database.record.ExhibitA.NoGeometry;.") | 321 wrapper + `handleError` | **Fixed**: the key's message |
| `ACCUMULATE_LAYER` error not checked by Java | `ForestCoverStore` 664-672 | **Fixed**: stops like the others |
| Land status error inserted as a formatted ESF text | V9.00875 3700 | Rolls back with the land status key |
| Geometry staged in a temp table before the delete | V9.00875 | Copied after the insert and before the delete (same result; the old row must still exist) |
| 320: S3 images deleted first (before the s.108 check), from a GUID call with the wrong parameter count | `Results320ForestCovSummAction` 208-230 | **Fixed (T5)**: objects of the deleted rows, after commit |
| 320 Delete enabled in the UI only | `Results320ForestCovSummForm` 329-358 | Enforced on the server |

SQL is unverified against Oracle (no database in phase 6).

## 6. XML submission branches (kept, unused)

The core keeps the non-online path legacy's `PROCESS_FOREST_COVER` had for XML submissions: `FcContext` carries the
submission id, date, opening action / category / gross area and the submitted standards, and ESF events use `ES`;
`GeometrySource.SUBMITTED` with `FcAccumulation.submittedGeometries` (written by `FcProcessor.submittedGeometry`);
`FcContext.submittedOpeningRow`. They mirror the legacy PL/SQL ([legacy/esf-submissions.md](legacy/esf-submissions.md)
§6, §9 C.7). The in-app XML upload that called them was removed (December 2026: ESF stays), so only the online path
runs; XML submissions still go through ESF and the legacy packages.
