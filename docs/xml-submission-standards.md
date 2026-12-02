# XML submission: stocking standards and milestones

Phase 9 (STANDARDS area). Package `ca.bc.gov.nrs.results.api.xml.standards`, bean `XmlStandardsAreaImpl`, which implements `xml.pipeline.XmlStandardsArea`. Spec: `docs/legacy/esf-submissions.md` §6, §7 D.7-D.10 and §9 C.5 / C.8b. All SQL is unverified against Oracle.

## API (called by the orchestrator and the opening area)

| Method | Legacy | Notes |
|---|---|---|
| `accumulateStandards` | ACCUMULATE_STANDARDS, then `_LAYER` / `_LAYER_SPP` for each SU that has a `StandardsAmendment` | Only runs when an `OpeningDefinition` is present. Fills `ssuIdsByLabel` (UPPER label → SSU id) and `standardsSpatialOnly`. Ids come from `ssu_seq`, `se_seq` and `sl_seq` unless an existing SU or layer matches. Every feature's GML is read first, as the agent did at parse time. |
| `accumulateMilestones` | ACCUMULATE_MILESTONE (PROD, with the extent-feasible indicator) | Also sets `hasMilestoneDeclaration`. |
| `validate` | VALIDATE_STANDARDS, then VALIDATE_MILESTONES | Called by the opening area inside OPENING_VALIDATION. |
| `processStandards` | process_standards | Called by the opening area inside C.4. Does nothing when `processAborted` is set. |
| `processMilestones` | process_milestone | Does nothing when `processAborted` is set. |

The rows that legacy kept in the `RESULTS_ACCUMU_*` temp tables are held in the private attachment `XmlStandardsState`.

## Classes

| Class | Role |
|---|---|
| `XmlStandardsDom` | Reads the DOM. |
| `XmlStandardsAccumulator` | Accumulation. |
| `XmlStandardsRules` | `is_site_plan`, `intention_is_update_only`, `true_action_code`, `standard_spatial_only`. Each one reads the database at the moment it is called, as legacy did. |
| `XmlStandardsEdits` | `edit_standard`, `edit_standard_amd`, `edit_standard_obligation`, `edit_ssid` and `regen_no_regen_edit`. |
| `XmlStandardsLayerEdits` | Layer and species `validate_submission`. |
| `XmlStandardsValidator` | D.7. |
| `XmlMilestoneValidator` | D.8. |
| `XmlStandardsProcessor` | C.5. |
| `XmlMilestoneProcessor` | C.8b. |
| `XmlStandardsDao` | All SQL. |

These existing ports are reused:

- `EditSsid` and `ValidateBgc`
- `Su311Dao` (regime facts, FSP list, FG declared, `removeSu`, rationale comment)
- `Su311LayerDao` (layers created from the regime, or with no regime)
- `Su311MilestoneDao` (`derive`, `regenNoRegenEdit`, `createMilestones`, `updateSuMilestones`, `removeSu`)
- `Su311ArchiveDao` (`createAmendmentHistory`, and `archive` with the submission id)
- `MilestoneDeclaration` (`declareEdits` in its ESF form, `declareSuFg`, `insertComment`)
- `GeoAudit`
- `AuditService`

## What was kept from legacy

- **Statement order.** process_standards runs in this order: audit code, deletion of omitted SUs (319 when any FG is declared), then per SU sorted by label (SSU, milestones, `ES` regime-change audit, rationale comment, ecology, layers and species, geometry), then the history snapshot. A prescription amendment writes only the `_AMD` tables. The cursor facts are read once, when the loop starts.
- **Audit codes.** AMD, SPA (with amendment history), MIN, VAR, UPD (a site plan `U`), COR, and 197.
- **Re-evaluated update-only.** Update-only is evaluated again inside the SU loop, as legacy did.
- **Validation-time audit events.** `edit_standard` writes its FRPA 197 and regime-change audit events during validation, and error 318.
- **Rules that never fire stay off** (register R5):
  - E4 and E16 (`p_audit_mode` is always NULL)
  - 241 (`calculate_su` is always NULL in PROD)
  - the regen_no_regen Y→N branch
  - 325
- **Known quirks, reproduced:**
  - error 221 shows only the max value
  - species existence is checked with `preferred_ind`
  - the layer error text names the `_SPP` procedure
  - the obligation is derived only for prescription amendments
  - the FG status change happens before the FG due-date error
  - `extent_feasible_declared_ind` is written as submitted, with no NVL
  - every milestone the submission creates gets `'N'`

## What was fixed or changed

- **Stale writes (R7).** A keyed write that matches no row (SSU, ecology, layer or species, live or AMD) now rejects the opening: "The record in table T has been previously modified by another user." Legacy dropped these silently.
- **`edit_ssid` at process time is not re-run.** Its errors went to a table that nobody read afterwards.
- **Temp-column overflows.** These were legacy's implicit validations. They are reproduced only for the VARCHAR2 BYTE limits that the XSD does not cover: data-quality comment 255, rationale 2000 bytes, milestone comment 2000 bytes, `submitted_by` 30. They produce the ORA-12899 text.
- **Missing `preferredSpeciesInd`.** Legacy threw a NullPointerException in the agent. It is now treated as 'N'.
