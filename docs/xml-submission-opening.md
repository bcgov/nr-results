# XML submission: opening area

`ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningAreaService` implements `xml.pipeline.XmlOpeningArea` for the
XML upload that replaces ESF ([xml-submission.md](xml-submission.md)). It ports, statement by statement, the
opening, tenure and amalgamation parts of `RESULTS_XML_SUBMISSION`, `RESULTS_OPENING_VALIDATION` and
`RESULTS_PROCESS_XML`, plus the Java agent's mapsheet lookup. Spec:
[legacy/esf-submissions.md](legacy/esf-submissions.md) §5, §7 D.0-D.6, §9 C.2-C.4b, C.8-C.11.

No SQL here has been run against Oracle. It was written from the PROD dump and is unverified.

## API, in the order the orchestrator calls it

| Method | Legacy | Class |
|---|---|---|
| `resolve` | `VALID_OPENING` with the `GETXML` tombstone; new ids from `O_SEQ` | `XmlOpeningResolver`, `XmlOpeningTombstone` |
| `accumulateOpeningAndTenure` | `ACCUMULATE_OPENING` (with the OpeningDefinition geometry from `XmlGeometryReader`), then `ACCUMULATE_TENURE` for each tenure; stops at the first failure | `XmlOpeningAccumulator` |
| `accumulateAmalgamationAndMapsheet` | `ACCUMULATE_AMALG` for each candidate, then `handleMapsheetInfo` + `SET_MAPSHEET_INFO` (insert or amalgamation with geometry); sets `openingSpatialOnly` | `XmlOpeningAccumulator`, `XmlOpeningMapsheet` |
| `validate` | `VALIDATE_OPENING` (with `CHECK_LICENSEE`), `VALIDATE_AMALG`, `VALIDATE_TENURE`, then `XmlStandardsArea.validate` (D.7/D.8) | `XmlOpeningValidator` |
| `processOpening` | `process_xml_submission` preamble (`get_opening_id`, SUB for a prescription amendment), C.3 `process_user_data`, C.4 `process_opening`, which ends with `XmlStandardsArea.processStandards` | `XmlOpeningWriter` |
| `deriveOpeningGeometry` | C.8 | `XmlOpeningWriter` |
| `processCutBlocksAndMilestoneDates` | C.2 step 6: the CBOA `MAINLINE` loop (`CboaMaintenance.rollUpPrimeChange`), then `update_opening_milestones` (`MilestoneRecalc`) | `XmlOpeningWriter` |
| `processAmalgamation` | C.4b `process_amalg` | `XmlOpeningWriter` |
| `finish` | C.2 opening touch, then the empty-submission check (316); stops auditing | `XmlOpeningWriter` |

Per-opening state that legacy kept in the `RESULTS_ACCUMU_*_TEMP` tables is held in `XmlOpeningState`, a work
attachment. Messages follow the legacy forms:

- `VALID_OPENING` keys are converted to their reference numbers.
- Validation messages use number + suffix.
- Handler texts are literals.
- Step-6 package error strings use the key form with `Called Package RESULTS_PROCESS_XML.PROCESS_XML_SUBMISSION.`.

Configuration: `results.xml.bcgs-grid-table` (default `WHSE_BASEMAPPING.BCGS_20K_GRID`, read through the
application datasource; empty disables the lookup), `results.xml.bcgs-grid-geometry-column` (`GEOMETRY`) and
`results.xml.bcgs-grid-map-tile-column` (`MAP_TILE`).

## Kept on purpose (legacy behaviour)

- **R1**: the submitted opening category is discarded, as in PROD. New openings become `FTML`, and the category
  rules (57, 279, 48-56, 181, 58/61) never fire. The switch is `XmlOpeningAccumulator.KEEP_SUBMITTED_CATEGORY`.
- **S2**: `CHECK_LICENSEE` checks only the last tenure row, and uses the user's client.
- One shared `cutBlock` for the timber-mark and tenure keys, so rule 177 cannot fire. With both keys, the block is
  dropped from the tombstone lookup.
- Leading zeros of the grid are not stripped in the lookup, but are stripped on store.
- An insert with an unknown OpeningId gets error 42.
- Variables are not reset between tenure rows (64, 66), and the dead rules (59, 60, 175) are kept.
- A NULL action skips 58, 70 and 229.
- The ES audit event is written with details off for the INSERT of a new opening.
- `create_amendment` runs with `p_esf_submission TRUE`. This adds the SUB "(esf)" event, through a new public
  `Ssu310Service.createAmendment(id, user, true)`.
- **R8**: opening numbers are still MAX+1 per mapsheet, and the first gap after 9999.
- Step 6 runs every step whatever the earlier messages. Amalgamation runs only without messages. A
  `process_xml_submission`-level exception (invalid FC geometry in C.8) skips amalgamation, the touch and 316.

## Fixed

- **R8 locking**: the mapsheet's OPENING rows are locked (`SELECT ... FOR UPDATE`) before the MAX is read.
  Remaining gap: the first number on a mapsheet with no opening has no row to lock.
- **T1**: legacy's validation-only call never posted, so it always reported 316. Here a validation-only run posts and
  is then rolled back, so 316 appears only when a real post would report it.
- A candidate with only an `openingID` no longer fails. Legacy threw a Java NullPointerException.
- **R7**: an OPENING_GEOMETRY change matching 0 rows is reported as "record modified". Legacy ignored the
  package's error flag.

## Differences forced by the platform

- `clean_gaps` is rebuilt in SQL, and its result is not verified. It fills interior rings under 50 m²: the union
  without inner rings, minus the union, is split into parts and the small parts are unioned back in. Legacy forced
  gtype 2003 and SRID 1000003005.
- `results_isnumeric` is replaced by `VALIDATE_CONVERSION(... AS NUMBER) = 1`.
- `Sil_Get_Sb_Fund_Ind` (not in the repos) is assumed to be `HARVEST_SALE.SB_FUND_IND`.
- The BCGS tile with the largest intersection area is computed in SQL, and ties are broken by tile code. Legacy
  computed it with JTS over a separate warehouse connection.
