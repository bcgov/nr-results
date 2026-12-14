# RESULTS legacy: business rules implemented in Java

Source analysed: `nr-results/source/ear/src/main` (Struts 1.x / WebADE, about 223k LOC Java). Unless stated otherwise, the `file:line` references are relative to `source/ear/src/main/java/`. Message texts come from `source/ear/src/main/resources/ApplicationResources.properties` and `webapp/WEB-INF/errors.properties`. Companion documents cover screens and PL/SQL and are produced separately.

## Contents
1. [Key findings for the rewrite](#key-findings-for-the-rewrite)
2. [Domain model and DTO-to-table mapping](#domain-model-and-dto-to-table-mapping)
3. [Validation rules](#validation-rules)
4. [Status transitions, authorization, edit locks and concurrency](#status-transitions-authorization-edit-locks-and-concurrency)
5. [Calculations and derivations](#calculations-and-derivations)
6. [Integrations](#integrations)
7. [Batch and scheduled jobs](#batch-and-scheduled-jobs)
8. [Database access inventory](#database-access-inventory)
9. [Consolidated list of ambiguous rules and suspected legacy bugs](#consolidated-list-of-ambiguous-rules-and-suspected-legacy-bugs)

## Key findings for the rewrite

- **Java holds very little domain logic. Most rules live in PL/SQL.** Every read and write goes through a PL/SQL package. There is no direct SQL apart from `ALTER SESSION SET NLS_NUMERIC_CHARACTERS='.,'` and an unused debug `select *` in `results/data/loader/TableDump.java:38`. Areas (NAR, gross, net), milestone due dates, status changes, revision-count checks, audit columns and history rows are all computed or written in PL/SQL. The new app can't re-implement these rules from the Java code. Take them from the PL/SQL catalogue.
- **What Java does own:**
  - Form validation (the generic validator framework plus the `*ValidationManager` classes).
  - Button and field enablement, which is the edit-lock and ownership logic (`results/biz/*ButtonManager`, `*FieldManager`, `BaseButtonManager.getOpeningSecurity`).
  - Server-side authorization: the Struts path plus the button label is checked against WebADE actions.
  - A few calculations, such as the 317 planted-total caps (NAR x 3000 for PL, 99,999 for DS) and the 335 NAR total.
  - Attachment rules (4 MB on 401, at most 5 FRPA attachments, file names truncated to 50 characters, S3/MinIO storage).
  - JMS map-render requests and email notifications.
  - One in-app scheduled job (`NotificationTask`).
- **Errors come from PL/SQL as text, not exceptions.** PL/SQL returns errors in `P_ERROR_MESSAGE` as `key[:p1,p2]~E|~W|~M` tokens separated by `;`. Java resolves each key against the resource bundle. Most screens treat `~W` warnings as blocking. To reproduce the exact messages, the new app needs the same keys and texts.
- **Audit triggers rely on session context.** They only record changes when the PL/SQL auditing session values are set (see the Domain section). Writing tables directly without setting them produces an empty or mis-attributed audit trail.
- **Optimistic locking uses `revision_count`.** Java carries it in session-scoped forms and hidden fields. PL/SQL compares it (`... AND revision_count = p_revision_count`) and increments it. There is no pessimistic locking and no Struts token, so double-submit protection is JavaScript only.

## Domain model and DTO-to-table mapping

This section maps the legacy Java DTOs to the PL/SQL parameters they bind to, and from there to the Oracle tables and columns. The Spring Boot rewrite needs the third column to read and write the tables directly.

**Citation conventions**
- Java paths are relative to `source/ear/src/main/java/` (for example `ca/bc/gov/mof/results/data/beans/TombstoneBean.java:12`).
- DB paths are relative to `nr-results/database/` (for example `ddl/pkg/RESULTS_ATU.PKS:2691`).
- **The DDL folder has no `CREATE TABLE` scripts.** Table and column names come from the package bodies (`ddl/pkg/*.PKS` holds both spec and body), the audit triggers (`ddl/trg/*`), the object types (`ddl/typ/*`) and the views (`ddl/vw/*`).

**Confidence levels** used in the `table.column` cells:
- **H**: confirmed by an `INSERT`, `UPDATE` or `SELECT` in a package body, a trigger, or a type.
- **M**: the parameter name matches a confirmed column, but the write path was not traced.
- **L**: inferred, or the value is derived.

---

### 0. Cross-cutting mechanics (read first)

#### 0.1 How beans bind to PL/SQL

| Mechanism | Where | Notes |
|---|---|---|
| **Generic "numbered screen" packages**: `RESULTS_nnn_xxx.MAINLINE(P_ACTION, ...)` | descriptors in `ca/bc/gov/mof/results/data/pkgdefinitions/Results*.java` (`new Parameter("P_X", DataAccessInt.VARCHAR, PARAM_INOUT, null)`); executor in `ca/bc/gov/mof/sil/webade/db/DataAccessImpl.java:60-160` | <ul><li>Every parameter is a VARCHAR declared `IN OUT`.</li><li>The call string is built as `call PKG.PROC(?,?,...)`.</li><li>A REF CURSOR, if present, is always the **last** parameter.</li><li>`P_ACTION` selects the operation inside the package (`GET`, `SAVE`, `DELETE`/`REMOVE`, `SUBMIT`, `APPROVE`, ...).</li></ul> |
| **Bean naming convention** | for example `ca/bc/gov/mof/results/data/beans/Results316DisturbRsltsBean.java:11-76` | <ul><li>"Header" fields named `p_<param>` map 1:1 to `P_<PARAM>`.</li><li>"Item" fields named `<column>` (lowercase, no `p_`) map 1:1 to cursor column aliases.</li><li>Each cursor row becomes an item bean through `headerBean.addItem(itemBean)`.</li></ul> |
| **Cursor → bean adaptors** | `ca/bc/gov/mof/results/data/adaptors/*JDBCAdaptor.java` (for example `Results321SubLayerBeanJDBCAdaptor.java:41-49`) | Each adaptor does `itemBean.setX(rs.getString("X"))`, so the cursor alias is the contract. Most aliases equal real column names. Derived aliases such as `*_DESC`, `*_IND` and `TOTAL_*` are computed in PL/SQL. |
| **Direct `CallableStatement` managers** | `ca/bc/gov/mof/results/data/manager/*DataManager.java` | <ul><li>Parameters are bound **by position**, and the position order is the contract.</li><li>Cursor columns are read by name.</li><li>These managers are used for 313/314/317/505/520/521/525/530/531 and for the FRPA attachment calls.</li></ul> |
| **Oracle STRUCT / VARRAY** | `ca/bc/gov/mof/results/db/struct/*`, `.../db/array/*` | See §0.3. |
| **Generic Oracle STRUCT → bean helper** | `ca/bc/gov/mof/sil/common/util/SilBeanUtils.java:138-172` | Matches struct attribute names (lower-cased) against `bean.getDBFieldMap()`, then calls `BeanUtils.copyProperty`. Example map: `TombstoneBean.java:803-844`. |
| **BLOB parameters** | `ca/bc/gov/mof/results/data/BlobStoredProcedure.java:25`, `BlobDataAccessImpl.java:31` | Variant of the generic executor used when a descriptor declares `DataAccessInt.BLOB` (401 attachments, 335 map image). |

#### 0.2 Audit columns, revision count and optimistic locking

- **Every bean field is a `String`.** Numbers and dates go to PL/SQL as VARCHAR2, and PL/SQL converts them:
  - Dates are converted with `sil_date_conversion.convert_to_date(p,'Y')` and `convert_to_char`.
  - The display format is `YYYY-MM-DD`, with `YYYY-MM-DD HH:MI:SS AM` for `UPDATE_TIMESTAMP` (`ddl/pkg/RESULTS_301_OPENING_INQUIRY.pks:520`).
- **Base class.** `ca/bc/gov/mof/results/data/beans/ResultsAbstractDataBean.java:17-21` holds `entryTimeStamp`, `entryUserId`, `updateTimeStamp`, `updateUserId` and `revisionCount`. Setters trim the value and turn null into `""`. The non-numbered beans use these fields (ActivityBean, ProjectBean, StandardsBean, StandardsUnitBean, TreatmentRegime, PlantingStockBean, ...).
- **Numbered beans** use explicit parameter fields instead:
  - `p_update_userid` and `p_revision_count` are always present.
  - Some beans carry several revision counts, one per table touched:
    - `p_revision_count_ssu` → STOCKING_STANDARD_UNIT
    - `p_revision_count_se` → STOCKING_ECOLOGY
    - `p_revision_count_op` / `p_opening_revision_count` → OPENING
    - `p_revision_count_ssua` → STOCKING_STANDARD_UNIT_AMD
    - `p_revision_count_pr` → PLANTING_RSLT
    - 201 uses `p_op_revision_count`, `p_cboa_revision_count` and `p_ssu_revision_count`.
  - Field locations: `Results310StockingStdsBean.java:65-68`, `Results312SsAmendRqstBean.java:58-64`, `Results317MntActRsltsBean.java:106-108`, `Results201InboxSrchBean.java`.
- **Who sets the update user.** The Java layer sets `UPDATE_USERID` to the WebADE user name (`user.getName()`, for example `ca/bc/gov/mof/results/biz/standards/StandardsManager.java:62`, `ActivityDataManager.java:348`).
- **What PL/SQL sets.**
  - `ENTRY_*` and `UPDATE_TIMESTAMP` are set to `SYSDATE` in the packages.
  - `REVISION_COUNT` starts at 1 on insert and becomes `REVISION_COUNT + 1` on update.
  - **Every update is guarded by `AND revision_count = p_revision_count`** (146 occurrences of `revision_count + 1` in the pkgs). Examples: `ddl/pkg/RESULTS_ATU.PKS:2598-2604`, `ddl/pkg/RESULTS_OPENING.PKS:556-561`.
  - A row-count of 0 is reported as a concurrency error in `P_ERROR_MESSAGE`.
  - **The rewrite must replicate this as JPA `@Version`-style checking on `REVISION_COUNT`.**
- **Errors.** Errors come back as text in `P_ERROR_MESSAGE` and never as SQL exceptions. Java treats a non-empty value as failure (for example `ActivityDataManager.java:206-209`).
- **Standard audit columns.** Almost every table has `ENTRY_USERID`, `ENTRY_TIMESTAMP`, `UPDATE_USERID`, `UPDATE_TIMESTAMP` and `REVISION_COUNT` (see the INSERT lists cited per entity below). Exceptions:
  - Link tables (`*_COMMENT_LINK`) and `FOREST_COVER_NON_MAPPED_AREA` (which has `REVISION_COUNT` only) do not have the full set.
  - `RESULTS_AUDIT_EVENT` / `RESULTS_AUDIT_DETAIL` have only `ENTRY_*`.
  - BLOB content tables (`*_ATTACH_CONTENT`, `*_ATTACH_FILE`) have no audit columns.

#### 0.3 Oracle object types (STRUCT/ARRAY) used by Java

All are referenced with the schema prefix `THE.`.

| Oracle type | Kind | DDL | Java wrapper | Attribute → bean property (positional unless noted) |
|---|---|---|---|---|
| `RESULTS_TOMBSTONE_OBJ` | OBJECT, 38 × VARCHAR2(100) | `ddl/typ/RESULTS_TOMBSTONE_OBJ.TYP` | `ca/bc/gov/mof/results/db/struct/TombstoneFactory.java:37` (`NUM_ATTRIBUTES=38` :38) | <ul><li>`ORG_UNIT_NO…USER_ORG_UNIT_NO` ↔ `TombstoneBean.p_org_unit_no…p_user_org_unit_no` (`TombstoneBean.java:12-50`).</li><li>Java→DB is positional (`toStruct`).</li><li>DB→Java is by name via `SilBeanUtils` and the `dbFieldMap` (`TombstoneBean.java:803-844`).</li><li>`p_opening_gross_area` is **not** in the type. It is returned as a separate OUT parameter (`ActivityDataManager.java:200,262`).</li></ul> |
| `RESULTS_PLANTING_STOCK_OBJ` | OBJECT | `ddl/typ/RESULTS_PLANTING_STOCK_OBJ.typ` | `ca/bc/gov/mof/results/db/struct/PlantingStockFactory.java:66` (`NUM_ATTRIBUTES=18` :67; `toStruct` :94-117) | `ACTIVITY_TREATMENT_UNIT_ID, RESULTS_IND, PLANT_RSLT_SEQ_NO, SILV_TREE_SPECIES_CODE, SILV_TREE_SPECIES_DESC, NUMBER_PLANTED, PLANTED_NO_BEYOND_XFER_LIMIT, CLIMATE_BASED_SEED_XFER_IND, BID_PRICE_PER_TREE, SEEDLOT_NUMBER, VEG_LOT_ID, REQUEST_SKEY, ITEM_ID, REVISION_COUNT, SPAR_REQUEST_ID, SEEDLING_CONTAINER_CODE, SEEDLING_STOCK_AGE_CODE, SEEDLING_STOCK_TYPE_CODE` → PlantingStockBean (`dbFieldMap` :397-415). **The repo DDL type has only 17 attributes; it lacks `CLIMATE_BASED_SEED_XFER_IND`. The Java (18 attributes, :105) is authoritative.** |
| `RESULTS_PLANTING_STOCK_VAR` | VARRAY(100) of above | `ddl/typ/RESULTS_PLANTING_STOCK_VAR.typ` | `ca/bc/gov/mof/results/db/array/PlantingStockArrayFactory.java:33` | ↔ `ActivityBean.plantingStockArray` (`ArrayList<PlantingStockBean>`, `ActivityBean.java:103`). |
| `RESULTS_STCKNG_EVENT_HIST_OBJ` | OBJECT (14 attributes) | `ddl/typ/RESULTS_STCKNG_EVENT_HIST_OBJ.TYP` | `ca/bc/gov/mof/results/db/struct/StockingEventStructWrapper.java:37` | `STOCKING_EVENT_HISTORY_ID→stockingEventHistoryId, OPENING_AMENDMENT_ID→amendmentId, RESULTS_AUDIT_ACTION_CODE→actionCode, OPENING_AMENDMENT_NUMBER→amendmentNumber, NUMBER_OF_SUS→suCount, TOTAL_NAR→totalNAR, SUBMITTED_USERID→submittedByUserId, RESULTS_SUBMISSION_ID→esfSubmissionId, AMEND_EVENT_TIMESTAMP→amendmentEventTimestamp, ENTRY_USERID→approvedByUserId, ENTRY_TIMESTAMP→approvedDate, REVISION_COUNT, OPENING_ID, RESULTS_ACTION→actionDescription`. Note that ENTRY_* is reused as "approved by/date". The Java constant `NUM_ATTRIBUTES=23` (:28) is unused or stale. |
| `RESULTS_STCKNG_HIS_DETAILS_OBJ` | OBJECT (31 attributes, the last is a VARRAY) | `ddl/typ/RESULTS_STCKNG_HIS_DETAILS_OBJ.TYP` | `ca/bc/gov/mof/results/db/struct/StandardsUnitStructWrapper.java:32` | Maps in order to `StandardsUnitBean` (stockingEventHistoryId, stockingStandardUnitId, suId←STANDARDS_UNIT_ID, standardsRegimeId, netArea, maxSoilDisturbance←MAX_ALLOW_SOIL_DISTURBANCE_PCT, varianceInd, regen/noRegen/freeGrowing offsets, amendmentRationaleComment, entry/update/revision, standardsRegimeName←REGIME_NAME, expiryDate, standardsObjective, geographicDescription, BGC zone/subzone/variant/phase). **BEC mapping:** `BEC_SITE_SERIES→becSiteSeriesCd`, `BEC_SERAL→becSeral`, `BEC_SITE_TYPE→becSiteSeriesPhaseCd`. The last attribute `RESULTS_STCKNG_LYR_ARC` is a VARRAY, placed into `layers[]` by layer code (:205-214). |
| `RESULTS_STCKNG_LYR_ARC_OBJ` / `_VAR` (VARRAY(5)) | OBJECT | `ddl/typ/RESULTS_STCKNG_LYR_ARC_OBJ.TYP`, `..._VAR.TYP` | `ca/bc/gov/mof/results/db/struct/StandardsLayerStructWrapper.java:32` | `STOCKING_LAYER_ID→layerId, STOCKING_LAYER_CD→layerCode, TARGET_STOCKING, MIN_HORIZONTAL_DISTANCE→minHorizontal, MIN_PREF_STOCKING_STANDARD→minPreferred, MIN_POST_SPACING, MAX_POST_SPACING, MAX_CONIFER→maxConiferous, HGHT_RELATIVE_TO_COMP→relativeHeight, TREE_SIZE_UNIT_CODE, RESIDUAL_BASAL_AREA, MIN_STOCKING_STANDARD`, then a species VARRAY (:111). |
| `RESULTS_STKNG_LYR_SPCS_ARC_OBJ` / `_VAR` (VARRAY(100)) | OBJECT | `ddl/typ/RESULTS_STKNG_LYR_SPCS_ARC_OBJ.TYP` | `ca/bc/gov/mof/results/db/struct/StandardsSpeciesStructWrapper.java:31` | `SILV_TREE_SPECIES_CD→speciesCode, SILV_TREE_SPECIES→speciesDesc, MIN_HEIGHT, PREFERRED_IND`. |

Struct usage:
- **317** (activity GET/SAVE, tombstone plus planting VARRAY): `ActivityDataManager.java:126-262`, `:290-351`.
- **313** (stocking-standard history list, tombstone): `StandardsUnitDataManager.java:68-109`.
- **314** (history detail): `StandardsUnitDataManager.java:153-200`. Uses a tombstone, two `RESULTS_STCKNG_EVENT_HIST_OBJ` (base and compare) and two `RESULTS_STCKNG_HIS_DETAILS_OBJ` (base and compare).
- **PL/SQL spec signatures:** `ddl/pkg/RESULTS_317_MNT_ACT_RSLTS.PKS:57,112`, `ddl/pkg/RESULTS_313_STOCKING_STD_HIS.PKS:30`, `ddl/pkg/RESULTS_314_STCKNG_STD_HIS_DET.PKS:33`.

#### 0.4 The "Tombstone" (opening header) parameter block

Nearly every opening-scoped screen package (108, 301, 305, 310, 311, 312, 315, 316, 317, 320, 321, 325, 329, 330, 345, 401, 521) starts with the same 38 parameters after `P_ACTION`. Java mirrors them in `TombstoneBean` / `Tombstone` (`ca/bc/gov/mof/results/data/beans/TombstoneBean.java:12-51`); every `ResultsNNN…Bean` duplicates them.

**`P_NEW_*` vs plain parameters.** The `P_NEW_*` parameters are the **search key the user typed**. The plain parameters are the **resolved opening** returned by PL/SQL. User context comes in through `P_USER_IS_MINISTRY_IND`, `P_USERID`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE` and `P_USER_ORG_UNIT_NO`. These drive row-level visibility in `RESULTS_TOMBSTONE` (`ddl/pkg/RESULTS_TOMBSTONE.PKS:1155-1235`):

1. A client user can see an opening only if it holds one of these roles on the **prime** licence (`CUT_BLOCK_OPEN_ADMIN.OPENING_PRIME_LICENCE_IND='Y'`):
   - **R**: `CUT_BLOCK_CLIENT` with `CUT_BLOCK_CLIENT_TYPE_CODE='R'`.
   - **O**: `CUT_BLOCK_CLIENT` with `CUT_BLOCK_CLIENT_TYPE_CODE='O'`.
   - **A**: `FOREST_FILE_CLIENT` with `FOREST_FILE_CLIENT_TYPE_CODE='A'`.
2. The 'A' role is checked only if no 'R' or 'O' row exists.
3. If no role matches, every OUT value is nulled.

| Tombstone param / `TombstoneBean` field | Source column (`ddl/pkg/RESULTS_TOMBSTONE.PKS:887-940`) | Conf |
|---|---|---|
| `P_ORG_UNIT_NO` / `p_org_unit_no` | `OPENING.ADMIN_DISTRICT_NO` (the "district" org unit; FK to `ORG_UNIT.ORG_UNIT_NO`) | H |
| `P_OPENING_STATUS_CODE` / `_DESC` | `OPENING.OPENING_STATUS_CODE`; `OPENING_STATUS_CODE.DESCRIPTION` | H |
| `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE` | `FOREST_FILE_CLIENT.CLIENT_NUMBER`, `.CLIENT_LOCN_CODE` (type 'A' of the prime licence's file) | H |
| `P_CLIENT_NAME` | `V_CLIENT_PUBLIC.CLIENT_NAME` | H |
| `P_OPENING_NUMBER_1` | `LPAD(OPENING.MAPSHEET_GRID,3) \|\| OPENING.MAPSHEET_LETTER` | H |
| `P_OPENING_NUMBER_2` | `LPAD(OPENING.MAPSHEET_SQUARE,3,'0')` | H |
| `P_OPENING_NUMBER_3` | `MAPSHEET_QUAD \|\| '.' \|\| MAPSHEET_SUB_QUAD` (null if quad is null) | H |
| `P_OPENING_NUMBER_4` | `LPAD(OPENING.OPENING_NUMBER,4)` | H |
| `P_OPENING_ID` | `OPENING.OPENING_ID` (surrogate PK) | H |
| `P_LICENSEE_OPENING_ID` | `OPENING.LICENSEE_OPENING_ID` | H |
| `P_FOREST_FILE_ID`, `P_CUTTING_PERMIT_ID`, `P_TIMBER_MARK`, `P_CUT_BLOCK_ID` | `CUT_BLOCK_OPEN_ADMIN.*` of the prime licence row | H |
| `P_EXHIBIT_A_AREA` | `RESULTS_GET_EXHIBIT_A_AREA(opening_id)` (`ddl/fnc/RESULTS_GET_EXHIBIT_A_AREA.FNC`), staged in temp column `PLANNED_GROSS_BLOCK_AREA` | H (derived) |
| `P_DISTURBANCE_GROSS_AREA` | `SUM(CUT_BLOCK_OPEN_ADMIN.DISTURBANCE_GROSS_AREA)` (`RESULTS_TOMBSTONE.PKS:116-129`) | H (derived) |
| `P_NAR_AREA` | `RESULTS_OPENING.GET_NAR_AREA`, which is `SUM(STOCKING_STANDARD_UNIT.NET_AREA)` (`RESULTS_OPENING.PKS:~530`) | H (derived) |
| `P_FOREST_COVER_AREA` | `SUM(FOREST_COVER.SILV_POLYGON_AREA)` (`RESULTS_TOMBSTONE.PKS:138-152`) | H (derived) |
| `P_OPENING_GROSS_AREA` (not in the struct) | `CUT_BLOCK_OPEN_ADMIN.OPENING_GROSS_AREA` (prime row) | M |

**Reverse parse of the opening number** (`RESULTS_OPENING.parse_opening_mapsheet`, `ddl/pkg/RESULTS_OPENING.PKS:678-727`):

| Input part | Processing | Column(s) written |
|---|---|---|
| Part 1 | left-pad to 4; first 3 chars with leading zeros trimmed, left-padded with spaces | `MAPSHEET_GRID` |
| Part 1 | 4th char | `MAPSHEET_LETTER` |
| Part 2 | `LPAD(.,3,'0')` | `MAPSHEET_SQUARE` |
| Part 3 | char 1 | `MAPSHEET_QUAD` |
| Part 3 | char 3 | `MAPSHEET_SUB_QUAD` |
| Part 4 | leading zeros trimmed, then `LPAD(.,4,' ')` | `OPENING_NUMBER` |

When part 4 is present, `MAPSHEET_QUAD` and `MAPSHEET_SUB_QUAD` default to '0'.

---

### 1. Entity relationship overview

```
ORG_UNIT 1──n OPENING (ADMIN_DISTRICT_NO, also GEO_DISTRICT_NO)
OPENING 1──n CUT_BLOCK_OPEN_ADMIN (exactly one OPENING_PRIME_LICENCE_IND='Y')  ──> CUT_BLOCK(cb_skey) ──> FOREST_FILE_CLIENT / CUT_BLOCK_CLIENT (licensee/obligation holder)
OPENING 1──n STOCKING_STANDARD_UNIT (SSU) ──n:1 STANDARDS_REGIME
        SSU 1──1 STOCKING_ECOLOGY (BEC)       SSU 1──0..5 STOCKING_LAYER (codes I,1,2,3,4) 1──n STOCKING_LAYER_SPECIES
        SSU 1──2..3 STOCKING_MILESTONE (PH + RG + FG when REGEN_OBLIGATION_IND='Y'; PH + NR otherwise)
        SSU 1──0..1 STOCKING_STANDARD_GEOMETRY
        SSU / ECOLOGY / LAYER / SPECIES each have *_AMD (pending amendment) and *_ARCHIVE (per STOCKING_EVENT_HISTORY) copies
OPENING 1──n ACTIVITY_TREATMENT_UNIT (ATU; disturbances are ATUs with SILV_BASE_CODE='DN')
        ATU n──0..1 CUT_BLOCK_OPEN_ADMIN (disturbance → tenure)    ATU n──0..1 SILVICULTURE_PROJECT
        ATU 1──n PLANTING_RSLT (RESULTS_IND N=planned, Y=actual)   ATU 1──0..1 ACTIVITY_TREATMENT_GEOMETRY / ACTIVITY_TU_MAP_IMAGE
OPENING 1──n FOREST_COVER (polygon; optional FK to SSU) 1──n FOREST_COVER_LAYER 1──n FOREST_COVER_LAYER_SPECIES
        FOREST_COVER 1──n FOREST_COVER_NON_MAPPED_AREA;  FOREST_COVER_LAYER 1──n FORHEALTH_RSLT (damage agents)
        FOREST_COVER 1──0..1 FOREST_COVER_GEOMETRY;  *_ARCHIVE copies keyed by ARCHIVE_DATE
OPENING 1──n OPENING_LAND_STATUS (per OPENING_LAND_STATUS_DATE)
OPENING 1──n OPENING_ATTACHMENT (BLOB ATTACHMENT_DATA)
OPENING 1──n OPENING_AMENDMENT_HISTORY;  OPENING 1──n STOCKING_EVENT_HISTORY
OPENING (new, status AMG) 1──1 OPENING_AMALGAMATION 1──n AMALGAMATED_OPENING (source openings, one PRIMARY_OPENING_IND='Y')
ATU (disturbance) 1──n SILV_RELIEF_APPLICATION 1──n SILV_RELIEF_ATU_REGIME; 1──n RESULTS_FRPA_ATTACHMENT 1──1 RESULTS_FRPA_ATTACH_CONTENT
SILVICULTURE_COMMENT n──1 via link tables: OPENING_COMMENT_LINK | STOCKING_COMMENT_LINK | STOCKING_MILESTONE_CMT_LINK | ACTIVITY_TU_COMMENT_LINK | SILV_PROJECT_COMMENT_LINK
RESULTS_AUDIT_EVENT 1──n RESULTS_AUDIT_DETAIL (column-level diffs; populated by ddl/trg/RESULTS_*_AR_IUD_TRG)
TREATMENT_REGIME 1──n TREATMENT_REGIME_ACTIVITY;  SILVICULTURE_PROJECT 1──n ATU
STANDARDS_REGIME 1──n STANDARDS_REGIME_LAYER 1──n STANDARDS_REGIME_LAYER_SPECIES; 1──n STANDARDS_REGIME_SITE_SERIES / _ORG_UNIT / _CLIENT / _ATTACHMENT(1──1 _ATTACH_FILE)
```

**Opening status codes** seen in the PL/SQL:

| Code | Meaning |
|---|---|
| DFT | draft |
| SUB | submitted |
| APP | approved |
| AMD | amendment pending |
| AMG | amalgamation pending |
| FG | free growing |
| RET | retired |

The inbox labels these as 'Opening', 'Amalgamate' and 'Amendment' (`ddl/pkg/RESULTS_201_INBOX_SRCH.PKS:232`).

---

### 2. Opening (301 inquiry, 302 add opening)

**Java:**
- `Results301OpeningInquiryBean` (`ca/bc/gov/mof/results/data/beans/Results301OpeningInquiryBean.java`, audit fields :92-94)
- `Results302AddOpeningBean`
- `TombstoneBean`

**Packages:** `Results301OpeningInquiry.java:18` (MAINLINE, 103 params) and `Results302AddOpening.java:18`. **Table:** `OPENING` (INSERT column list `ddl/pkg/RESULTS_OPENING_AMALGAMATION.PKS:340`; audited columns `ddl/trg/RESULTS_O_AR_IUD_TRG.TRG`).

| Java field (Results301/302 bean) | PL/SQL param | table.column | Conf |
|---|---|---|---|
| p_opening_id | P_OPENING_ID | OPENING.OPENING_ID | H |
| p_opening_number_1..4 | P_OPENING_NUMBER_1..4 | OPENING.MAPSHEET_GRID/LETTER/SQUARE/QUAD/SUB_QUAD, OPENING_NUMBER (see §0.4) | H |
| p_o_opening_number_1..4, p_o_licensee_opening_id | P_O_* | Original values before edit; used for change detection | M |
| p_licensee_opening_id | P_LICENSEE_OPENING_ID | OPENING.LICENSEE_OPENING_ID | H |
| p_opening_locn_name | P_OPENING_LOCN_NAME | OPENING.OPENING_LOCN_NAME | H |
| p_open_category_code / _desc | P_OPEN_CATEGORY_CODE | OPENING.OPEN_CATEGORY_CODE → `OPEN_CATEGORY_CODE` | H |
| p_opening_status_code | P_OPENING_STATUS_CODE | OPENING.OPENING_STATUS_CODE → `OPENING_STATUS_CODE` | H |
| p_admin_district_no / _desc | P_ADMIN_DISTRICT_NO | OPENING.ADMIN_DISTRICT_NO (ORG_UNIT_NO) | H |
| p_org_unit_no | P_ORG_UNIT_NO | OPENING.ADMIN_DISTRICT_NO (same value; see §0.4) | H |
| (none) | (none) | OPENING.GEO_DISTRICT_NO, ORG_UNIT_NO (the opening also has its own ORG_UNIT_NO column) | H |
| p_dist_admin_zone | P_DIST_ADMIN_ZONE | OPENING.DIST_ADMIN_ZONE | H |
| p_tsb_number, p_tsb_description_display | P_TSB_NUMBER | OPENING.TSB_NUMBER_CODE → `TSB_NUMBER_CODE` | H |
| p_prev_stand_type_code | P_PREV_STAND_TYPE_CODE | Derived and stored as `PREV_STOCKING_STATUS_CODE`? (no column `PREV_STAND_TYPE_CODE`) | L |
| p_prev_tree_spp1_code / spp2 | P_PREV_TREE_SPP1_CODE/2 | OPENING.PREV_TREE_SPP1_CODE / PREV_TREE_SPP2_CODE | H |
| p_age_class_code | P_AGE_CLASS_CODE | OPENING.PREV_AGE_CLASS_CODE → `AGE_CLASS_CODE` | H |
| p_prev_height_class_code | same | OPENING.PREV_HEIGHT_CLASS_CODE → `HEIGHT_CLASS_CODE` | H |
| p_prev_stocking_class_code | same | OPENING.PREV_STOCKING_CLASS_CODE → `STOCKING_CLASS_CODE` | H |
| p_prev_site_index, p_prev_site_index_source_code | same | OPENING.PREV_SITE_INDEX, PREV_SITE_INDEX_SOURCE_CODE | H |
| p_max_allow_permnt_access_pct | same | OPENING.MAX_ALLOW_PERMNT_ACCESS_PCT (default 7, `ddl/pkg/RESULTS_CONSTANTS.PKS:63`) | H |
| p_approve_date, p_app_ent_by_userid (302) | P_APPROVE_DATE, P_APP_ENT_BY_USERID | OPENING.APPROVE_DATE, APP_ENT_BY_USERID | H |
| p_original_approval, p_current_amendment | same | OPENING.APPROVE_DATE; MAX(OPENING_AMENDMENT_HISTORY.OPENING_AMENDMENT_NUMBER) | M |
| (none) | (none) | OPENING.AMENDMENT_IND, RESULTS_SUBMISSION_ID | H |
| p_opening_gross_area | P_OPENING_GROSS_AREA | CUT_BLOCK_OPEN_ADMIN.OPENING_GROSS_AREA (prime) | M |
| p_ph_/rg_/fg_declared_ind/date, p_rg_/fg_due_date, p_rg_/fg_offset_yrs, p_*_overdue_ind | same | Derived from STOCKING_MILESTONE (§7) | M |
| p_act_harv_start_dt | P_ACT_HARV_START_DT | MIN(disturbance ATU start) / CUT_BLOCK_OPEN_ADMIN.DISTURBANCE_START_DATE | L |
| p_block_status_st/_desc, p_mgmt_unit_*, p_tenure_type_*, p_tenure_admin_org_* | same | External FTA tables (CUT_BLOCK, FOREST_FILE, MGMT_UNIT); read only | M |
| p_silv_map_category_code, p_opening_spatial_date, p_spatial_ind | same | OPENING_MAP_IMAGE.SILV_MAP_CATEGORY_CODE; OPENING_GEOMETRY presence and date | M |
| p_comment_ind, p_comment_text | same | SILVICULTURE_COMMENT via OPENING_COMMENT_LINK | M |
| p_frpa_app_ind, p_extent_feasible_declared_ind, p_is_bc_timber_sales, p_sp_exempt_ind | same | Derived flags | L |
| p_include_exhibit_a_ind | P_INCLUDE_EXHIBIT_A_IND | Controls whether Exhibit A spatial data is used | M |
| p_audit_event_id | P_AUDIT_EVENT_ID | RESULTS_AUDIT_EVENT.RESULTS_AUDIT_EVENT_ID | H |
| p_update_userid, p_update_timestamp, p_revision_count | same | OPENING.UPDATE_USERID, UPDATE_TIMESTAMP, REVISION_COUNT | H |

**Cursor (`P_RESULTS`) of 301** (`Results301OpeningInquiryBeanJDBCAdaptor.java:150`): `OPENING_MAP_IMAGE_ID`, `OPENING_MAP_DATE`, `OVL_IND` → `OPENING_MAP_IMAGE`.

**302 Add Opening.** It creates `OPENING` plus the prime `CUT_BLOCK_OPEN_ADMIN` row from `P_FOREST_FILE_ID`, `P_CUTTING_PERMIT_ID` and `P_CUT_BLOCK_ID`. The new `OPENING_ID` is returned in `P_OPENING_ID`.

**Code tables:** `OPEN_CATEGORY_CODE`, `OPENING_STATUS_CODE`, `TSB_NUMBER_CODE`, `AGE_CLASS_CODE`, `HEIGHT_CLASS_CODE`, `STOCKING_CLASS_CODE`, `SITE_INDEX_SOURCE_CODE`, `TREE_SPECIES_CODE`, `OPEN_CATEGORY_SITE_PLAN_CODE`. Visibility is controlled by `OPEN_VIEWABLE_CATEGORY` (`RESULTS_TOMBSTONE.PKS:509`, `ddl/fnc/RESULTS_IS_CATEGORY_VIEWABLE.FNC`; Java `ResultsViewableOpeningsDataManager.java:44`).

---

### 3. Cut block / tenure (305 multi-tenure)

**Java:** `Results305MultiTenureBean` (`p_update_userid` :55, `p_revision_count` :56, item `revision_count` :67). **Package:** `Results305MultiTenure.java:15`. **Table:** `CUT_BLOCK_OPEN_ADMIN` (CBOA; INSERT `ddl/pkg/RESULTS_CUT_BLOCK_OPEN_ADMIN.PKS:908`; trigger `ddl/trg/RESULTS_CBOA_AR_IUD_TRG.TRG`). Cardinality: OPENING 1..n CBOA, with exactly one prime licence.

| Java field | PL/SQL param / cursor alias | table.column | Conf |
|---|---|---|---|
| p_cut_block_open_admin_id / cut_block_open_admin_id | P_CUT_BLOCK_OPEN_ADMIN_ID / CUT_BLOCK_OPEN_ADMIN_ID | CBOA.CUT_BLOCK_OPEN_ADMIN_ID (PK) | H |
| p_forest_file_id_c / forest_file_id | P_FOREST_FILE_ID_C / FOREST_FILE_ID | CBOA.FOREST_FILE_ID (licence) | H |
| p_cutting_permit_id_c / cutting_permit_id | P_CUTTING_PERMIT_ID_C / CUTTING_PERMIT_ID | CBOA.CUTTING_PERMIT_ID | H |
| p_timber_mark_c / timber_mark | P_TIMBER_MARK_C / TIMBER_MARK | CBOA.TIMBER_MARK | H |
| p_cut_block_id_c / cut_block_id | P_CUT_BLOCK_ID_C / CUT_BLOCK_ID | CBOA.CUT_BLOCK_ID | H |
| p_opening_prime_licence_ind / opening_prime_licence_ind | same | CBOA.OPENING_PRIME_LICENCE_IND | H |
| planned_gross_block_area, planned_net_block_area | cursor | CBOA.PLANNED_GROSS_BLOCK_AREA, PLANNED_NET_BLOCK_AREA | H |
| opening_id | cursor | CBOA.OPENING_ID | H |
| blk_forest_file_id, blk_cut_permit_id, block_status_st | cursor | FTA `CUT_BLOCK` (joined through CBOA.CB_SKEY) | M |
| (none) | (none) | CBOA.DISTURBANCE_GROSS_AREA, DISTURBANCE_START_DATE, DISTURBANCE_END_DATE, OPENING_GROSS_AREA, PLANNED_HARVEST_DATE, CB_SKEY | H |
| p_revision_count / revision_count | same | CBOA.REVISION_COUNT | H |

Bean-to-cursor mapping: `Results305MultiTenureBeanJDBCAdaptor.java:87`.

**`ENTRY_USERID` default.** Rows that PL/SQL auto-creates get `ENTRY_USERID = 'RESULTS'` (`RESULTS_CONSTANTS.C_NEW_BLOCK_ENTRY_USERID`, `ddl/pkg/RESULTS_CONSTANTS.PKS:37`).

**Lookups** (sil packages): `Sil001TenrSrch`, `Sil002MarkSrch`, `Sil003CtBlkSh`, `Sil56OpenTenSrch` / `PkgSil56OpeningtenureSearch.java:18` (`GET_OPENING_TENURE_SEARCH`) read FTA `CUT_BLOCK`, `FOREST_FILE` and `TIMBER_MARK`, plus `ddl/vw/V_OPENING_TENURE.vw`.

---

### 4. Disturbance (316)

A disturbance is an `ACTIVITY_TREATMENT_UNIT` row with `SILV_BASE_CODE='DN'` (the default when blank, `ddl/pkg/RESULTS_316_DISTURB_RSLTS.PKS:563`), linked to tenure through `CUT_BLOCK_OPEN_ADMIN_ID`.

**Java:** `Results316DisturbRsltsBean` (:11-76; header only, no cursor). **Package:** `Results316DisturbRslts.java:18`.

| Java field | PL/SQL param | table.column | Conf |
|---|---|---|---|
| p_activity_treatment_unit_id | P_ACTIVITY_TREATMENT_UNIT_ID | ATU.ACTIVITY_TREATMENT_UNIT_ID | H |
| p_activity_licensee_id | P_ACTIVITY_LICENSEE_ID | ATU.ACTIVITY_LICENSEE_ID | H |
| p_silv_base_code / _desc | P_SILV_BASE_CODE | ATU.SILV_BASE_CODE ('DN') | H |
| p_silv_technique_code | same | ATU.SILV_TECHNIQUE_CODE | H |
| p_silv_system_code, p_silv_system_variant_code, p_silv_cut_phase_code | same | ATU.SILV_SYSTEM_CODE, SILV_SYSTEM_VARIANT_CODE, SILV_CUT_PHASE_CODE | H |
| p_dr_forest_file_id, p_dr_cutting_permit_id, p_dr_cut_block_id | P_DR_* | Resolved to ATU.CUT_BLOCK_OPEN_ADMIN_ID by `results_get_cboa_id` (`RESULTS_316_DISTURB_RSLTS.PKS:395-416`) | H |
| p_disturbance_start_date | same | ATU.ATU_START_DATE (and CBOA.DISTURBANCE_START_DATE) | M |
| p_atu_completion_date | same | ATU.ATU_COMPLETION_DATE (and CBOA.DISTURBANCE_END_DATE) | M |
| p_treatment_amount | same | ATU.TREATMENT_AMOUNT (and CBOA.DISTURBANCE_GROSS_AREA) | M |
| p_results_ind | same | ATU.RESULTS_IND | H |
| p_disturbance_code | same | ATU.DISTURBANCE_CODE → `DISTURBANCE_CODE` | H |
| p_disturbance_completed_ind | same | ATU.DISTURBANCE_COMPLETED_IND | H |
| p_comments_ind, p_map_image_ind, p_spatial_ind, p_forest_cover_exists_ind, p_disturbance_record_count | same | Derived | L |
| p_revision_count / p_opening_revision_count | same | ATU.REVISION_COUNT / OPENING.REVISION_COUNT | H |

**Code tables:** `SILV_BASE_CODE`, `SILV_TECHNIQUE_CODE`, `SILV_SYSTEM_CODE`, `SILV_SYSTEM_VARIANT_CODE`, `SILV_CUT_PHASE_CODE`, `DISTURBANCE_CODE`.

---

### 5. Silviculture activities / treatments (315 list, 317 maintain, 510 xref)

**Table:** `ACTIVITY_TREATMENT_UNIT` (ATU; full INSERT column list `ddl/pkg/RESULTS_ATU.PKS:2691`; trigger `ddl/trg/RESULTS_ATU_AR_IUD_TRG.TRG`).

**Plan vs actual.** The ATU stores planned and actual values in separate columns, but the UI shows a single value for each. `RESULTS_ATU.reconcile_planned_vs_actual` (`ddl/pkg/RESULTS_ATU.PKS:1733-1802`) routes each "pa" value as follows:
- If the activity is **actual** (`RESULTS_IND='Y'` or `ATU_COMPLETION_DATE` not null, `:1698-1703`), values go to `SILV_TECHNIQUE_CODE`, `SILV_METHOD_CODE`, `SILV_OBJECTIVE_CODE_1..3`, `SILV_FUND_SRCE_CODE`, `TREATMENT_AMOUNT`, `ACTUAL_TREATMENT_COST` and `ATU_COMPLETION_DATE`.
- Otherwise they go to `PLAN_SILV_TECHNIQUE_CODE`, `PLAN_SILV_METHOD_CODE`, `PLAN_SILV_OBJECTIVE_CODE_1..3`, `PLAN_SILV_FUND_SRCE_CODE`, `PLANNED_TREATMENT_AMOUNT`, `PLANNED_TREATMENT_COST` and `PLANNED_DATE`.

**The rewrite must reproduce this routing.**

**Java:**
- `ActivityBean` (`ca/bc/gov/mof/results/data/beans/ActivityBean.java:30-103`). It is also reused for treatment-regime activities and project units.
- `PlantingStockBean` (:18-35)
- `Results315ActivitiesBean`
- `Results317MntActRsltsBean` (:106-126)

**Calls:**
- `RESULTS_317_MNT_ACT_RSLTS.GET`: `ActivityDataManager.java:126-262`.
- `SAVE`: `:290-351`. `P_UPDATE_USERID` comes from the session user (:348).
- `REMOVE`: `:395-423`.

| ActivityBean field | 317 param (GET/SAVE position) | table.column | Conf |
|---|---|---|---|
| activityUnitId | P_ACTIVITY_TREATMENT_UNIT_ID (IN OUT; new id returned) | ATU.ACTIVITY_TREATMENT_UNIT_ID | H |
| licenseeId | P_ACTIVITY_LICENSEE_ID | ATU.ACTIVITY_LICENSEE_ID | H |
| silvProjectId | P_SILVICULTURE_PROJECT_ID | ATU.SILVICULTURE_PROJECT_ID → SILVICULTURE_PROJECT | H |
| projectId | P_PROJECT_ID | Display id `SILV_BASE_CODE+FISCAL_YEAR+ORG_UNIT_CODE+PROJECT_SEQUENCE` (for example `PL2006DCR0005`; `ddl/pkg/RESULTS_317_MNT_ACT_RSLTS.PKS:62,266`) | H (derived) |
| projectUnitId | P_PROJECT_UNIT_ID | ATU.PROJECT_UNIT_ID | H |
| silvBaseCode | P_SILV_BASE_CODE | ATU.SILV_BASE_CODE | H |
| silvTechniqueCode / silvMethodCode | P_SILV_TECHNIQUE_CODE / P_SILV_METHOD_CODE | ATU.[PLAN_]SILV_TECHNIQUE_CODE / [PLAN_]SILV_METHOD_CODE | H |
| silvObjectiveCode1..3 | P_SILV_OBJECTIVE_CODE_1..3 | ATU.[PLAN_]SILV_OBJECTIVE_CODE_1..3 | H |
| silvFundSourceCode | P_SILV_FUND_SOURCE_CODE | ATU.[PLAN_]SILV_FUND_SRCE_CODE | H |
| completionDate | P_ATU_COMPLETION_DATE | ATU.ATU_COMPLETION_DATE (or PLANNED_DATE) | H |
| plannedDate | P_PLANNED_DATE | ATU.PLANNED_DATE | H |
| resultsInd | P_RESULTS_IND (GET only) | ATU.RESULTS_IND | H |
| actualTreatmentCost / plannedTreatmentCost | P_ACTUAL_/P_PLANNED_TREATMENT_COST | ATU.ACTUAL_TREATMENT_COST / PLANNED_TREATMENT_COST | H |
| treatmentAmount / plannedTreatmentAmount | P_TREATMENT_AMOUNT / P_PLANNED_TREATMENT_AMOUNT | ATU.TREATMENT_AMOUNT / PLANNED_TREATMENT_AMOUNT | H |
| silvActivityMeasurementCode | P_SILV_ACTIVITY_MEASUREMENT_CD | ATU.SILV_ACTIVITY_MEASUREMENT_CODE | H |
| fiaProjectId | P_FIA_PROJECT_ID | ATU.FIA_PROJECT_ID | H |
| actPlantedNum | P_ACT_PLANTED_NO (GET only) | ATU.ACT_PLANTED_NO (recomputed from PLANTING_RSLT, `RESULTS_ATU.PKS:2597-2604`) | H |
| unitBidPrice | P_UNIT_BID_PRICE | ATU.UNIT_BID_PRICE | H |
| targetPreparedSpots | P_TARGET_PREPARED_SPOTS | ATU.TARGET_PREPARED_SPOTS | H |
| pruneTreeSpeciesCode | P_PRUNE_TREE_SPECIES_CODE | ATU.SILV_TREE_SPECIES_CODE | H |
| pruningMinCrownPct, stemsToPrune, totalStemsPerHa, pruneHeight | same names | ATU.PRUNING_MIN_CROWN_PCT, STEMS_TO_PRUNE, TOTAL_STEMS_PER_HA, PRUNE_HEIGHT | H |
| minAcceptableDensity, interTreeMin/Target/Variation, maxTreesPerPlot, maxTreesPerHa | same | ATU.MIN_ACCEPTABLE_DENSITY, INTER_TREE_MIN_DISTANCE, INTER_TREE_TARGET_DISTANCE, INTER_TREE_VARIATION, MAX_TREES_PER_PLOT, MAX_TREES_PER_HA | H |
| surveyNumPlots | P_SURVEY_NUM_PLOTS | ATU.SURVEY_ACTUAL_NUM_PLOTS or SURVEY_PLANNED_NUM_PLOTS (plan/actual routed) | H |
| surveyMinPlotsPerStratum | same | ATU.SURVEY_MIN_PLOTS_PER_STRATUM | H |
| commentsInd, spatialInd | P_COMMENTS_IND, P_SPATIAL_IND | Derived (ACTIVITY_TU_COMMENT_LINK, ACTIVITY_TREATMENT_GEOMETRY) | L |
| orgUnitNum, openingId | (SAVE gets them from the tombstone: P_ORG_UNIT_NO, P_OPENING_ID) | ATU.ORG_UNIT_NO, ATU.OPENING_ID | H |
| updateUserId, revisionCount | P_UPDATE_USERID, P_REVISION_COUNT | ATU.UPDATE_USERID, REVISION_COUNT | H |
| plantingStockArray | P_PLANTING_STOCK_ARRAY (`RESULTS_PLANTING_STOCK_VAR`) | PLANTING_RSLT rows | H |
| (none) | (none) | ATU.ATU_START_DATE, DISTURBANCE_*, SILV_SYSTEM_*, CUT_BLOCK_OPEN_ADMIN_ID, RESULTS_SUBMISSION_ID, ACTIVITY_TU_SEQ_NO | H |

**Planting stock.** Table `PLANTING_RSLT` (INSERT `ddl/pkg/RESULTS_ATU.PKS:2557`; trigger `ddl/trg/RESULTS_PR_AR_IUD_TRG.TRG`). It applies only when `SILV_BASE_CODE='PL'`. `RESULTS_IND='N'` marks the planned stock and `'Y'` the actual stock. When a planned row becomes actual, the 'N' rows are copied to 'Y' (`RESULTS_ATU.PKS:2580-2593`).

| PlantingStockBean field | Struct attribute | table.column | Conf |
|---|---|---|---|
| activityTreatmentUnitId | ACTIVITY_TREATMENT_UNIT_ID | PLANTING_RSLT.ACTIVITY_TREATMENT_UNIT_ID | H |
| resultsInd | RESULTS_IND | PLANTING_RSLT.RESULTS_IND | H |
| plantRsltSeqNo | PLANT_RSLT_SEQ_NO | PLANTING_RSLT.PLANT_RSLT_SEQ_NO | H |
| silvTreeSpeciesCode / Desc | SILV_TREE_SPECIES_CODE / _DESC | PLANTING_RSLT.SILV_TREE_SPECIES_CODE → `SILV_TREE_SPECIES_CODE` | H |
| numberPlanted | NUMBER_PLANTED | PLANTING_RSLT.NUMBER_PLANTED | H |
| plantedNoBeyondXferLimit | PLANTED_NO_BEYOND_XFER_LIMIT | same | H |
| climateBasedSeedXferInd | CLIMATE_BASED_SEED_XFER_IND | PLANTING_RSLT.CLIMATE_BASED_SEED_XFER_IND (not in the repo DDL) | M |
| bidPricePerTree | BID_PRICE_PER_TREE | same | H |
| seedlotNumber / vegLotId | SEEDLOT_NUMBER / VEG_LOT_ID | same | H |
| requestSkey, itemId, sparRequestId | REQUEST_SKEY, ITEM_ID, SPAR_REQUEST_ID | PLANTING_RSLT.REQUEST_SKEY, ITEM_ID (SPAR request lookup through `PkgSil31Request.VALIDATE_REQUEST_ID`) | H/M |
| seedlingContainerCode, seedlingStockAgeCode, seedlingStockTypeCode | same | SPAR/seedling attributes (not in the PLANTING_RSLT INSERT list; probably SPAR-sourced) | L |
| revisionCount | REVISION_COUNT | PLANTING_RSLT.REVISION_COUNT | H |

**315 list cursor** (`Results315ActivitiesBeanJDBCAdaptor.java:88`):
- Columns taken from ATU: `RESULTS_IND`, `ACTIVITY_TREATMENT_UNIT_ID`, `SILV_BASE_CODE`, `SILV_TECHNIQUE_CODE`, `SILV_METHOD_CODE`, `ATU_START_DATE`, `TREATMENT_AMOUNT`, `REVISION_COUNT` and `SILV_FUND_SRCE_CODE`.
- Derived aliases: `SILV_OBJECTIVE`, `COMPLETION_DATE`, `PROJECT_ID`, `CMT`, `MAP` and `SILV_COMMENT_TYPE_CODE`.

**510 activity cross-reference** (`Results510ActivityMaint.java:15`): `SILV_ACTIVITY_XREF` (INSERT `ddl/pkg/RESULTS_510_ACTIVITY_MAINT.pks:114`).

| Param | Column |
|---|---|
| P_SILV_ACTIVITY_XREF_ID | SILV_ACTIVITY_XREF_ID |
| P_SILV_BASE_CODE, P_SILV_TECHNIQUE_CODE, P_SILV_METHOD_CODE | same names |
| P_SILV_ACTIVITY_MEASURE_CODE | SILV_ACTIVITY_MEASUREMENT_CODE |
| P_ESTIMATED_UNIT_COST | ESTIMATED_UNIT_COST |

**Code tables:** `SILV_BASE_CODE`, `SILV_TECHNIQUE_CODE`, `SILV_METHOD_CODE`, `SILV_OBJECTIVE_CODE`, `SILV_FUND_SRCE_CODE`, `SILV_ACTIVITY_MEASUREMENT_CODE`, `SILV_TREE_SPECIES_CODE`.

- Objectives per base: 120 (`Results120ObjectiveSearch.java:15`).
- Base/fund validity: `ResultsCommonFunctions.RESULTS_VALID_BASE_FUND` (`ResultsCommonFunctions.java:15`).

---

### 6. Standards units and stocking standards (310 / 311 / 312 / 313 / 314 / 505 / copy-layer)

**Opening-level tables** (one SSU per standards unit per opening):

| Table | Key columns | Source |
|---|---|---|
| `STOCKING_STANDARD_UNIT` (SSU) | STOCKING_STANDARD_UNIT_ID, OPENING_ID, STANDARDS_UNIT_ID (the 1–4 character "SU" label), STANDARDS_REGIME_ID, NET_AREA, MAX_ALLOW_SOIL_DISTURBANCE_PCT (default 5, `RESULTS_CONSTANTS.PKS:60`), VARIANCE_IND, plus audit columns | `ddl/pkg/RESULTS_STOCKING_STANDARD_UNIT.PKS:420` |
| `STOCKING_ECOLOGY` (1 per SSU) | STOCKING_ECOLOGY_ID, OPENING_ID, STOCKING_STANDARD_UNIT_ID, BEC_REGION_CODE, BGC_ZONE_CODE, BGC_SUBZONE_CODE, BGC_VARIANT, BGC_PHASE, BEC_SITE_SERIES, BEC_SITE_TYPE, BEC_SERAL | `ddl/pkg/RESULTS_201_INBOX_SRCH.PKS:2090` |
| `STOCKING_LAYER` (0..5 per SSU; codes I, 1, 2, 3, 4) | STOCKING_LAYER_ID, STOCKING_STANDARD_UNIT_ID, OPENING_ID, STOCKING_LAYER_CODE, TARGET_STOCKING, RESIDUAL_BASAL_AREA, MIN_HORIZONTAL_DISTANCE, MIN_PREF_STOCKING_STANDARD, MIN_POST_SPACING, MIN_STOCKING_STANDARD, MAX_POST_SPACING, MAX_CONIFER, HGHT_RELATIVE_TO_COMP, TREE_SIZE_UNIT_CODE | `ddl/pkg/RESULTS_201_INBOX_SRCH.PKS:2125` |
| `STOCKING_LAYER_SPECIES` | STOCKING_LAYER_ID, SPECIES_ORDER, SILV_TREE_SPECIES_CODE, PREFERRED_IND (Y = preferred, N = acceptable), MIN_HEIGHT | `ddl/pkg/RESULTS_201_INBOX_SRCH.PKS:2166` |
| `*_AMD` copies: `STOCKING_STANDARD_UNIT_AMD`, `STOCKING_ECOLOGY_AMD`, `STOCKING_LAYER_AMD`, `STOCKING_LAYER_SPECIES_AMD`, `STOCKING_STANDARD_AMD_GEOMETRY` | Pending amendment request (312). SSU_AMD also stores the regime offsets and `AMENDMENT_RATIONALE_COMMENT` | `ddl/pkg/RESULTS_OPENING.PKS:907,950`; `RESULTS_COPY_STND_LAYER.PKS:344,386` |
| `*_ARCHIVE` copies keyed by `STOCKING_EVENT_HISTORY_ID` | `STOCKING_STANDARD_UNIT_ARCHIVE`, `STOCKING_ECOLOGY_ARCHIVE`, `STOCKING_LAYER_ARCHIVE`, `STOCKING_LAYER_SPECIES_ARCHIVE`, `STOCKING_STANDARD_GEOM_ARCHIVE` | `ddl/pkg/RESULTS_STOCKING_STAN_UNIT_ARC.PKS:713` and siblings |

**Regime-level tables** (505; the reusable "standards" template):

| Table | Columns | Source |
|---|---|---|
| `STANDARDS_REGIME` | STANDARDS_REGIME_ID, STANDARDS_REGIME_NAME, STANDARDS_OBJECTIVE, SILV_STATUTE_CODE, GEOGRAPHIC_DESCRIPTION, STANDARDS_REGIME_STATUS_CODE, EFFECTIVE_DATE, EXPIRY_DATE, REGEN_OBLIGATION_IND, REGEN_DELAY_OFFSET_YRS, FREE_GROWING_EARLY_OFFSET_YRS, FREE_GROWING_LATE_OFFSET_YRS, NO_REGEN_EARLY_OFFSET_YRS, NO_REGEN_LATE_OFFSET_YRS, ADDITIONAL_STANDARDS, MOF_DEFAULT_STANDARD_IND, SUBMITTED_BY_USERID, SUBMITTED_DATE, APPROVED_BY_USERID, APPROVED_DATE, REJECT_NOTE | `ddl/pkg/RESULTS_505_STDS_PROPOSAL.PKS:895`; `ddl/trg/RESULTS_SR_AR_IUD_TRG.TRG` |
| `STANDARDS_REGIME_LAYER` / `_LAYER_SPECIES` | Same layout as STOCKING_LAYER / _SPECIES, keyed by STANDARDS_REGIME_LAYER_ID | `:1061,1104` |
| `STANDARDS_REGIME_SITE_SERIES` | STANDARD_REGIME_SITE_SERIES_ID plus BEC columns | `:1016` |
| `STANDARDS_REGIME_ORG_UNIT` | (STANDARDS_REGIME_ID, ORG_UNIT_NO) | `:544` |
| `STANDARDS_REGIME_CLIENT` | (STANDARDS_REGIME_ID, CLIENT_NUMBER) | `:575` |
| `STANDARDS_REGIME_ATTACHMENT` + `STANDARDS_REGIME_ATTACH_FILE` (BLOB) | Attachment metadata and content | `:1655,1678` |

**BEC naming difference (important).** Java beans and parameters use `BEC_SITE_SERIES_CD`, `BEC_SITE_SERIES_PHASE_CD` and `BEC_SERAL`. The tables use `BEC_SITE_SERIES`, `BEC_SITE_TYPE` and `BEC_SERAL`. `BEC_SITE_SERIES_PHASE_CD` ≡ `BEC_SITE_TYPE`, confirmed by `ddl/pkg/RESULTS_310_STOCKING_STDS.PKS:84,320` (`se.bec_site_type bec_site_series_phase_cd`) and `ddl/pkg/RESULTS_530_TREATMENT_REGIME.PKS:123`.

#### 6.1 Results310 / 311 / 312 beans (opening SU edit, approve or variance, amendment request)

**Java:** `Results310StockingStdsBean`, `Results311AppVarBean`, `Results312SsAmendRqstBean`. **Packages:** `Results310StockingStds.java:18`, `Results311AppVar.java:18`, `Results312SsAmendRqst.java:18`.

312 writes `*_AMD` and `STOCKING_EVENT_HISTORY`. 311 writes the live tables directly (approve or variance) and uses `P_AUDIT_MODE_VALUE` and `P_OPENING_AMENDMENT_NUMBER`.

| Java field (header p_ / item) | PL/SQL param / cursor alias | table.column | Conf |
|---|---|---|---|
| p_stocking_standard_unit_id / stocking_standard_unit_id | P_STOCKING_STANDARD_UNIT_ID | SSU.STOCKING_STANDARD_UNIT_ID | H |
| p_standards_unit_id / standards_unit_id | P_STANDARDS_UNIT_ID | SSU.STANDARDS_UNIT_ID | H |
| p_old_standards_regime_id, p_new_standards_regime_id / standards_regime_id | P_OLD_/P_NEW_STANDARDS_REGIME_ID | SSU.STANDARDS_REGIME_ID (old value used for change detection) | H |
| p_stds_regime_id_display_only | same | Derived | L |
| p_net_area / net_area | P_NET_AREA | SSU.NET_AREA | H |
| p_max_allow_soil_dist_pct / max_allow_soil_dist_pct | P_MAX_ALLOW_SOIL_DIST_PCT | SSU.MAX_ALLOW_SOIL_DISTURBANCE_PCT | H |
| variance_ind | cursor VARIANCE_IND | SSU.VARIANCE_IND | H |
| p_stocking_ecology_id / stocking_ecology_id | P_STOCKING_ECOLOGY_ID | STOCKING_ECOLOGY.STOCKING_ECOLOGY_ID | H |
| BgcZoneCode/SubzoneCode/Variant/Phase | P_BGC_ZONE_CODE, P_BGC_SUBZONE_CODE, P_BGC_VARIANT, P_BGC_PHASE | STOCKING_ECOLOGY.BGC_* | H |
| BecSiteSeriesCd / BecSiteSeriesPhaseCd / BecSeral | P_BEC_SITE_SERIES_CD / _PHASE_CD / P_BEC_SERAL | STOCKING_ECOLOGY.BEC_SITE_SERIES / BEC_SITE_TYPE / BEC_SERAL | H |
| p_standards_regime_name, p_standards_objective, p_geographic_description, p_additional_standards, expiry_date, fsp_id_list | same | STANDARDS_REGIME.* (FSP list from `RESULTS_GET_FSP_ID_LIST`) | H |
| p_regen_obligation_ind, p_regen_delay_offset_yrs, p_free_grow_early/late_offset_yrs, p_no_regen_early/late_offset_yrs | P_REGEN_OBLIGATION_IND, P_REGEN_DELAY_OFFSET_YRS, P_FREE_GROW_EARLY_/LATE_OFFSET_YRS, P_NO_REGEN_EARLY_/LATE_OFFSET_YRS | STANDARDS_REGIME.* for a regime-linked SU; **SSU_AMD / SSU_ARCHIVE.* for variances or amendments** (`FREE_GROWING_*` column names) | H |
| p_regen_declared_date, p_free_grow_declared_date, p_no_regen_declared_date, regen_date | same | STOCKING_MILESTONE.DECLARED_DATE (types RG / FG / NR) | M |
| p_layer_single_id, p_layer_1_id..p_layer_4_id (and the 312 cursor layer_1..4, layer_single text) | same | STOCKING_LAYER.STOCKING_LAYER_ID for codes I, 1, 2, 3, 4 | H |
| p_stds_regime_site_series_id | same | STANDARDS_REGIME_SITE_SERIES.STANDARD_REGIME_SITE_SERIES_ID | H |
| p_amendment_rationale_comment (312) | P_AMENDMENT_RATIONALE_COMMENT | STOCKING_STANDARD_UNIT_AMD.AMENDMENT_RATIONALE_COMMENT | H |
| p_submitted_by_userid, p_submitted_date (312) | same | STOCKING_EVENT_HISTORY.SUBMITTED_USERID / OPENING_AMENDMENT_HISTORY.SUBMITTED_BY_USERID, SUBMITTED_DATE | M |
| p_stocking_comment, p_silviculture_comment_id (311) | same | SILVICULTURE_COMMENT via STOCKING_COMMENT_LINK | H |
| p_spatial_required_ind, p_approve_date, p_opening_timestamp | same | Derived / OPENING.APPROVE_DATE / OPENING.UPDATE_TIMESTAMP | M |
| p_revision_count_ssu / _se / _ssua / p_opening_revision_count | same | SSU / STOCKING_ECOLOGY / SSU_AMD / OPENING.REVISION_COUNT | H |
| comment_yn, additional_standards_yn, attachments_yn, silv_comment_type_cd | cursor | Derived flags | L |

Cursor-to-bean mapping: `Results310StockingStdsBeanJDBCAdaptor.java:97`, `Results311AppVarBeanJDBCAdaptor.java:131`, `Results312SsAmendRqstBeanJDBCAdaptor.java:129`.

**Layer and species sub-screens.** The 311 and 312 variants bind identically: 311 writes the live tables, while `*Amd` writes the `_AMD` tables.

| Java bean | Package | Params → columns |
|---|---|---|
| `Results311SubLayersBean` (:29-31), `Results312SubLayersAmdBean` (:26-28) | `Results311SubLayers.java:18`, `Results312SubLayersAmd.java:15` | P_STOCKING_LAYER_ID, P_STOCKING_LAYER_CODE, P_TARGET_STOCKING, P_MIN_HORIZONTAL_DISTANCE, P_MIN_PREF_STOCKING_STANDARD, P_MIN_STOCKING_STANDARD, P_RESIDUAL_BASAL_AREA, P_MIN_POST_SPACING, P_MAX_POST_SPACING, P_MAX_CONIFER, P_HGHT_RELATIVE_TO_COMP, P_TREE_SIZE_UNIT_CODE → `STOCKING_LAYER[_AMD]` columns of the same name (H) |
| `Results311SubSpeciesBean` (:21-29), `Results312SubSpeciesAmdBean` (:18-26) | `Results311SubSpecies.java:18`, `Results312SubSpeciesAmd.java:15` | P_STOCKING_LAYER_ID; P_SILV_TREE_SPECIES_CODE_NEW / _OLD (the OLD value identifies the row being replaced, because the natural key is (layer, species)); P_MIN_HEIGHT; P_PREFERRED_IND → `STOCKING_LAYER_SPECIES[_AMD]` (H) |
| `Results310SubLayerBean` (read-only summary) | `Results310SubLayer.java:18` | Cursor LAYER, PREFERRED_SPECIES, ACCEPTABLE_SPECIES, …, HT_TO_COMP (alias of HGHT_RELATIVE_TO_COMP) |
| `ResultsCopyStndLayerBean` | `ResultsCopyStndLayer.java:18` (`results_copy_stnd_layer`) | Copies STANDARDS_REGIME_LAYER(_SPECIES) into STOCKING_LAYER(_SPECIES)[_AMD]. P_CALLING_SCREEN selects the target; P_STOCKING_LAYER_LIST is a list of layer codes |

#### 6.2 StandardsBean / StandardsUnitBean / StandardsLayerBean / StandardsSpeciesBean (505 and 313 / 314)

| Java class.field | PL/SQL param / cursor alias | table.column | Conf |
|---|---|---|---|
| StandardsBean.standardsRegimeId (`StandardsBean.java:18`) | P_STANDARDS_REGIME_ID (SAVE pos 1, OUT) | STANDARDS_REGIME.STANDARDS_REGIME_ID | H |
| .standardsRegimeName, .standardsObjective, .geographicDescription, .additionalStandards | P_STANDARDS_REGIME_NAME, P_STANDARDS_OBJECTIVE, P_GEOGRAPHIC_DESCRIPTION, P_ADDITIONAL_STANDARDS | Same-named columns | H |
| .regulationCode / .regulationDescription | P_REGULATION_CODE | **STANDARDS_REGIME.SILV_STATUTE_CODE** (`ddl/pkg/RESULTS_505_STDS_PROPOSAL.PKS:640`) → `SILV_STATUTE_CODE` | H |
| .standardsRegimeStatusCode / .statusDescription | P_STANDARDS_REGIME_STATUS_CODE | STANDARDS_REGIME.STANDARDS_REGIME_STATUS_CODE → `STANDARDS_REGIME_STATUS_CODE` | H |
| .effectiveDate, .expiryDate | P_EFFECTIVE_DATE, P_EXPIRY_DATE | Same-named columns | H |
| .regenObligationInd, .regenDelayOffsetYrs, .freeGrowingEarly/LateOffsetYrs, .noRegenEarly/LateOffsetYrs | P_REGEN_OBLIGATION_IND, P_REGEN_DELAY_OFFSET_YRS, P_FREE_GROW_EARLY/LATE_OFFSET_YRS, P_NO_REGEN_EARLY/LATE_OFFSET_YRS | STANDARDS_REGIME.* | H |
| .p_default_ind | P_MOF_DEFAULT_STANDARD_IND | STANDARDS_REGIME.MOF_DEFAULT_STANDARD_IND (`:651`) | H |
| .orgUnitNoList / .clientNumberList | P_ORG_UNIT_NO_LIST / P_CLIENT_NUMBER_LIST (delimited strings) | STANDARDS_REGIME_ORG_UNIT / STANDARDS_REGIME_CLIENT rows | H |
| .rejectNote, .submittedByUserId, .auditEventId, .ripId | cursor | STANDARDS_REGIME.REJECT_NOTE, SUBMITTED_BY_USERID; RESULTS_AUDIT_EVENT | H/M |
| .fspIdList | cursor FSP_ID_LIST | Derived (`ddl/fnc/RESULTS_GET_FSP_ID_LIST.FNC`) | H |
| .layerSingle/.layer1..4 (text), .layerSingleId/.layer1Id..4Id | cursor LAYER_* | STANDARDS_REGIME_LAYER.STANDARDS_REGIME_LAYER_ID by code | H |
| .standardsUsedBySsuInd | cursor | Derived (an SSU references the regime) | L |
| .updateUserId, .revisionCount | P_UPDATE_USERID, P_REVISION_COUNT | STANDARDS_REGIME.UPDATE_USERID, REVISION_COUNT | H |
| .orgUnits / .clients / .attachments / .bgcZones | Separate cursors (GET positions 6–9) | OrgUnitBean / ClientBean / StandardsAttachmentBean / BgcZoneBean (`StandardsDataManager.java:1095-1242`) | H |

Line references: SAVE binding `StandardsDataManager.java:297-320`; GET cursor mapping `:969-1071`.

| Java class.field | PL/SQL param / alias | table.column | Conf |
|---|---|---|---|
| StandardsUnitBean.stockingStandardUnitId, suId, netArea, maxSoilDisturbance, varianceInd, standardsRegimeId (`StandardsUnitBean.java:24-49`) | Struct `RESULTS_STCKNG_HIS_DETAILS_OBJ` | STOCKING_STANDARD_UNIT_ARCHIVE.* | H |
| StandardsUnitBean.regen/noRegen/freeGrowing*OffsetYears, amendmentRationaleComment | same struct | SSU_ARCHIVE.REGEN_DELAY_OFFSET_YRS etc., AMENDMENT_RATIONALE_COMMENT | H |
| StandardsUnitBean.bgc*/bec* | same struct | STOCKING_ECOLOGY_ARCHIVE.* | H |
| StandardsUnitBean.layers[5] (`StandardsUnitBean.java:51-53`; setLayer by code I/1/2/3/4 :499-537) | Struct VARRAY | STOCKING_LAYER_ARCHIVE | H |
| StandardsLayerBean.layerId, layerCode, targetStocking, minHorizontal, minPreferred, minPostSpacing, maxPostSpacing, maxConiferous, relativeHeight, treeSizeUnitCode, residualBasalArea, minStockingStandard, speciesList (`StandardsLayerBean.java:26-65`) | `RESULTS_STCKNG_LYR_ARC_OBJ` | STOCKING_LAYER_ARCHIVE.STOCKING_LAYER_ID, STOCKING_LAYER_CODE, …, HGHT_RELATIVE_TO_COMP, … | H |
| StandardsSpeciesBean.speciesCode, speciesDesc, minHeight, preferredInd (`StandardsSpeciesBean.java:23-26`) | `RESULTS_STKNG_LYR_SPCS_ARC_OBJ` | STOCKING_LAYER_SPECIES_ARCHIVE.SILV_TREE_SPECIES_CODE, MIN_HEIGHT, PREFERRED_IND | H |
| StockingEventBean (`StockingEventBean.java:17-29`) | `RESULTS_STCKNG_EVENT_HIST_OBJ` | STOCKING_EVENT_HISTORY (INSERT `ddl/pkg/RESULTS_STOCKING_EVENT_HISTORY.pks:454`): STOCKING_EVENT_HISTORY_ID, OPENING_ID, RESULTS_AUDIT_ACTION_CODE, OPENING_AMENDMENT_NUMBER, OPENING_AMENDMENT_ID, SUBMITTED_USERID, RESULTS_SUBMISSION_ID, AMEND_EVENT_TIMESTAMP | H |

**505 sub-screens.** `Results505SubLayersBean` (:24-25) and `Results505SubSpeciesBean` (:16-25) bind like 311 but against `STANDARDS_REGIME_LAYER(_SPECIES)`, plus `P_STANDARDS_REVISION_COUNT` (= STANDARDS_REGIME.REVISION_COUNT). Packages: `Results505SubLayers.java:15`, `Results505SubSpecies.java:15`.

**Search screens:**
- 501 standards search: `Results501StdsSrch.java:15`
- 110 SU search: `Results110StdUnitSrch.java:15`
- 206 SU list for a new opening: `Results206Standards.java:15`
- SU code list: `StandardsUnitDataManager.java:290` (`RESULTS_310_STOCKING_STDS.GET_SU_LIST`)

**Code tables:** `STOCKING_LAYER_CODE`, `TREE_SIZE_UNIT_CODE`, `SILV_TREE_SPECIES_CODE`, `STANDARDS_REGIME_STATUS_CODE`, `SILV_STATUTE_CODE`, `BEC_REGION_CODE`, `BGC_ZONE_CODE` (BEC lookups through `PkgSil52BgcSearch.java:19` / `Sil52BgcSearch`), `MIME_TYPE_CODE`.

---

### 7. Milestones (325) and obligations

**Table:** `STOCKING_MILESTONE`, PK (STOCKING_STANDARD_UNIT_ID, SILV_MILESTONE_TYPE_CODE).
- INSERT: `ddl/pkg/RESULTS_MILESTONES.PKS:922-955`.
- Trigger column set (`ddl/trg/RESULTS_SM_AR_IUD_TRG.TRG`): EARLY_OFFSET_YEARS, LATE_OFFSET_YEARS, DUE_EARLY_DATE, DUE_LATE_DATE, DECLARE_IND, DECLARED_DATE, DECLARED_USERID, DECLARATION_SUBMITTED_DATE, RESULTS_SUBMISSION_ID.

**Milestone types** (`SILV_MILESTONE_TYPE_CODE`):

| Code | Milestone |
|---|---|
| PH | post-harvest |
| RG | regeneration delay |
| FG | free growing |
| NR | no regeneration (early/late window) |

**Obligation rule.** If `REGEN_OBLIGATION_IND='Y'`, the SSU has milestones PH + RG + FG. Otherwise it has PH + NR. Rows that no longer apply are deleted when the indicator flips (`RESULTS_MILESTONES.PKS:957-965`). Declaring the FG milestone can move the opening status to 'FG' (`:336-346`).

**Offsets:**
- RG late = `REGEN_DELAY_OFFSET_YRS`.
- FG = `FREE_GROWING_EARLY_/LATE_OFFSET_YRS`.
- NR = `NO_REGEN_EARLY_/LATE_OFFSET_YRS`.

They come from STANDARDS_REGIME, or from the SSU variance or amendment values.

**Java:**
- `Results325MilestonesBean` (`p_update_userid` :60, `p_revision_count` :61, item `revision_count` :80)
- `Results325MilestonesCompositeBean` (extends TombstoneBean; wraps the milestones bean and a `Results132CommentEditorBean`, :22-31)

**Package:** `Results325Milestones.java:18`.

| Java field | PL/SQL param / alias | table.column | Conf |
|---|---|---|---|
| p_silv_milestone_type_code / silv_milestone_type, silv_milestone | P_SILV_MILESTONE_TYPE_CODE | STOCKING_MILESTONE.SILV_MILESTONE_TYPE_CODE → `SILV_MILESTONE_TYPE_CODE` | H |
| p_stocking_standard_unit_id / stocking_standard_unit_id | same | STOCKING_MILESTONE.STOCKING_STANDARD_UNIT_ID | H |
| standards_unit_id, net_area | cursor | SSU.STANDARDS_UNIT_ID, NET_AREA | H |
| early_offset_years, late_offset_years, due_early_date, due_late_date | cursor | Same-named STOCKING_MILESTONE columns | H |
| p_declared_date / declared_date | P_DECLARED_DATE | STOCKING_MILESTONE.DECLARED_DATE (`RESULTS_325_MILESTONES.PKS:271`) | H |
| p_declared_userid / declared_userid | same | STOCKING_MILESTONE.DECLARED_USERID | H |
| declare_type, submission_date | cursor | DECLARE_IND / DECLARATION_SUBMITTED_DATE (alias) | M |
| p_comment_text, p_undeclare_note | same | SILVICULTURE_COMMENT via STOCKING_MILESTONE_CMT_LINK (`:294-311`) | H |
| p_compliance_date_ind, p_extent_feasible_declared_ind, update_fc_exist_ind, comment_ind | same | Derived | L |
| p_revision_count / revision_count | same | STOCKING_MILESTONE.REVISION_COUNT | H |

Cursor-to-bean mapping: `Results325MilestonesBeanJDBCAdaptor.java:91`.

**Other "obligation" concepts in the schema:**
1. `STOCKING_STANDARD_UNIT[_AMD]` / `STANDARDS_REGIME.REGEN_OBLIGATION_IND` (above).
2. The **obligation holder** on the prime licence: `CUT_BLOCK_CLIENT` type 'O' or 'R', or `FOREST_FILE_CLIENT` type 'A' (§0.4).
3. FRPA relief: `SILV_RELIEF_APPLICATION.OBLIGATION_RELIEF_IND` / `OBLIGATION_MET_IND` (§8).

`ddl/vw/v_stocking_milestone.vw` and `ddl/fnc/RESULTS_MILESTONES_DECLARED.FNC` hold the read-side logic.

---

### 8. FRPA / silviculture relief application (108) and amendments

**Tables** (INSERTs in `ddl/pkg/RESULTS_108_FRPA_APP.pks`):

| Table | Columns | Line |
|---|---|---|
| `SILV_RELIEF_APPLICATION` | SILV_RELIEF_APPLICATION_ID, SILV_RELIEF_APPLICATION_NO, ACTIVITY_TREATMENT_UNIT_ID (the disturbance ATU), SILV_RELIEF_APPL_STATUS_CODE, PRE_EVENT_FOREST_COVER_DATE, POST_EVENT_FOREST_COVER_DATE, AMENDMENT_OPENING_ID, OPENING_AMENDMENT_NUMBER, OBLIGATION_RELIEF_IND, OBLIGATION_MET_IND, CAUSE_DAMAGE_IND, OFFICIALLY_INDUCED_ERROR_IND, DUE_DILIGENCE_IND, AUTHORIZATION_CHECKED_IND, SUBMITTED_DATE, SUBMITTED_BY_USERID, APPROVED_DATE, APPROVED_BY_USERID, REJECT_COMMENT, plus audit columns | :497 |
| `SILV_RELIEF_ATU_REGIME` | SILV_RELIEF_ATU_REGIME_ID, SILV_RELIEF_APPLICATION_ID, SILV_BASE_CODE, SILV_TECHNIQUE_CODE, SILV_METHOD_CODE, SILV_FUND_SRCE_CODE, TREATMENT_AMOUNT, PLANNED_TREATMENT_COST, ACTIVITY_LICENSEE_ID | :916 |
| `RESULTS_FRPA_ATTACHMENT` (metadata) + `RESULTS_FRPA_ATTACH_CONTENT` (ATTACHMENT_DATA BLOB) | Attachment metadata and content | :2577, :2600 |

**Java:**
- `Results108FrpaAppBean` (`p_update_userid` :96, `p_revision_count` :97, item `revision_count` :107)
- `FrpaAttachmentBean` (:17-25)
- `Results108FrpaAmendmentsBean`

**Calls:**
- `Results108FrpaApp.java:18` (MAINLINE)
- `SilvReliefApplicationDataManager.java:132` (`GET_SILV_APP`, 88 positional params plus 2 cursors)
- Attachment BLOB GET / FOR_UPDATE / SAVE / REMOVE: `:365`, `:428`, `:498`, `:591`

| Java field | Param / alias | table.column | Conf |
|---|---|---|---|
| p_silv_relief_application_id / _no | P_SILV_RELIEF_APPLICATION_ID / _NO | SILV_RELIEF_APPLICATION.SILV_RELIEF_APPLICATION_ID / _NO | H |
| p_silv_relief_appl_status_code / _desc | same | .SILV_RELIEF_APPL_STATUS_CODE | H |
| p_amendment_opening_id, p_opening_amendment_number | same | .AMENDMENT_OPENING_ID, .OPENING_AMENDMENT_NUMBER | H |
| p_pre_/post_event_forest_cover_date | same | .PRE_/POST_EVENT_FOREST_COVER_DATE (these select FOREST_COVER_ARCHIVE snapshots) | H |
| p_activity_treatment_unit_id, p_dis_atu_id, p_dis_base_code, p_dis_tech_code, p_dis_dist_desc, p_dis_system_code, p_dis_variant_code, p_dis_phase, p_dis_start_date, p_dis_completion_date, p_dis_area, p_dis_atu_map_id | same | .ACTIVITY_TREATMENT_UNIT_ID; the `P_DIS_*` values are read-only and come from ATU | H/M |
| p_obligation_relief_ind, p_obligation_met_ind, p_cause_damage_ind, p_officially_induced_error_ind, p_due_diligence_ind, p_authorization_checked_ind | same | Same-named columns | H |
| p_submitted_date/_by_userid, p_approved_date/_by_userid, p_reject_comment | same | Same-named columns | H |
| p_silv_relief_atu_regime_id / silv_relief_atu_regime_id | same | SILV_RELIEF_ATU_REGIME.SILV_RELIEF_ATU_REGIME_ID | H |
| p_silv_base_code, p_silv_technique_code, p_silv_method_code, p_silv_fund_source_code (cursor SILV_BASE, SILV_TECHNIQUE, SILV_METHOD, SILV_FUND_SOURCE) | same | SILV_RELIEF_ATU_REGIME.SILV_BASE_CODE, …, SILV_FUND_SRCE_CODE | H |
| p_treatment_amount / treatment_amount | same | SILV_RELIEF_ATU_REGIME.TREATMENT_AMOUNT | H |
| p_funding_cost / planned_treatment_cost | P_FUNDING_COST | SILV_RELIEF_ATU_REGIME.PLANNED_TREATMENT_COST | H |
| p_activity_licensee_id | same | SILV_RELIEF_ATU_REGIME.ACTIVITY_LICENSEE_ID | H |
| p_number_of_apps, p_selected_record, p_rip_id, p_audit_event_id | same | Derived / RESULTS_AUDIT_EVENT | L |
| FrpaAttachmentBean.resultsFrpaAttachmentId, silvRelieveApplicationId, attachmentName, attachmentDescription, mimeTypeCode, mimeType, attachmentData (Blob), resultsFrpaAttachmentGuid, fileSize | SAVE_ATTACHMENT params (`ddl/pkg/RESULTS_108_FRPA_APP.pks:266`) | RESULTS_FRPA_ATTACHMENT.*, RESULTS_FRPA_ATTACH_CONTENT.ATTACHMENT_DATA; GUID and FILE_SIZE are derived | H/M |

Bean-to-cursor mappings: regime cursor `Results108FrpaAppBeanJDBCAdaptor.java:130` and `SilvReliefApplicationDataManager.java:761-770`; attachment cursor `SilvReliefApplicationDataManager.java:829-853`.

**108 amendments.** `Results108FrpaAmendments.java:18` returns STANDARDS_UNIT_ID, STOCKING_STANDARD_UNIT_ID and AMEND_UPDATED_IND for the relief-driven SU amendments. The 311 / 312 amendment tables are covered in §6.

---

### 9. Forest cover (320 summary, 321 maintain, 329 history)

**Tables** (INSERTs in `ddl/pkg/RESULTS_PROCESS_XML.PKS`):

| Table | Columns | Line |
|---|---|---|
| `FOREST_COVER` | FOREST_COVER_ID, OPENING_ID, STOCKING_STANDARD_UNIT_ID (optional), SILV_POLYGON_NO, SILV_POLYGON_AREA, SILV_POLYGON_NET_AREA, STOCKING_STATUS_CODE, STOCKING_TYPE_CODE, SITE_INDEX_SOURCE_CODE, TREE_COVER_PATTERN_CODE, SILV_RESERVE_CODE, REENTRY_YEAR, SILV_RESERVE_OBJECTIVE_CODE, REFERENCE_YEAR, TREE_SPECIES_CODE, SITE_INDEX, RESULTS_SUBMISSION_ID | :3642 |
| `FOREST_COVER_LAYER` | FOREST_COVER_ID, FOREST_COVER_LAYER_ID, FOREST_COVER_LAYER_CODE, TOTAL_STEMS_PER_HA, TOTAL_WELL_SPACED_STEMS_PER_HA, FREE_GROWING_STEMS_PER_HA, WELL_SPACED_STEMS_PER_HA, CROWN_CLOSURE_PCT, BASAL_AREA | :3712 |
| `FOREST_COVER_LAYER_SPECIES` | FOREST_COVER_ID, FOREST_COVER_LAYER_ID, SPECIES_ORDER, TREE_SPECIES_PCT, AVG_AGE, AVG_HEIGHT, TREE_SPECIES_CODE | :3755 |
| `FOREST_COVER_NON_MAPPED_AREA` | FOREST_COVER_ID, NON_MAPPED_AREA_ID, NON_MAPPED_AREA, STOCKING_STATUS_CODE, STOCKING_TYPE_CODE, REVISION_COUNT (no other audit columns) | :3693 |
| `FORHEALTH_RSLT` (damage agents) | FORHEALTH_RSLT_ID, OPENING_ID, INCIDENCE_AREA, INCIDENCE_PCT, OBSERVATION_DATE, SILV_DAMAGE_AGENT_CODE, FOREST_COVER_ID, FOREST_COVER_LAYER_ID | :3786 |
| `FOREST_COVER_GEOMETRY` | SDO geometry plus FEATURE_AREA, FEATURE_PERIMETER, CAPTURE_METHOD_CODE, DATA_SOURCE_CODE, FEATURE_CLASS_SKEY, OBSERVATION_DATE, DATA_QUALITY_COMMENT | `ddl/pkg/RESULTS_FOREST_COVER_GEOMETRY.PKS:490` |

**History.** Every save archives the prior state into `FOREST_COVER_ARCHIVE`, `FOREST_COVER_LAYER_ARCHIVE`, `FOREST_COVER_LAYER_SPECIES_ARC`, `FOREST_COVER_NON_MAPPED_ARC`, `FORHEALTH_RSLT_ARCHIVE` and `FOREST_COVER_ARCHIVE_GEOMETRY`, keyed by `ARCHIVE_DATE` (`RESULTS_PROCESS_XML.PKS:3122-3274`). `OPENING_LAND_STATUS_DATE` is the snapshot key that 321 and 329 use to read history.

**Write path is not per-row.**
1. `ForestCoverStore` (`ca/bc/gov/mof/results/data/loader/ForestCoverStore.java`) clears the GTTs (`RESULTS_XML_SUBMISSION.CLEAR_TEMP_TABLES` / `USER_SUBMISSION_DATA`, :225-253).
2. It accumulates each polygon, NMA, layer, species and damage row into the `RESULTS_ACCUMU_*_TEMP` global temporary tables (`ACCUMULATE_POLYGON` / `_NONMAP_AREA` / `_LAYER` / `_SPECIES` / `_DAMAGE`; descriptors `ResultsXMLSubmission.java:16,49,61,76,88` and `Results321OpenForestCov.java:70`; Java :358, :664-689).
3. It calls `RESULTS_PROCESS_XML.PROCESS_FOREST_COVER` (:466-477), which archives the old rows and rewrites them.

Deletes use `RESULTS_320_FOREST_COV_SUMM.REMOVE_FC_WITH_LAYERS` / `REMOVE_FOREST_COVER` (`ResultsForestCoverDataManager.java:55,99`).

**Java object model** (`ca/bc/gov/mof/results/biz/*`):
- `ForestCover` (:14-18; openingId, licenseeId, standardUnitCodes, polygons)
- → `ForestCoverPolygon` (:69-105)
- → `Layer[5]` (`Layer.java:20-43`)

Each `Layer` row holds three `ForestCoverLayer` columns: inventory, silviculture and veteran. The layer-code matrix is `{I,S,V},{1,1S,V},{2,2S,V},{3,3S,V},{4,4S,V}`, described as Inventory / Silviculture-even-aged / Veteran, then Mature / Pole / Sapling / Regen with silviculture layers 1S–4S for uneven-aged stands (`ForestCoverPolygon.java:30-66`). Each `ForestCoverLayer` (:14-35) holds species (`ForestCoverSpecies` :9-17) and damage agents (`DamageAgent` :8-16). `NonMappedArea` (:8-13) hangs off the polygon. The data-bean wrappers are `ForestCoverDataBean`, `ForestCoverPolygonDataBean`, `ForestCoverLayerDataBean`, `SpeciesDataBean`, `DamageAgentDataBean` and `NonMappedAreaDataBean` in `results/data/beans`.

| Java class.field | Param (ACCUMULATE_*) / read alias (321 cursors) | table.column | Conf |
|---|---|---|---|
| ForestCoverPolygon.forestCoverId / originalForestCoverId | P_FOREST_COVER_ID / P_ORIGINAL_FOREST_COVER_ID (the original id keeps the spatial link on update) | FOREST_COVER.FOREST_COVER_ID | H |
| .openingId | P_OPENING_ID | FOREST_COVER.OPENING_ID | H |
| .stockingStandardUnitId / .standardsUnitId | P_STANDARDS_UNIT_ID (the SU label, resolved to an id) | FOREST_COVER.STOCKING_STANDARD_UNIT_ID | H |
| .polygonNo | P_SILV_POLYGON_NO / SILV_POLYGON_NO | FOREST_COVER.SILV_POLYGON_NO | H |
| .polygonArea / .polygonNetArea | P_SILV_POLYGON_AREA / SILV_POLYGON_NET_AREA | FOREST_COVER.SILV_POLYGON_AREA / SILV_POLYGON_NET_AREA (gross / net) | H |
| .referenceYear, .reEntryYear, .siteIndex | P_REFERENCE_YEAR, P_REENTRY_YEAR, P_SITE_INDEX | Same-named columns | H |
| .reserveTypeCode / .reserveObjectiveCode | P_SILV_RESERVE_CODE / P_SILV_RESERVE_OBJECTIVE_CODE | FOREST_COVER.SILV_RESERVE_CODE / SILV_RESERVE_OBJECTIVE_CODE | H |
| .siteIndexSourceCode, .treeSpeciesCode, .treeCoverPatternCode | same | Same-named columns | H |
| .siteClassCode | cursor SITE_CLASS_CODE | FOREST_COVER_ARCHIVE.SITE_CLASS_CODE (in the archive only, not in the live INSERT) | M |
| .stockingStatusCode / .stockingTypeCode | same | FOREST_COVER.STOCKING_STATUS_CODE / STOCKING_TYPE_CODE | H |
| .submissionId | P_RESULTS_SUBMISSION_ID | FOREST_COVER.RESULTS_SUBMISSION_ID → RESULTS_ELECTRONIC_SUBMISSION | H |
| .geometry, .featureClassSkey, .captureMethodCode, .dataSourceCode, .observationDate, .dataQualityComment, .spatialInd | P_GEOMETRY, P_FEATURE_CLASS_SKEY, …, P_SPATIAL_PRESENT_IND | FOREST_COVER_GEOMETRY.* | H |
| .includeExhibitAInd | P_INCLUDE_EXHIBIT_A_IND | Drives `processExhibitASpatial` (`ForestCoverStore.java:339-352`) | M |
| .lastActionDate, .hasComment | cursor LAST_ACTION_DATE, COMMENT_IND | Derived | L |
| ForestCoverLayer.layerId / layerCode | P_FOREST_COVER_LAYER_ID / P_FOREST_COVER_LAYER_CODE | FOREST_COVER_LAYER.FOREST_COVER_LAYER_ID / FOREST_COVER_LAYER_CODE → `FOREST_COVER_LAYER_CODE` | H |
| .crownClosure, .basalArea, .totalStems, .totalWellSpaced, .wellSpaced, .freeGrowingStems | P_CROWN_CLOSURE_PCT, P_BASAL_AREA, P_TOTAL_STEMS_PER_HA, P_TOTAL_WELL_SPACED_STEMS, P_WELL_SPACED_STEMS_PER_HA, P_FREE_GROWING_STEMS_PER_HA | CROWN_CLOSURE_PCT, BASAL_AREA, TOTAL_STEMS_PER_HA, TOTAL_WELL_SPACED_STEMS_PER_HA, WELL_SPACED_STEMS_PER_HA, FREE_GROWING_STEMS_PER_HA | H |
| ForestCoverSpecies.order, speciesCode, speciesPercent, age, height | (order is implicit) P_TREE_SPECIES_CODE, P_TREE_SPECIES_PCT, P_AVG_AGE, P_AVG_HEIGHT | FOREST_COVER_LAYER_SPECIES.SPECIES_ORDER, TREE_SPECIES_CODE, TREE_SPECIES_PCT, AVG_AGE, AVG_HEIGHT | H |
| DamageAgent.damageAgentCode, damagePercent, area, layerId | P_SILV_DAMAGE_AGENT_CODE, P_INCIDENCE_PCT, P_INCIDENCE_AREA, P_FOREST_COVER_LAYER_ID | FORHEALTH_RSLT.SILV_DAMAGE_AGENT_CODE, INCIDENCE_PCT, INCIDENCE_AREA, FOREST_COVER_LAYER_ID → `SILV_DAMAGE_AGENT_CODE` (search: `Results125DamageAgentSrch.java:15`) | H |
| NonMappedArea.nonMappedAreaId, nonMappedArea, stockingStatusCode, stockingTypeCode, revisionCount | P_NON_MAPPED_AREA_ID, P_NON_MAPPED_AREA, P_STOCKING_STATUS_CODE, P_STOCKING_TYPE_CODE (also `Results321SubNonMapped.java:15` with P_REVISION_COUNT) | FOREST_COVER_NON_MAPPED_AREA.* | H |

**Read-side beans:**
- `Results320ForestCovSummBean` (cursor `…Adaptor.java:89`, with derived TREE_SPECIES_1..3 and SSU_SORT)
- `Results321OpenForestCovBean` (:83)
- `Results321SubLayerBean` / `SubSpeciesBean` / `SubDamageAgentBean` / `SubNonMappedBean` (all keyed by P_OPENING_ID, P_OPENING_LAND_STATUS_DATE and P_FOREST_COVER_ID)
- `Results329ForestCoverHistBean` (FC_DATE, NP, NSR, IMM, OTHER, TOTAL per snapshot)
- 336 FC history map

**Code tables:** `STOCKING_STATUS_CODE`, `STOCKING_TYPE_CODE`, `SILV_RESERVE_CODE`, `SILV_RESERVE_OBJECTIVE_CODE`, `TREE_COVER_PATTERN_CODE`, `SITE_INDEX_SOURCE_CODE`, `SITE_CLASS_CODE`, `TREE_SPECIES_CODE`, `FOREST_COVER_LAYER_CODE`, `SILV_DAMAGE_AGENT_CODE`.

---

### 10. Land status (330)

**Table:** `OPENING_LAND_STATUS`, PK (OPENING_ID, OPENING_LAND_STATUS_DATE). INSERT: `ddl/pkg/RESULTS_LAND_STATUS.PKS:349`. Also `LAND_STATUS_DATE`.

**Java:** `Results330LandStatusBean`. **Package:** `Results330LandStatus.java:18` (filters: P_POST_HARVEST_IND, P_REGEN_IND, P_FREE_GROW_IND). The latest snapshot date comes from `Results_Land_Status.get_land_status_date` (`OpeningDataManager.java:68`).

| Cursor alias → bean | table.column | Conf |
|---|---|---|
| OPENING_LAND_STATUS_DATE | OPENING_LAND_STATUS.OPENING_LAND_STATUS_DATE | H |
| NP_UNN_AREA, NP_NAT_AREA, NP_FOR_AREA | Same-named columns (non-productive) | H |
| NSR_NPL_AREA, NSR_PL_AREA, NSR_NAT_AREA | Same-named columns (not satisfactorily restocked) | H |
| SR_ART_AREA, SR_NAT_AREA | Same-named columns (immature, stocked) | H |
| MAT_AREA, NC_BR_AREA, FG_NORM_AREA | Same-named columns | H |
| TOTAL_NP, TOTAL_NSR, TOTAL_IMM, TOTAL_OTHER, GRAND_TOTAL | Derived sums | H (derived) |

Cursor mapping: `Results330LandStatusBeanJDBCAdaptor.java:84`.

---

### 11. Attachments (401) and other BLOBs

**Table:** `OPENING_ATTACHMENT` (INSERT `ddl/pkg/RESULTS_401_ATTACHMENTS.PKS:200`): OPENING_ATTACHMENT_FILE_ID, OPENING_ID, ATTACHMENT_NAME, ATTACHMENT_DESCRIPTION, MIME_TYPE_CODE, ATTACHMENT_DATA (BLOB), plus audit columns.

**Java:** `Results401AttachmentsBean` (:52-71; `p_attachment_data` is a `java.sql.Blob`). **Package:** `Results401Attachments.java:18` (`P_ATTACHMENT_DATA<BLOB>`), executed through `BlobStoredProcedure`.

| Java field | Param / alias | table.column | Conf |
|---|---|---|---|
| p_opening_attachment_file_id / opening_attachment_file_id | P_OPENING_ATTACHMENT_FILE_ID | OPENING_ATTACHMENT.OPENING_ATTACHMENT_FILE_ID | H |
| p_attachment_name, p_attachment_description | same | ATTACHMENT_NAME, ATTACHMENT_DESCRIPTION | H |
| p_mime_type_code / p_mime_type | same | MIME_TYPE_CODE → `MIME_TYPE_CODE` (MIME_TYPE is the code table description) | H |
| p_attachment_data | P_ATTACHMENT_DATA | ATTACHMENT_DATA (BLOB) | H |
| p_opening_attachment_guid / opening_attachment_guid | P_OPENING_ATTACHMENT_GUID | OPENING_ATTACHMENT_GUID (not in the repo INSERT list; probably a default or derived value) | L |
| file_size | cursor FILE_SIZE | `DBMS_LOB.GETLENGTH(ATTACHMENT_DATA)` | L |
| p_update_userid, p_revision_count | same | UPDATE_USERID, REVISION_COUNT | H |

**Other BLOB stores:**

| Store | Table / call |
|---|---|
| Standards attachments | `STANDARDS_REGIME_ATTACH_FILE.ATTACHMENT_DATA` (`StandardsDataManager.java:501-697`) |
| FRPA attachments | `RESULTS_FRPA_ATTACH_CONTENT.ATTACHMENT_DATA` (§8) |
| Map images | `OPENING_MAP_IMAGE.MAP_IMAGE`, `ACTIVITY_TU_MAP_IMAGE.MAP_IMAGE`, `FOREST_COVER_MAP_IMAGE_CONTENT.MAP_IMAGE` (`ddl/pkg/RESULTS_MAP_IMAGE.PKS:168,231,338`); the 335 SP map uses `P_MAP_IMAGE<BLOB>` |

---

### 12. Comments (130 summary / 131 list / 132 editor)

**Tables:**
- `SILVICULTURE_COMMENT` (INSERT `ddl/pkg/RESULTS_132_COMMENT_EDITOR.PKS:444`): SILVICULTURE_COMMENT_ID, COMMENT_DATE, SILV_COMMENT_SOURCE_CODE, SILV_COMMENT_TYPE_CODE, COMMENT_TEXT, plus audit columns.
- Link tables, one chosen by `P_SILV_COMMENT_SOURCE` (`:95-125`):

| P_SILV_COMMENT_SOURCE | Link table | Required key |
|---|---|---|
| 'OPEN' | `OPENING_COMMENT_LINK` | OPENING_ID |
| 'SU' (type ≠ 'MILSTONE') | `STOCKING_COMMENT_LINK` | STOCKING_STANDARD_UNIT_ID |
| 'SU' (type 'MILSTONE') | `STOCKING_MILESTONE_CMT_LINK` | (STOCKING_STANDARD_UNIT_ID, SILV_MILESTONE_TYPE_CODE) |
| 'RSLT' | `ACTIVITY_TU_COMMENT_LINK` | ACTIVITY_TREATMENT_UNIT_ID |
| 'PROJ' | `SILV_PROJECT_COMMENT_LINK` | SILVICULTURE_PROJECT_ID |

**Java:** `Results130CommentSummaryBean` (:23-24), `Results131CommentListBean` (:11-12), `Results132CommentEditorBean` (:11-12). **Packages:** `Results130CommentSummary.java:15`, `Results131CommentList.java:15`, `Results132CommentEditor.java:15`.

| Java field | Param / alias | table.column | Conf |
|---|---|---|---|
| p_silviculture_comment_id / silviculture_comment_id | P_SILVICULTURE_COMMENT_ID | SILVICULTURE_COMMENT.SILVICULTURE_COMMENT_ID | H |
| p_silv_comment_source | P_SILV_COMMENT_SOURCE | SILV_COMMENT_SOURCE_CODE → `SILV_COMMENT_SOURCE_CODE` | H |
| p_silv_comment_type / silv_comment_type | P_SILV_COMMENT_TYPE | SILV_COMMENT_TYPE_CODE → `SILV_COMMENT_TYPE_CODE` | H |
| p_comment_date / comment_date | P_COMMENT_DATE | COMMENT_DATE | H |
| p_comment_text / comment_text | P_COMMENT_TEXT | COMMENT_TEXT | H |
| p_comment_update_userid | same | UPDATE_USERID | H |
| p_opening_id, p_stocking_standard_unit_id, p_activity_treatment_unit_id, p_silviculture_project_id, p_silv_milestone_type | same | Link table keys | H |
| p_description (132), description / comment_ind (130) | same | Code table description / derived | L |

`RESULTS_UPSERT_RATIONALE_CMT` (`ddl/prc/RESULTS_UPSERT_RATIONALE_CMT.prc`) handles amendment-rationale comments.

---

### 13. Amalgamation (210 approve, 345 request)

**Tables:**

| Table | Columns | Source |
|---|---|---|
| `OPENING_AMALGAMATION` | OPENING_AMALGAMATION_ID, OPENING_ID (the new amalgamated opening, status 'AMG' until approved), XML_SUBMISSION_IND, SUBMITTED_BY_USERID, SUBMITTED_DATE, APPROVED_BY_USERID, APPROVED_DATE | `ddl/pkg/RESULTS_OPENING_AMALGAMATION.PKS:447` |
| `AMALGAMATED_OPENING` | OPENING_AMALGAMATION_ID, OPENING_ID (source), PRIMARY_OPENING_IND | `:507` |

The new OPENING row is copied from the primary source (`:340`). See also `ddl/prc/results_amal_opening_object.prc`.

**Java:** `Results345OpenAmalgBean` (:50-61), `Results210AmalgAppBean` (:11-36). **Packages:** `Results345OpenAmalg.java:18`, `Results210AmalgApp.java:18,28`.

| Java field | Param / alias | table.column | Conf |
|---|---|---|---|
| p_opening_ids_list (345) | P_OPENING_IDS_LIST (delimited list) | AMALGAMATED_OPENING.OPENING_ID rows | H |
| p_amalg_opening_id (345), p_new_opening_id (210) | same | OPENING_AMALGAMATION.OPENING_ID (new opening) | H |
| p_opening_amalgamation_id (210) | same | OPENING_AMALGAMATION.OPENING_AMALGAMATION_ID | H |
| opening_id, primary_ind (210 cursor) | OPENING_ID, PRIMARY_IND | AMALGAMATED_OPENING.OPENING_ID, PRIMARY_OPENING_IND | H |
| p_act_harv_start_dt, p_ph/rg/fg_declared_date, opening_gross_area, ph/rg/fg_declared_dt | same | Derived from CBOA and STOCKING_MILESTONE of the sources | M |
| p_submitted_by_user, p_submission_date, p_xml_submission | same | SUBMITTED_BY_USERID, SUBMITTED_DATE, XML_SUBMISSION_IND | H |
| p_reject_note, p_email_sent_ind, p_audit_event_id, p_user_id | same | RESULTS_AUDIT_EVENT.DESCRIPTION / EMAIL_SENT_IND / RESULTS_AUDIT_EVENT_ID / USER_ID | M |
| p_update_userid, p_update_timestamp, p_revision_count | same | OPENING_AMALGAMATION audit columns | H |

`GET_MILESTONE_INFORMATION(P_OPENING_ID NUMERIC, P_SILV_MILESTONE_TYPE)` is a function in 210 (`Results210AmalgApp.java:18`).

---

### 14. Projects and treatment regimes (520 / 521 / 525 / 530 / 531)

**`SILVICULTURE_PROJECT`** (INSERT `ddl/pkg/RESULTS_SILVICULTURE_PROJECT.PKS:1301`; trigger `ddl/trg/RESULTS_SP_AR_IUD_TRG.TRG`). ATU.SILVICULTURE_PROJECT_ID links n ATUs ("project units") to one project.

**Java:** `ProjectBean` (`ProjectBean.java:25-57`), `ProjectBeanKey` (:24-27; natural key base / year / org / sequence), `ProjectSearchBean`, `OpeningQuery` (521).

**Calls** (`ProjectDataManager.java`):
- 525 GET: `:53` (by id) and `:154` (by natural key)
- 520 search: `:248`
- 521 opening project list: `:320` (tombstone parameters)
- 525 SAVE: `:500-540`
- REMOVE: `:568`
- Cursor → bean: `populateProjectBean` `:618-759`
- Item save of unit bid price: `ActivityDataManager.java:522` (`RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM`: P_SILVICULTURE_PROJECT_ID, P_ACTIVITY_TREATMENT_UNIT_ID, P_UNIT_BID_PRICE → ATU.UNIT_BID_PRICE, P_ATU_REVISION_COUNT)

| ProjectBean field | 525 SAVE param (pos) / cursor alias | table.column | Conf |
|---|---|---|---|
| silvProjectId | P_SILVICULTURE_PROJECT_ID (1, IN OUT) / silviculture_project_id | SILVICULTURE_PROJECT.SILVICULTURE_PROJECT_ID | H |
| searchProjectId (entryProjectId) | P_PROJECT_ID (2) / project_id | Display id = base + year + org code + sequence | H (derived) |
| silvBaseCode | P_SILV_BASE_CODE (3) | SILV_BASE_CODE | H |
| fiscalYear | P_FISCAL_YEAR (4) | FISCAL_YEAR | H |
| orgUnitNum / orgUnitCode | P_ORG_UNIT_NO (5) / org_unit_code | ORG_UNIT_NO (code from ORG_UNIT) | H |
| projectSequence | P_PROJECT_SEQUENCE (6) | PROJECT_SEQUENCE | H |
| projectLocation | P_PROJECT_LOCATION (7) | PROJECT_LOCATION | H |
| projectStatusCode | P_PROJECT_STATUS_CODE (8) / project_status_code or silv_project_status_code | SILV_PROJECT_STATUS_CODE → `SILV_PROJECT_STATUS_CODE` (also derived and updated by `update_derived_project_status`, `RESULTS_ATU.PKS:2609-2620`) | H |
| clientNum / clientName | P_CLIENT_NUMBER (9) | CLIENT_NUMBER | H |
| startDate, viewDate | P_START_DATE (10), P_VIEW_DATE (11) | START_DATE, VIEW_DATE | H |
| coordinatorUserId | P_COORDINATOR_USERID (12) | COORDINATOR_USERID | H |
| totalOverheadCost | P_OVERHEAD_COST (13) / overhead_cost | OVERHEAD_COST | H |
| crewHireCode | P_CREW_CONTRACT_HIRE_CODE (14) | CREW_CONTRACT_HIRE_CODE → `CREW_CONTRACT_HIRE_CODE` | H |
| adminZone | P_DIST_ADMIN_ZONE (15) | DIST_ADMIN_ZONE | H |
| unitBidCode | P_UNIT_BID_CODE (16) | UNIT_BID_CODE → `UNIT_BID_CODE` | H |
| (session user) | P_UPDATE_USERID (17) | UPDATE_USERID | H |
| revisionCount | P_REVISION_COUNT (18) | REVISION_COUNT | H |
| completedArea/Trees/Plots, remaining*, totalBidPrice, avgUnitCost, avgUnitBidPrice, totalPlanned/ActualOnsiteCost, completionDate, commentId | cursor | Aggregates over the project's ATUs | H (derived) |

**Treatment regimes:**

| Table | Columns | Source |
|---|---|---|
| `TREATMENT_REGIME` | TREATMENT_REGIME_ID, TREATMENT_REGIME_NAME, ORG_UNIT_NO, BGC_ZONE_CODE, BGC_SUBZONE_CODE, BGC_VARIANT, BGC_PHASE, BEC_SITE_SERIES, BEC_SITE_TYPE, BEC_SERAL | `ddl/pkg/RESULTS_TREATMENT_REGIME.PKS:648` |
| `TREATMENT_REGIME_ACTIVITY` | TREATMENT_REGIME_ACTIVITY_ID, TREATMENT_REGIME_ID, ACTIVITY_START_OFFSET_YEARS, SILV_BASE_CODE, SILV_TECHNIQUE_CODE, SILV_METHOD_CODE, SILV_OBJECTIVE_CODE_1..3 | `ddl/pkg/RESULTS_TREAT_REGIME_ACTIVITY.PKS:561` |

531 COPY creates planned ATUs on an opening from a regime (`TreatmentRegimeDataManager.java:302-318`).

| Java class.field | Param (pos) / alias | table.column | Conf |
|---|---|---|---|
| TreatmentRegime.treatmentRegimeId, treatmentRegimeName, orgUnitNum (`TreatmentRegime.java:20-22`) | 530 SAVE P_TREATMENT_REGIME_ID (1), P_TREATMENT_REGIME_NAME (2), P_ORG_UNIT_NO (3) | TREATMENT_REGIME.* | H |
| .bgcZoneCode/SubzoneCode/Variant/Phase, .becSiteSeriesCd, .becSiteSeriesPhaseCd, .becSeral | P_BGC_* (4–7), P_BEC_SITE_SERIES_CD (8), P_BEC_SITE_SERIES_PHASE_CD (9), P_BEC_SERAL (10) | BGC_*, BEC_SITE_SERIES, **BEC_SITE_TYPE**, BEC_SERAL | H |
| .revisionCount | P_REVISION_COUNT (12) | REVISION_COUNT | H |
| .openingId, .overrideActivationDate | 531 GET/COPY P_OPENING_ID, P_OVERRIDE_ACTIVATION_DATE | Target opening; base date for planned ATU dates | H |
| .disturbanceStartDate / .disturbanceCompletionDate, .hasActivityIn | cursor disturbance_start_date / disturbance_end_date, has_activity_ind | Derived | L |
| ActivityBean.activityUnitId (**reused** as the regime activity id), treatmentRegimeId, activityStartOffsetYears, silvBaseCode, silvMethodCode, silvObjectiveCode1..3, silvTechniqueCode, revisionCount | 531 SAVE P_TREATMENT_REGIME_ACTIVITY_ID (1) … P_SILV_TECHNIQUE_CODE (9), P_UPDATE_USERID (10), P_REVISION_COUNT (11) (`ActivityDataManager.java:476-486`) | TREATMENT_REGIME_ACTIVITY.* | H |

Bindings: `TreatmentRegimeDataManager.java:201-212`, cursor mapping `:370-426`, `ActivityDataManager.java:688-799`.

---

### 15. Event tracking and history (610 / 615, 313 / 314)

**Tables** (`ddl/pkg/RESULTS_AUDIT.PKS:296,370`):
- `RESULTS_AUDIT_EVENT`: RESULTS_AUDIT_EVENT_ID, STANDARDS_REGIME_ID, SILVICULTURE_PROJECT_ID, OPENING_ID, OPENING_AMENDMENT_NUMBER, RESULTS_AUDIT_ACTION_CODE, ACTION_DATE, EMAIL_SENT_IND, USER_ID, XML_SUBMISSION_ID, DESCRIPTION, ENTRY_*.
- `RESULTS_AUDIT_DETAIL`: RESULTS_AUDIT_DETAIL_ID, RESULTS_AUDIT_EVENT_ID, TABLE_NAME, COLUMN_NAME, BUSINESS_IDENTIFIER, OLD_VALUE, NEW_VALUE, ENTRY_*.
- `RESULTS_AUDIT_GEOMETRY` holds geometry diffs.

**How details are written.** Details are written **by row triggers** on OPENING, CBOA, SSU, STOCKING_ECOLOGY, STOCKING_LAYER and their species tables, the `*_AMD` tables, STOCKING_MILESTONE, ATU, PLANTING_RSLT, SILVICULTURE_PROJECT, the STANDARDS_REGIME* tables and the geometry tables (`ddl/trg/RESULTS_*_AR_IUD_TRG.*`).

A trigger writes details only when:
- `Results_Globals.GET_AUDITING_ENABLED_IND='Y'`, and
- the opening can be updated in its current status.

The event id comes from `Results_Globals` (`ddl/trg/RESULTS_O_AR_IUD_TRG.TRG:20-40`).

**The rewrite must reproduce these package globals (session context) if it writes the tables directly, or the triggers will log nothing or attach details to the wrong event.**

**Java:** `Results610EventTrackHistBean`, `Results615EventTrackDetBean`. **Packages:** `Results610EventTrackHist.java:15` (P_TYPE selects opening or standards history), `Results615EventTrackDet.java:15`.

| Bean item field | Cursor alias | table.column | Conf |
|---|---|---|---|
| audit_event_id | AUDIT_EVENT_ID | RESULTS_AUDIT_EVENT.RESULTS_AUDIT_EVENT_ID | H |
| event_date_time, user_name, event, description | EVENT_DATE_TIME, USER_NAME, EVENT, DESCRIPTION | ACTION_DATE, USER_ID, RESULTS_AUDIT_ACTION_CODE (description), DESCRIPTION | M |
| xml_file_name | XML_FILE_NAME | RESULTS_ELECTRONIC_SUBMISSION.USER_FILENAME (through XML_SUBMISSION_ID) | M |
| email_sent_ind, sent_to | EMAIL_SENT_IND, SENT_TO | EMAIL_SENT_IND; RESULTS_DISTRICT_PROFILE.INBOX_NOTIFIER_EMAIL_ADDRESS | M |
| opening_amendment_number, stocking_event_history_id | same | RESULTS_AUDIT_EVENT.OPENING_AMENDMENT_NUMBER; STOCKING_EVENT_HISTORY.STOCKING_EVENT_HISTORY_ID | H |
| (615) table_name, column_name, old_value, new_value, business_identifier, entry_timestamp, entry_userid | same | RESULTS_AUDIT_DETAIL.* | H |

Cursor mappings: 610 `Results610EventTrackHistBeanJDBCAdaptor.java:55`; 615 `Results615EventTrackDetBeanJDBCAdaptor.java:56`.

**Other history tables:**
- Stocking-standard history (313 / 314): `STOCKING_EVENT_HISTORY` plus `*_ARCHIVE` (§6.2).
- Amendment numbering: `OPENING_AMENDMENT_HISTORY` (OPENING_ID, OPENING_AMENDMENT_NUMBER, AMENDMENT_USERID, AMENDMENT_DATE, SUBMITTED_BY_USERID, SUBMITTED_DATE, APP_ENT_BY_USERID, APPROVE_DATE; `RESULTS_OPENING_AMALGAMATION.PKS:827`, logic in `RESULTS_OPENING.create_amendment[_history]`, `RESULTS_OPENING.PKS:120-128,737`).
- Code table: `RESULTS_AUDIT_ACTION_CODE` (for example 'SPA', 'AMD').

---

### 16. Inbox / submissions (201) and preview

**Java:** `Results201InboxSrchBean` (`p_update_userid` :29). **Package:** `Results201InboxSrch.java:18`.

The cursor is built from the GTT `RESULTS201_INBOX_SEARCH_TEMP` over OPENING (status SUB / AMD / AMG), STANDARDS_REGIME, SILV_RELIEF_APPLICATION and OPENING_AMALGAMATION. Approve and reject actions use `P_OP_REVISION_COUNT` (OPENING), `P_CBOA_REVISION_COUNT` (CBOA) and `P_SSU_REVISION_COUNT` (SSU) for locking, and `P_REJECT_NOTE`.

| Item field | Alias | Source | Conf |
|---|---|---|---|
| inbox_type | INBOX_TYPE | `DECODE(opening_status_code,'DFT','Opening','AMG','Amalgamate','Amendment')` | H |
| open_id, opening_number, licence, cp, tm, cb | same | OPENING / CBOA | H |
| opening_amendment_number, silv_relief_application_id, opening_amalgamation_id, standards_id, rip_id | same | Keys of the item under review | H |
| admin_district_no, client_desc, status, submit, submitted_by_userid, multi_ssu_ind, preview_comment_ind | same | OPENING / FOREST_CLIENT / derived | M |
| op_/cboa_/ssu_revision_count | same | OPENING / CBOA / SSU .REVISION_COUNT | H |

Cursor mapping: `Results201InboxSrchBeanJDBCAdaptor.java:72`.

**Related tables:**
- `RESULTS_ELECTRONIC_SUBMISSION` (ESF / XML upload header): RESULTS_SUBMISSION_ID, SUBMISSION_TIMESTAMP, SUBMITTED_BY, ORG_UNIT_NO, CLIENT_NUMBER, CLIENT_LOCN_CODE, USER_FILENAME (`RESULTS_PROCESS_XML.PKS:370`). Referenced by `*.RESULTS_SUBMISSION_ID`.
- `RESULTS_INBOX_PREVIEW` (`ResultsInboxPreviewPkg.java:18` → `ddl/pkg/RESULTS_INBOX_PREVIEW_PKG.PKS:219`): RESULTS_INBOX_PREVIEW_ID, OPENING_ID, OPENING_AMENDMENT_NUMBER, STANDARDS_REGIME_ID, SILV_RELIEF_APPLICATION_ID, OPENING_AMALGAMATION_ID, PREVIEWER_USERID, DATE_PREVIEWED, PREVIEWER_COMMENT, plus audit columns. The parameters match the columns 1:1, including `P_ENTRY_USERID` and `P_ENTRY_TIMESTAMP`.
- `RESULTS_DISTRICT_PROFILE` (`ResultsDistrictOptions.java:18` → `ddl/pkg/RESULTS_DISTRICT_OPTIONS.PKS:150`): ORG_UNIT_NO, GEN_OPENING_NUMBER_IND, INBOX_NOTIFIER_EMAIL_ADDRESS (param `P_INBOX_NOTIFIER_EMAIL`).

---

### 17. Annual silviculture accomplishment (341)

**Table:** `SILV_ACTIVITY_SUMMARY` (INSERT `ddl/pkg/RESULTS_341_ANNUAL_SILV_ACCOMP.PKS:389`). **Java:** `Results341AnnualSilvAccompBean` (`p_revision_count` :20, `p_update_userid` :30, item `revision_count` :42). **Package:** `Results341AnnualSilvAccomp.java:15`.

| Java field | Param / alias | table.column | Conf |
|---|---|---|---|
| p_silv_activity_summary_id / silv_activity_summary_id | P_SILV_ACTIVITY_SUMMARY_ID | SILV_ACTIVITY_SUMMARY_ID | H |
| p_org_unit_no | P_ORG_UNIT_NO | ORG_UNIT_NO | H |
| p_forest_file_id | P_FOREST_FILE_ID | FOREST_FILE_ID | H |
| p_fiscal_year | P_FISCAL_YEAR | FISCAL_YEAR | H |
| p_silv_base/technique/method/fund_srce_code (+ *_desc) | same | SILV_BASE_CODE, SILV_TECHNIQUE_CODE, SILV_METHOD_CODE, SILV_FUND_SRCE_CODE | H |
| p_area / area | P_AREA | **TREATMENT_AREA** | H |
| p_client_acronym/number/locn_code/name, p_forest_region, p_sb_fund_ind | same | Filters (FOREST_CLIENT, `SilGetSbFundInd`) | M |
| p_revision_count, p_update_userid | same | REVISION_COUNT, UPDATE_USERID | H |

Cursor mapping: `Results341AnnualSilvAccompJDBCAdaptor.java:61`.

---

### 18. Client / licensee and org units (sil 21 / 30 / 53 / 98, ClientBean, OrgUnitBean)

These are **read-only** references to the shared FTA / CLIENT schema.

| Java bean | Call | Columns / tables | Conf |
|---|---|---|---|
| `Sil21ClientSearchBean` (`ca/bc/gov/mof/sil/common/data/beans/Sil21ClientSearchBean.java:11-25`) | `results_21_client_search.GET_CLIENT_SEARCH` (`PkgSil21ClientSearch.java:19`) | client_number, client_acronym, display_client_number (`NVL(acronym, number)`), client_name, legal_first_name, legal_middle_name, client_locn_code, client_locn_name, city, client_status_code ← `FOREST_CLIENT`, `CLIENT_ACRONYM` (outer join), `CLIENT_LOCATION` (`ddl/pkg/RESULTS_21_CLIENT_SEARCH.PKS:62-84`) | H |
| `Sil30ClientBean` (:10-11) | `pkg_sil30_client.FILL_CLIENT(P_CLIENT_ACRONYM, P_CLIENT_NUMBER)` (`PkgSil30Client.java:19`) | Resolves acronym ↔ number (CLIENT_ACRONYM) | M |
| `Sil30ClientLocationBean` | `pkg_sil30_client.GET_LOCATION` (:28) | CLIENT_LOCATION.* (address, phones, LOCN_EXPIRED_IND, RETURNED_MAIL_DATE, …) | M |
| `Sil30NurseryLocationBean` | `GET_NURSERY` (:58) | Nursery client locations (COAST_INTERIOR_CODE) | M |
| `Sil98GetClientLocationsBean` (:12-15), `Sil98SetDefaultClientLocationBean` | `SIL_98_DFLT_CLIENT_LOCN_V001.SET_DEFAULT` (`Sil98DefaultClientLocation.java:18`) | User default client location (per application acronym and user id) | M |
| `SilGetClientNameBean` | `SIL_GET_CLIENT_NAME(P_CLIENT_NUMBER)` (`PkgSilCommonFunctions.java:19`) | FOREST_CLIENT.CLIENT_NAME | M |
| `ClientBean` (`ca/bc/gov/mof/results/data/beans/ClientBean.java:15-17`) | 505 client cursor (`StandardsDataManager.java:1130-1142`) | CLIENT_NUMBER, CLIENT_NAME, CLIENT_ACRONYM | H |
| `OrgUnitBean` (`OrgUnitBean.java:15-17`) | 505 org-unit cursor (`StandardsDataManager.java:1095-1107`) | `ORG_UNIT.ORG_UNIT_NO`, `ORG_UNIT_CODE`, `ORG_UNIT_NAME` | H |
| `Sil53OrgMgmtUnitSearchBean` (:11-15) | `pkg_sil53_org_mgmt_unit_search` (`PkgSil53OrgMgmtUnitSearch.java:18`) | org_unit_code, mgmt_unit_type, mgmt_unit_id, description | M |
| `SilGetOrgUnitBean`, `SilGetRollupRegionNoBean`, `SilGetUserOrgRollupBean`, … | Various `sil_*` functions | `ORG_UNIT` hierarchy (ROLLUP_REGION_NO used for region/HQ visibility, `RESULTS_OPENING.PKS:379`) | M |

**Code lists** (`ResultsCodeLists.java`, `PkgSilCodeLists.java:19-311`): GET_ORG_UNIT, GET_OPEN_CATEGORY, GET_SILV_ADMIN_ZONE, GET_SILV_BASE_CODE, and so on. Each returns a code/description cursor from the corresponding `*_CODE` table.

---

### 19. Key code tables referenced (summary)

`OPENING_STATUS_CODE`, `OPEN_CATEGORY_CODE`, `OPEN_CATEGORY_SITE_PLAN_CODE`, `OPEN_VIEWABLE_CATEGORY`, `TSB_NUMBER_CODE`, `TSA_NUMBER_CODE`, `AGE_CLASS_CODE`, `HEIGHT_CLASS_CODE`, `STOCKING_CLASS_CODE`, `SITE_CLASS_CODE`, `SITE_INDEX_SOURCE_CODE`, `TREE_SPECIES_CODE`, `SILV_TREE_SPECIES_CODE`, `SILV_BASE_CODE`, `SILV_TECHNIQUE_CODE`, `SILV_METHOD_CODE`, `SILV_OBJECTIVE_CODE`, `SILV_FUND_SRCE_CODE`, `SILV_ACTIVITY_MEASUREMENT_CODE`, `SILV_SYSTEM_CODE`, `SILV_SYSTEM_VARIANT_CODE`, `SILV_CUT_PHASE_CODE`, `DISTURBANCE_CODE`, `STOCKING_LAYER_CODE`, `TREE_SIZE_UNIT_CODE`, `STOCKING_STATUS_CODE`, `STOCKING_TYPE_CODE`, `SILV_RESERVE_CODE`, `SILV_RESERVE_OBJECTIVE_CODE`, `TREE_COVER_PATTERN_CODE`, `FOREST_COVER_LAYER_CODE`, `SILV_DAMAGE_AGENT_CODE`, `SILV_MILESTONE_TYPE_CODE`, `STANDARDS_REGIME_STATUS_CODE`, `SILV_STATUTE_CODE`, `SILV_RELIEF_APPL_STATUS_CODE`, `SILV_PROJECT_STATUS_CODE`, `CREW_CONTRACT_HIRE_CODE`, `UNIT_BID_CODE`, `SILV_COMMENT_SOURCE_CODE`, `SILV_COMMENT_TYPE_CODE`, `MIME_TYPE_CODE`, `SILV_MAP_CATEGORY_CODE`, `SILV_IMAGE_TYPE_CODE`, `RESULTS_AUDIT_ACTION_CODE`, `BEC_REGION_CODE`, `BGC_ZONE_CODE`.

These were collected from the `FROM`/`JOIN` clauses in `ddl/pkg/*` (frequency scan) and from the `ResultsCodeLists` / `PkgSilCodeLists` descriptors.

---

### 20. Known discrepancies and defects to be aware of (do not copy blindly)

| # | Issue | Where |
|---|---|---|
| 1 | The repo DDL `RESULTS_PLANTING_STOCK_OBJ` has 17 attributes, but Java sends 18 (`CLIMATE_BASED_SEED_XFER_IND`). The repo DDL is older than production; confirm against the live DB. | `ddl/typ/RESULTS_PLANTING_STOCK_OBJ.typ` vs `ca/bc/gov/mof/results/db/struct/PlantingStockFactory.java:67,105` |
| 2 | `StockingEventStructWrapper.NUM_ATTRIBUTES=23`, but the type has 14 attributes. ENTRY_USERID and ENTRY_TIMESTAMP are surfaced as "approvedByUserId/approvedDate". | `StockingEventStructWrapper.java:28` |
| 3 | Adaptor mis-mappings in the `create(ResultSet)` paths: `P_INCLUDE_ALL_P87_IND→setP_sort`; `P_SILVICULTURE_PROJECT_ID→setP_project_id`; `P_ORG_UNIT_NO→setP_org_unit_code`; `OPENING_ATTACHMENT_GUID→setFile_size`. These paths appear unused because the cursor path is the live one. | `Results110StdUnitSrchBeanJDBCAdaptor.java:209`, `Results132CommentEditorBeanJDBCAdaptor.java:75`, `Results210AmalgAppBeanJDBCAdaptor.java:151`, `Results401AttachmentsBeanJDBCAdaptor.java:238` |
| 4 | `ActivityBean.activityUnitId` is overloaded. It holds ATU.ACTIVITY_TREATMENT_UNIT_ID or TREATMENT_REGIME_ACTIVITY.TREATMENT_REGIME_ACTIVITY_ID depending on context. | `ActivityDataManager.java:476,701-706` |
| 5 | BEC naming: Java and params use `*_CD`, `*_PHASE_CD`; the columns are `BEC_SITE_SERIES`, `BEC_SITE_TYPE`. | §6 |
| 6 | Tombstone `P_ORG_UNIT_NO` is `OPENING.ADMIN_DISTRICT_NO`, not `OPENING.ORG_UNIT_NO` (both columns exist). | `ddl/pkg/RESULTS_TOMBSTONE.PKS:887` |

## Validation rules

Scope: every validation the legacy Java layer performs **before** (or instead of) calling the PL/SQL packages. Paths are relative to `source/ear/src/main/java/`. Message text is from `source/ear/src/main/resources/ApplicationResources.properties` (the only Struts bundle; `struts-config.xml:1515`). `webapp/WEB-INF/errors.properties` is **not** a Struts message bundle. It is a PanConfig label file mapping Oracle error codes (`ORA-02291=No parent found.` and so on) and is not used by the validators.

Most business validation (code-table validity, existence, cross-table rules) happens in PL/SQL and comes back through `P_ERROR_MESSAGE`. Java only shows that text. The sections below list what Java itself checks. Where Java calls a DB function for a check, the function is named.

### Generic validator framework

#### How validators are attached and run

| Piece | Behaviour | Source |
|---|---|---|
| `FieldValidator` | A single method, `ErrorMessage validate()`. It returns `null` when the value is valid. | `ca/bc/gov/mof/sil/webade/db/validators/FieldValidator.java:10-16` |
| `ValidatingForm` | `getBean()` returns the `DataBean` being validated, and `getUserAction()` returns the submit-button action. | `ca/bc/gov/mof/sil/webade/db/validators/ValidatingForm.java:10-13` |
| Property access | Validators read a bean property by name through reflection (`get` plus the first letter upper-cased, e.g. `p_opening_id` -> `getP_opening_id`). If no getter exists, or the getter throws, the result is `null` after a printed stack trace. Many validators then call `.trim()` or `.length()` on that null and throw an NPE. | `ca/bc/gov/mof/sil/webade/db/BeanReader.java:12-55` |
| `FormValidator` | Each `DBEntryForm` has one. `addValidator(action, v)` and `addValidatorChain(action, v[])` store **chains** under the action name, **lower-cased**. | `ca/bc/gov/mof/sil/struts/FormValidator.java:102-124` |
| Chain semantics | Within a chain, validators run in order and the **first** error stops the chain. Each chain reports at most one error. Every chain registered for the action runs. | `FormValidator.java:197-213` |
| Action selection | Validators are looked up under the action `validate.action.all` (registered by the one-argument `addValidator(v)`) **first**. Validators for `getUserAction().toLowerCase()` are used **only if no `validate.action.all` list exists**, so the two sets are never merged. The only live user of the all-actions form is `Sil54NurserySearchForm.java:91`. | `FormValidator.java:183-193` |
| Error collection | `errors.add(error.getKey(), error)` uses the message key as the Struts property, so several errors can share a key. Only the first 4 parameters are passed to the message; further parameters are dropped. | `FormValidator.java:208-211`, `ca/bc/gov/mof/sil/struts/ActionErrorAdaptor.java:13-38` |
| Entry point | Struts calls `DBEntryForm.validate()`. It calls `updateFromRequest(request)`, then `forceFormats()` (form-specific normalisation such as opening-number padding and upper-casing), then `FormValidator.validate()`, then the **list-item validators**. | `ca/bc/gov/mof/sil/struts/DBEntryForm.java:201-264` |
| List-item validation | For each row of `listValidatingForm.getList()`, rows where `bean.isEmpty()` or `isDeleteIndex(i)` is true are skipped. The row is set as the form bean, and the chains registered with `addListItemValidator(Chain)` for `listValidatingForm.getUserAction()` (case-**sensitive** here) run. | `DBEntryForm.java:114-128, 208-263` |
| `checkForError(err, errors)` helper | This helper is used by hand-coded list-row checks in form `validate()` overrides. It adds the error under the property `"listItem"`. **Bug:** when `errors` is passed as `null`, it creates a local `ActionErrors` and the error is lost. | `DBEntryForm.java:152-166`, `ca/bc/gov/mof/sil/struts/SilForm.java:187-200` |
| Results gate | `ResultsForm.validate()` skips form validation completely when the session `ErrorHandler` already holds errors (authorisation errors win). | `ca/bc/gov/mof/results/web/frame/ResultsForm.java:281-292` |
| Struts wiring | 71 of the 75 `<action>` mappings declare `validate="true"`. None declares `validate="false"`. | `webapp/WEB-INF/struts-config.xml` |
| `ValidatorSet` | A reusable bundle of validators, installed into a form with `DBEntryForm.install()`. The only subclass is `TombstoneValidatorSet`. | `ca/bc/gov/mof/sil/struts/ValidatorSet.java`, `DBEntryForm.java:266-287` |
| Warnings (`FieldCheck`) | `addWarningCheck` and `checkWarnings` produce non-blocking `UserMessage` warnings. `ValueDifferenceCheck` and `ValueOverSuggestedCheck` exist but are **never instantiated**, and their keys (`spar.web.warning.usr.field.difference`, `ca.bc.gov.mof.sil.webade.db.warning.usr.field.greaterthan`) are missing from the bundle. This is dead code. | `ca/bc/gov/mof/sil/webade/db/checks/*.java`, `FormValidator.java:132-177` |

#### Message rendering

* Parameters are **literal strings**, usually hard-coded English labels such as `"Opening Id"`. They are not resolved as bundle keys. Rendering is `MessageResources.getMessage(locale, key, values)` (`java.text.MessageFormat`, Struts 1.2.8, which doubles single quotes, so `'1900-01-01'` renders literally). See `ca/bc/gov/mof/sil/taglib/ErrorsTag.java:126-151`.
* **Missing key.** The text becomes `System Error. Contact Support.<key>` followed by `,<param>` for each non-null parameter (`ErrorsTag.java:132-147`). A malformed pattern gives `System Error. Contact Support. <exception message> <key>`. The new app must reproduce this for the live validators that use missing keys (see the key table).
* A parameter index with no value stays literally in the text (e.g. `{1}`).

#### Bean normalisation before validation

* Code-generated beans (`results/data/beans/Results*Bean.java`, about 84 of 97 classes) have setters of the form `x = (v == null) ? "" : v.trim()`. Bound values are therefore **never null and always trimmed**. Example: `ca/bc/gov/mof/results/data/beans/Results325MilestonesBean.java:104-114`.
* Hand-written beans (`StandardsUnitBean`, `StandardsLayerBean`, `StockingEventBean`, `ActivityBean`, ...) only map null to `""`. They do **not** trim. Example: `ca/bc/gov/mof/results/data/beans/StandardsUnitBean.java:192-195`.
* Opening-number normalisation (`ca/bc/gov/mof/sil/common/business/Opening.java:40-129`) runs in `forceFormats()`/`formatTombstone()` of many forms, e.g. `ca/bc/gov/mof/results/web/form/Results316DisturbRsltsForm.java:626-637`:
  * part 1 is upper-cased and left-padded with spaces to 4 characters (`"92K"` -> `" 92K"`);
  * part 2 is upper-cased and left-padded with `'0'` to 3 characters;
  * part 3 becomes `"0.0"` when it is blank and parts 1, 2 and 4 are all non-blank;
  * part 4: trimmed, `"0000"` becomes blank, leading spaces and zeros become spaces, then it is upper-cased and left-padded with spaces to 4.
  * `forest_file_id` is upper-cased in most tombstone forms.
* `TextFormatter.pad(s, n, c, left)` prepends `c` until the length reaches `n` and never truncates (`ca/bc/gov/mof/sil/common/util/TextFormatter.java:40-60`).
* `StringUtils.getInstance().hasAValue(v)` means `v != null && !v.equals("")`. It does **not** trim (`ca/bc/gov/mof/sil/common/util/StringUtils.java:43-51`).
* `AbstractFieldValidator.isEmpty(v)` is **inverted**: it returns `true` when the value is **non-blank** (`ca/bc/gov/mof/sil/common/validators/AbstractFieldValidator.java:21-24`; the same in the webade copy). No live validator uses it.

#### Two validator packages

* `ca.bc.gov.mof.sil.common.validators` is the **live** package that forms and managers use.
* `ca.bc.gov.mof.sil.webade.db.validators` is an older copy using `ca.bc.gov.mof.sil.webade.db.error.*` keys, which are almost all missing from the bundle. Only the base types `FieldValidator`, `ValidatingForm` and `AbstractFieldValidator` are used from it (the last one for anonymous inline validators). All of its concrete validators (`DateFieldValidator`, `NumericValidator`, `QuorumValidator`, `RequestIdValidator`, `VeglotIdValidator`, `MeanMinMaxRangeValidator`, `TextPatternValidator`, and so on) are **never instantiated**. Do not port them.

#### Live validator catalogue (`ca.bc.gov.mof.sil.common.validators` and the results validators)

"Blank" means `null` or `""` unless the text says trimmed. "Label" is the literal display string passed by the caller.

| Validator | Rule (exact semantics) | Error key -> text | Source |
|---|---|---|---|
| `RequiredFieldValidator(form, field, label)` | Error when the value is `null` or `length()==0`. It does not trim, but beans trim already. | `sil.error.usr.required` -> `{label} is mandatory.` | `sil/common/validators/RequiredFieldValidator.java:52-61` |
| `ResultsConditionalRequiredFieldValidator(form, field, label, isConditionMet)` | When `isConditionMet` is true there is never an error. Otherwise it behaves like Required. The flag is changed at runtime through `setConditionMet`. | `sil.error.usr.required` | `results/common/validators/ResultsConditionalRequiredFieldValidator.java:135-148` |
| `DateValidator(form, field, label, formatString, required)`; overloads add `labelFormat` and `msgKey` | 1. A blank value returns `sil.error.usr.required` (label) if required, otherwise passes. 2. The value is trimmed. 3. The format must be `yyyy-MM-dd` (length **exactly 10**, `-` at index 4 and 7) or `yyyy-MM-dd kk:mm:ss` (length 19, separators `- - space : :`). Any other `formatString` always fails. 4. Year `substring(0,4)` must parse as an integer from 1 to 9999. 5. Month `substring(5,7)` must be from 1 to 12. 6. For the timestamp format, hour must be **1-24** (`kk`), minute 0-59 and second 0-59. 7. A strict (`setLenient(false)`) parse and re-format must equal the input, otherwise "invalid day". **`yyyymmdd` is not accepted.** | Format failure: `sil.error.usr.date.format` -> `{label} must be in the format YYYY-MM-DD.` (`labelFormat` defaults to `YYYY-MM-DD`). Others: `sil.error.usr.date.invalid.year/month/hour/minute/second/day` -> `{label} has an invalid year.` and so on. | `sil/common/validators/DateValidator.java:79-262` |
| `ResultsApprovalDateValidator` (extends DateValidator) | The same checks as DateValidator, and **only when the label is "Approval Date"** (case-insensitive): the date must not be after now (`results.error.usr.approval.date.late` -> `Approval Date can not be set in the future.`) and must not be before 1900-01-01 (`results.error.usr.approval.date.early` -> `Approval Date must be later than '1900-01-01'.`). The code comment says "1990". | as stated | `results/common/validators/ResultsApprovalDateValidator.java:38-208` |
| `ResultsDateYearValidator(form, field, label)` | If the value is non-empty and at least 10 characters long, the year (first 4 characters) must be from 1900 to 2050 inclusive. Parse errors are ignored. | `sil.error.usr.field.range` -> `{label} field must be in the range [1900,2050].` | `results/data/validators/ResultsDateYearValidator.java:51-72` |
| `DateRangeValidator(form, field, label, min, max, required)` | **String** comparison `val < min` or `val > max` (lexicographic, so it is only correct for `yyyy-MM-dd`). Blank and required gives `sil.error.usr.required` with the **property name** (not the label) as the parameter. | `sil.error.usr.field.range` -> `{label} field must be in the range [{min},{max}].` | `sil/common/validators/DateRangeValidator.java:47-63` |
| `DateRangeCompareValidator(form, msgKey, label1, label2, fmt, field1, field2, op[, required])` | `op` is one of `> < >= <= ==` (anything else is an `IllegalArgumentException` at construction). Not required: the dates are compared only when **both** are present. A parse failure means **no error**. Required: one blank and the other present gives `sil.error.usr.date.compare.required` with the labels as (missingLabel, presentLabel). The caller passes `msgKey` with parameters (label1, label2, op). | `sil.error.usr.date.compare.required` -> `{0} must be entered if {1} is entered.` | `sil/common/validators/DateRangeCompareValidator.java:58-238` |
| `DateLessThanGreaterThanValidator(form, label, constDate, fmt, field, op, msgKey)` | Compares the field against a constant date with `op`. A blank field or a parse failure means no error. The error parameters are (label, constDate, op). | caller key | `results/data/validators/DateLessThanGreaterThanValidator.java:48-139` |
| `IntegerFieldValidator(form, field[, label], required[, allowLongs])` | `Integer.valueOf(raw)` (or `Long.valueOf` when `allowLongs`). A leading `+` is accepted (Java 7+) and an untrimmed value is rejected. Blank and required gives **`sil.error.usr.required.field`, which is MISSING from the bundle**. The two-argument constructor uses the property name as the label. | `sil.error.usr.numeric.int.type` -> `{label} must be an integer.` | `sil/common/validators/IntegerFieldValidator.java:52-92` |
| `IntegerLimitsValidator(form, field, label, min, max, required)` | `Long.parseLong`. Values outside `[min,max]` give the range error. **A non-numeric value passes** (the `numberFormatError` built in the constructor is never returned), so it must be chained after an Integer or Float validator. | `sil.error.usr.field.range` -> `{label} field must be in the range [{min},{max}].`; blank and required: `sil.error.usr.required` | `sil/common/validators/IntegerLimitsValidator.java:66-91` |
| `FloatFieldValidator(form, field, label, required)` | `Float.valueOf(val)`. Rejects values longer than 1 character that start with `+`. Note that `Float.valueOf` accepts `"1e3"`, `"NaN"`, `"Infinity"` and trailing `d`/`f` (e.g. `"5f"`). | `sil.error.usr.numeric.float.type` -> `{label} must be numeric.` | `sil/common/validators/FloatFieldValidator.java:27-53` |
| `FloatRangeValidator(form, field, label, min, max, required[, negativeOk=false])` | If `!negativeOk` and the value contains `-` **anywhere**: `sil.error.usr.float.negative` -> `Negative floats are not allowed for {label}.` Otherwise `Double.parseDouble` checks `min <= v <= max`. Non-numeric values pass. The range message prints the bounds as Java doubles, e.g. `[0.0,999.9]`. | `sil.error.usr.field.range` | `sil/common/validators/FloatRangeValidator.java:53-97` |
| `DecimalPlacesValidator(form, field, label, msgKey, n, decimalsRequired)` | Blank or non-numeric passes. Without `.`: an error only if `decimalsRequired`. With `.`: the digits after the point must be `<= n`, or exactly `n` when `decimalsRequired`. Trailing zeros count (`"1.50"` has 2 places). | caller key, parameters (label, n), e.g. `results.web.error.maxDecimalsExceeded` -> `{label} cannot contain more than {n} decimal places.` | `sil/common/validators/DecimalPlacesValidator.java:33-77` |
| `GreaterThanValidator(form, field, label, intValue[, msgKey], required)` | Trims. `Double.parseDouble(v) > value`, otherwise an error. Non-numeric passes. | default `sil.error.usr.field.greaterthan` -> `{label} must be greater than {value}.` | `sil/common/validators/GreaterThanValidator.java:39-71` |
| `GreaterThanLessThanValidator(form, fromField, toField, equalOk, required[, toLabel, fromLabel[, requireBothFields=true]])` | Trims both values. Both blank: an error only if required (key `sil.error.usr.required` with the **property name**). If `requireBothFields` and exactly one is blank: `sil.error.usr.field.and`. If both are present: `to - from < 0` is an error when `equalOk`, `<= 0` when not. Non-numeric passes. Note the constructor parameter order: `strLabel1` is the **to** label. | `sil.error.usr.field.greaterthanOrEqual` -> `{toLabel} must be greater than or equal to {fromLabel}.`; `sil.error.usr.field.greaterthan` -> `{toLabel} must be greater than {fromLabel}.`; `sil.error.usr.field.and` -> `If either {toLabel} or {fromLabel} are entered they both must contain values.` | `sil/common/validators/GreaterThanLessThanValidator.java:74-141` |
| `StringLengthValidator(form, field, max, msgKey, label)` | `value.length() > max` is an error. Length is in Java chars, not bytes. | parameters (label, max), e.g. `results.web.error.invalid.length` -> `{label} may not exceed {max} characters.` | `sil/common/validators/StringLengthValidator.java:41-49` |
| `AlphaNumericValidator(form, field, label[, ignoreChars], required)` | Trims. Each char must satisfy `Character.isLetterOrDigit`, so **Unicode letters and digits pass and lower case passes**. Characters in `ignoreChars` (e.g. `%` wildcard) are allowed. | `sil.error.usr.field.notAlphaNumeric` -> `{label} must be alpha numeric [A-Z, 0-9]`; blank and required: `sil.error.usr.required` | `sil/common/validators/AlphaNumericValidator.java:35-64` |
| `NotInStrValidator(form, field, chars, msgKey, required, label)` | An error if the value contains any char of `chars`. | `sil.error.usr.field.invalidChars` -> `{label} contains the following invalid character(s): {chars}` (parameter order is chars, label) | `sil/common/validators/NotInStrValidator.java:74-108` |
| `ANDFieldValidator(form, fields[], labels[] or label1, label2, required)` | Counts empty fields (`equals("")`). None empty, or all empty and not required: OK. All empty and required, or more than 2 fields: `sil.error.usr.required.field.multi` -> `{A, B, and C} are required entries.` Otherwise the caller's `msg` key, or `sil.error.usr.field.and` by default. The joined label is `l0, l1, ..., and lN`; for two labels it is `"A, and B"` and that string is passed as the **single** `{0}`. All live uses (311, 312, StandardsValidationManager) pass `results.web.error.fieldcombo` with 2 fields, so the text is `Height Relative to Comp, and Height Relative to Comp (Unit) must be entered in combination.` With the default key, the text would render `If either A, and B or {1} are entered ...`. | as stated | `sil/common/validators/ANDFieldValidator.java:71-131` |
| `ORFieldValidator(form, fields[], labels[])` | An error if **every** field equals `""`. | `sil.error.usr.field.or` -> `You must enter values for either the {l0, ..., lN-2} or the {lN-1} field.` | `sil/common/validators/ORFieldValidator.java:26-58` |
| `NumberOfEntriesValidator(form, fields[], msgKey, label, n)` | Counts non-empty fields. An error if the count is below `n`. `n <= 0` is an `IllegalArgumentException`. | parameters (label, n), e.g. `sil.web.error.usr.field.numberOfEntries` -> `At least {n} of {label} must be entered.` | `sil/common/validators/NumberOfEntriesValidator.java:63-85` |
| `NoDuplicatesFieldValidator(form, fields[][, msgKey], label)` | An error if two non-empty fields are equal, compared case-insensitively. | default `sil.error.usr.field.duplicateEntries` -> `{label} must have unique entries.` | `sil/common/validators/NoDuplicatesFieldValidator.java:59-84` |
| `EnsureBlankValidator(form, blankField, compareField, compareValues[], [msgKey,] label1, label2, reversed)` | Not reversed: when `compareField` equals (ignoring case) any of the values and `blankField` is non-empty, an error. Reversed: the error applies when `compareField` differs from **any** of the values (with one value: differs from it). An empty value in the list is shown as `blank`. | default `sil.error.usr.mandatory.notBlank` -> `{label1} must be blank when {label2} is selected.`; `sil.error.usr.mandatory.blank` -> `If {label1} is blank, {label2} must be blank.` | `sil/common/validators/EnsureBlankValidator.java:79-150` |
| `MandatoryTextFieldValidator(form, mandatoryField, condition, checkField, msgKey, label1, label2, bEqual)` | `bEqual`: if `checkField` equals `condition` (ignoring case) and the mandatory field is blank, an error. `!bEqual`: the error applies when `checkField` does **not** equal `condition`. | caller key, parameters (label1, label2, condition) | `sil/common/validators/MandatoryTextFieldValidator.java:131-171` |
| `CodeExpiryValidator(form, field, label, illegalValues[][, msgKey])` | `illegalValues` comes from `extractIllegalValues(ExtCodeBean[])`, the codes where `!isValid()` (expired). An error if the current value is in the list, **unless it equals the value loaded with the record** (`exemptValue`, captured in `setBean`), so an existing expired code may be kept. | `sil.web.error.usr.code-expired` -> `{label} is an expired code, please pick a non-expired code.` (the second parameter, the code, is not used by the text) | `sil/common/validators/CodeExpiryValidator.java:49-89` |
| `DBFieldValidator(form, field[s], label, lookupCode, codesManager, required[, cannotExist])` | Calls `CodesManager.lookup(lookupCode, values)`, a `packagemap.xml` lookup mapping (cached). Not found: `sil.error.usr.field.entryNotFound` -> `{label} entry does not exist.` With `cannotExist`, found: `sil.error.usr.field.alreadyExists` -> `{label} already exists.` Blank and required: **`sil.error.usr.required.field`, MISSING**. An exception gives `sil.web.exception.trace` -> `System Exception\n{exception} {1}.` Older constructors use the missing keys `sil.usr.field.code.invalid` and `sil.usr.field.entryNotFound`. | as stated | `sil/common/validators/DBFieldValidator.java:91-153`, `sil/webade/db/CodesManager.java:159-189` |
| `LotNumberValidator(form, field, label, required[, veglot])` | Seedlot mode: if the value is **not** an integer (`Integer.valueOf`), char 0 must be a letter and the remaining chars digits. Length is **not** checked, despite the message saying "four digits". Veglot mode: always letter plus digits. | `sil.error.usr.lot_id.general` -> `{label} must be numeric if Seedlot and letter followed by four digits if Vegetative Lot.`; `sil.error.usr.lot_id.veglot` -> `{label} must be a letter followed by four digits if Vegetative Lot.` | `sil/common/validators/LotNumberValidator.java:60-128` |
| `OpeningValidator(form, f1, f2, f3, f4, label, partialInd, requiredInd)` | See [Opening number validator](#opening-number-validator-openingvalidator). | | `sil/common/validators/OpeningValidator.java` |
| `BecValidatorSet(form, user).initValidators(fv, action)` | See [BEC/BGC](#bec--bgc-becvalidatorset). | | `sil/common/validators/BecValidatorSet.java` |
| `ProjectIdValidator(form, field, label[, allFieldsRequired])` | See [Project ID](#project-id-projectidvalidator). | | `results/data/validators/ProjectIdValidator.java` |
| `TombstoneValidatorSet` | See [Tombstone search](#tombstone-opening-header-search-tombstonevalidatorset). | | `results/data/validators/TombstoneValidatorSet.java` |
| `DataTypeValidator` (static helpers) | `validateAlphaNumeric(v, maxLen, req)` uses commons `isAlphanumeric` and `len <= max`. `validateNumeric(v, left, right, req)` strips leading zeros and trailing fractional zeros (keeping `.0`), then checks integer digits `<= left` and fraction digits `<= right`. `validateNumericRange(v, lo, hi, req)` is an inclusive `DoubleRange`. Each returns a boolean; the caller picks the message. It is imported by one class only (the forms fork covers it). | none | `results/data/validators/DataTypeValidator.java:14-95` |

##### Opening number validator (`OpeningValidator`)

Source: `ca/bc/gov/mof/sil/common/validators/OpeningValidator.java:59-291`. The four parts are mapsheet (e.g. `92K`), mapsheet number or NTG/BCGS (e.g. `001`), quadrant/sub-quadrant (e.g. `1.2`) and opening number (e.g. `12`). The checks run in this order:

1. If not `requiredInd` and all four parts are blank, the value is valid.
2. Left-to-right entry (raw values, `hasAValue`):
   * part 2 without part 1,
   * part 3 without parts 1 and 2,
   * part 4 without parts 1, 2 and 3.

   Each of these fails with `sil.error.usr.opening.partial.entry` -> `The Opening must be entered in a left to right fashion.`
3. The parts are normalised as described in [Bean normalisation](#bean-normalisation-before-validation). Then mapsheet grid = characters 0-2 of the padded part 1, mapsheet letter = character 3, quad = part3[0], decimal = part3[1], sub-quad = part3[2].
4. `requiredInd` and (part 1 or part 2 blank) fails with `sil.error.usr.required` -> `{label} is mandatory.`
5. `partialInd`: a further left-to-right check (`partialEntry`). Not `partialInd` (the "all or nothing" mode): any part entered while any part is blank fails with `sil.web.error.usr.opening.partial.notAllowed` -> `Partial entry of the opening fields is not allowed.`
6. The grid must be one of ` 82`, ` 83`, ` 92`, ` 93`, ` 94`, `082`, `083`, `092`, `093`, `094`, `102`, `103`, `104`, `105`, `114` (also `82` to `94` as 2 characters, which padding makes unreachable). Otherwise `Invalid Mapsheet Grid.`
7. The letter must be A-P or W, otherwise `Invalid Mapsheet Letter.` Note: a part 1 that is blank (with only `partialInd`) still reaches this check.
8. Part 2 (skipped when `partialInd` and it is blank):
   * When its first char is one of `A`-`H` or `W` (the NTG case), the value must be one of `01`..`16` or `00`. Otherwise `Invalid NTG Code.` After padding to 3 characters this is effectively unreachable.
   * Otherwise it must parse as an integer from 0 to 101 (`Invalid BCGS Number.`). A parse failure gives `sil.error.usr.invalid.bcgs.format` -> `Invalid BCGS format.`
9. Part 3 (skipped when `partialInd` and part 3 or part 4 is blank): the character at index 1 must be `.`, and the quad and sub-quad must be `0`-`4`. Otherwise `Invalid Mapsheet Quadrant.` / `Invalid Mapsheet Subquadrant.`
10. Part 4 (skipped when `partialInd` and it is blank): each of the first 4 chars must be a letter, a digit or a space. Otherwise `Invalid Opening Number.`

All the "Invalid X." texts use `sil.error.usr.invalid.value` -> `Invalid {0}.`

##### BEC / BGC (`BecValidatorSet`)

Source: `ca/bc/gov/mof/sil/common/validators/BecValidatorSet.java:56-161`. Bean fields: `bgcZoneCode`, `bgcSubzoneCode`, `bgcVariant`, `bgcPhase`, `becSiteSeriesCd`, `becSiteSeriesPhaseCd`, `becSeral`.

* **Action `Search`:**
  * One chain of AlphaNumeric checks (not required) on all 7 fields, with the labels `BGC Zone`, `BGC SubZone`, `BGC Variant`, `BGC Phase`, `Site Series`, `Site Series Phase`, `Seral`.
  * The *fill* validator:
    * subzone entered without zone, or
    * variant or phase entered without both zone and subzone.

    Either fails with `results.error.usr.bgc.partial.entry` -> `The BGC data must be entered in a left to right fashion.`
* **Any other action:**
  * Required `bgcZoneCode` (`Bgc Zone is mandatory.`, label spelled `Bgc Zone`).
  * The same AlphaNumeric chain and the fill validator.
  * A **DB existence check**: when the zone is present, `CheckBgcBean` calls the function `ResultsCommonFunctions.RESULTS_VALIDATE_BGC(zone, subzone, variant, phase, site_series, site_series_phase, seral)` (`webapp/WEB-INF/packagemap.xml:625-632`). A return of `"N"` gives `results.web.error.invalid.value` -> `Invalid Bec/Bgc Combination.` An exception gives `sil.web.exception.trace` (`System Exception\n{msg} .`).

##### Project ID (`ProjectIdValidator`)

Sources: `ca/bc/gov/mof/results/data/validators/ProjectIdValidator.java:63-122`, with `ProjectBeanKey` at `ca/bc/gov/mof/results/data/beans/ProjectBeanKey.java:29-58`.

The key is split positionally: base = characters [0,2), fiscal year = [2,6), org unit = [6,9), sequence = [9,end). Each part may be partial. Checks, in this order:

1. `allFieldsRequired` and any part empty gives `results.web.error.usr.field.invalidProjectId` -> `Project Id must be at least 10 characters long and in the following format PL2004DCR####.`
2. Base present:
   * fewer than 2 characters gives `results.web.error.usr.field.partialProjectId` -> `Only partial piece of the project id provided. Please provide completed sections of project id for a search.`
   * not all letters gives `results.web.error.usr.char.type` -> `{label} (Base Code) must be alpha [A-Z, a-z]`.
3. Year present: fewer than 4 characters gives partial. Not `Integer.parseInt`-able gives `sil.error.usr.numeric.type` -> `{label} (Year) must be numeric.`
4. Org unit present: fewer than 3 characters gives partial. Not all letters gives `{label} (Org Unit) must be alpha [A-Z, a-z]`.
5. Sequence present: not all `isLetterOrDigit` gives `sil.error.usr.field.notAlphaNumeric` -> `{label} (Sequence) must be alpha numeric [A-Z, 0-9]`.

##### Tombstone (opening header search) (`TombstoneValidatorSet`)

Source: `ca/bc/gov/mof/results/data/validators/TombstoneValidatorSet.java:27-138`. It is installed (action **`Go`** only) in 15 opening screens: 108, 301, 305, 310, 315, 316, 317, 320, 321 (edit and list), 325, 329, 330, 345 and 401. It holds three single-validator chains.

1. `OpeningValidator` on `p_new_opening_number_1..4`, label `Opening`, `partialInd=true`, `requiredInd=true`. Because `requiredInd` is true, step 1 never short-circuits. With all parts blank, the opening check fails with `Opening is mandatory.` **even when another criterion was used**. In practice the forms override the validators or the criteria, so check the forms section.
2. `IntegerFieldValidator` (allowLongs) on `p_new_opening_id`, label `Opening Id`: `Opening Id must be an integer.`
3. `MinimumCriteriaValidator`: at least one of the following must be supplied (`hasAValue`, no trim):
   * opening id,
   * timber mark + cut block,
   * forest file id (licence) + cut block,
   * all 4 opening parts,
   * licensee opening id + client number + client location code.

   Otherwise `results.web.tombstone.minimum.criteria` -> `Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria.`

#### Unused (dead) validators in `sil.common.validators`

These classes are never instantiated. Their behaviour is listed so the rewrite does not port them by mistake:

* `BatchDeliveryValidator`. It uses `spar.web.error.usr.email.*`, which is missing.
* `DateGreaterThanValidator`. Its `sil.error.usr.field.greaterThan` key is **missing** (wrong case).
* `DateLessThanValidator`. Its `sil.error.usr.field.lessThan` key is missing (wrong case).
* `EmailValidator`. `@` at index 1 or later, the last `.` after `@`, does not end with `.`, at most 100 characters. Key `ca.bc.gov.mof.sil.webade.db.error.usr.email`, missing.
* `EnsureTextEntryValidator`.
* `HeadquartersOrgUnitValidator`. Org unit description starting with `H`.
* `LatLongComponentValidator`. Missing key `sil.web.error.usr.allEntered`.
* `LatitudeValidator` and `LongitudeValidator`. Missing key `sil.error.usr.field.greaterthanequal`.
* `LessThanValidator`.
* `ListItem*` (5 classes).
* `MandatoryBlankValidator`. Buggy: it returns the stored error when the condition is *not* met and nulls its own error field permanently.
* `MustBeEnteredWithValidator`.
* `NoDuplicatesTextValidator`.
* `NumericAlphaSortValidator`.
* `RadioSetValidator`.
* `SetEqualToValidator`, `SetValidator`.
* `StringEqual*`, `StringNotEqual*`.
* `ValidCodeValidator`.
* `XORFieldValidator`. Imported once, never constructed. Key `sil.error.usr.field.xor`.
* `CodeListValidation`, an interface.

### ValidationManager classes (screen-level rule sets)

The `*ValidationManager` classes collect field validators into a `FormValidator`, keyed by **user action** (button name). This part catalogues every rule they register, plus the helpers they call. Paths are relative to `java/`. Abbreviations used in the tables:

| Alias | File |
|---|---|
| `R317VM` | `ca/bc/gov/mof/results/biz/Results317ValidationManager.java` |
| `R317F` | `ca/bc/gov/mof/results/web/form/Results317MntActRsltsForm.java` |
| `STDVM` | `ca/bc/gov/mof/results/biz/standards/StandardsValidationManager.java` |
| `R505F` | `ca/bc/gov/mof/results/web/form/Results505StdsProposalForm.java` |
| `PSVM` | `ca/bc/gov/mof/results/biz/project/ProjectSearchValidationManager.java` |
| `MPVM` | `ca/bc/gov/mof/results/biz/project/MaintainProjectsValidationManager.java` |
| `OPVM` | `ca/bc/gov/mof/results/biz/project/OpeningProjectsValidationManager.java` |
| `TRDVM` | `ca/bc/gov/mof/results/biz/treatmentregime/TreatmentRegimeDetailsValidationManager.java` |
| `R531F` | `ca/bc/gov/mof/results/web/form/Results531TreatmentRegimeDetailsForm.java` |
| `TRLVM` | `ca/bc/gov/mof/results/biz/treatmentregime/TreatmentRegimeListValidationManager.java` |
| `SHVM` | `ca/bc/gov/mof/results/biz/standardsunit/StandardsHistoryValidationManager.java` |
| `BEC` | `ca/bc/gov/mof/sil/common/validators/BecValidatorSet.java` |
| `FV` | `ca/bc/gov/mof/sil/struts/FormValidator.java` |

Every message key below is resolved from `resources/ApplicationResources.properties`, the only bundle configured: `struts-config.xml:1515` `<message-resources parameter="ApplicationResources">`. None of these keys appear in `webapp/WEB-INF/errors.properties`. Struts formats `{n}` with `java.text.MessageFormat`.

#### How the managers execute (applies to every screen below)

- **Action dispatch** (`FV:107-123,179-220`). `addValidator(action, v)` and `addValidatorChain(action, v[])` store the validators under `action.toLowerCase()`. `checkValidators()` takes the list for `client.getUserAction().toLowerCase()`, so action matching is case-insensitive. The exception is any validator registered under the "all actions" key `validate.action.all`, which takes precedence. None of the managers use that key.
- **Chains.** Within one chain the validators run in order and the **first error stops the chain**. Separate `addValidator` registrations are independent, so several errors can be reported for the same field. For example, in Results317 the `plnCostIntegerRangeValidator` and `plnCostIntegerFieldValidator` are separate registrations, not a chain.
- **Error collection.** Errors are added with the **message key as the property** (`errors.add(error.getKey(), error)`, `FV:210`). The order of the errors matches the registration order.
- **Empty result.** When there are no errors the method returns `null`, not an empty `ActionErrors` (`FV:214-217`).
- **Value lookup.** Field values are read by reflection: the getter is `"get" + capitalised(propertyName)` (`sil/webade/db/BeanReader.java:12-55`).
  - A missing getter yields `null`. It does **not** throw.
  - Validators do not trim, except where noted below (DateValidator, AlphaNumeric, GreaterThanLessThan).
- **Numeric label formatting.** In range messages, numeric bounds are formatted with Java `""+double` / `String.valueOf(long)`. This matters for exact text:
  - Values ≥ 10^7 use scientific notation: `9999999999.9` prints as `9.9999999999E9`.
  - `int` bounds passed to `FloatRangeValidator` print with `.0` (`0` prints as `0.0`, `99` as `99.0`).

Behaviour of the generic validators as used here. The full framework is documented in the generic-validator part; only what is needed to derive the exact messages is repeated.

| Validator (sil/common/validators) | Blank value | Check / message |
|---|---|---|
| `RequiredFieldValidator` | `null` or `""` → `sil.error.usr.required` "{label} is mandatory." | No trim, so `" "` passes |
| `DateValidator` (7-arg, explicit key) | `required` → "{label} is mandatory." | Trims. For `yyyy-MM-dd`, the length must be 10 with `-` at positions 5 and 8, otherwise `{key}` with ({label},{labelFormat}). Year 0001-9999 → `sil.error.usr.date.invalid.year`. Month 01-12 → `...invalid.month`. Non-lenient round-trip parse → `...invalid.day` (`DateValidator.java:108-263`) |
| `DateValidator` (6-arg) | same | Same, but the format key is `sil.error.usr.date.format` "{0} must be in the format {1}." (`DateValidator.java:62-65`) |
| `FloatFieldValidator` | blank OK (all uses `required=false`) | `Float.valueOf` fails, or a leading `+` with length > 1 → `sil.error.usr.numeric.float.type` "{label} must be numeric." |
| `FloatRangeValidator` | blank OK | A `-` anywhere → `sil.error.usr.float.negative` "Negative floats are not allowed for {label}." Out of [min,max] → `sil.error.usr.field.range` "{label} field must be in the range [{min},{max}]." Unparseable → no error |
| `DecimalPlacesValidator` | blank or unparseable → OK | More than N digits after `.` → `results.web.error.maxDecimalsExceeded` "{label} cannot contain more than {N} decimal places." |
| `IntegerFieldValidator` | blank OK | `Integer.valueOf` fails (`Long.valueOf` when `allowLongs=true`) → `sil.error.usr.numeric.int.type` "{label} must be an integer." |
| `IntegerLimitsValidator` | `required` → "{label} is mandatory." | `Long.parseLong`; out of range → "{label} field must be in the range [{min},{max}]." Unparseable → no error |
| `DateRangeValidator` | `required` → "{fieldname} is mandatory." (uses the *property name*) | **Lexicographic string** compare against min/max → "{label} field must be in the range [{min},{max}]." |
| `DateRangeCompareValidator` (`required=false`) | Compares only when both are present | Non-lenient parse; failure on `<=` → "{label1} must be less than or equal to {label2}." Unparseable → no error |
| `GreaterThanLessThanValidator` (8-arg) | Both blank → OK (or "{fromField} is mandatory." if required) | Trims. With `equalAllowed`, `to < from` → `sil.error.usr.field.greaterthanOrEqual` "{toLabel} must be greater than or equal to {fromLabel}." Unparseable → no error |
| `ORFieldValidator` | — | All fields `""` → `sil.error.usr.field.or` "You must enter values for either the {labels[0..n-2] joined ', '} or the {labels[n-1]} field." |
| `ANDFieldValidator` (labels, key) | All blank and not required → OK | Partially filled 2-field set → {key} with "{l0}, and {l1}" |
| `StringLengthValidator` | — | `length() > N` → {key} ({label}, N) |
| `AlphaNumericValidator` | Trims; blank → "{label} is mandatory." when required | Any character that is not `Character.isLetterOrDigit` → `sil.error.usr.field.notAlphaNumeric` "{label} must be alpha numeric [A-Z, 0-9]" |
| `NoDuplicatesFieldValidator` | Blanks ignored | Any two equal (**case-insensitive**) → "{label} must have unique entries." |
| `CodeExpiryValidator` | — | Value is in the list of codes whose `ExtCodeBean.isValid()` is false (now is not strictly between effective and expiry), **unless** it equals the value the bean held when `setBean()` was called (the original DB value is exempt) → `sil.web.error.usr.code-expired` "{label} is an expired code, please pick a non-expired code." (`CodeExpiryValidator.java`, `sil/webade/db/ExtCodeBean.java:86-92`) |
| `Sil30ValidatingClientDisplayField` | Both blank → OK | See the next table |

Client / location validator `ca/bc/gov/mof/sil/common/ui/Sil30ValidatingClientDisplayField.java:54-120`. It is used by 317 ("Go"), 505 ("Select Client"), 520 ("Search"), 525 ("Save"), 521 and 313 ("Go"). All of these pass label = "Client" and label2 = "Client Location".

| Condition | Message |
|---|---|
| Client number = `-1` with no location (type `client`) | `sil.web.error.field.client.invalid2` "Client Number not found for Client Location." |
| Same, type `nursery` | `sil.web.error.field.client.invalid3` "Nursery not found for Client Location." |
| Location given, client blank | `sil.web.error.client_number_mandatory_when_location` "Client is mandatory for Client Location when location is provided." |
| Location given but `codesManager.lookup("ca.bc.gov.mof.sil.lookup.clientlocation", {client, loc})` is false. This is a **DB existence check** through `PkgSil30Client.GET_LOCATION` (`packagemap.xml:463-466`) | `sil.web.error.field.code.invalid` "Client not found for Client Location." |
| Nursery type, `...lookup.nurserylocation` (`PkgSil30Client.GET_NURSERY`) fails | same |
| Exception during the lookup | `sil.web.exception.trace` "System Exception\n{exception.toString()} {1}." The `{1}` is not supplied, so it prints literally as `{1}` |

The client *number alone* (with no location) is **not** checked against the DB here.

---

#### Activities / treatments: Results317 "Maintain Activity Results" (`R317VM`, wired from `R317F`)

**Setup.** `R317F:272-341` creates the manager and passes `codeExpiryValidator[]`:
- Base, Technique, Method, Objective 1/2/3 and Fund Source.
- A species expiry validator is built (`R317F:326`) but is commented out of the array (`R317F:290`). **Dead.**
- `install(tombstoneValidatorSet, vi)` (`R317F:292`) adds the tombstone validators, which are covered by the Opening/tombstone part.

**Order on submit** (`R317F:807-896`):
1. `forceFormats()` runs **before** validation (`R317F:656-765`).
2. Then `validationManager.validate()`.
3. Then, for `SAVE` only, the planting-stock rows are validated on the form.

**Pre-validation normalisation on Save** (affects what is validated):
- Commas are stripped from Planned Cost and Actual Cost (`R317F:678-731`).
- `projectId` is upper-cased (`R317F:732-735`).
- Each planting-stock Lot is normalised (`R317F:738-763`):
  - An integer (by `Integer.valueOf`) is left-padded with `0` to 5 characters.
  - Otherwise the value is trimmed, its first character upper-cased, and it is **right**-padded with `0` to 5 characters (`v12` becomes `V1200`).
- Planting-stock rows are only accumulated when Base is `PL` or `DS` (`R317F:671-675`).

**Conditional Actual Cost requirement** (`R317F:248-258`, evaluated in `initFromRequest`). The `ResultsConditionalRequiredFieldValidator` for `actualTreatmentCost` is *active* (`conditionMet=false`) only when **both** of these hold:
- Fund Source (case-insensitive) is one of `FRP`, `FTL`, `FTM`, `GFS`.
- The activity is "completed": `newActivityType` equals `COMPLETE` (case-insensitive) **or** the completion date is not blank.

##### Action "Go"

| # | Field / condition | Message | Source |
|---|---|---|---|
| G1 | Client / location | see client table | `R317VM:229` |

##### Action "Save": activity-level rules (registration order)

| # | Field / condition | Exact message | Source |
|---|---|---|---|
| S1 | `silvBaseCode` blank (chain S1→S2) | "Activity Base is mandatory." | `R317VM:142,231` |
| S2 | `silvBaseCode == "DN"` | `results.web.error.user.cannotBeEntered.specific` → "Activity Base can not be DN." | `R317VM:612-631` |
| S3 | `actualTreatmentCost` blank while the condition above holds | "Actual Cost is mandatory." | `R317VM:137,234`; `results/common/validators/ResultsConditionalRequiredFieldValidator.java:135-149` |
| S4 | Both `plannedDate` and `completionDate` are `""` | "You must enter values for either the Planned Date  or the Completion Date  field." (the labels carry trailing spaces, giving double spaces) | `R317VM:143,236` |
| S5 | `completionDate` format | "Completion Date  must be a valid date in the format YYYY-MM-DD." The invalid year/month/day variants read "Completion Date  has an invalid year." / "... invalid month." / "... invalid day." | `R317VM:144,237` |
| S6 | `completionDate` > today (both parsed as `yyyy-MM-dd`; an unparseable date gives no error) | "Completion Date must be less than or equal to Today's Date." | `R317VM:344-375,238` |
| S7 | `plannedDate` format | "Planned Date  must be a valid date in the format YYYY-MM-DD." (plus year/month/day variants) | `R317VM:145,239` |
| S8 | Completion date year outside 1900-2050 (only if length ≥ 10; the first 4 characters are parsed; parse errors are ignored) | "Completion Date Year field must be in the range [1900,2050]." | `R317VM:146,240`; `results/data/validators/ResultsDateYearValidator.java:51-73` |
| S9 | Same for the planned date | "Planned Date Year field must be in the range [1900,2050]." | `R317VM:147,241` |
| S10 | Any two non-blank of `silvObjectiveCode1/2/3` equal (case-sensitive) | "Objective Codes must have unique entries." | `R317VM:453-490,242` |
| S11 | `treatmentAmount` not numeric | "Treated Amount must be numeric." | `R317VM:149,244` |
| S12 | `treatmentAmount` has more than 1 decimal place | "Treated Amount cannot contain more than 1 decimal places." | `R317VM:150,245` |
| S13 | `treatmentAmount` negative / outside [0.1, 9999999999.9] | "Negative floats are not allowed for Treated Amount." / "Treated Amount field must be in the range [0.1,9.9999999999E9]." | `R317VM:151,246` |
| S14-16 | `plannedTreatmentAmount`: same three checks with label "Planned Amount" | "Planned Amount must be numeric." / "Planned Amount cannot contain more than 1 decimal places." / "Negative floats are not allowed for Planned Amount." / "Planned Amount field must be in the range [0.1,9.9999999999E9]." | `R317VM:152-154,247-249` |
| S17 | Completion date not blank (`StringUtils.isBlank`) and `silvFundSourceCode` blank | "Funding Source is mandatory." | `R317VM:590-609,251` |
| S18 | `plannedTreatmentCost` (commas already stripped) outside [0, 999999999] | "Planned Costs ($) field must be in the range [0,999999999]." | `R317VM:157,252` |
| S19 | `plannedTreatmentCost` not an `Integer` | "Planned Costs ($) must be an integer." | `R317VM:158,253` |
| S20 | `actualTreatmentCost` range | "Actual Costs ($) field must be in the range [0,999999999]." | `R317VM:159,254` |
| S21 | `actualTreatmentCost` integer | "Actual Costs ($) must be an integer." | `R317VM:160,255` |
| S22 | Exactly one of `plannedDate` / `plannedTreatmentAmount` is `""` | "If either Planned Date or Planned Amount are entered they both must contain values." | `R317VM:495-515,165,256` |
| S23 | Exactly one of `completionDate` / `treatmentAmount` is `""` | "If either Completion Date or Treated Amount are entered they both must contain values." | `R317VM:543-563,166,257` |
| S24 | `plannedDate == ""` and `plannedTreatmentCost != ""` | `sil.error.usr.field.onlyif` → "If Planned Cost($) is entered, then Planned Date must contain values." | `R317VM:519-538,167,258` |
| S25 | `completionDate == ""` and `actualTreatmentCost != ""` | "If Actual Cost($) is entered, then Completion Date must contain values." | `R317VM:567-586,168,259` |
| S26 | `projectId` format (upper-cased first; partial IDs allowed). See ProjectIdValidator below. Label "Project Id" | e.g. "Only partial piece of the project id provided. Please provide completed sections of project id for a search." / "Project Id (Base Code) must be alpha [A-Z, a-z]" / "Project Id (Year) must be numeric." / "Project Id (Org Unit) must be alpha [A-Z, a-z]" / "Project Id (Sequence) must be alpha numeric [A-Z, 0-9]" | `R317VM:148,260` |
| S27 | Base `PL` or `DS`, `resultsInd == "Y"`, and `completionDate.trim()` empty | "Completion Date is mandatory." | `R317VM:633-665,262` |
| S28 | Base **`"PS"`**, `totalStemsPerHa == ""`, and **any** of `pruningMinCrownPct`, `stemsToPrune`, `pruneHeight`, `interTreeMinDistance`, `interTreeTargetDistance` non-empty | "Total Stems per Ha is required when any other Pruning Specification is entered." | `R317VM:377-404,263` |
| S29 | `interTreeMinDistance != ""` and `interTreeTargetDistance == ""` (any base) | "Target Inter-tree Distance(m) is required when Minimum Inter-tree Distance has a value." | `R317VM:406-427,264` |
| S30 | `surveyMinPlotsPerStratum != ""` and `surveyNumPlots == ""` | "No. of Plots is required when Min. Plots per Stratum has a value." | `R317VM:429-450,265` |
| S31 | Base `PL`: running sum of `numberPlanted` over the rows exceeds `float(tombstone.p_nar_area) * 3000` | "For PL activity, the sum of the number planted cannot be greater than the Opening Net Area (NAR) * 3000." | `R317VM:718-774,266` |
| S32 | Base `DS`: running sum exceeds 99999 | "For DS activity, the sum of the number planted must be less than 100,000." | `R317VM:756-759` |
| S33 | `interTreeTargetDistance` (chain: float → range [0.0, 99.9] → 1 decimal) | "Inter-tree Spacing must be numeric." / "Negative floats are not allowed for Inter-tree Spacing." / "Inter-tree Spacing field must be in the range [0.0,99.9]." / "Inter-tree Spacing cannot contain more than 1 decimal places." | `R317VM:173-175,272-274` |
| S34 | `interTreeMinDistance` (same chain) | "Minimum Accept. Inter-tree Spacing must be numeric." / "... field must be in the range [0.0,99.9]." / "... cannot contain more than 1 decimal places." / negative variant | `R317VM:176-178,275-277` |
| S35 | `minAcceptableDensity` (chain: integer → [1, 9999]) | "Minimum Accept. Density must be an integer." / "Minimum Accept. Density field must be in the range [1,9999]." | `R317VM:179-180,278-279` |
| S36 | Base `PL` (case-insensitive) and technique not `CG`/`SE` and method not `LAYOT`, completion date not blank, and the planting-stock list empty | "If Activity Base = PL and there is a completion date then at least one planting stock record is required." | `R317VM:671-714,281` |
| S37 | `interTreeVariation` (float → [0.0, 99.9] → 1 decimal) | "Inter-tree Distance Variation must be numeric." / "... field must be in the range [0.0,99.9]." / "... cannot contain more than 1 decimal places." | `R317VM:187-189,285-288` |
| S38 | `maxTreesPerPlot` (int → [1, 99]) | "Allowable Trees Per Plot must be an integer." / "Allowable Trees Per Plot field must be in the range [1,99]." | `R317VM:190-191,290-292` |
| S39 | `maxTreesPerHa` (int → [1, 9999]) | "Allowable Trees Per Ha must be an integer." / "... field must be in the range [1,9999]." | `R317VM:192-193,293-295` |
| S40 | `totalStemsPerHa` (int → [0, 9999]) | "Total Stems per Ha must be an integer." / "Total Stems per Ha field must be in the range [0,9999]." | `R317VM:198-199,301-302` |
| S41 | `stemsToPrune` (int → [1, 9999]) | "Stems per Ha to Prune must be an integer." / "... field must be in the range [1,9999]." | `R317VM:200-201,304-305` |
| S42 | `pruneHeight` (float → [0.0, 99.9] → 1 decimal) | "Prune Height must be numeric." / "Prune Height field must be in the range [0.0,99.9]." / "Prune Height cannot contain more than 1 decimal places." | `R317VM:202-204,307-309` |
| S43 | `pruningMinCrownPct` (int → [0, 100]) | "Minimum % Live Crown must be an integer." / "Minimum % Live Crown field must be in the range [0,100]." | `R317VM:205-206,311-312` |
| S44 | `targetPreparedSpots` (int → [0, 9999]) | "Target Prepared Spots Per Ha must be an integer." / "... field must be in the range [0,9999]." | `R317VM:214-215,318-319` |
| S45 | `surveyNumPlots` (int → [0, 9999]) | "Survey Number Plots must be an integer." / "... field must be in the range [0,9999]." | `R317VM:220-221,325-326` |
| S46 | `surveyMinPlotsPerStratum` (int → [0, 99]) | "Survey Minimum Plots Per Stratum must be an integer." / "... field must be in the range [0,99]." | `R317VM:222-223,328-329` |
| S47 | Expired codes (new values only) for `silvBaseCode`, `silvTechniqueCode`, `silvMethodCode`, `silvObjectiveCode1/2/3`, `silvFundSourceCode` | "Activity Base Codes is an expired code, please pick a non-expired code." The other labels are "Technique Codes", "Method Codes", "Objective Codes 1", "Objective Codes 2", "Objective Codes 3" and "Fund Source Codes" | `R317VM:333-336`; `R317F:312-325`. Code lists come from `ResultsCodeLists.GET_SILV_BASE_CODE`, `GET_SILV_TECHNIQUE_CODE`, `GET_SILV_METHOD_CODE`, `GET_SILV_OBJECTIVE_CD` and `GET_SILV_FUND_SRCE_CD` (`packagemap.xml:721-908`) |

The base-specific validators (S33-S46) are registered **unconditionally**. The comments group them by base code, but they fire for any base whenever the field has a value.

##### Action "Save": planting-stock rows (form-level, `R317F:814-894`)

These run once per row of `activityBean.plantingStockArray`, with `n` = 1-based row index. All errors go to `ActionMessages.GLOBAL_MESSAGE`, and **every** check runs for every row; there is no chaining. The flag `allowZero` is true when Base equals `PL` (case-insensitive) and either Technique is `CG` or `SE`, or Method is `LAYOT` (`R317F:817-834`).

| # | Field / condition | Exact message | Source |
|---|---|---|---|
| P1 | `silvTreeSpeciesCode` blank | "Row n: Species is mandatory." | `R317VM:781-786`; `R317F:854` |
| P2 | `numberPlanted` not an Integer | "Row n: Number Planted must be an integer." | `R317VM:788-793`; `R317F:857` |
| P3 | `numberPlanted < 0` | "Row n: Number Planted may not be a negative number." | `R317VM:844-866`; `R317F:860` |
| P4 | `numberPlanted == 0` and not `allowZero` | "Row n: Number Planted must be greater than 0." | `R317VM:852-855` |
| P5 | `plantedNoBeyondXferLimit` not an Integer | "Row n: Number Beyond Transfer Limit must be an integer." | `R317F:863` |
| P6 | `plantedNoBeyondXferLimit` outside [0, 9999999999] | "Row n: Number Beyond Transfer Limit field must be in the range [0,9999999999]." | `R317VM:824-828`; `R317F:866` |
| P7 | `numberPlanted` blank (**always required**, whatever `allowZero` is) | "Row n: Number Planted is mandatory." | `R317VM:810-821`; `R317F:869` |
| P8 | Otherwise, `numberPlanted < plantedNoBeyondXferLimit` | "Row n: Number Planted must be greater than or equal to Number Beyond Transfer Limit." | same |
| P9 | `seedlotNumber` (after padding) is not an Integer and does not match letter + digits | "Row n: Lot must be numeric if Seedlot and letter followed by four digits if Vegetative Lot." | `R317VM:830-834`; `R317F:872`; `sil/common/validators/LotNumberValidator.java:60-129` |
| P10 | `bidPricePerTree` not numeric | "Row n: Bid Price Per Tree must be numeric." | `R317VM:795-799`; `R317F:875` |
| P11 | `bidPricePerTree` negative / outside [0.1, 9.9999] | "Negative floats are not allowed for Row n: Bid Price Per Tree." / "Row n: Bid Price Per Tree field must be in the range [0.1,9.9999]." | `R317VM:801-805`; `R317F:876` |
| P12 | The activity has a completion date and both `seedlotNumber` and `sparRequestId` are blank | "Row n: For completed activities the planting stock records MUST have a Request Id or Lot value." | `R317VM:871-879`; `R317F:878-881` |

**DB calls from this manager.** None. All the 317 checks are pure Java. Further DB validation happens in the PL/SQL save, which surfaces `P_ERROR_MESSAGE`. The only DB-backed checks used here are the client/location lookup and the code-list loads described above.

---

#### Stocking standards proposal: Results505 (`STDVM`, wired from `R505F:465-504`)

The FormValidator is the form's inherited `super.validator`, run through the base form `validate` → `FormValidator.validate()`, which also runs the warning checks. If there are errors and an uploaded attachment exists, the upload is destroyed (`R505F:519-529`).

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Save | T1 | No org units selected (`orgUnitCodesActualList.size()==0`; exceptions swallowed) | "Org Unit is mandatory." | `STDVM:315-338,242` |
| Save | T2 | `effectiveDate` format | "Effective Date must be a valid date in the format YYYY-MM-DD." (plus invalid year/month/day) | `STDVM:121,243` |
| Save | T3 | Effective date year outside 1900-2050 | "Effective Date field must be in the range [1900,2050]." | `STDVM:124,244` |
| Save | T4 | Both dates non-blank and effective > expiry | "Effective Date must be less than or equal to Expiry Date." | `STDVM:127,445-464,245` |
| Save | T5 | `expiryDate` format | "Expiry Date must be a valid date in the format YYYY-MM-DD." | `STDVM:130,246` |
| Save | T6 | Expiry date year outside 1900-2050 | "Expiry Date field must be in the range [1900,2050]." | `STDVM:133,247` |
| Save | T7 | `regenDelayOffsetYrs` not a Long | "Regen must be an integer." | `STDVM:136,249` |
| Save | T8 | Regen negative / outside [0, 99] | "Negative floats are not allowed for Regen." / "Regen field must be in the range [0.0,99.0]." | `STDVM:137,250` |
| Save | T9 | `regenObligationInd == "N"` and `noRegenLateOffsetYrs` blank | "You must supply a value for the No Regen late field when the No Regen Obligations button is set." | `STDVM:466-501,251` |
| Save | T10 | `regenObligationInd == "Y"` and (`regenDelayOffsetYrs` or `freeGrowingLateOffsetYrs` blank) | "You must supply values for the Regen and Late fields when the Regen Obligations button is set." | same |
| Save | T11 | `noRegenEarlyOffsetYrs` integer / [0, 99] | "Early (No Regen) must be an integer." / "Early (No Regen) field must be in the range [0.0,99.0]." (plus the negative variant) | `STDVM:152-153,252-253` |
| Save | T12 | `freeGrowingEarlyOffsetYrs` | "Early (Regen) must be an integer." / "Early (Regen) field must be in the range [0.0,99.0]." | `STDVM:141-142,254-255` |
| Save | T13 | `noRegenLateOffsetYrs` | "Late (No Regen) must be an integer." / "Late (No Regen) field must be in the range [0.0,99.0]." | `STDVM:156-157,256-257` |
| Save | T14 | Both no-regen offsets present and Late < Early | "Late (No Regen) must be greater than or equal to Early (No Regen)." | `STDVM:160,258` |
| Save | T15 | `freeGrowingLateOffsetYrs` | "Late (Regen) must be an integer." / "Late (Regen) field must be in the range [0.0,99.0]." | `STDVM:145-146,259-260` |
| Save | T16 | Both regen offsets present and Late < Early | "Late (Regen) must be greater than or equal to Early (Regen)." | `STDVM:149,261` |
| Save | T17 | `additionalStandards.length() > 4000` | "Additional Standards may not exceed 4000 characters." | `STDVM:163,262` |
| Select Client | T18 | Client / location | see the client table | `STDVM:264` |
| Select Client | T19 | Selected client number already in `clientCodesList` | "Client already exists." | `STDVM:342-369,265` |
| Save Layer | T20 | `p_target_stocking` not a Long | "Well Spaced Trees (Target) must be an integer." | `STDVM:166,268` |
| Save Layer | T21 | `p_min_horizontal_distance` not numeric / negative / outside [0.1, 99.9] | "Well Spaced Trees (Min Horiz) must be numeric." / "Negative floats are not allowed for Well Spaced Trees (Min Horiz)." / "Well Spaced Trees (Min Horiz) field must be in the range [0.1,99.9]." | `STDVM:169-170,269-270` |
| Save Layer | T22 | `p_min_pref_stocking_standard` integer | "Well Spaced Trees (Min Pref) must be an integer." | `STDVM:173,271` |
| Save Layer | T23 | `p_min_stocking_standard` integer | "Well Spaced Trees (Min) must be an integer." | `STDVM:176,272` |
| Save Layer | T24 | `p_residual_basal_area` integer | "Residual Basal Area must be an integer." | `STDVM:179,273` |
| Save Layer | T25 | `p_min_post_spacing` integer | "Post Spacing Density (Min) must be an integer." | `STDVM:182,274` |
| Save Layer | T26 | `p_max_post_spacing` integer | "Post Spacing Density (Max) must be an integer." | `STDVM:185,275` |
| Save Layer | T27 | Both present and Max < Min | "Post Density (Max) must be greater than or equal to Post Density (Min)." | `STDVM:186,276` |
| Save Layer | T28 | `p_max_conifer` integer | "Max Coniferous must be an integer." | `STDVM:189,277` |
| Save Layer | T29 | Exactly one of `p_hght_relative_to_comp` / `p_tree_size_unit_code` entered | `results.web.error.fieldcombo` → "Height Relative to Comp, and Height Relative to Comp (Unit) must be entered in combination." | `STDVM:194-200,278` |
| Save Layer | T30 | `p_hght_relative_to_comp` integer | "Height Relative to Comp must be an integer." | `STDVM:192,279` |
| Save Layer | T31 | Both height-relative fields present, value outside [0, 999] | "Height Relative to Comp field must be in the range [0,999]." | `STDVM:202,549-565,280` |
| Save Layer | T32 | `Integer.parseInt(p_target_stocking) < 0` | "Target Well Spaced Trees may not be a negative number." | `STDVM:637-661,282` |
| Save Layer | T33 | `p_min_pref_stocking_standard < 0` (the class is misnamed `MinHorizontalDistNegValidator`) | "Min Pref Well Spaced Trees may not be a negative number." | `STDVM:663-687,283` |
| Save Layer | T34 | `p_min_stocking_standard < 0` | "Min Well Spaced Trees may not be a negative number." | `STDVM:689-713,284` |
| Save Layer | T35 | `p_residual_basal_area < 0` | "Min Residual Basal Area (m2ha) may not be a negative number." | `STDVM:715-739,285` |
| Save Layer | T36 | `p_min_post_spacing < 0` | "Min Post Spacing Density (st/ha) may not be a negative number." | `STDVM:741-765,286` |
| Save Layer | T37 | `p_max_post_spacing < 0` | "Max Post Spacing Density (st/ha) may not be a negative number." | `STDVM:767-791,287` |
| Save Layer | T38 | `p_max_conifer < 0` | "Max Coniferous (st/ha) may not be a negative number." | `STDVM:793-817,288` |
| Copy Layers | T39 | No target layers checked (`copyToLayer` null or empty) | "Please select the layers you wish to copy to using the checkboxes." | `STDVM:425-443,290` |
| Copy Layers | T40 | A target layer `"4"` is checked and any preferred or acceptable species has a blank `min_height` | "One or more of the species has no value for Min Height. Cannot copy to layer 4 Regen." | `STDVM:372-422,291` |
| Delete Layer | T41 | The layer has preferred species | "The layer cannot be deleted if preferred species exist." | `STDVM:592-613,293` |
| Delete Layer | T42 | The layer has acceptable species | "The layer cannot be deleted if acceptable species exist." | `STDVM:615-635,294` |
| Save Preferred | T43 | `p_silv_tree_species_code_new` blank | "Preferred Species is mandatory." | `STDVM:205,296` |
| Save Preferred | T44 | Layer selected is `"4"` (Regen) or `"I"` (Single) and `p_min_height` blank | "Preferred Min Height is mandatory." | `STDVM:503-523,297` |
| Save Preferred | T45 | `p_min_height` numeric / negative / [0.0, 99.9] | "Preferred Min Height (m) must be numeric." / "Negative floats are not allowed for Preferred Min Height (m)." / "Preferred Min Height (m) field must be in the range [0.0,99.9]." | `STDVM:206-207,298-299` |
| Save Acceptable | T46 | Species blank | "Acceptable Species is mandatory." | `STDVM:210,301` |
| Save Acceptable | T47 | Layer `4`/`I` and min height blank | "Acceptable Min Height is mandatory." | `STDVM:526-546,302` |
| Save Acceptable | T48 | Min height numeric / range | "Acceptable Min Height (m) must be numeric." / "Acceptable Min Height(m) field must be in the range [0.0,99.9]." (**no space** before `(m)` in the range label) | `STDVM:211-212,303-304` |
| Save Attachment | T49 | New attachment (`standardsRegimeAttachId == ""`) with file size 0 | "The uploaded file was empty." | `STDVM:820-847,306` |
| Save Attachment | T50 | At least 5 attachments already and this is a new one | "The max number of attachments uploadable (5) is reached.  Cannot upload any more files." | `STDVM:849-872,307` |
| Not Approve | T51 | `rejectNote` empty | "Rejection Note is mandatory." | `STDVM:239,309` |
| Save Bgc | T52 | BEC set (Save mode) on `bcgZoneForm` | see the BEC table below | `R505F:500` |

The negative-number validators T32-T38 use `Integer.parseInt` and ignore `NumberFormatException`. Most negative values would be accepted by the earlier `IntegerFieldValidator(allowLongs)`, so T32-T38 are the effective negative checks for those integer fields.

##### BEC/BGC validator set (`BEC:56-162`)

The set is used by 505 ("Save Bgc") and 530 ("Save"). Any action other than `"Search"` gets the full set; `"Search"` omits the mandatory check and the DB check.

| # | Field / condition | Exact message | Source |
|---|---|---|---|
| B1 | `bgcZoneCode` empty (non-Search only) | "Bgc Zone is mandatory." | `BEC:59,146` |
| B2 | Chain of alphanumeric checks: zone, subzone, variant, phase, site series, site series phase, seral (stops at the first failure) | "BGC Zone must be alpha numeric [A-Z, 0-9]". The other labels are "BGC SubZone", "BGC Variant", "BGC Phase", "Site Series", "Site Series Phase" and "Seral" | `BEC:60-66,147-156` |
| B3 | Subzone without zone, or variant/phase without zone **and** subzone | `results.error.usr.bgc.partial.entry` "The BGC data must be entered in a left to right fashion." | `BEC:69-90,158` |
| B4 | Zone has a value → **DB function `RESULTS_VALIDATE_BGC`** (package class `ResultsCommonFunctions`). It is called with P_BGC_CODE, P_SUBZONE_CODE, P_VARIANT_CODE, P_PHASE_CODE, P_BEC_SITE_SERIES_CD, P_BEC_SITE_SERIES_PHASE_CD and P_BEC_SERAL (`packagemap.xml:624-631`; `results/data/pkgdefinitions/ResultsCommonFunctions.java:21-30`). A return of `"N"` → error | "Invalid Bec/Bgc Combination." | `BEC:94-131,159` |
| B5 | The DB call throws | "System Exception\n{e.getMessage()} ." (param 2 is `""`) | `BEC:121-126` |

---

#### Projects (5xx)

##### Results520 Project Search (`PSVM`, form `results/web/form/Results520ProjectsSearchForm.java`)

`forceFormats()` upper-cases `searchProjectId` before validation (`Results520ProjectsSearchForm.java:340-361`).

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Search | PS1 | Client / location | see the client table | `PSVM:134` |
| Search | PS2 | `dateFrom` format (6-arg DateValidator) | "From Date must be in the format YYYY-MM-DD." (plus "From Date has an invalid year/month/day.") | `PSVM:67,135` |
| Search | PS3 | `dateTo` format | "To Date must be in the format YYYY-MM-DD." | `PSVM:68,136` |
| Search | PS4 | `dateFrom` outside the string range ["1899-12-31", "2050-12-31"] | "From Date field must be in the range [1899-12-31,2050-12-31]." | `PSVM:108-115,144` |
| Search | PS5 | `dateTo` likewise | "To Date field must be in the range [1899-12-31,2050-12-31]." | `PSVM:115,145` |
| Search | PS6 | Both dates present and From > To | "From Date must be less than or equal to To Date." | `PSVM:69-70,146` |
| Search | PS7 | None of: Project ID; Client Number; or Org Unit **plus one of** admin zone, date from, date to, status, type, bid from, bid to | "Project ID, Client Number or Org Unit and one other search criteria is mandatory." | `PSVM:159-198,147` |
| Search | PS8 | `searchProjectId` format (partial allowed), label "Project Id - Search Field" | see ProjectIdValidator below | `PSVM:128,148` |
| Search | PS9 | **Single chain, in this order:** bid From not numeric → bid To not numeric → From range → To range → From decimals → To decimals → From > To | "Total Bid From must be numeric." / "Total Bid To must be numeric." / "Total Bid From field must be in the range [0.0,9999999.99]." (or "Negative floats are not allowed for Total Bid From.") / "Total Bid To field must be in the range [0.0,9999999.99]." / "Total Bid From cannot contain more than 2 decimal places." / "Total Bid To cannot contain more than 2 decimal places." / "Total Bid Range To must be greater than or equal to Total Bid Range From." | `PSVM:118-124,149-150,206-234` |

**Dead code.** The date-limit validators commented out at `PSVM:39-44,72-104,138-143` are dead. They were replaced by `DateRangeValidator`.

##### ProjectIdValidator (`results/data/validators/ProjectIdValidator.java`)

The key is split by `results/data/beans/ProjectBeanKey.java:29-58`:
- base = characters [0,2)
- year = characters [2,6)
- org unit = characters [6,9)
- sequence = characters [9,end)

Each part is truncated if the string is short.

| Order | Condition | Message |
|---|---|---|
| 1 | `allFieldsRequired` and any part empty | `results.web.error.usr.field.invalidProjectId` "Project Id must be at least 10 characters long and in the following format PL2004DCR####." (`:69-73`) |
| 2 | Base present and length < 2 | `results.web.error.usr.field.partialProjectId` "Only partial piece of the project id provided. Please provide completed sections of project id for a search." (`:76-81`) |
| 3 | Base contains a non-letter | `results.web.error.usr.char.type` "{label} (Base Code) must be alpha [A-Z, a-z]" (`:82-85`) |
| 4 | Year present and length < 4 | partialProjectId text (`:89-94`) |
| 5 | Year not `Integer.parseInt`-able | `sil.error.usr.numeric.type` "{label} (Year) must be numeric." (`:95-98`) |
| 6 | Org present and length < 3 | partialProjectId text (`:102-107`) |
| 7 | Org contains a non-letter | "{label} (Org Unit) must be alpha [A-Z, a-z]" (`:108-111`) |
| 8 | Sequence contains a non letter/digit | "{label} (Sequence) must be alpha numeric [A-Z, 0-9]" (`:115-121`) |

The partialProjectId key receives `fieldLabel` as a parameter, but the text has no placeholder.

##### Results525 Maintain Project (`MPVM`, form `results/web/form/Results525MaintainProjectForm.java`)

`forceFormats()` upper-cases `searchProjectId` and `projectSequence` (`:493-500,512-517`).

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Go | MP1 | Chain: `searchProjectId` empty → full-format check | "Project Id - Search Field is mandatory." / "Project Id must be at least 10 characters long and in the following format PL2004DCR####." (then the partial/char messages with label "Project Id - Search Field") | `MPVM:72-73,111` |
| Save | MP2 | Client / location | see the client table | `MPVM:112` |
| Save | MP3 | `orgUnitNum` empty | "Org Unit is mandatory." | `MPVM:74,113` |
| Save | MP4 | `silvBaseCode` empty | "Project Type is mandatory." | `MPVM:75,114` |
| Save | MP5 | `projectSequence` (trimmed) empty / not alphanumeric | "Project Number portion of Project ID is mandatory." / "Project Number portion of Project ID must be alpha numeric [A-Z, 0-9]" | `MPVM:76,115` |
| Save | MP6 | `viewDate` format | "Viewing Date must be in the format YYYY-MM-DD." | `MPVM:77,116` |
| Save | MP7 | `startDate` required + format | "Start Date is mandatory." / "Start Date must be in the format YYYY-MM-DD." | `MPVM:78,117` |
| Save | MP8 | `viewDate` outside ["1899-12-31", "2050-12-31"] | "View Date field must be in the range [1899-12-31,2050-12-31]." (label "View Date", not "Viewing Date") | `MPVM:94-100,118` |
| Save | MP9 | `startDate` likewise | "Start Date field must be in the range [1899-12-31,2050-12-31]." | `MPVM:101,119` |
| Save | MP10 | Both present and view > start | "View Date must be less than or equal to Start Date." | `MPVM:102-103,120` |
| Save | MP11 | `totalOverheadCost` not numeric | "Total Overhead Cost must be numeric." | `MPVM:80,121` |
| Save | MP12 | More than 2 decimal places | "Total Overhead Cost cannot contain more than 2 decimal places." | `MPVM:81,122` |
| Save | MP13 | Negative / outside [0.0, 9999999.99] | "Negative floats are not allowed for Total Overhead Cost." / "Total Overhead Cost field must be in the range [0.0,9999999.99]." | `MPVM:82,123` |
| Save | MP14 | Any project activity has a non-empty completion date and `clientNum` empty | "Contractor is mandatory." | `MPVM:140-169,124` |
| Save | MP15 | No activities and status `ACT` or `COM` | "There are no Activities associated with this project so project status cannot be Active or Complete." | `MPVM:198-204,125` |
| Save | MP16 | All activities completed (count > 0) and status `PLN` or `ACT` | "All associated Activities have a Completion Date so project status cannot be Planned or Active." | `MPVM:220-226` |
| Save | MP17 | Any activity completed and status `PLN` | "One or more associated Activities has a Completion Date so project status cannot be Planned." | `MPVM:228-232` |
| Save | MP18 | Any activity not completed and status `COM` or `CAN` | "One or more Activity does NOT have a completion date so project status cannot be Complete or Cancelled." | `MPVM:234-240` |
| Save | MP19 | `unitBidCode` empty | "Unit Bid Code is mandatory." | `MPVM:79,126` |
| Save Update | MP20 | Project `unitBidCode == "TRE"` and activity `unitBidPrice` (trimmed) non-empty | "Per Tree Bid Price must be entered on the Planting Stock screen for Per Tree Contracts." | `MPVM:251-274,127` |
| Save Update | MP21 | `unitBidPrice` numeric / 2 decimals / negative or [0.0, 9999999.99] | "Unit Bid Price must be numeric." / "Unit Bid Price cannot contain more than 2 decimal places." / "Negative floats are not allowed for Unit Bid Price." / "Unit Bid Price field must be in the range [0.0,9999999.99]." | `MPVM:83-85,128-130` |

Status codes come from `results/data/beans/ProjectBean.java:19-22`: PLN, ACT, COM, CAN. The status checks MP15-MP18 run in order and return the **first** match only.

##### Results521 Opening Projects search (`OPVM`, form `results/web/form/Results521OpeningProjectsForm.java`)

`forceFormats()` upper-cases timber mark and cut block (`:255-273`).

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Go | OP1 | `OpeningValidator` on properties `new_opening_number_1..4`, label "Opening", partial=true, required=true | see the notes below | `OPVM:38,45` |
| Go | OP2 | Property `new_opening_id` must be a Long | "Opening Id must be an integer." | `OPVM:39,46` |
| Go | OP3 | None of: opening id; timber mark + cut block; forest file + cut block; all 4 opening-number parts; licensee opening id + client number + client location | "Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria." | `OPVM:53-113,47` |
| Go | OP4 | Client / location | see the client table | `OPVM:50` |

**Ambiguous: property names don't match the bean.** OP1 and OP2 use property names **without** the `p_` prefix, but the bean (`OpeningQuery`) only has `getP_new_opening_number_1()` and so on. `getPropertyValue` therefore returns `null`:
- OP2 always passes.
- OP1 dereferences null after formatting (`sil/common/validators/OpeningValidator.java:106-113`, `openingStr1.concat(...)`), which would throw a `NullPointerException` at runtime.

See the ambiguities list at the end of this part.

##### Results313 Stocking Standards History search (`SHVM`, form `results/web/form/Results313StdsHistoryForm.java`)

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Go | SH1 | `OpeningValidator(p_new_opening_number_1..4, "Opening", partial=true, required=true)` | e.g. "Opening is mandatory." / "The Opening must be entered in a left to right fashion." / "Invalid Mapsheet Grid." / "Invalid Mapsheet Letter." / "Invalid NTG Code." / "Invalid BCGS Number." / "Invalid BCGS format." / "Invalid Mapsheet Quadrant." / "Invalid Mapsheet Subquadrant." / "Invalid Opening Number." | `SHVM:44,51`; `OpeningValidator.java:59-292` |
| Go | SH2 | `p_new_opening_id` must be a Long | "Opening Id must be an integer." | `SHVM:45,52` |
| Go | SH3 | Same minimum-criteria rule as OP3 (over `TombstoneBean`) | same text as OP3 | `SHVM:62-127,53` |
| Go | SH4 | Client / location | see the client table | `SHVM:56` |

With `required=true`, OpeningValidator returns "Opening is mandatory." whenever opening part 2 is `""`. Part 1 is padded with `"   "` at `OpeningValidator.java:112`, so it is never `""` at that point. This happens **even when other minimum criteria (such as Opening Id) are supplied**. See the ambiguities list.

---

#### Treatment regimes (53x)

##### Results530 Treatment Regime list (`TRLVM`)

The FormValidator is bound to `treatmentRegimeForm` for user-action lookup (`TRLVM:44`).

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Go | TL1 | Query form `orgUnitNum` empty | "Org Unit is mandatory." | `TRLVM:37,45` |
| Save | TL2 | `treatmentRegimeName` empty | "Name is mandatory." | `TRLVM:38,46` |
| Save | TL3 | BEC set (full mode, including the DB check `RESULTS_VALIDATE_BGC`) | B1-B5 above | `TRLVM:41,49` |

##### Results531 Treatment Regime details (`TRDVM`, form `R531F`)

`today` and the minimum date are computed **once at init** (`TRDVM:59-62`). A long-lived session form keeps the `today` from initialisation.

| Action | # | Field / condition | Exact message | Source |
|---|---|---|---|---|
| Save | TD1 | The edited activity is already in `treatment.activities` (`ArrayList.contains` → `Object.equals`) | "Activity must have unique entries." | `TRDVM:102-126,80` |
| Save | TD2 | Chain: `activityStartOffsetYears` not an Integer → empty → outside [-9, 99] | "Offset must be an integer." / "Offset is mandatory." / "Offset field must be in the range [-9,99]." | `TRDVM:65-66,81` |
| Save | TD3 | `silvBaseCode` empty | "Base is mandatory." | `TRDVM:67,82` |
| Save | TD4 | Duplicate objectives 1/2/3 (case-insensitive, blanks ignored) | "Objective Codes must have unique entries." | `TRDVM:68,83` |
| Save | TD5 | Expired codes (new values only): Base, Technique, Method, Objective 1/2/3. **No Fund Source here** | "Activity Base Codes is an expired code, please pick a non-expired code." (same label set as S47, minus Fund Source) | `TRDVM:88-91`; `R531F:98-127` |
| Date | TD6 | Chain: any regime activity has a blank planned date while `overrideActivationDate` is blank | "Over-ride Activation Date is Mandatory if no Disturbance Dates exist for the opening." | `TRDVM:137-158,84` |
| Date | TD7 | → `overrideActivationDate` format (6-arg) | "Override Activation Date must be in the format YYYY-MM-DD." (plus year/month/day variants) | `TRDVM:69,84` |
| Date | TD8 | → outside the string range ["1900-01-01", today at init] | "Override Activation Date field must be in the range [1900-01-01,{yyyy-MM-dd today}]." | `TRDVM:70,84` |
| Copy | TD9 | Chain: `overrideActivationDate` differs from `originalOverrideActivationDate` (the date last used to recalculate) | "Your Over-ride Activation Date does not match the last date used to recalculate Planned Dates.<br>Please recalculate the Planned Dates again before copying the regime." | `R531F:142-158`; `TRDVM:85` |
| Copy | TD10 | → format, then range | as TD7 and TD8 | `TRDVM:85` |

---

#### DB functions called from validation code in this scope

| Purpose | Java caller | DB object (via packagemap) |
|---|---|---|
| BEC/BGC combination validity (returns `Y`/`N`) | `BEC:100-119` | `ResultsCommonFunctions.RESULTS_VALIDATE_BGC` (`packagemap.xml:624-631`) |
| Client + location existence | `Sil30ValidatingClientDisplayField.java:96` | `PkgSil30Client.GET_LOCATION` (lookup `ca.bc.gov.mof.sil.lookup.clientlocation`, `packagemap.xml:463-466`) |
| Nursery + location existence | `Sil30ValidatingClientDisplayField.java:105` | `PkgSil30Client.GET_NURSERY` (`packagemap.xml:470-474`) |
| Expired-code lists | `R317F:302-326`, `R531F:98-113` | `ResultsCodeLists.GET_SILV_BASE_CODE`, `GET_SILV_TECHNIQUE_CODE`, `GET_SILV_METHOD_CODE`, `GET_SILV_OBJECTIVE_CD`, `GET_SILV_FUND_SRCE_CD` |

No ValidationManager calls `RESULTS_VALID_BASE_FUND` or any `SIL_EDIT_*` function. Base/fund compatibility, BGC for openings and similar checks are left to the PL/SQL save packages, which surface errors through `P_ERROR_MESSAGE`. All other rules in this part are pure Java.

#### Dead code / unused

- `STDVM:568-588` `OneMandatoryPrefSpecies` (message `results.web.error.usr.mandatory.pref.species.for.submit` "The standard must have at least one preferred species saved before submission.") is **never registered**.
- `R317F:326` species-code expiry validator: created, never added (commented out at `R317F:290`).
- `R317VM:130` the `ResultsUser rUser` parameter is unused.
- `R317VM:359-363`: the inner `DateLessThanGreaterThanValidator`'s own error is discarded and replaced with a fixed message.
- `PSVM:39-44,72-104,138-143`: commented-out date-limit validators.
- The `public validate()` methods in `STDVM` are absent. The managers that do have one simply delegate to `checkValidators()`.
- The 317 class names are swapped relative to their fields:
  - `compDateAndTreatedAmountRequired` is assigned `PlannedDateAndAmount`.
  - `plnDateAndPlnAmountRequired` is assigned `ActualDateAndAmount`, and likewise for the cost pair (`R317VM:165-168`).

  This has no behavioural effect, because all four are registered.

#### Ambiguous / contradictory rules (to confirm before reimplementing)

1. **S28 base code `"PS"`** (`R317VM:391`). The pruning group is commented as base `PR`. If `PS` is not a real `silv_base_code`, the "Total Stems per Ha is required..." rule never fires.
2. **Base-specific numeric validators run for every base** (`R317VM:269-329`). The comments imply they are conditional on base, but the code applies them unconditionally.
3. **P7 makes Number Planted mandatory on every planting-stock row**, even when `allowZero` is true. It is a side-effect of `transferLessThenNumberPlantedValidator` (`R317VM:813-816`).
4. **P3/P4 and S31/S32 swallow `NumberFormatException`.**
   - S31 is skipped entirely if NAR (`tombstone.p_nar_area`) is blank or non-numeric.
   - The PL/DS sum check returns on the **first row** at which the running total exceeds the limit.
5. **Lot normalisation happens before validation** (`R317F:747-756`). Right-padding a veglot with zeros (`V12` becomes `V1200`) can turn a malformed value into a valid one.
6. **S4 and S5/S7 labels carry trailing spaces**, which produce double spaces in the messages.
7. **Treated/Planned Amount upper bound** prints as `9.9999999999E9` in the message.
8. **The S6 "Today's Date" comparison** uses server-local time. TD8's `today` is frozen at form initialisation.
9. **OP1/OP2 (Results521) use property names without `p_`.** `OpeningValidator` would NPE at `OpeningValidator.java:112`, and the opening-id integer check never runs. The new app should decide whether to apply these to the `p_new_*` fields; the likely intent is yes.
10. **SH1 (Results313): `required=true`** forces "Opening is mandatory." whenever opening part 2 is blank, which contradicts SH3's "Opening Id alone is sufficient" minimum criteria. The same applies to OP1 if fixed.
11. **The minimum-criteria check #4** tests `p_new_opening_number_2` twice and never tests part 3 for emptiness (`OPVM:97`, `SHVM:111`).
12. **TD1 duplicate-activity check** uses `ArrayList.contains`. `ActivityBean` only overloads `equals(DataBean)` (`sil/webade/db/AbstractDataBean.java:88`) and never overrides `equals(Object)`, so this is an **identity** check and practically never fires for a newly entered activity.
13. **TD6 message vs. condition.** The text speaks of "Disturbance Dates", but the code checks for *any* regime activity with a blank planned date. The comment says the check should be for the absence of a `DN` activity.
14. **DateRangeValidator compares strings lexicographically.** A malformed date (e.g. `abc`) also gets a range error in addition to the format error (PS4/PS5, MP8/MP9, TD8 outside chains). Its required-message uses the *property name* (not used here because `required=false`).
15. **S10 vs TD4 case sensitivity.** S10 compares objective codes case-sensitively; TD4 compares them case-insensitively.
16. **Acceptable Min Height labels differ** between the numeric and range messages: "(m)" vs "Height(m)" (T48).
17. **TD2 chain order:** the integer check precedes the required check, so a blank Offset gives "Offset is mandatory.". This is consistent, but note that `IntegerFieldValidator`'s own required key `sil.error.usr.required.field` **does not exist** in either bundle. It is unreachable here because every caller passes `required=false`.
18. **MP6 vs MP8 labels:** "Viewing Date" for the format error, "View Date" for the range and compare errors.

#### Keys used

All keys are in `resources/ApplicationResources.properties`; the number is the line.

| Key | Line | Text |
|---|---|---|
| sil.error.usr.required | 75 | {0} is mandatory. |
| sil.error.usr.date.format.general | 25 | {0} must be a valid date in the format {1}. |
| sil.error.usr.date.format | 27 | {0} must be in the format {1}. |
| sil.error.usr.date.invalid.year | 33 | {0} has an invalid year. |
| sil.error.usr.date.invalid.month | 31 | {0} has an invalid month. |
| sil.error.usr.date.invalid.day | 28 | {0} has an invalid day. |
| sil.error.usr.date.compare.required | 24 | {0} must be entered if {1} is entered. |
| sil.error.usr.field.or | 52 | You must enter values for either the {0} or the {1} field. |
| sil.error.usr.field.and | 37 | If either {0} or {1} are entered they both must contain values. |
| sil.error.usr.field.onlyif | 51 | If {1} is entered, then {0} must contain values. |
| sil.error.usr.field.lessthanequal | 49 | {0} must be less than or equal to {1}. |
| sil.error.usr.field.greaterthan | 44 | {0} must be greater than {1}. |
| sil.error.usr.field.greaterthanOrEqual | 45 | {0} must be greater than or equal to {1}. |
| sil.error.usr.field.duplicateEntries | 42 | {0} must have unique entries. |
| sil.error.usr.field.alreadyExists | 36 | {0} already exists. |
| sil.error.usr.field.range | 54 | {0} field must be in the range [{1},{2}]. |
| sil.error.usr.field.notAlphaNumeric | 50 | {0} must be alpha numeric [A-Z, 0-9] |
| sil.error.usr.numeric.float.type | 68 | {0} must be numeric. |
| sil.error.usr.numeric.int.type | 69 | {0} must be an integer. |
| sil.error.usr.numeric.type | 71 | {0} must be numeric. |
| sil.error.usr.numeric.negativeNotAllowed | 70 | {0} may not be a negative number. |
| sil.error.usr.float.negative | 56 | Negative floats are not allowed for {0}. |
| sil.error.usr.required.field.multi | 73 | {0} are required entries. |
| sil.error.usr.lot_id.general | 60 | {0} must be numeric if Seedlot and letter followed by four digits if Vegetative Lot. |
| sil.error.usr.lot_id.veglot | 61 | {0} must be a letter followed by four digits if Vegetative Lot. |
| sil.error.usr.opening.partial.entry | 72 | The Opening must be entered in a left to right fashion. |
| sil.web.error.usr.opening.partial.notAllowed | 97 | Partial entry of the opening fields is not allowed. |
| sil.error.usr.invalid.value | 58 | Invalid {0}. |
| sil.error.usr.invalid.bcgs.format | 57 | Invalid BCGS format. |
| sil.web.error.usr.code-expired | 89 | {0} is an expired code, please pick a non-expired code. |
| sil.web.error.field.client.invalid2 | 80 | Client Number not found for {0}. |
| sil.web.error.field.client.invalid3 | 81 | Nursery not found for {0}. |
| sil.web.error.client_number_mandatory_when_location | 77 | Client is mandatory for {0} when location is provided. |
| sil.web.error.field.code.invalid | 82 | {0} not found for {1}. |
| sil.web.exception.trace | 102 | System Exception\n{0} {1}. |
| results.web.error.maxDecimalsExceeded | 147 | {0} cannot contain more than {1} decimal places. |
| results.web.error.user.cannotBeEntered.specific | 148 | {0} can not be {1}. |
| results.web.error.activity.stemsTotal.required | 216 | Total Stems per Ha is required when any other Pruning Specification is entered. |
| results.web.error.activity.intertreeTarget.required | 217 | Target Inter-tree Distance(m) is required when Minimum Inter-tree Distance has a value. |
| results.web.error.activity.noOfPlots.required | 218 | No. of Plots is required when Min. Plots per Stratum has a value. |
| results.web.error.activity.total_planted.exceeds.nar | 219 | For PL activity, the sum of the number planted cannot be greater than the Opening Net Area (NAR) * 3000. |
| results.web.error.activity.total_planted.exceeds | 220 | For DS activity, the sum of the number planted must be less than 100,000. |
| results.web.error.seedlot.record.required | 215 | If Activity Base = PL and there is a completion date then at least one planting stock record is required. |
| results.web.error.seedlot.required | 214 | Row {0}: For completed activities the planting stock records MUST have a Request Id or Lot value. |
| results.web.error.usr.field.invalidProjectId | 212 | Project Id must be at least 10 characters long and in the following format PL2004DCR####. |
| results.web.error.usr.field.partialProjectId | 211 | Only partial piece of the project id provided. Please provide completed sections of project id for a search. |
| results.web.error.usr.char.type | 210 | {0} must be alpha [A-Z, a-z] |
| results.web.error.invalid.length | 145 | {0} may not exceed {1} characters. |
| results.web.error.fieldcombo | 143 | {0} must be entered in combination. |
| results.web.usr.database.species.layer4MinHeightReq | 276 | One or more of the species has no value for Min Height. Cannot copy to layer 4 Regen. |
| results.web.error.usr.entry.empty.copy.list | 160 | Please select the layers you wish to copy to using the checkboxes. |
| results.web.results505.noRegen.required | 176 | You must supply a value for the No Regen late field when the No Regen Obligations button is set. |
| results.web.results505.Regen.required | 177 | You must supply values for the Regen and Late fields when the Regen Obligations button is set. |
| results.web.error.usr.mandatory.pref.species.for.submit | 181 | The standard must have at least one preferred species saved before submission. (dead) |
| results.web.error.usr.no.pref.species.allowed.for.delete | 182 | The layer cannot be deleted if preferred species exist. |
| results.web.error.usr.no.acc.species.allowed.for.delete | 183 | The layer cannot be deleted if acceptable species exist. |
| results.web.error.emptyFile | 188 | The uploaded file was empty. |
| results.web.error.maxNumAttachments | 207 | The max number of attachments uploadable ({0}) is reached.  Cannot upload any more files. |
| results.web.error.project.status.notActiveComplete | 202 | There are no Activities associated with this project so project status cannot be Active or Complete. |
| results.web.error.project.status.notPlannedActive | 204 | All associated Activities have a Completion Date so project status cannot be Planned or Active. |
| results.web.error.project.status.notPlanned | 205 | One or more associated Activities has a Completion Date so project status cannot be Planned. |
| results.web.error.project.status.notCompleteCancelled | 206 | One or more Activity does NOT have a completion date so project status cannot be Complete or Cancelled. |
| results.web.error.project.unitBidPriceInvalid | 213 | Per Tree Bid Price must be entered on the Planting Stock screen for Per Tree Contracts. |
| results.web.tombstone.minimum.criteria | 179 | Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria. |
| results.web.error.usr.regime.date.error | 172 | Over-ride Activation Date is Mandatory if no Disturbance Dates exist for the opening. |
| results.web.error.usr.regime.copy.error | 171 | Your Over-ride Activation Date does not match the last date used to recalculate Planned Dates.<br>Please recalculate the Planned Dates again before copying the regime. |
| results.error.usr.bgc.partial.entry | 130 | The BGC data must be entered in a left to right fashion. |
| results.web.error.invalid.value | 144 | Invalid {0}. |
| sil.error.usr.required.field | — | **Missing from both bundles.** Referenced by `IntegerFieldValidator` (required branch) and `AbstractFieldValidator.requiredErrorMsgKey`; unreachable in this scope |

### Validation declared in Struts forms, actions and data beans

Scope of this part: validators wired up in `results/web/form/*`, `sil/common/web/form/*`, Java checks in `results/web/action/*` and `sil/common/web/action/*`, and per-field validator metadata in data beans. The `*ValidationManager` classes and the internals of the validator classes are documented in other parts. All paths are relative to `source/ear/src/main/java/`. Message text is resolved from `resources/ApplicationResources.properties` (the only Struts bundle: `<message-resources parameter="ApplicationResources">`, struts-config.xml:1515). `webapp/WEB-INF/errors.properties` holds only 8 `ORA-xxxxx`/`UNKNOWN` keys, and no validator uses them.

#### How form validation is executed (runtime pipeline)

1. **When it runs.** All 75 `<action>` mappings have `validate="true"` or use the default, so Struts calls `ActionForm.validate()` on **every** request before the action runs. That includes GETs and requests with no `submitAction`.
2. **`ResultsForm.validate`** (`ca/bc/gov/mof/results/web/frame/ResultsForm.java:281-292`) skips form validation (returns `null`) whenever the session `HttpErrorHandler` already holds errors, for example an authorization error. Authorization errors therefore take priority over field errors.
3. **`DBEntryForm.validate`** (`ca/bc/gov/mof/sil/struts/DBEntryForm.java:201-264`) runs these steps in order:
   1. `updateFromRequest(request)`.
   2. **`forceFormats()`**. Uppercasing, padding and defaulting happen here, *before* the validators run.
   3. `FormValidator.validate()`.
   4. List-item validators (`addListItemValidator`). Each non-empty, non-deleted bean in `listValidatingForm.getList()` is validated, and errors are added under the message key. No RESULTS form registers list-item validators, so this step is effectively unused.
4. **`FormValidator`** (`ca/bc/gov/mof/sil/struts/FormValidator.java`):
   - Validators are stored per action key, **lower-cased** (`:107-123`). Action matching is case-insensitive (`"Save"` matches `save`). The action is `form.getUserAction()`, which `ResultsForm.setSubmitAction` sets from the `submitAction` request parameter (`ResultsForm.java:84-91`).
   - Each `addValidator(action, v)` creates a one-element **chain**. `addValidatorChain(action, FieldValidator[])` creates a multi-element chain. Within a chain, validators run in order and **stop at the first error**. Every chain contributes at most one error (`checkValidators`, `:179-217`). Separate chains always all run, so a field can get several errors, for example "is mandatory" and "must be numeric" from separately added validators.
   - **Quirk:** `addValidator(v)` without an action stores `v` under the key `validate.action.all`. If that key exists, *only* its validators run, and the per-action lists are ignored (`:183-188`). Only `Sil54NurserySearchForm` uses this (`ca/bc/gov/mof/sil/common/web/form/Sil54NurserySearchForm.java:91`).
   - Errors are added to `ActionErrors` with **property = message key** (`errors.add(error.getKey(), error)`). Struts groups messages by property in first-insertion order, so two errors with the same key appear together.
   - Warning checks (`FieldCheck`, `addWarningCheck`) also run, and their results go to the `HttpErrorHandler` as warnings. No RESULTS form registers a warning check.
   - Errors and warnings are pushed to the session `HttpErrorHandler` (`:222-248`) and returned to Struts. When errors are returned, Struts forwards to the mapping's `input` and the action does not run.
5. **`ActionErrorAdaptor.createActionError`** (`ca/bc/gov/mof/sil/struts/ActionErrorAdaptor.java`) converts an `ErrorMessage(key, params...)` into a Struts `ActionMessage`. **Only the first 4 parameters** are kept.
6. **Missing keys.** Several keys used below do not exist in the bundle. They are marked **MISSING**. The screens show errors through `checkError.jsp` -> `<resultsTags:errordisplay/>` (`ca.bc.gov.mof.sil.taglib.ErrorsTag`, `WEB-INF/results-tags.tld:10`), not through `<html:errors>`. That tag renders a missing key as `System Error. Contact Support.<key>,<param1>,<param2>...` (`ErrorsTag.java:132-147`). The submit is blocked either way.
7. **`ValidatingForm` / `FieldValidator`.** A validator reads bean properties through `form.getBean()` using the property name. Many forms pass inner `ValidatingForm` adapters such as `saveForm`, `layerForm` or `activityForm`, so the same property name can refer to different beans on one screen.
8. **Tombstone set.** `install(tombstoneValidatorSet, vi)` (`DBEntryForm.java:266-290`) copies the `TombstoneValidatorSet` validators into the form under action **`Go`**. These are the opening-number format check, the Opening Id integer check and the minimum-criteria check (`results.web.tombstone.minimum.criteria`). Forms that install it: 108, 301, 305, 310, 315, 316, 317 (dead, see below), 320, 321, 321-edit (dead, see below), 325, 329, 330, 345. In 311 and 312 the install is commented out (`Results311AppVarForm.java:760`, `Results312SsAmendRqstForm.java:760`). 401 declares the set but never installs it (`Results401AttachmentsForm.java:44`).
9. **Client display field.** `Sil30ValidatingClientDisplayField` (`ca/bc/gov/mof/sil/common/ui/Sil30ValidatingClientDisplayField.java:54-117`) is added as a validator on `Go` or `Search` in almost every screen with a client or location pair. Labels are usually `("Client","Client Location")`. Both values are trimmed. Rules, in order:

   | Condition | Message |
   |---|---|
   | Both blank | No error. |
   | Number entered, no location, and the number was resolved to the sentinel `-1` (client not found by `PkgSil30Client.FILL_CLIENT`) | `sil.web.error.field.client.invalid2` → "Client Number not found for {label2}." For the nursery type: `sil.web.error.field.client.invalid3` → "Nursery not found for {label2}." |
   | Location entered, number blank | `sil.web.error.client_number_mandatory_when_location` → "Client is mandatory for {label2} when location is provided." |
   | Location entered and the lookup `ca.bc.gov.mof.sil.lookup.clientlocation` (`PkgSil30Client.GET_LOCATION`) fails. For the nursery type, `ca.bc.gov.mof.sil.lookup.nurserylocation` (`GET_NURSERY`) is also checked. | `sil.web.error.field.code.invalid` → "{label} not found for {label2}." For example: "Client not found for Client Location." |
   | Exception | `sil.web.exception.trace` → "System Exception\n{0} {1}." |

#### How the actions surface PL/SQL errors (`P_ERROR_MESSAGE`) as opposed to validating in Java

- Most business rules are **not** in Java. Actions call a PL/SQL package through `BasicStore` or a `*Manager` and then call `parseToErrors(p_error_message, errors)` (`ca/bc/gov/mof/sil/struts/DBAction.java:110-167`).
- The raw string is trimmed and split on `;`. Each token has the form `messageKey[:p1,p2,...]` (`ca/bc/gov/mof/sil/webade/db/PackageErrorMessage.java`). A parameter beginning with `~` sets the type: `~E` error, `~W` warning, `~M` info.
- The 2-argument `parseToErrors(String, ActionErrors)` adds **every** token as an error, *including* `~W` warnings. The 3-argument overload routes `~W` tokens to `UserMessages`. Errors are added under property `ca.bc.gov.mof.sil.webade.db.error`, with at most 4 parameters.
- `handleDBMaintenance` (`DBAction.java:329-470`) does the same for `DBMaintResult`. The error row is the concatenation of the output fields that start with the code-set recognizer `results.web.error` (`webapp/WEB-INF/panconfig.xml:12-14`, `ca/bc/gov/mof/sil/webade/db/DBMaintResult.java:40-60`).
- The PL/SQL therefore returns *message keys* that are resolved against the same bundle. The new app must keep the same key-to-text table.
- Exceptions become `sil.web.exception.trace` ("System Exception\n{0} {1}.").
- Screens that rely **entirely** on PL/SQL for save validation (their Java form has only the `Go` client and tombstone validators): 305 multi-tenure save (only `License Number` is required in Java), 310, 315, 320, 321 view, 329, 330, 206, 130, 202, 210, 336/337/342, 610/615. Their errors come only through `parseToErrors`.

#### Data beans
No bean in `results/data/beans/**` or `sil/common/data/beans/**` declares validators or per-field validation metadata. Beans are plain DTOs. Some carry a `getErrorMessage()`/`p_error_message` holder used to pass PL/SQL errors, for example `ForestCoverPolygonDataBean.java:37`, `SpeciesDataBean.java:26`, `NonMappedAreaDataBean.java:38`, `DamageAgentDataBean.java:27` and `Sil52BgcSearchBean.java:196`. All field validation lives in the forms, the ValidationManagers and the PL/SQL.

---

#### Input normalisation done in `forceFormats()` (runs before validation)

| Screen / action | Normalisation | Ref |
|---|---|---|
| Every tombstone screen, on `Go` (`formatTombstone`) | Opening number part 1 is upper-cased and space-padded to 4. Part 2 is upper-cased and zero-padded to 3. Part 3 becomes `"0.0"` if blank while parts 1, 2 and 4 are filled. Part 4 is trimmed, `"0000"` becomes blank, and leading `0` or space characters become spaces. Licence (`p_new_forest_file_id`), CP, timber mark and cut block are upper-cased when non-blank. | `ca/bc/gov/mof/sil/common/business/Opening.java:40-120`; for example `Results329ForestCoverHistForm.java:269-294` |
| 302 Add Opening `Save` | Opening parts are formatted as above. `p_forest_file_id`, `p_cutting_permit_id` and `p_cut_block_id` are upper-cased. If Species 1 is blank and Species 2 is not, Species 2 moves into Species 1. **Blank `p_max_allow_permnt_access_pct` defaults to `"7"`.** | `Results302AddOpeningForm.java:369-395` |
| 305 `Save` | `_c` licence, CP, block and timber mark are upper-cased. | `Results305MultiTenureForm.java:336-356` |
| 311 `save_su` | Blank `p_max_allow_soil_dist_pct` on a new SU (blank `p_stocking_standard_unit_id`) defaults to `"5"`. SU id is upper-cased. BGC zone is upper-cased and subzone lower-cased. `forceWrap(additional standards)`. `clearStaleRegenValues()` runs for every action: if regen obligation is not `N`, the no-regen early/late values are cleared; otherwise regen delay, free-growing early and late are cleared. | `Results311AppVarForm.java:1097-1153` |
| 312 `save_su` | Same as 311, **without** `clearStaleRegenValues`. | `Results312SsAmendRqstForm.java:1066-1100` |
| 316 `Go` / `Save` | Tombstone formatting. On Save, `p_dr_forest_file_id`, `p_dr_cutting_permit_id` and `p_dr_cut_block_id` are upper-cased. | `Results316DisturbRsltsForm.java:592-624` |
| 317 `Save` | Project id is upper-cased. Numeric seedlot numbers are left-padded with `0` to length 5. Otherwise the first character is upper-cased and the value is right-padded with `0` to length 5. | `Results317MntActRsltsForm.java:732-760` |
| 105 `search` | Project id, licence, CP, block, timber mark and licensee opening id are upper-cased. Opening parts are formatted. | `Results105ActivitySearchForm.java:534-580` |
| 110 `Search` | Opening parts are formatted. BGC zone is upper-cased and subzone lower-cased. Licence, CP, timber mark and block are upper-cased. | `Results110StdUnitSrchForm.java:326-370` |
| 125 | Damage agent code and description are upper-cased. | `Results125DamageAgentSrchForm.java:140-146` |
| 201 | Licence, block, timber mark and CP are upper-cased. | `Results201InboxSrchForm.java:477-492` |
| 501 `Search` | BGC zone is upper-cased. **Subzone and phase are lower-cased.** | `Results501StdsSrchForm.java:337-351` |
| 505 | On `save bgc`, zone is upper-cased and subzone lower-cased. On `save`, if regen obligation is `N` the regen delay and FG early/late are cleared and additional standards are force-wrapped; if `Y` the no-regen early/late are cleared. | `Results505StdsProposalForm.java:930-968` |
| 520 / 525 | Search project id and project sequence are upper-cased. | `Results520ProjectsSearchForm.java:340-347`, `Results525MaintainProjectForm.java:493-500` |
| Sil001 | Mgmt unit id, assoc file id, mgmt unit type, file id, client name and file name are upper-cased. | `ca/bc/gov/mof/sil/common/web/form/Sil001TenureSearchForm.java:490-495` |
| Sil002 | Timber mark is always upper-cased. Client name, file id, CP, primary detail, mgmt unit type/id and admin zone are upper-cased when non-blank. | `Sil002MarkSrchForm.java:590-640` |
| Sil003 | File id is upper-cased. Cut block is trimmed and upper-cased. Managed-by file and CP, CP, client name, timber mark and admin zone are upper-cased. | `Sil003CtBlkShForm.java:521-550` |
| Sil52 / Sil60 | BGC zone is upper-cased and subzone lower-cased. | `Sil52BgcSearchForm.java:136-141` |
| Sil54 | Client location name is upper-cased. | `Sil54NurserySearchForm.java:121-124` |
| Sil55 | A lot number that is not an integer gets its first character upper-cased. | `Sil55RequestKeySearchForm.java:421-428` |

---

#### Opening / tombstone

##### 302 Add Opening (`Results302AddOpeningForm`), action `Save` (`:272-296`)

| Field / condition | Validator (params) | Message | Ref |
|---|---|---|---|
| Opening number parts 1-4 | `OpeningValidator(p_opening_number_1..4, "Opening", false, true)` | See OpeningValidator: `sil.error.usr.opening.partial.entry` / `sil.error.usr.invalid.bcgs.format` / `sil.error.usr.invalid.value` | :74 |
| `p_admin_district_no` required | `RequiredFieldValidator("Org Unit")` | "Org Unit is mandatory." | :64 |
| `p_open_category_code` required | `RequiredFieldValidator("Opening Category")` | "Opening Category is mandatory." | :69 |
| `p_opening_gross_area` numeric and range. One **chain**: float, then range. | `FloatFieldValidator("Gross Area", required=true)` → `FloatRangeValidator(0.0, 9999999.9999, false)` | "Gross Area is mandatory." / "Gross Area must be numeric." / "Negative floats are not allowed for Gross Area." / "Gross Area field must be in the range [0.0,9999999.9999]." | :80-81, :275 |
| `p_approve_date` | `ResultsApprovalDateValidator("Approval Date","yyyy-MM-dd", true)` | Date-part messages, then "Approval Date must be later than '1900-01-01'." / "Approval Date can not be set in the future." | :82 |
| `p_max_allow_permnt_access_pct` (defaults to 7 in forceFormats) | `FloatFieldValidator` + `FloatRangeValidator(0.0, 99.9)`, separate chains | "Maximum Allowable Permanent Access must be numeric." / "... field must be in the range [0.0,99.9]." | :114-115 |
| `p_prev_site_index` | `IntegerFieldValidator("Site Index", false, allowLongs=true)` | "Site Index must be an integer." | :113 |
| Expired codes (the value equals a code whose `isValid()` is false, unless it equals the bean's original value) | `CodeExpiryValidator`: `p_prev_stand_type_code` "Prev Stand Type", `p_prev_tree_spp1_code` "SP1", `p_prev_tree_spp2_code` "SP2", `p_age_class_code` "Age Class", `p_prev_height_class_code` "Height Class", `p_prev_stocking_class_code` "Stocking Class" | `sil.web.error.usr.code-expired`: "{label} is an expired code, please pick a non-expired code." | :265-270, :291-296 |
| Dead | `previousStandTypeRequired`, `firstSpeciesRequired`, `ageClassRequired`, `heightClassRequired`, `stockingClassRequired`, `siteIndexRequired`, `siteIndexSourceRequired` (`ResultsConditionalRequiredFieldValidator`) are commented out. The anonymous `siteIndexValidator` ("Site Index may not be a negative number.") is never added. | none | :86-131, :278-284 |

##### 301 Opening Inquiry / Maintain (`Results301OpeningInquiryForm`) (`:496-536`)

| Action | Field / condition | Validator | Message | Ref |
|---|---|---|---|---|
| Go | Client/location | `Sil30ValidatingClientDisplayField` | See the client display field rules above. | :496 |
| Go | Tombstone set | `TombstoneValidatorSet` | Opening format / "Opening Id must be an integer." / minimum criteria | :536 |
| Save | `p_o_opening_number_1..4` | `OpeningValidator("Opening", true, false)` | See OpeningValidator. | :168, :498 |
| Save | `p_open_category_code` required | Required "Opening Category" | "Opening Category is mandatory." | :161, :499 |
| Save | `p_prev_site_index` | Integer "Site Index" (allowLongs) | "Site Index must be an integer." | :355, :515 |
| Save | `p_max_allow_permnt_access_pct` | Float + FloatRange 0.0–99.9 | As in 302. | :357-360, :516-517 |
| Save | `p_opening_gross_area` | Float, then FloatRange 0.0–9999999.9999, then Required "Gross Area", then `DecimalPlacesValidator(results.web.error.maxDecimalsExceeded, 4)`. Each is a separate chain. | "Gross Area must be numeric." / "Gross Area field must be in the range [0.0,9999999.9999]." / "Gross Area is mandatory." / "Gross Area cannot contain more than 4 decimal places." | :361-366, :518-523 |
| Save | SP Exempt (`p_sp_exempt_ind`) | Overridden `RequiredFieldValidator`. If the opening has a cut block (`p_cut_block_id` not blank), SP Exempt is required. If there is no cut block, SP Exempt must be blank. | "SP Exempt is mandatory." / `results.web.usr.database.record.noSpExempt`: "SP Exempt must be blank if the opening does not have a cut block." | :309-331, :521 |
| Save | Expired codes: Prev Stand Type, Opening Category, SP1, SP2, Age Class, Height Class, Stocking Class, Site Index Source (`p_prev_site_index_source_code`), TSB (`p_tsb_number`) | `CodeExpiryValidator` | "{label} is an expired code, please pick a non-expired code." | :477-494, :526-534 |
| Dead | The "can not be updated to blank" validators for Previous Stand Type, Species 1, Age Class, Height Class, Stocking Class, Site Index and Site Index Source (`sil.error.usr.can.not.update.to.blank`), plus the negative Site Index check, were removed by RESULTS-424. `maxPctRequired` is also commented out. | none | :198-300, :500-513 |

#### Cut block / tenure

##### 305 Multi-tenure (`Results305MultiTenureForm`)
- **Go**: client field and tombstone set (`:189`, `:192`).
- **Save**: `p_forest_file_id_c` is required, using `RequiredFieldValidator(saveForm, "License Number")`. Message: "License Number is mandatory." (`:65-66`, `:190`). All other rules are in PL/SQL.

#### Activities / treatments

##### 315 Activities list
Go: client field and tombstone only (`Results315ActivitiesForm.java:183-185`).

##### 317 Maintain activity results (`Results317MntActRsltsForm`)
- `validate()` is overridden (`:807-892`). It calls `forceFormats(request)` and then `validationManager.validate()`, which runs **only** the `Results317ValidationManager` validators (documented elsewhere).
- **Dead code:** the tombstone set installed into the form's own `validator` (`:292`) is never executed, because the override never calls `super.validate()`. The `HttpErrorHandler` gating in `ResultsForm.validate` is also bypassed.
- Fund-source rule (`:247-257`): when `silvFundSourceCode` is one of `FRP`, `FTL`, `FTM`, `GFS` and the activity is completed, the manager's `actualCostRequiredValidator.setConditionMet(false)` is called. Otherwise it is set to `true`.
- On `SAVE`, each planting-stock row (index 1..n) is validated through the manager helpers. Errors are added as `GLOBAL_MESSAGE`. The checks are:
  - species required
  - `numberPlanted` integer
  - planted-number range (`allowZero…` is true when base `PL` and technique `CG` or `SE`, or base `PL` and method `LAYOT`)
  - `plantedNoBeyondXferLimit` integer and in range 0..9999999999
  - transfer ≤ number planted (equal allowed), labels "Number Planted" / "Number Beyond Transfer Limit"
  - seedlot `LotNumberValidator("Lot")`
  - `bidPricePerTree` float and range 0.1–9.9999 ("Bid Price Per Tree")
  - when a completion date is present, seedlot or request is required

  Messages come from `Results317ValidationManager` (`:830-889`).
- Expired-code validators for base, technique, method, objectives 1-3, fund source and species are created here (`:319-326`) and handed to the manager.

##### 510 Activity maintenance / unit costs (`Results510ActivityMaintForm`, `:141-160`)

| Action | Rule | Message |
|---|---|---|
| Go | `p_silv_base_code` required ("Base") | "Base is mandatory." |
| Save | Base required; UOM (`p_silv_activity_measure_code`) required; `p_estimated_unit_cost` required ("Estimated Unit Cost") | "Base is mandatory." / "UOM is mandatory." / "Estimated Unit Cost is mandatory." |
| Save | Method entered without technique | `sil.error.usr.mandatory("Technique","Method","entered")` → "Technique must be entered when Method is entered." (`:51-60`) |
| Save | Unit cost `FloatRangeValidator(0.0, 99999999.99)` labelled **"Unit Cost"** | "Negative floats are not allowed for Unit Cost." / "Unit Cost field must be in the range [0.0,9.999999999E7]." (the max is printed through Java `Double.toString`) |
| Save | Expired codes: Base, Technique, Method, UOM | "{Base Codes|Technique Codes|Method Codes|UOM Codes} is an expired code, please pick a non-expired code." |

##### 341 Annual silviculture accomplishments (`Results341AnnualSilvAccompForm`, `:248-267`)

| Action | Rule | Message |
|---|---|---|
| Go and Save | `p_org_unit_no` "District", `p_forest_file_id` "Licence", `p_fiscal_year` "Fiscal Year Ending" required | "{label} is mandatory." |
| Save | **Chain**: Base required (`p_silv_base_code`, "Base"), then **DB** base/technique/method cross-reference `RESULTS_GET_ACT_XREF_ID` (`ResultsCommonFunctions`; a null result is an error), then **DB** base/fund `RESULTS_VALID_BASE_FUND` (only when base and fund are both non-blank; null is an error) | "Base is mandatory." / "Invalid Activity Base/Technique/Method Combination." / "Invalid Activity Base/Funding Source Combination." (`:69-125`) |
| Save | Funding Source (`p_silv_fund_srce_code`) required; Area (`p_area`) required | "Funding Source is mandatory." / "Area (ha) is mandatory." |
| Save | Method without technique | "Technique must be entered when Method is entered." |
| Save | Area **chain**: float, then range 0.1–9999999999.9, then max 1 decimal | "Area (ha) must be numeric." / "Area (ha) field must be in the range [0.1,9.9999999999E9]." / "Area (ha) cannot contain more than 1 decimal places." |
| Save | Expired codes: Activity Base, Technique, Method, Fund Source | Expired-code message. |

##### 105 Activity search
See the searches section.

##### 530 / 531 Treatment regimes
Validation is in `TreatmentRegime*ValidationManager`. 531 additionally passes:
- expired-code validators for base, technique, method and objectives 1-3 (`Results531TreatmentRegimeDetailsForm.java:108-125`)
- `OverrideActivationDateConsistencyValidator`: when the bean's `overrideActivationDate` differs from the value originally used to recalculate, it raises `results.web.error.usr.regime.copy.error`: "Your Over-ride Activation Date does not match the last date used to recalculate Planned Dates.<br>Please recalculate the Planned Dates again before copying the regime." (`:146-158`).

The form's `validate()` returns only the manager's result (`:301-306`).

#### Disturbance (316) (`Results316DisturbRsltsForm`, `:403-426`)

| Action | Field / condition | Validator | Message | Ref |
|---|---|---|---|---|
| Go | Client field and tombstone | | | :403, :426 |
| Save | `p_disturbance_start_date`, `p_atu_completion_date` format | `DateValidator(label, "yyyy-MM-dd", false)`, labels "Disturbance Start Date" / "Disturbance End Date" | DateValidator messages | :252-253 |
| Save | Start date, area (`p_treatment_amount`) and code (`p_disturbance_code`) required | Required | "Disturbance Start Date is mandatory." / "Disturbance Area is mandatory." / "Disturbance Code is mandatory." | :256-258 |
| Save | Start ≤ End (when both are non-blank). Uses a **string** `compareTo`, so it is lexical on yyyy-MM-dd. | anonymous | "Disturbance Start Date must be less than or equal to Disturbance End Date." | :136-155 |
| Save | Year of each date in 1900..2050 | `ResultsDateYearValidator` | "Disturbance Start Date field must be in the range [1900,2050]." (same for End) | :254-255 |
| Save | Area max 1 decimal | `DecimalPlacesValidator(results.web.error.user.decimal_places, 1)` | "Disturbance Area can only have 1 decimal place(s)." | :260 |
| Save | Area numeric | `FloatFieldValidator` | "Disturbance Area must be numeric." | :259 |
| Save | Start ≤ today, End ≤ today | `DateLessThanGreaterThanValidator(…,"<=")` | "Disturbance Start Date must be less than or equal to Today's Date." / "Disturbance End Date must be less than or equal to Today's Date." | :185-233 |
| Save | Area ≤ 999999999.9 | anonymous | "Disturbance Area must be less than or equal to 999999999.9." | :158-180 |
| Save | Area > 0 | `GreaterThanValidator(0)` | "Disturbance Area must be greater than 0." | :261 |
| Save | Expired codes: Technique, System, Variant, Phase, Disturbance Codes | Expired-code validator | Expired-code message | :396-400 |
| Save | Code `L` or `S` requires a silviculture system; any other code requires the system to be blank. The PL/SQL validates the actual combination. | anonymous | "If Disturbance Code equals L - Logged or S - Salvage then the silviculture system must be entered." / "If Disturbance Code does not equal L - Logged or S - Salvage then the silviculture system must be blank." | :270-289 |
| Save | Completed indicator `Y` requires an end date | anonymous | "Cannot leave Disturbance End Date blank if Disturbance Completed checkbox is checked." | :235-247 |

Action-level rule: when an ATU id was supplied but the GET returns no code, area, start date or system, a confirmation message is shown: "No disturbance result records found." (`ca/bc/gov/mof/results/web/action/Results316DisturbRsltsAction.java:269-275`).

#### Forest cover (320 / 321 / 321-edit / 329)

- 320, 321 view and 329: Go only (client field and tombstone). See `Results320ForestCovSummForm.java:167-169`, `Results321OpenForestCovForm.java:281-283` and `Results329ForestCoverHistForm.java:164-165`.
- **321 edit** (`Results321OpenForestCovEditForm.validate`, `:1306-1320`) returns `null` unless the action is `save`. **The `Go` client and tombstone validators installed at `:319-320` therefore never run (dead).**
- On `save` the method runs `super.validate()`, which has no Save validators, and then walks every polygon. It uses `DataTypeValidator` (`ca/bc/gov/mof/results/data/validators/DataTypeValidator.java`):
  - `validateAlphaNumeric(v, maxLen, req)`: blank → `!req`; otherwise `StringUtils.isAlphanumeric(v) && len ≤ maxLen`.
  - `validateNumeric(v, left, right, req)`: leading zeros and trailing fractional zeros are trimmed. With no dot, the value must be digits and `len ≤ left`. With a dot, the code checks only `dotPos ≤ left` and the number of decimals `≤ right` (non-digit characters are not rejected).
  - `validateNumericRange` uses `DoubleRange.containsDouble`.

  In the table, "required" means `required=true`. All errors use property `ForestCover`.

| Level | Field | Rule | Message (resolved, `{2}` = polygon no, `{3}` = layer code or NMA index) |
|---|---|---|---|
| Polygon | Standards Unit Id | alnum ≤4, optional | " Standards Unit Id is a 4-character field. Polygon{n}" (key `results.web.forestcover.error.alphanumeric.polygon`; note the leading space and no space before the number) |
| Polygon | Licensee | alnum ≤4 | " Licensee is a 4-character field. Polygon{n}" |
| Polygon | Area | numeric 6.1 | " Area is a 6.1-character numeric field. Polygon{n}" (`…numeric.polygon`) |
| Polygon | Reference Year | numeric 4.0, **required** | " Reference Year is a 4-character numeric field. Polygon{n}" |
| Polygon | Reserve Type Code | alnum ≤1 | " Reserve Type Code is a 1-character field. Polygon{n}" |
| Polygon | Reserve Objective Code | alnum ≤3 | "… 3-character …" |
| Polygon | Site Index | **alnum** ≤2 | " Site Index is a 2-character field. Polygon{n}" |
| Polygon | Site Index Source | alnum ≤1 | |
| Polygon | Tree Cover Pattern | alnum ≤1 | " Tree CoverPattern is a 1-character field. Polygon{n}" |
| Polygon | Re-entry year | numeric 4.0 | " ReEntry year is a **1**-character numeric field. Polygon{n}" (the label says 1, the check uses 4) |
| Polygon | Stocking Status / Stocking Type | alnum ≤3 | |
| Polygon | Reference Year > Re-entry Year (checked only when both are valid) | | "The Re-Entry Year must be greater than or equal to the Reference Year Polygon {n}" (`results.web.error.usr.field.reentry`) |
| NMA i (0-based) | Non Mapped Area Id | alnum ≤3, **required** | "Non Mapped Area Id is a 3-character alpha-numeric field. Polygon {n} Non-Mapped Area {i}" |
| NMA | Stocking Status Code | alnum ≤3, required | |
| NMA | Stocking Type Code | alnum ≤3 | |
| NMA | Area | numeric 6.1 | "Non Mapped Area area is a 6.1 character number field. Polygon {n} Non-Mapped Area {i}" |
| Layer (not `isEmptyIgnoreNew`, for each of 3 forest-cover layers that is not deleted) | Layer Code | alnum ≤2, required | "Layer Code is a required 2-character alpha-numeric field. Polygon {n} Layer {code}." |
| Layer | Crown Closure 3.0, Total Stems 6.0, Total Well spaced 6.0, Well-spaced 6.0, Free Growing Stems 6.0, Basal Area 3.0 | numeric | "{label} is a {len}-character numeric field. Polygon {n} Layer {code}" |
| Species | The inventory layer has zero species | | "Species Code is a required 4-character alpha-numeric field. Polygon {n} Layer {code}." |
| Species | Species Code | alnum ≤4, required | Same as above. |
| Species | Species Percent | numeric 3.0, then range 1–100 | "Species Percent is a 3-character numeric field…" / " Species Percent is a numeric field in the range 1 to 100. Polygon {n} Layer {code}" |
| Species | Species Age 3.0; Species Height 2.1 | | "Species Age is a 3-character numeric field…" / "Species Height is a 2.1 decimal field. Polygon {n} Layer  {code}" |
| Damage agent | Damage Agent Code | alnum ≤3, required | "Damage Agent Code is a required 3-character …" |
| Damage agent | Damage Percent | numeric 3.0, range 0–100 | "… in the range 0 to 100. …" |
| Damage agent | Damage Area | numeric 6.1 | "Damage Area is a 6.1 decimal field. …" |

Refs: `Results321OpenForestCovEditForm.java:1040-1304`.

Action `Results321OpenForestCovEditAction.java:520-556`:
- `ForestCoverStore.put` returns errors that originate from PL/SQL.
- A spatial `HandlerException` produces `results.web.error.exhibit.a.spatial.fail` = "{0}", the raw exception message.
- On success with the Exhibit A indicator `Y`, the confirmation `save.success.exhibit.waiting` is added.

#### Standards units / stocking standards (310 / 311 / 312 / 313 / 505 / 501)

##### 310
Go only (`Results310StockingStdsForm.java:447-449`). `BecValidatorSet` is declared but never initialised (dead, `:161`).

Action `Results310StockingStdsAction.java`:
- Minor amendment (`:416-436`): **DB** `RESULTS_GET_OPEN_STATUS(opening_id)`. If the status is not `APP`, the screen reloads and shows the error "Corrections and Minor Amendments cannot be applied to openings that are currently being amended."
- Paging (`:349-370`):
  - If the list size changed while using first/prev/next/last, a confirmation appears: "The result set has changed since your last transaction."
  - If the pager offset is beyond the list, the offset resets to 0 and the error "Data has modified, please reload data before making changes." is shown.

##### 311 Approved variations / 312 SS amendment request
`Results311AppVarForm.java:672-758` and `Results312SsAmendRqstForm.java:687-758`. The validator definitions are near-identical (311 `:206-560`, 312 `:212-546`).

| Action | Field / condition | Validator | Message |
|---|---|---|---|
| Save_Su | SU (`p_standards_unit_id`) required, alphanumeric | Required "SU"; `AlphaNumericValidator("SU")` | "SU is mandatory." / "SU must be alpha numeric [A-Z, 0-9]" |
| Save_Su | NAR `p_net_area` required, numeric, max 1 decimal, 0.0–999999.9 | Required, Float, DecimalPlaces(maxDecimalsExceeded, 1), FloatRange | "Net Area To be Reforested is mandatory." / "… must be numeric." / "Net Area To be Reforested cannot contain more than 1 decimal places." / "Net Area To be Reforested field must be in the range [0.0,999999.9]." |
| Save_Su | `p_new_standards_regime_id` numeric | Float "Standards ID" | "Standards ID must be numeric." |
| Save_Su | Standards ID contains `.` at position > 0 | anonymous | "Invalid Standards ID, this field must be in an integer format." |
| Save_Su | Regime editable (`stds_regime_id_display_only = N`), old id present, new id blank | anonymous | `sil.error.usr.mandatory("Standards ID","a previous value exists and Standards ID","enabled for edit")` → "Standards ID must be entered when a previous value exists and Standards ID is enabled for edit." |
| Save_Su (**311 only**) | Audit mode `SPA` (Site Plan Amendment), new regime id blank, and any other SU of the opening has a regime id | anonymous | `resutls.web.usr.database.record.SUMandatoryRegime` (the misspelled key is real): "Standards Id is mandatory if other SU's for the opening have a Standards Id." (311 `:306-327`) |
| Save_Su | Max soil disturbance `p_max_allow_soil_dist_pct`: numeric, max 1 decimal, 0.0–99.9 | Float, Decimal, FloatRange "Max Soil Disturbance" | "Max Soil Disturbance must be numeric." / "… cannot contain more than 1 decimal places." / "… field must be in the range [0.0,99.9]." |
| Save_Su | BGC | `BecValidatorSet.initValidators(validator,"Save_Su")` (`BecValidatorSet.java:56-…`) | `results.error.usr.bgc.partial.entry`: "The BGC data must be entered in a left to right fashion." Also alphanumeric checks on zone, subzone, variant, phase, site series and site series phase / seral, and the DB BGC-combination check (see BecValidatorSet). |
| Save_Su | Regen offset years (regen delay, FG early, FG late, no-regen early, no-regen late): each is an integer (allowLongs) and in **FloatRange 0–99** | Integer + FloatRange | "Regen must be an integer." / "Regen field must be in the range [0.0,99.0]." Labels: "Regen", "Early (Freegrow)", "Late (Freegrow)". **The no-regen fields are also labelled "Early (Freegrow)" and "Late (Freegrow)".** |
| Save_Su | FG late ≥ FG early; no-regen late ≥ no-regen early (when both are present and numeric) | `GreaterThanLessThanValidator(equalAllowed=true, requireBoth=false)` | "Late (Freegrow) must be greater than or equal to Early (Freegrow)." |
| Save_Su | Obligation required fields. **311** checks only when the new regime id is blank **or** `!isFromAdd()`. **312** checks when the new regime id is blank **or** equals the current regime id. If indicator = `N`, no-regen late is required. If `Y`, regen delay **and** FG late are required. | anonymous | "You must supply a value for the No Regen late field when the No Regen Obligations button is set." / "You must supply values for the Regen and Late fields when the Regen Obligations button is set." |
| Save_Su (**312 only**) | `amendment_rationale_comment` length > 2000 | anonymous | "Amendment Rational may not exceed 2000 characters." (312 `:291-305`) |
| Save Layer | Target, Min Pref, Min, Residual Basal Area, Post Spacing Min/Max, Max Coniferous: integer (allowLongs) and `IntegerLimitsValidator 0–99999` | | "Well Spaced Trees (Target) must be an integer." / "Well Spaced Trees (Target) field must be in the range [0,99999]." Same pattern for "Well Spaced Trees (Min Pref)", "Well Spaced Trees (Min)", "Residual Basal Area", "Post Spacing Density (Min)", "Post Spacing Density (Max)", "Max Coniferous". The integer error for the limits validator is "{0} must be numeric." |
| Save Layer | Min horizontal distance: float, max 1 decimal, 0.1–99.9 | | "Well Spaced Trees (Min Horiz) must be numeric." / "… cannot contain more than 1 decimal places." / "Well Spaced Trees (Min Horiz) field must be in the range [0.1,99.9]." |
| Save Layer | Post density max > min (equal allowed) | `GreaterThanLessThanValidator("Post Density (Max)","Post Density (Min)", equal=true, requireBoth=false)` | "Post Density (Max) must be greater than or equal to Post Density (Min)." |
| Save Layer | Height relative to comp and unit must be entered together | `ANDFieldValidator(results.web.error.fieldcombo)` | "Height Relative to Comp, and Height Relative to Comp (Unit) must be entered in combination." |
| Save Layer | Height relative to comp: integer; 0–999 checked only when both value and unit are present | | "Height Relative to Comp must be an integer." / "Height Relative to Comp field must be in the range [0,999]." |
| Delete Layer | The layer has preferred or acceptable species | anonymous | "The layer cannot be deleted if preferred species exist." / "The layer cannot be deleted if acceptable species exist." |
| Copy Layers | No target layer checked | anonymous | "Please select the layers you wish to copy to using the checkboxes." |
| Copy Layers | Copying to layer `4` (Regen) when the opening approval date ≥ 1994-04-01 (or is blank) and any preferred or acceptable species lacks a min height | anonymous | "One or more of the species has no value for Min Height. Cannot copy to layer 4 Regen." |
| Save Preferred / Save Acceptable | Species (`p_silv_tree_species_code_new`) required | Required | "Preferred Species is mandatory." / "Acceptable Species is mandatory." |
| Save Preferred / Save Acceptable | Min height: max 1 decimal, float, 0.0–99.9 | | "Preferred Min Height cannot contain more than 1 decimal places." etc. |
| Save Preferred / Save Acceptable | Min height required when the selected layer is `4` (Regen) or `I` (single), and the opening approval date ≥ 1994-04-01 or blank | anonymous | "Preferred Min Height is mandatory." / "Acceptable Min Height is mandatory." |
| Save Comment (**311 only**) | Rationale comment > 1950 characters | anonymous | "{pageTitle} Rationale may not exceed 1950 characters." (311 `:493-505`) |
| Dead (both) | `treeSizeUnitExpiredValidator` and `silvTreeSpeciesCodesExpiredValidator` are created (311 `:668-669`, 312 `:683-684`) but never added. 311 has an old "Save" block commented out (`:687-699`). | | |

Action 311 `Results311AppVarAction.java:162-170`: if the bucket SU id differs from the reloaded SU id, the error "Another user has modified this data, please reload data before making changes." is shown and the action forwards to `modifiedRecord`. A spatial failure produces `results.web.error.exhibit.a.spatial.fail` with the raw text (311 `:463`, 312 `Results312SsAmendRqstAction.java:395`).

##### 313 Standards history
`validate()` calls `forceFormats()` and returns `StandardsHistoryValidationManager.validate()` (`Results313StdsHistoryForm.java:382-386`).

##### 505 Standards proposal
`StandardsValidationManager.initValidators(super.validator, …)` is used. In addition, `BecValidatorSet.initValidators(validator, "Save Bgc")` runs against the BGC sub-form (`Results505StdsProposalForm.java:484-500`). After validation, if there are errors and an uploaded attachment exists, the upload is destroyed (`:519-530`). Every save, delete or submit goes through `StandardsManager` and `parseToErrors` (PL/SQL).

#### Milestones (325) (`Results325MilestonesForm`, `:326-332`)

| Action | Rule | Message | Ref |
|---|---|---|---|
| Go | Client field and tombstone | | :326, :332 |
| Save | Declared date (`p_declared_date`, saveForm). `DateValidator(msgKey=sil.error.usr.date.format.general, label "Declared Date " (trailing space), "YYYY-MM-DD", "yyyy-MM-dd", required=true)` | "Declared Date  is mandatory." / "Declared Date  must be a valid date in the format YYYY-MM-DD." / date-part messages | :146-147 |
| Save | Declared date ≤ today | "Declared Date must be less than or equal to Today's Date." | :153-172 |
| Save | The user is a Declaration user, `declaredUserId` is non-blank and ≠ the current user, the opening client and the user client are both non-blank, and they differ | "Declared Date can only be updated by the declared user, or user's default client matches the opening's client." | :175-200 |
| Save | Declared date year in 1900..2050 | "Declared Date Year field must be in the range [1900,2050]." | :93-94 |
| Save | The selected milestone's comment > 2000 characters | `sil.error.usr.field.char.length`: "Comment cannot exceed 2000 characters." | :204-217 |

#### Amendments / FRPA silviculture relief application (108) (`Results108FRPAAppForm`, `:466-517`)

| Action | Rule | Message | Ref |
|---|---|---|---|
| Go | Client field and tombstone | | :466, :517 |
| Save and Submit | Disturbance activity `p_dis_atu_id` required | "Disturbance Activity is mandatory." | :222 |
| Save and Submit | Before and after event FC dates (`p_pre_event_forest_cover_date`, `p_post_event_forest_cover_date`): `DateValidator yyyy-MM-dd`, required, year 1900..2050 | "Before Event Date is mandatory." / "After Event Date is mandatory." / "Before Event Date field must be in the range [1900,2050]." | :216-221 |
| Save and Submit | Before < After (strict) | "Before Event Date must be less than After Event Date." | :92-111 |
| Submit | At least one of `cause_damage`, `due_diligence`, `obligation_met`, `officially_induced_error` is `Y` | "At least one of the Eligibilty checkBoxes must be checked in order to Submit" | :201-213 |
| Submit | `p_authorization_checked_ind` = `Y` | "Authorized CheckBox is mandatory." | :114-131 |
| Submit | Opening status `AMD` or `SUB` and no `p_amendment_opening_id` | "The opening status is AMD - Amendment. An Amendment Number must be included in the application in order to Submit" | :186-198 |
| Save Activity | Base (`p_silv_base_code`) "Activity Base", fund source "Funding Source", cost (`p_funding_cost`) "Cost" and area (`p_treatment_amount`) "Area" required | "{label} is mandatory." | :223-226 |
| Save Activity | Cost: integer (allowLongs) and `IntegerLimits 1–99999999` | "Cost must be an integer." / "Cost field must be in the range [1,99999999]." | :231-232 |
| Save Activity | Area **chain**: ≤ 999999999.9, then ≤1 decimal, then numeric, then FloatRange 0–999999999.9 (no negatives) | "Area must be less than or equal to 999999999.9." / "Area can only have 1 decimal place(s)." / "Area must be numeric." / "Negative floats are not allowed for Area." | :133-156, :228-230, :494-500 |
| Save Activity | Area ≤ NAR (`p_nar_area`), compared as Float | "Activity Regime Area must be less than or equal to Total NAR." | :160-183 |
| Save Activity | Expired codes: Activity Base, Technique, Method, Fund Source | Expired-code message | :453-456 |
| Reject, Not Approve | `p_reject_comment` required | "Reject Comment is mandatory." | :227, :508-509 |
| Save Attachment | A new attachment (no id) with file size 0 | "The uploaded file was empty." | :1127-1153 |
| Save Attachment | ≥5 attachments already present and this is a new one | "The max number of attachments uploadable (5) is reached.  Cannot upload any more files." | :1156-1180 |
| Save Attachment | The description contains any character in the `invalidAttachmentCharacters` context parameter. In `web.xml:117-120` the set is `& " ' < > \ #`. It is loaded by `MainServlet.java:112-113`. | "The attachment description can not contain any of the following characters {offending chars}." | :1186-1222 |
| Dead | `checkActXrefValidator` (DB `RESULTS_GET_ACT_XREF_ID`) is never added | | :315-337 |

Action `Results108FRPAAppAction.java:502-507`: the uploaded file is written to the `uploads-dir` folder and read back. If it cannot be read (antivirus on access), the message `results.error.badFile` is added as a **UserMessage error**. That key is **MISSING** from the bundle. The S3 upload follows only if `parseToErrors(manager.saveAttachment(...))` returns no errors.

#### Amalgamation (345 / 210 / 201)

**345** (`Results345OpenAmalgForm.java:259-271`), actions `Select As Primary` and `Add To Amalgamation List`. One **chain**, so the first error wins:
1. Same district. The opening's `p_org_unit_no` must equal the primary opening's org unit, or, if there is no primary, the first listed opening's. Message: "Openings must belong to the same district in order to be amalgamated" (`:131-162`).
2. No duplicates. The opening id must not already be in the list or be the primary. Message: "Openings must have unique entries." (`:166-204`).

Action `Results345OpenAmalgAction.java:311-314`: if the opening status is not `APP`, a confirmation message (not an error) is shown: "Only Openings with a status of APP can be selected for amalgamation."

**210** approval has no Java field validation; it relies on PL/SQL.

#### Comments (130 / 131 / 132 / 202)

| Screen / action | Rule | Message | Ref |
|---|---|---|---|
| 131 Go, Add New | Source and type both entered. **DB** `RESULTS_GET_CMT_TYPE_SRC_XREF(source, type)`; a blank result is an error. | "Invalid Comment Source and Type Combination." | `Results131CommentListForm.java:49-81` |
| 131 Add New | Comment type required | "Comment Type is mandatory." | :84-95 |
| 132 Save | `p_comment_text` blank | `results.web.error.usr.cannot.be.blank`: "Comment field cannot be blank." | `Results132CommentEditorForm.java:51-63` |
| 132 Save | Length > 2000 | `StringLengthValidator(2000, results.web.error.invalid.length, "Comment")`: "Comment may not exceed 2000 characters." | :70, :122-123 |

130, 202 and 325-comment have no Java validators.

#### Attachments (401) (`Results401AttachmentsForm`, `:199-200`)

| Action | Rule | Message |
|---|---|---|
| Save | `p_attachment_description` has no value | `sil.error.usr.isrequired`: "Description is required." (`:45-55`) |
| Save | New attachment (`p_opening_attachment_file_id` blank) with file size 0 | "The uploaded file was empty." |
| Save | File size > `ResultsConstants.MAX_FILE_UPLOAD_SIZE` (4 MB, `results/web/frame/ResultsConstants.java:33`) | "Uploaded attachments cannot be larger than 4 MB." (`:71-85`) |
| Any action with errors | The uploaded temp file is destroyed (`:209-217`) | |
| Dead | `fileNameValidator` ("File Name is required.") is never added; the tombstone set is never installed | |

Action `Results401AttachmentsAction.java:271-275`: same antivirus check as 108, using `results.error.badFile` (**MISSING**). The Struts multipart limit is 250M (`struts-config.xml:1511`), so the 4 MB check is done only in Java.

#### Projects / treatment regimes (520 / 521 / 525 / 530 / 531)

The forms delegate to `ProjectSearchValidationManager`, `OpeningProjectsValidationManager`, `MaintainProjectsValidationManager`, `TreatmentRegimeListValidationManager` and `TreatmentRegimeDetailsValidationManager`:
- `Results520ProjectsSearchForm.java:356-362` and `Results521OpeningProjectsForm.java:266-272` call `forceFormats()` and then `validator.validate()`.
- `Results525MaintainProjectForm.java:512-518` does the same.
- `Results530TreatmentRegimeForm.java:197-202` and `Results531TreatmentRegimeDetailsForm.java:301-306` return `validator.validate()`.

These overrides **bypass** `ResultsForm`'s `HttpErrorHandler` gating.

Action-level rules:
- 520: a 13-character search project id produces the warning "Full Project Id has been provided. All other search criteria will be ignored." (`Results520ProjectsSearchAction.java:204-207`).
- 525: a blank project sequence after lookup produces the error "Project ID not found in RESULTS." (`Results525MaintainProjectAction.java:288-292`).

#### Searches

| Screen (action `Search` unless noted) | Rule | Message | Ref |
|---|---|---|---|
| **105 Activity search** | Client field | | `Results105ActivitySearchForm.java:279` |
| 105 | Coming from Maintain Project (`p_silviculture_project_id` set): at least one of org unit, opening parts, licence, timber mark, opening id, project id | `results.web.error.user.searchCriteriaRequired`: "If one of Org Unit, Opening, Licence No, Timber Mark, Opening Id or Project ID is not included, then a minimum of two criteria must be entered." | :56-99 |
| 105 | Otherwise at least one of opening parts, licence, timber mark, opening id, project id | Same key with "Opening, Licence No, Timber Mark, Opening Id or Project ID". | |
| 105 | Planned completion date from ≤ to | `DateRangeCompareValidator(lessthanequal, "Date To","Date From", from, to, "<=")` gives "**Date To** must be less than or equal to **Date From**." The labels are inverted relative to the check. | :187 |
| 105 | Date From and Date To format | `DateValidator(sil.error.usr.date.format.general, "YYYY-MM-DD")`: "Date To must be a valid date in the format YYYY-MM-DD." | :188-189 |
| 105 | Year 1900..2050 | "Date To Year field must be in the range [1900,2050]." / "Date From Year …" | :117-118 |
| 105 | Opening parts | `OpeningValidator(p_opening_part_1..4, "Opening", true, false)` | :190 |
| 105 | Opening ID, Intra-agency No (`p_fia_project_id`) integer | **The 4-arg `IntegerFieldValidator(form, field, label, required)` is used. Its "required" message key `sil.error.usr.required.field` is MISSING**, but required=false so that message never fires. Type error: "Opening ID must be an integer." | :191-192 |
| 105 | `p_project_id` | `ProjectIdValidator("Project Id - Search Field")` (see validator internals). For example "Project Id must be at least 10 characters long and in the following format PL2004DCR####." | :193 |
| 105 dead | `clientRequired` (`results.web.error.usr.required.field`, MISSING) is never added | | :103-114 |
| **110 Standards unit search** | At least one of licence, timber mark, opening parts, licensee opening id, opening id, standards id | "If one of Opening, Licence No, Opening ID, Standards ID, Timber Mark or Licensee Opening ID is not included, then a minimum of two criteria must be entered." | `Results110StdUnitSrchForm.java:51-62` |
| 110 | Opening; date From ≤ To ("Date From must be less than or equal to Date To."); date formats; years 1900-2050 | | :130-133, :211-218 |
| 110 | Date Type required when Date To / Date From is entered | `MandatoryTextFieldValidator(p_data_type, "", p_to, sil.error.usr.date.compare.required, "Date Type","Date To")`: "Date Type must be entered if Date To is entered." | :136-137 |
| 110 | Opening ID, Standards ID integer | "Opening ID must be an integer." / "Standards ID must be an integer." | :134-135 |
| 110 action | Standards ID entered | Confirmation: "Standards ID was entered, all other criteria have been ignored." | `Results110StdUnitSrchAction.java:189-192` |
| 110 dead | `clientRequired` ("Nursery") | | :65-76 |
| **120 / 125** | No Java validation (125 only upper-cases) | | |
| **201 Inbox** | Client field; Opening ID and Standards ID integer (labels " Opening ID " and " Standards ID " with spaces) | " Opening ID  must be an integer." | `Results201InboxSrchForm.java:174-175, 291-294` |
| 201 | At least one of client number/location, admin district, standards id, opening id, opening number parts | "If one of  Org Unit, Opening Id, Opening Number, Standards ID, or Client Number and Location  is not included, then a minimum of two criteria must be entered." | :81-99 |
| 201 | Status `APP` selected | "Openings of status APP are not viewable on this screen please select another status." | :102-110 |
| 201 `Not Approve` | `p_reject_note` > 1800 characters; required | "Reject Note may not exceed 1800 characters." / "Rejection reason is mandatory." | :176-177, :296-297 |
| **501 Standards search** | Client field, then at least one of client id/location, org unit, regime id, name, FSP id, default ind, objective, preferred or acceptable species, geographic description, status, BGC zone/subzone/variant/phase, site series, site series phase, seral | "At least one search criteria is required for this search." (the `" criteria "` argument is unused) | `Results501StdsSrchForm.java:56-84` |
| 501 | BGC via `BecValidatorSet(…, "Search")` | `results.error.usr.bgc.partial.entry` etc. | :222-225 |
| 501 | Standard ID, FSP ID integer (allowLongs) | "Standard ID must be an integer." / "FSP ID must be an integer." | :228-230 |
| **515 District options** (Go) | `searchOrgUnitNo` empty | "District is mandatory." | `Results515DistrictOptionsForm.java:51-62` |
| 515 Save | Org unit empty | "District is mandatory." | :67-78 |
| 515 Save | Org unit ≠ the searched org unit | "Key fields have changed. Please reselect data." | :84-97 |
| 515 Save | Notifier email: exactly one `@` and none of `` !^%#$&*|{}:;/~`"' `` | "The email address entered is invalid.  Please ensure invalid characters are not in entry. (i.e. !#$%^&*|)" | :102-116 |

##### SIL common search pop-ups (mapped in struts-config through `SilAdapterAction` or their own actions)

| Screen | Rule | Message | Ref |
|---|---|---|---|
| **Sil001 Tenure search** | Client field; Admin Org Unit required | "Admin Org Unit is mandatory." | `Sil001TenureSearchForm.java:282, 337-339` |
| Sil001 | When an org unit is entered, at least 2 other criteria (client, mgmt type/id, file id, tenure type, file type, status, client name, file source, assoc id, client type, file name, 4 dates, salvage, cash sale) | "In addition to Admin Org Unit, at least two other criteria must be entered." | :139-172 |
| Sil001 | Associated file source and ID: both or neither | "If either Associated File Source or Associated File Source ID are entered they both must contain values." | :122-133 |
| Sil001 | Issue and expiry date ranges From ≤ To; formats | "Issue Date From must be less than or equal to Issue Date To." / "Issue Date To must be a valid date in the format YYYY-MM-DD." | :284-289 |
| Sil001 | Mgmt unit id entered while mgmt unit type is blank | `EnsureBlankValidator(sil.error.usr.mandatory.blank)`: "If Mgmt Unit Type is blank, Mgmt Unit ID must be blank." (argument order is per EnsureBlankValidator) | :290 |
| Sil001 | Mgmt type/id valid. **DB** `SIL_EDIT_MGMT_UNIT` (`PkgSilCommonFunctions`); a result ≠ `Y` is an error | "Invalid Management Unit type/id combination." | :177-205 |
| Sil001 | Alphanumeric: Management Unit Type; File ID (`%` allowed); Assc. File ID; Client ID; Client Location | "File ID must be alpha numeric [A-Z, 0-9]" | :292-302, :350-356 |
| Sil001 dead | `fileTypeAndTenureType` is commented out | | :340 |
| **Sil002 Timber mark search** | Client field (chain); at least one criterion unless the timber mark is valid (`SIL_EDIT_TIMBER_MARK`) | `sil.web.error.criteria` (**MISSING**) | `Sil002MarkSrchForm.java:100-145` |
| Sil002 | File ID of length 10 with no CP: `SIL_EDIT_FILE_ID` ≠ `Y` | "Invalid File ID." | :150-180 |
| Sil002 | File and CP: `SIL_EDIT_MANAGED_BY_FILE_CP` ≠ `Y` | "Invalid File CP combination." | :181-200 |
| Sil002 | Mgmt unit: `SIL_EDIT_MGMT_UNIT` | "Invalid Management Unit type/id combination." | :211-240 |
| Sil002 | CP entered without File ID | "If File ID is blank, CP must be blank." | :304-317 |
| Sil002 | Mgmt ID entered without type | "Mgmt Unit (Type) must be entered when Mgmt Unit (ID) is." | :320-333 |
| Sil002 | Primary ID or Primary Detail entered without Land District | "Land District must be entered when Primary ID is." / "… Primary Detail is." | :336-365 |
| Sil002 | Issue and expiry date ranges and formats | As Sil001 | :393-398 |
| Sil002 action | Valid timber mark | Confirmation: "Valid timber mark provided. All other search criteria ignored." | `Sil002MarkSrchAction.java:189` |
| Sil002 dead | `timberMarkValidator` and `districtMandatory` are never added | | :245-270, :434 |
| **Sil003 Cut block search** | Client field; when District (`p_org_unit`) is entered, criteria count ≥ 2 (file id and timber mark count 2, everything else counts 1) | "If the Timber Mark or File ID are not provided then District and at least two other search criteria are required." | `Sil003CtBlkShForm.java:152-181` |
| Sil003 | File id, timber mark and district all blank | Same message | :127-137 |
| Sil003 | File id only: `SIL_EDIT_FILE_ID`. File and CP: `SIL_EDIT_MANAGED_BY_FILE_CP`. | "Invalid File ID." / "Invalid File CP combination." | :184-240 |
| Sil003 | Timber mark: `SIL_EDIT_TIMBER_MARK` | "Invalid Timber Mark." | :302-330 |
| Sil003 | CP without File ID | "If File ID is blank, CP must be blank." | :385-397 |
| Sil003 | **Chain**: managed-by CP without managed-by file, then managed-by file (and CP) DB check | "If Managed By File is provided, Managed By - CP  must be provided." (see the ambiguity list) / "Invalid Managed by File." / "Invalid Managed By File/CP combination." | :243-298, :370-382, :435 |
| Sil003 | Harvest start dates: format; From ≤ To | "Harvest Start Date From must be a valid date in the format YYYY-MM-DD." / "Harvest Date From must be less than or equal to Harvest Date To." | :140-143 |
| Sil003 dead | `cutBlockValidator` (`SIL_EDIT_CUTBLOCK_ID`) and the alphanumeric file id check are commented out | | :334-366, :430-433 |
| **Sil21 Client search** | Client Number integer; at least 1 of number, acronym, name, first name, middle name | "Client Number must be an integer." / "At least 1 of Client Acronym, Client Number, Last Name, First Name or Middle Name must be entered." | `Sil21ClientSearchForm.java:37-53` |
| **Sil52 BGC search** | `BecValidatorSet(…, "Search")` | | `Sil52BgcSearchForm.java:76-77` |
| **Sil54 Nursery search** | Client field registered for **all actions** (`validate.action.all`). `validate()` returns `null` when the action starts with lowercase `"search"`. | Client field messages with labels ("Client/Location","Nursery Number") | `Sil54NurserySearchForm.java:84-92, 131-137` |
| **Sil55 Request key search** | Lot number: `LotNumberValidator("Lot Number")` then `DBFieldValidator(lookup sil.lookup.lotnumber)` | "Lot Number must be numeric if Seedlot and letter followed by four digits if Vegetative Lot." / … | `Sil55RequestKeySearchForm.java:71, 360-363` |
| Sil55 | Request Year, Sowing Year, Planting Year integer; at least 1 of sowing or request year | "Sowing Year must be an integer." / "At least 1 of Sowing Year or Request Year must be entered." | :65-69 |
| Sil55 | Request agency, requested nursery, assigned nursery (`ValidatingRequestDisplayField`, errors from PL/SQL `VALIDATE_REQUEST_ID`); opening | | :367-371 |
| Sil55 | Approval date From ≤ To | Key `sil.web.error.usr.date.format.compare` is **MISSING** | :72 |
| Sil55 | Approval date formats (`DateValidator` 5-arg) | DateValidator default messages with "Approval Date (from)" / "Approval Date (to)" | :73-74 |
| **Sil56 Opening/tenure search** (`Sil56OpenTenSrchForm`) | At least one of opening parts, opening id, licensee opening id, timber mark, (date type with from/to), file id | "If one of Opening, Licence No, Timber Mark, Date Type & Date Range, Opening ID or Licensee Opening ID is not included, then a minimum of two criteria must be entered." | :108-136 |
| Sil56 | Opening; Opening Id integer | | :252-253 |
| Sil56 | Year of `date_from` / `date_to` (when length is 10) in 1900..2050 | "Date To Year field must be in the range [1900,2050]." | :164-215 |
| Sil56 | Date formats for dist start/end, due late from/to, FG due early/late, update from/to; each From ≤ To | "Date From must be a valid date in the format YYYY-MM-DD." / "Date From must be less than or equal to Date To." / "Update Date From …" | :256-268 |
| Sil56 | Date type without From / without To / type with a missing From or To | "Date Type must be entered when Date From is entered." / "Date Type must be entered when Date To is entered." / "Date From / To must be entered when Date Type is entered." | :221-240 |
| Sil56 action | Opening id entered | Confirmation: "Opening ID was entered, all other criteria have been ignored." | `Sil56OpenTenSrchAction.java:155-158` |
| **Sil67 Activity code search** | Base required | "Base is mandatory." | `Sil67ActivityCodeSearchForm.java:61, 110` |
| **Sil98 Default client location**, Save | `ClientLocationManager.isLocationValidForClient(user client, location)` | "Client Location is expired." | `Sil98DefaultClientLocationForm.java:26-48, 164` |
| Sil004, Sil35, Sil53, Sil99 | No field validators. Sil53 clears the screen when there is no action. | | |
| **Not mapped in struts-config (dead in RESULTS)** | `Sil25ResearchProjSrchForm`, `Sil56OpeningTenureSearchForm` (Opening or Licence: "You must enter values for either the Opening or the Licence No field."), `Sil60BgcMaintenanceForm`, `Sil60BgcMaintDetailsForm`, `Sil98aDefaultClientLocationAdminForm`, `SilSampleSubSearchForm` | | |

#### Cross-cutting action-level checks

| Check | Where | Message |
|---|---|---|
| **Key changed.** On any action other than `Go`, the session bucket's tombstone keys are compared with the form's `p_new_*` keys: opening id, org unit, client locn, opening parts 2-4, licensee opening id, licence, CP, timber mark and cut block. On a change, the user action becomes `keyChanged`. | `ca/bc/gov/mof/results/web/frame/ResultsAction.java:207-277`. Called from the actions for 108, 301, 305, 316, 317, 321-edit, 325 and 401. | `results.web.error.user.keychanged`: "Opening criteria has changed. Please reselect data." This is added through `parseToErrors`, so it is an error. |
| Spatial Exhibit A failure | 311, 312, 321-edit | `results.web.error.exhibit.a.spatial.fail` = "{0}" (the exception text) |
| "No records" after GET | Most actions | "No records found." (confirmation, not an error) |

---

#### Ambiguous, contradictory or dead rules (form and action layer)
1. `ResultsAction.performKeyChangedTest` compares `p_tomb_client_number` and `p_tomb_opening_field1` **with themselves** (`ResultsAction.java:250, 254`). A change to the client number or to opening part 1 is therefore never detected.
2. 317 and 321-edit: the installed tombstone, client and `Go` validators never run (overridden `validate()`). Minimum-criteria enforcement on those screens comes only from PL/SQL.
3. Sil54: `addValidator(v)` without an action puts the client validator in `validate.action.all`, which suppresses every per-action list. Its `validate()` also short-circuits only on lowercase `search…`.
4. 105: `DateRangeCompareValidator` labels are inverted. The message says "Date To must be less than or equal to Date From" while the check is From ≤ To.
5. Legacy's `results.web.error.user.searchCriteriaRequired` says "a minimum of two criteria must be entered", but 105, 110, 201 and Sil56 require only **one** of the listed fields. The 105 comment says "Org unit and one other", but the code requires any one. The port words the message "At least one of {0} must be entered." (register M5) and each search page's subtitle states its minimum criteria.
6. Sil003 `fileDataValidator`: the condition is "CP given and file blank", but the message reads "If Managed By File is provided, Managed By - CP must be provided." (arguments inverted).
7. Sil001: `issueDateFromValidator` is labelled "Issue Date To" and `expiryDateFromValidator` is labelled "Expiry Date To" (`Sil001TenureSearchForm.java:287-288`).
8. 311 and 312: the no-regen early/late fields use the labels "Early (Freegrow)" / "Late (Freegrow)". The regen-required condition differs: 311 uses `!isFromAdd()`, 312 uses "new regime = current regime". 311 has the SPA `RegimeIDRequired` and rationale-length (1950) rules that 312 lacks. 312 has the amendment rationale limit of 2000.
9. 311 and 312: when the approval date is ≥ 1994-04-01 and no layer is checked, `copyLayerMinHeightReq` dereferences a null `copyToLayer` (NPE). `allowCopyValidator` is a separate chain, not chained before it.
10. 341 `checkBaseFundValidator` guards on `dataBean` values but sends `saveBean` values to `RESULTS_VALID_BASE_FUND`. DB validators swallow exceptions and pass.
11. `SilEditTimberMarkBean` and `SilEditCutblockIdBean` have no `packagemap.xml` mapping. The Sil002 and Sil003 timber-mark DB checks probably throw, get caught, and silently pass. The `sil.lookup.lotnumber` lookup (Sil55) is also not mapped in `packagemap.xml`. Verify these at runtime.
12. 321-edit: the "ReEntry year" message says "1-character" although the check is 4 digits. `results.web.error.usr.field.reentry` fires when Reference Year > Re-entry Year, consistent with the text, although the code comment says the opposite. `DataTypeValidator.validateNumeric` accepts non-digit text containing a dot (for example `ab.1`).
13. 316: Start ≤ End uses a string `compareTo`. Several messages render Java `Double.toString` values: `[0.0,9.999999999E7]` (510), `[0.1,9.9999999999E9]` (341), `[0.0,99.0]` (311).
14. 325: the comment says the declared date must be ≥ today, but the code enforces ≤ today. The label "Declared Date " has a trailing space, so the mandatory and format messages contain a double space.
15. **Missing bundle keys** (the error is raised and renders as `System Error. Contact Support.<key>,<params>`): `sil.error.usr.required.field` (the "required" message of IntegerFieldValidator 4/5-arg), `results.web.error.usr.required.field`, `sil.web.error.criteria` (Sil002), `sil.web.error.usr.date.format.compare` (Sil55), `results.error.badFile` (108/401 antivirus), `sil.web.error.usr.searchempty`, `ca.bc.gov.mof.sil.webade.web.error.database.cannotCommit`, `sil.error.usr.field.greaterthanequal`, `sil.usr.field.entryNotFound`.
16. Dead validators: 302 `siteIndexValidator` and the conditional-required validators; 301 "not-blanked" validators; 108 `checkActXrefValidator`; 401 `fileNameValidator` and its tombstone set; 311/312 tree size and species expired-code validators; 105/110 `clientRequired`; Sil002 `timberMarkValidator`; Sil003 `cutBlockValidator`; 310 `becValidatorSet`; the six unmapped Sil forms.
17. The 2-argument `parseToErrors` converts PL/SQL `~W` warnings into blocking errors. Most actions use the 2-argument form.

#### Keys used

| Key | Text |
|---|---|
| `sil.error.usr.required` | {0} is mandatory. |
| `sil.error.usr.isrequired` | {0} is required. |
| `sil.error.usr.required.field` | **MISSING** |
| `results.web.error.usr.required.field` | **MISSING** |
| `sil.error.usr.numeric.float.type` | {0} must be numeric. |
| `sil.error.usr.numeric.int.type` | {0} must be an integer. |
| `sil.error.usr.numeric.type` | {0} must be numeric. |
| `sil.error.usr.field.range` | {0} field must be in the range [{1},{2}]. |
| `sil.error.usr.float.negative` | Negative floats are not allowed for {0}. |
| `sil.error.usr.numeric.negativeNotAllowed` | {0} may not be a negative number. |
| `sil.error.usr.can.not.update.to.blank` | {0} can not be updated to a blank value if a value already exists. |
| `results.web.usr.database.record.noSpExempt` | SP Exempt must be blank if the opening does not have a cut block. |
| `results.web.tombstone.minimum.criteria` | Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria. |
| `sil.web.error.usr.code-expired` | {0} is an expired code, please pick a non-expired code. |
| `results.web.error.maxDecimalsExceeded` | {0} cannot contain more than {1} decimal places. |
| `results.web.error.user.decimal_places` | {0} can only have {1} decimal place(s). |
| `results.error.usr.approval.date.early` | {0} must be later than '1900-01-01'. |
| `results.error.usr.approval.date.late` | {0} can not be set in the future. |
| `sil.error.usr.date.format` | {0} must be in the format {1}. |
| `sil.error.usr.date.format.general` | {0} must be a valid date in the format {1}. |
| `sil.error.usr.date.compare.required` | {0} must be entered if {1} is entered. |
| `sil.web.error.usr.date.format.compare` | **MISSING** |
| `sil.error.usr.field.lessthan` | {0} must be less than {1}. |
| `sil.error.usr.field.lessthanequal` | {0} must be less than or equal to {1}. |
| `sil.error.usr.field.greaterthan` | {0} must be greater than {1}. |
| `sil.error.usr.field.greaterthanOrEqual` | {0} must be greater than or equal to {1}. |
| `sil.error.usr.field.greaterthanequal` | **MISSING** |
| `sil.error.usr.field.and` | If either {0} or {1} are entered they both must contain values. |
| `sil.error.usr.field.or` | You must enter values for either the {0} or the {1} field. |
| `sil.error.usr.field.notAlphaNumeric` | {0} must be alpha numeric [A-Z, 0-9] |
| `sil.error.usr.field.char.length` | {0} cannot exceed {1} characters. |
| `sil.error.usr.field.duplicateEntries` | {0} must have unique entries. |
| `sil.error.usr.invalid.value` | Invalid {0}. |
| `results.web.error.invalid.value` | Invalid {0}. |
| `sil.error.usr.mandatory` | {0} must be entered when {1} is {2}. |
| `sil.error.usr.mandatory.blank` | If {0} is blank, {1} must be blank. |
| `sil.error.usr.mandatory.anyValue` | {0} must be entered when {1} is. |
| `sil.error.usr.lot_id.general` | {0} must be numeric if Seedlot and letter followed by four digits if Vegetative Lot. |
| `sil.error.usr.lot_id.veglot` | {0} must be a letter followed by four digits if Vegetative Lot. |
| `sil.error.usr.field.entryNotFound` | {0} entry does not exist. |
| `results.web.error.fieldcombo` | {0} must be entered in combination. |
| `results.web.error.invalid.length` | {0} may not exceed {1} characters. |
| `results.web.error.usr.cannot.be.blank` | {0} field cannot be blank. |
| `results.error.usr.bgc.partial.entry` | The BGC data must be entered in a left to right fashion. |
| `result.web.error.amendment.required` | The opening status is AMD - Amendment. An Amendment Number must be included in the application in order to Submit |
| `result.web.error.eligibility.check.required` | At least one of the Eligibilty checkBoxes must be checked in order to Submit |
| `results.web.error.emptyFile` | The uploaded file was empty. |
| `results.web.error.fileSize` | Uploaded attachments cannot be larger than {0} MB. |
| `results.web.error.maxNumAttachments` | The max number of attachments uploadable ({0}) is reached.  Cannot upload any more files. |
| `results.web.error.invalidcharacters` | The attachment description can not contain any of the following characters {0}. |
| `results.error.badFile` | **MISSING** |
| `results.web.error.usr.entry.empty.copy.list` | Please select the layers you wish to copy to using the checkboxes. |
| `results.web.results505.noRegen.required` | You must supply a value for the No Regen late field when the No Regen Obligations button is set. |
| `results.web.results505.Regen.required` | You must supply values for the Regen and Late fields when the Regen Obligations button is set. |
| `results.web.error.usr.no.pref.species.allowed.for.delete` | The layer cannot be deleted if preferred species exist. |
| `results.web.error.usr.no.acc.species.allowed.for.delete` | The layer cannot be deleted if acceptable species exist. |
| `resutls.web.usr.database.record.SUMandatoryRegime` | Standards Id is mandatory if other SU's for the opening have a Standards Id. |
| `results.web.usr.database.species.layer4MinHeightReq` | One or more of the species has no value for Min Height. Cannot copy to layer 4 Regen. |
| `results.web.error.distEndDateMandCompleteInd` | Cannot leave Disturbance End Date blank if Disturbance Completed checkbox is checked. |
| `results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeRequired` | If Disturbance Code equals L - Logged or S - Salvage then the silviculture system must be entered. |
| `results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeNotRequired` | If Disturbance Code does not equal L - Logged or S - Salvage then the silviculture system must be blank. |
| `results.web.forestcover.error.alphanumeric.polygon` | ` {0} is a {1}-character field. Polygon{2}` |
| `results.web.forestcover.error.numeric.polygon` | ` {0} is a {1}-character numeric field. Polygon{2}` |
| `results.web.error.usr.field.reentry` | The Re-Entry Year must be greater than or equal to the Reference Year Polygon {0} |
| `results.web.forestcover.error.alphanumeric.nma` | {0} is a {1}-character alpha-numeric field. Polygon {2} Non-Mapped Area {3} |
| `results.web.forestcover.error.decimal.nma` | {0} is a {1} character number field. Polygon {2} Non-Mapped Area {3} |
| `results.web.forestcover.error.alphanumeric.layer.required` | {0} is a required {1}-character alpha-numeric field. Polygon {2} Layer {3}. |
| `results.web.forestcover.error.numeric.layer` | {0} is a {1}-character numeric field. Polygon {2} Layer {3} |
| `results.web.forestcover.error.number.range` | ` {0} is a numeric field in the range {1} Polygon {2} Layer {3}` |
| `results.web.forestcover.error.decimal.layer` | {0} is a {1} decimal field. Polygon {2} Layer  {3} |
| `results.web.error.user.declared_date.declared` | Declared Date can only be updated by the declared user, or user's default client matches the opening's client. |
| `results.web.error.usr.app.district.not.same` | Openings must belong to the same district in order to be amalgamated |
| `results.web.error.usr.regime.copy.error` | Your Over-ride Activation Date does not match the last date used to recalculate Planned Dates.<br>Please recalculate the Planned Dates again before copying the regime. |
| `results.web.error.user.keychanged.generic` | Key fields have changed. Please reselect data. |
| `results.web.error.user.keychanged` | Opening criteria has changed. Please reselect data. |
| `results.web.error.invalidEmailFormat` | The email address entered is invalid.  Please ensure invalid characters are not in entry. (i.e. !#$%^&*\|) |
| `results.web.error.user.searchCriteriaRequired` | If one of {0} is not included, then a minimum of two criteria must be entered. (Port: "At least one of {0} must be entered.") |
| `results.web.error.user.oneSearchCriteriaRequired` | At least one search criteria is required for this search. |
| `results.web.error.usr.entry.not.allowed` | Openings of status APP are not viewable on this screen please select another status. |
| `results.web.usr.database.record.openingInAmdStatus` | Corrections and Minor Amendments cannot be applied to openings that are currently being amended. |
| `sil.web.usr.database.recordSet.modified.no.params` | Data has modified, please reload data before making changes. |
| `sil.web.usr.database.record.modified.no.params` | Another user has modified this data, please reload data before making changes. |
| `results.web.error.usr.result_set_changed` | The result set has changed since your last transaction. |
| `results.web.error.exhibit.a.spatial.fail` | {0} |
| `results.web.usr.database.no.records.found` | {0} not found in RESULTS. |
| `results.web.warning.amalgamate.approve.status.only` | Only Openings with a status of APP can be selected for amalgamation. |
| `results.web.warning.projectSearch.ignoreOtherCriteria` | Full Project Id has been provided. All other search criteria will be ignored. |
| `results.web.warning.disturb.notfound` | No disturbance result records found. |
| `results.web.error.usr.noRecord` / `sil.web.error.usr.noRecord` | No records found. |
| `sil.web.warning.search.criteria.ignored.standards_id` | Standards ID was entered, all other criteria have been ignored. |
| `sil.web.warning.search.criteria.ignored.opening` | Opening ID was entered, all other criteria have been ignored. |
| `sil.web.warning.mark.search` | Valid timber mark provided. All other search criteria ignored. |
| `sil.web.error.criteria_plus` | In addition to {0}, at least {1} other criteria must be entered. |
| `sil.web.error.criteria` | **MISSING** |
| `sil.web.error.either_or.provided_blank` | If either {0} or {1} is provided the other must be blank. (only used by a commented-out validator) |
| `sil.web.error.cutblock.search.required` | If the Timber Mark or File ID are not provided then District and at least two other search criteria are required. |
| `sil.web.error.blankWhenBlank` | If {0} is provided, {1} must be provided. |
| `sil.web.error.usr.field.numberOfEntries` | At least {1} of {0} must be entered. |
| `sil.web.error.client_locn_expired` | Client Location is expired. |
| `sil.web.error.field.client.invalid2` | Client Number not found for {0}. |
| `sil.web.error.field.client.invalid3` | Nursery not found for {0}. |
| `sil.web.error.client_number_mandatory_when_location` | Client is mandatory for {0} when location is provided. |
| `sil.web.error.field.code.invalid` | {0} not found for {1}. |
| `sil.web.error.usr.searchempty` | **MISSING** |
| `sil.usr.field.entryNotFound` | **MISSING** |
| `ca.bc.gov.mof.sil.webade.web.error.database.cannotCommit` | **MISSING** |
| `sil.web.exception.trace` | System Exception\n{0} {1}. |

### Consolidated message-key table (all keys referenced in this section)

The text is taken verbatim from `resources/ApplicationResources.properties` (the line number is the last column). `{n}` are MessageFormat parameters, substituted with the literal labels described above. Keys used only by the dead `sil.webade.db.validators` package are excluded.

| Key | Text | Line |
|---|---|---|
| `ca.bc.gov.mof.sil.lookup.clientlocation` | **MISSING**, renders `System Error. Contact Support.ca.bc.gov.mof.sil.lookup.clientlocation,<params>` | n/a |
| `ca.bc.gov.mof.sil.lookup.nurserylocation` | **MISSING**, renders `System Error. Contact Support.ca.bc.gov.mof.sil.lookup.nurserylocation,<params>` | n/a |
| `result.web.error.amendment.required` | The opening status is AMD - Amendment. An Amendment Number must be included in the application in order to Submit | 192 |
| `result.web.error.eligibility.check.required` | At least one of the Eligibilty checkBoxes must be checked in order to Submit | 191 |
| `results.error.badFile` | **MISSING**, renders `System Error. Contact Support.results.error.badFile,<params>` | n/a |
| `results.error.usr.approval.date.early` | {0} must be later than '1900-01-01'. | 138 |
| `results.error.usr.approval.date.late` | {0} can not be set in the future. | 139 |
| `results.error.usr.bgc.partial.entry` | The BGC data must be entered in a left to right fashion. | 130 |
| `results.web.error` | **MISSING**, renders `System Error. Contact Support.results.web.error,<params>` | n/a |
| `results.web.error.distEndDateMandCompleteInd` | Cannot leave Disturbance End Date blank if Disturbance Completed checkbox is checked. | 201 |
| `results.web.error.emptyFile` | The uploaded file was empty. | 188 |
| `results.web.error.exhibit.a.spatial.fail` | {0} | 224 |
| `results.web.error.fieldcombo` | {0} must be entered in combination. | 143 |
| `results.web.error.fileSize` | Uploaded attachments cannot be larger than {0} MB. | 187 |
| `results.web.error.invalid.length` | {0} may not exceed {1} characters. | 145 |
| `results.web.error.invalid.value` | Invalid {0}. | 144 |
| `results.web.error.invalidEmailFormat` | The email address entered is invalid.  Please ensure invalid characters are not in entry. (i.e. !#$%^&*\|) | 197 |
| `results.web.error.invalidcharacters` | The attachment description can not contain any of the following characters {0}. | 208 |
| `results.web.error.maxDecimalsExceeded` | {0} cannot contain more than {1} decimal places. | 147 |
| `results.web.error.maxNumAttachments` | The max number of attachments uploadable ({0}) is reached.  Cannot upload any more files. | 207 |
| `results.web.error.user.cannotBeEntered.specific` | {0} can not be {1}. | 148 |
| `results.web.error.user.decimal_places` | {0} can only have {1} decimal place(s). | 150 |
| `results.web.error.user.declared_date.declared` | Declared Date can only be updated by the declared user, or user's default client matches the opening's client. | 151 |
| `results.web.error.user.keychanged` | Opening criteria has changed. Please reselect data. | 153 |
| `results.web.error.user.keychanged.generic` | Key fields have changed. Please reselect data. | 154 |
| `results.web.error.user.oneSearchCriteriaRequired` | At least one search criteria is required for this search. | 156 |
| `results.web.error.user.searchCriteriaRequired` | If one of {0} is not included, then a minimum of two criteria must be entered. (Port: "At least one of {0} must be entered.") | 155 |
| `results.web.error.usr.app.district.not.same` | Openings must belong to the same district in order to be amalgamated | 158 |
| `results.web.error.usr.cannot.be.blank` | {0} field cannot be blank. | 168 |
| `results.web.error.usr.char.type` | {0} must be alpha [A-Z, a-z] | 210 |
| `results.web.error.usr.entry.empty.copy.list` | Please select the layers you wish to copy to using the checkboxes. | 160 |
| `results.web.error.usr.entry.not.allowed` | Openings of status APP are not viewable on this screen please select another status. | 159 |
| `results.web.error.usr.field.invalidProjectId` | Project Id must be at least 10 characters long and in the following format PL2004DCR####. | 212 |
| `results.web.error.usr.field.partialProjectId` | Only partial piece of the project id provided. Please provide completed sections of project id for a search. | 211 |
| `results.web.error.usr.field.reentry` | The Re-Entry Year must be greater than or equal to the Reference Year Polygon {0} | 221 |
| `results.web.error.usr.mandatory.pref.species.for.submit` | The standard must have at least one preferred species saved before submission. | 181 |
| `results.web.error.usr.no.acc.species.allowed.for.delete` | The layer cannot be deleted if acceptable species exist. | 183 |
| `results.web.error.usr.no.pref.species.allowed.for.delete` | The layer cannot be deleted if preferred species exist. | 182 |
| `results.web.error.usr.noRecord` | No records found. | 163 |
| `results.web.error.usr.regime.copy.error` | Your Over-ride Activation Date does not match the last date used to recalculate Planned Dates.<br>Please recalculate the Planned Dates again before copying the regime. | 171 |
| `results.web.error.usr.required.field` | **MISSING**, renders `System Error. Contact Support.results.web.error.usr.required.field,<params>` | n/a |
| `results.web.error.usr.result_set_changed` | The result set has changed since your last transaction. | 173 |
| `results.web.forestcover.error.alphanumeric.layer.required` | {0} is a required {1}-character alpha-numeric field. Polygon {2} Layer {3}. | 377 |
| `results.web.forestcover.error.alphanumeric.nma` | {0} is a {1}-character alpha-numeric field. Polygon {2} Non-Mapped Area {3} | 380 |
| `results.web.forestcover.error.alphanumeric.polygon` |  {0} is a {1}-character field. Polygon{2} | 382 |
| `results.web.forestcover.error.decimal.layer` | {0} is a {1} decimal field. Polygon {2} Layer  {3} | 384 |
| `results.web.forestcover.error.decimal.nma` | {0} is a {1} character number field. Polygon {2} Non-Mapped Area {3} | 386 |
| `results.web.forestcover.error.number.range` |  {0} is a numeric field in the range {1} Polygon {2} Layer {3} | 393 |
| `results.web.forestcover.error.numeric.layer` | {0} is a {1}-character numeric field. Polygon {2} Layer {3} | 388 |
| `results.web.forestcover.error.numeric.polygon` |  {0} is a {1}-character numeric field. Polygon{2} | 392 |
| `results.web.results505.Regen.required` | You must supply values for the Regen and Late fields when the Regen Obligations button is set. | 177 |
| `results.web.results505.noRegen.required` | You must supply a value for the No Regen late field when the No Regen Obligations button is set. | 176 |
| `results.web.tombstone.minimum.criteria` | Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria. | 179 |
| `results.web.usr.database.no.records.found` | {0} not found in RESULTS. | 234 |
| `results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeNotRequired` | If Disturbance Code does not equal L - Logged or S - Salvage then the silviculture system must be blank. | 319 |
| `results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeRequired` | If Disturbance Code equals L - Logged or S - Salvage then the silviculture system must be entered. | 318 |
| `results.web.usr.database.record.noSpExempt` | SP Exempt must be blank if the opening does not have a cut block. | 308 |
| `results.web.usr.database.record.openingInAmdStatus` | Corrections and Minor Amendments cannot be applied to openings that are currently being amended. | 342 |
| `results.web.usr.database.species.layer4MinHeightReq` | One or more of the species has no value for Min Height. Cannot copy to layer 4 Regen. | 276 |
| `results.web.warning.amalgamate.approve.status.only` | Only Openings with a status of APP can be selected for amalgamation. | 425 |
| `results.web.warning.disturb.notfound` | No disturbance result records found. | 414 |
| `results.web.warning.projectSearch.ignoreOtherCriteria` | Full Project Id has been provided. All other search criteria will be ignored. | 415 |
| `sil.common.validators` | **MISSING**, renders `System Error. Contact Support.sil.common.validators,<params>` | n/a |
| `sil.error.usr.can.not.update.to.blank` | {0} can not be updated to a blank value if a value already exists. | 64 |
| `sil.error.usr.date.compare.required` | {0} must be entered if {1} is entered. | 24 |
| `sil.error.usr.date.format` | {0} must be in the format {1}. | 27 |
| `sil.error.usr.date.format.general` | {0} must be a valid date in the format {1}. | 25 |
| `sil.error.usr.date.invalid.year` | {0} has an invalid year. | 33 |
| `sil.error.usr.field.alreadyExists` | {0} already exists. | 36 |
| `sil.error.usr.field.and` | If either {0} or {1} are entered they both must contain values. | 37 |
| `sil.error.usr.field.char.length` | {0} cannot exceed {1} characters. | 38 |
| `sil.error.usr.field.duplicateEntries` | {0} must have unique entries. | 42 |
| `sil.error.usr.field.entryNotFound` | {0} entry does not exist. | 43 |
| `sil.error.usr.field.greaterThan` | **MISSING**, renders `System Error. Contact Support.sil.error.usr.field.greaterThan,<params>` | n/a |
| `sil.error.usr.field.greaterthan` | {0} must be greater than {1}. | 44 |
| `sil.error.usr.field.greaterthanOrEqual` | {0} must be greater than or equal to {1}. | 45 |
| `sil.error.usr.field.greaterthanequal` | **MISSING**, renders `System Error. Contact Support.sil.error.usr.field.greaterthanequal,<params>` | n/a |
| `sil.error.usr.field.invalidChars` | {1} contains the following invalid character(s): {0} | 46 |
| `sil.error.usr.field.lessThan` | **MISSING**, renders `System Error. Contact Support.sil.error.usr.field.lessThan,<params>` | n/a |
| `sil.error.usr.field.lessthan` | {0} must be less than {1}. | 48 |
| `sil.error.usr.field.lessthanequal` | {0} must be less than or equal to {1}. | 49 |
| `sil.error.usr.field.notAlphaNumeric` | {0} must be alpha numeric [A-Z, 0-9] | 50 |
| `sil.error.usr.field.onlyif` | If {1} is entered, then {0} must contain values. | 51 |
| `sil.error.usr.field.or` | You must enter values for either the {0} or the {1} field. | 52 |
| `sil.error.usr.field.range` | {0} field must be in the range [{1},{2}]. | 54 |
| `sil.error.usr.field.xor` | Either {0} or {1} is required, but not both. | 53 |
| `sil.error.usr.float.negative` | Negative floats are not allowed for {0}. | 56 |
| `sil.error.usr.invalid.bcgs.format` | Invalid BCGS format. | 57 |
| `sil.error.usr.invalid.value` | Invalid {0}. | 58 |
| `sil.error.usr.isrequired` | {0} is required. | 59 |
| `sil.error.usr.lot_id.general` | {0} must be numeric if Seedlot and letter followed by four digits if Vegetative Lot. | 60 |
| `sil.error.usr.lot_id.veglot` | {0} must be a letter followed by four digits if Vegetative Lot. | 61 |
| `sil.error.usr.mandatory` | {0} must be entered when {1} is {2}. | 66 |
| `sil.error.usr.mandatory.anyValue` | {0} must be entered when {1} is. | 62 |
| `sil.error.usr.mandatory.blank` | If {0} is blank, {1} must be blank. | 63 |
| `sil.error.usr.mandatory.notBlank` | {0} must be blank when {1} is selected. | 65 |
| `sil.error.usr.numeric.float.type` | {0} must be numeric. | 68 |
| `sil.error.usr.numeric.int.type` | {0} must be an integer. | 69 |
| `sil.error.usr.numeric.negativeNotAllowed` | {0} may not be a negative number. | 70 |
| `sil.error.usr.numeric.type` | {0} must be numeric. | 71 |
| `sil.error.usr.opening.partial.entry` | The Opening must be entered in a left to right fashion. | 72 |
| `sil.error.usr.required` | {0} is mandatory. | 75 |
| `sil.error.usr.required.field` | **MISSING**, renders `System Error. Contact Support.sil.error.usr.required.field,<params>` | n/a |
| `sil.error.usr.required.field.multi` | {0} are required entries. | 73 |
| `sil.lookup.lotnumber` | **MISSING**, renders `System Error. Contact Support.sil.lookup.lotnumber,<params>` | n/a |
| `sil.usr.field.code.invalid` | **MISSING**, renders `System Error. Contact Support.sil.usr.field.code.invalid,<params>` | n/a |
| `sil.usr.field.entryNotFound` | **MISSING**, renders `System Error. Contact Support.sil.usr.field.entryNotFound,<params>` | n/a |
| `sil.web.error.blankWhenBlank` | If {0} is provided, {1} must be provided. | 76 |
| `sil.web.error.client_locn_expired` | Client Location is expired. | 125 |
| `sil.web.error.client_number_mandatory_when_location` | Client is mandatory for {0} when location is provided. | 77 |
| `sil.web.error.criteria` | **MISSING**, renders `System Error. Contact Support.sil.web.error.criteria,<params>` | n/a |
| `sil.web.error.criteria_plus` | In addition to {0}, at least {1} other criteria must be entered. | 78 |
| `sil.web.error.cutblock.search.required` | If the Timber Mark or File ID are not provided then District and at least two other search criteria are required. | 101 |
| `sil.web.error.either_or.provided_blank` | If either {0} or {1} is provided the other must be blank. | 79 |
| `sil.web.error.field.client.invalid2` | Client Number not found for {0}. | 80 |
| `sil.web.error.field.client.invalid3` | Nursery not found for {0}. | 81 |
| `sil.web.error.field.code.invalid` | {0} not found for {1}. | 82 |
| `sil.web.error.usr.allEntered` | **MISSING**, renders `System Error. Contact Support.sil.web.error.usr.allEntered,<params>` | n/a |
| `sil.web.error.usr.code-expired` | {0} is an expired code, please pick a non-expired code. | 89 |
| `sil.web.error.usr.date.format.compare` | **MISSING**, renders `System Error. Contact Support.sil.web.error.usr.date.format.compare,<params>` | n/a |
| `sil.web.error.usr.field.numberOfEntries` | At least {1} of {0} must be entered. | 90 |
| `sil.web.error.usr.noRecord` | No records found. | 94 |
| `sil.web.error.usr.opening.partial.notAllowed` | Partial entry of the opening fields is not allowed. | 97 |
| `sil.web.error.usr.searchempty` | **MISSING**, renders `System Error. Contact Support.sil.web.error.usr.searchempty,<params>` | n/a |
| `sil.web.exception.trace` | System Exception\n{0} {1}. | 102 |
| `sil.web.usr.database.record.modified.no.params` | Another user has modified this data, please reload data before making changes. | 111 |
| `sil.web.usr.database.recordSet.modified.no.params` | Data has modified, please reload data before making changes. | 112 |
| `sil.web.warning.mark.search` | Valid timber mark provided. All other search criteria ignored. | 117 |
| `sil.web.warning.search.criteria.ignored.opening` | Opening ID was entered, all other criteria have been ignored. | 119 |
| `sil.web.warning.search.criteria.ignored.standards_id` | Standards ID was entered, all other criteria have been ignored. | 120 |
| `spar.web.warning.usr.field.difference` | **MISSING**, renders `System Error. Contact Support.spar.web.warning.usr.field.difference,<params>` | n/a |

## Status transitions, authorization, edit locks and concurrency

**Citation conventions.** Java paths are relative to `source/ear/src/main/java/`. Paths that start with `webapp/` or `resources/` are relative to `source/ear/src/main/`. `database/dml/webade/...` is relative to the legacy repo root. Message keys resolve through `resources/ApplicationResources.properties`, and the exact text is quoted where it matters.

**What the Java layer does and does not decide.** Almost every status change is made inside PL/SQL. Java does three things:
1. Picks the `P_ACTION` value (and sometimes a target status code).
2. Decides which buttons are enabled, and enforces WebADE action permissions on every request.
3. Passes `P_REVISION_COUNT` and `P_UPDATE_USERID` and shows the error keys that come back in `P_ERROR_MESSAGE`.

When a rule below says "PL/SQL", the guard lives in the package body, which is not in this repo. The new implementation must reproduce that guard from the package SQL.

---

### 1. Request pipeline (applies to every screen)

| Step | Rule | Source |
|---|---|---|
| 1 | Session validity. If no HTTP session exists, the error key `sil.web.error.session-invalid` ("Session is no longer valid.") is added. | `ca/bc/gov/mof/sil/struts/SilRequestProcessor.java:359-363`, `:292-296` |
| 2 | WebADE user. If WebADE has no user, `sil.web.error.webade-user-missing` ("Webade user is missing.") is added. | `SilRequestProcessor.java:369-374` |
| 3 | DB session per user name. There is one `SessionManager` session per user **name**, held in a static Hashtable. If a new HTTP session arrives for a user whose old DB session still exists, the old one is removed and recreated. | `SilRequestProcessor.java:379-400`; `ca/bc/gov/mof/sil/webade/db/session/SessionManager.java:47-68` |
| 4 | **Action authorization (server side, on every request).** The action name is built as `UPPER(<struts path without "/">) + "/" + <userAction button label>` because `panconfig.xml` sets `<action-access-control level="button"/>`. The request is then checked with `user.canPerformAction(action)`. On failure the error `sil.web.error.usr.not-authorized` ("User {0} not authorized for {1}.") is added. The path alone is checked when `userAction` is blank. | `SilRequestProcessor.java:419-477`; `webapp/WEB-INF/panconfig.xml:17` |
| 5 | Blocking. If the session error handler holds a critical error (key contains `.trace` or `null`) or an authorization error (key contains `not-authorized` or `webade-user-missing`), the action is **not executed** and the request forwards to `/errors.jsp`. | `SilRequestProcessor.java:77-81`; `ca/bc/gov/mof/sil/common/web/frame/ErrorEvaluator.java:70-110` |
| 6 | Session bootstrap. `POPULATE_FORM` must be performable to initialise the CodesManager. `SilUser` (a `ResultsUser`) is then created and stored in the session under `SilUser.class.getName()`. | `SilRequestProcessor.java:300-345`; `ca/bc/gov/mof/sil/struts/MainServlet.java:189-199`; `ca/bc/gov/mof/results/web/frame/ResultsServlet.java:169-171` |
| 7 | Menu pick. The `isMenuPick` parameter clears the ResultsBucket, the navigation stack and all session-scoped forms (the workspace). | `ca/bc/gov/mof/results/web/frame/ResultsRequestProcessor.java:34-44`; `SilRequestProcessor.java:147-150, 243-247, 268-272` |

**WebADE role-to-action matrix.** The source is `database/dml/webade/RESULTS_action_lnk.sql`, a table of (ROLE_NAME, 'RESULTS', ACTION_NAME) rows. It must be ported verbatim. Abbreviations: SA=`RESULTS_SYSTEM_ADMIN`, AP=`RESULTS_APPROVAL`, PR=`RESULTS_PREVIEW`, DE=`RESULTS_DECLARATION`, UP=`RESULTS_UPDATE`, RP=`RESULTS_REPORTING`, VO=`RESULTS_VIEW_ONLY`, PU=`RESULTS_PROJECT_UPDATE`, PV=`RESULTS_PROJECT_VIEW`. The table lists only the state-changing actions; read and navigation actions (Go, Search, Back, paging and similar) are granted far more widely.

| Action (screen/button) | Roles |
|---|---|
| RESULTS108FRPAAPPACTION/Save, Submit, Add New, Delete, Save Activity, Delete Activity, Update Activity | SA, AP, DE, UP |
| RESULTS108FRPAAPPACTION/Approve | SA, AP |
| RESULTS108FRPAAPPACTION/Not Approve | SA, AP, PR |
| RESULTS108FRPAAPPACTION/Pre-Approve | PR |
| RESULTS131COMMENTLISTACTION/Add New; RESULTS132COMMENTEDITORACTION/Add New, Save, Delete | SA, AP, DE, UP |
| RESULTS201INBOXSRCHACTION/Submit, Accept, Delete | SA, AP, DE, UP |
| RESULTS201INBOXSRCHACTION/Approve, Approve Selected, RejectReason | SA, AP |
| RESULTS201INBOXSRCHACTION/Not Approve | SA, AP, PR |
| RESULTS201INBOXSRCHACTION/Pre-Approve | PR |
| RESULTS205STDSPROPOSALACTION/Save, Approve | SA, AP |
| RESULTS205STDSPROPOSALACTION/Not Approve | SA, AP, PR |
| RESULTS205STDSPROPOSALACTION/Pre-Approve | PR |
| RESULTS205STDSPROPOSALACTION/Copy, Add New | SA, AP, DE, UP |
| RESULTS210AMGAPPACTION/Approve | SA, AP |
| RESULTS210AMGAPPACTION/Not Approve | SA, AP, PR |
| RESULTS210AMGAPPACTION/Pre-Approve | PR |
| RESULTS301OPENINGINQUIRYACTION/Save, Add | SA, AP, DE, UP |
| RESULTS301OPENINGINQUIRYACTION/Delete, Retire | SA, AP |
| RESULTS302ADDOPENINGACTION/Save | SA, AP, DE, UP |
| RESULTS305MULTITENUREACTION/Save, Update, Delete | SA, AP, DE, UP |
| RESULTS310STOCKINGSTDSACTION/Approved Variation, Correction, Major Amendment, Minor Amendment, Site Plan Amendment, Submit Amendment | SA, AP, DE, UP |
| RESULTS310STOCKINGSTDSACTION/Amendment Request | SA, AP, DE, UP, VO |
| RESULTS311APPVARACTION/Save, Save_Su, Save Layer, Save Acceptable, Save Preferred, Save Comment, Copy Layers | SA, AP, DE, UP |
| RESULTS311APPVARACTION/Add, Add_Su, Delete, Delete_Su, Delete Layer | SA, AP, DE, UP, RP, VO |
| RESULTS312SSAMENDRQSTACTION/Save, Save_Su, Add_Su, Delete_Su, Save Layer, Delete Layer, Save Acceptable, Save Preferred, Copy Layers, Delete Amendment | SA, AP, DE, UP |
| RESULTS315ACTIVITIESACTION/Add Activity, Copy Regime, Delete | SA, AP, DE, UP |
| RESULTS316DISTURBRSLTSACTION/Save, Delete | SA, AP, DE, UP |
| RESULTS317MNTACTRSLTSACTION/Save, Update, Delete, Save Item, Delete Item | SA, AP, DE, UP |
| RESULTS321OPENFORESTCOVEDITACTION/Save, New, Save NMA, Delete Layer, Delete Polygon, Delete Species | SA, AP, DE, UP |
| RESULTS321OPENFORESTCOVEDITACTION/Delete NMA | SA, AP, DE, UP, RP, VO |
| RESULTS325MILESTONESACTION/Save, Update, Undeclare, Authorized; RESULTS326AUTHORIZATIONCONFIRMACTION/Authorized | SA, AP, DE |
| RESULTS325MILESTONESCOMMENTEDITORACTION/Save | SA, AP, DE, UP |
| RESULTS341ANNUALSILVACCOMPACTION/Save, Update, Delete | SA, AP, DE, UP |
| RESULTS345OPENAMALGACTION/Submit Amalgamation, Remove, Select as Primary, Add to Amalgamation List | SA, AP, DE, UP (4 roles; see the ambiguity on case) |
| RESULTS401ATTACHMENTSACTION/Save, Delete | SA, AP, DE, UP |
| RESULTS401ATTACHMENTSACTION/Update | SA, AP, DE, UP, RP, VO |
| RESULTS501STDSSRCHACTION/Add New | SA, AP, DE, UP |
| RESULTS505STDSPROPOSALACTION/Save | SA, AP, PR, DE, UP |
| RESULTS505STDSPROPOSALACTION/Submit, Delete, Copy, Add New, layer and species actions | SA, AP, DE, UP |
| RESULTS510ACTIVITYMAINTACTION/Save, Update | SA |
| RESULTS515DISTRICTOPTIONSACTION/Save | SA, AP |
| RESULTS520PROJECTSSEARCHACTION/Add New; RESULTS525MAINTAINPROJECTACTION/Add New | SA, PU, PV |
| RESULTS525MAINTAINPROJECTACTION/Save, Update, Delete, Remove, Add Activity | SA, PU |
| RESULTS530TREATMENTREGIMEACTION/Save | SA, AP, DE, UP |
| RESULTS530TREATMENTREGIMEACTION/Update, Delete | SA, AP, DE, UP, RP |
| RESULTS531TREATMENTREGIMEDETAILSACTION/Save, Update, Delete, Remove, Copy | SA, AP, DE, UP |
| SIL99USERORGDEFAULTACTION/Save | SA, AP, DE, UP |

---

### 2. User model: roles, IDIR vs BCeID, org and client scoping

#### 2.1 Roles

The role constants are defined at `ca/bc/gov/mof/results/web/frame/ResultsUser.java:38-46`:
- `RESULTS_VIEW_ONLY`
- `RESULTS_PROJECT_VIEW`
- `RESULTS_REPORTING`
- `RESULTS_PROJECT_UPDATE`
- `RESULTS_UPDATE`
- `RESULTS_DECLARATION`
- `RESULTS_APPROVAL`
- `RESULTS_SYSTEM_ADMIN`
- `RESULTS_PREVIEW`

The flags `isViewOnly`, `isUpdate`, `isApproval` and so on are set when the user holds the exact role (`ResultsUser.java:110-148`).

**Role hierarchy.** `hasAuthority(role)` uses the order SA > AP > **PR** > DE > UP > RP > VO (`ResultsUser.java:51-54, 182-215`). For example, `hasAuthority(RESULTS_UPDATE)` is true for SA, AP, PR, DE and UP. The project roles PU and PV are **not** in the hierarchy, so `hasAuthority` is false for a user who holds only a project role. `usersRoleName` is the highest role in the hierarchy (`:94-108`) and is sent as `P_USER_ROLE` to inbox search (`Results201InboxSrchForm.java:462`).

`hasApproveAuthority()` is the same as `hasAuthority(RESULTS_APPROVAL)` (`ResultsUser.java:223-226`).

**Construction validation.** The keys below are queued in `thrown_errors` but are **never read anywhere**; see the ambiguity list.

| Condition | Key | Text | Source |
|---|---|---|---|
| No roles | `ca.bc.gov.mof.sil.webade.user.noRoles` | "An Error has occurred. Please contact system support, there are no RESULTS roles associated with user: {0}" | `ResultsUser.java:89-92` |
| Not view-only and no org unit or client | `...noClientOrg` | "An Error has occurred. Please contact system support, there is no client or org unit associated with this user: {0}" | `:152-155` |
| More than one role, view-only, and no client or org | `ca.bc.gov.mof.results.multiple.nonminstry.roles` | "Non Mof Ministry users are restricted to "View Only" security access. Please contact system support." | `:165-168` |

#### 2.2 Ministry vs licensee

| Concept | Rule | Source |
|---|---|---|
| `isMinistryUser` | `orgUnits.length > 0 OR clientLocations.length == 0` | `ResultsUser.java:162` |
| `user_client` | The ForestClient of the WebADE **selected organization**, otherwise `""` | `ca/bc/gov/mof/sil/common/web/frame/SilUser.java:159-162`; `ca/bc/gov/mof/sil/webade/User.java:280-297` |
| Client locations | The selected organization if it is a ForestClient (location `""`). Otherwise every ForestClient organization, with its default location from `ClientLocationManager`; `"00"` is used on error. | `User.java:202-278` |
| Org units | Every WebADE organization of type `OrgUnit` | `User.java:299-321` |
| `user_org_unit` (RESULTS) | `getSelectedOrganization().getOrganizationCode()`. This overrides SilUser, which used `orgUnits[0]`. | `ResultsUser.java:75-77` |
| `user_org_level` | `SIL_GET_ORG_LEVEL(org_unit_no)`, cached. Values: `D` district, `R` region, `H` HQ, `T` BCTS Timber Sales Office. | `SilUser.java:257-286` |
| `client_type` | If there is no org unit: `SIL_GET_USER_TYPE(client, locn)`. Otherwise `"M"` plus `SIL_GET_USER_ORG_ROLLUP`. | `SilUser.java:401-449` |
| Region user | Org level `R` loads `regionUsersOrgUnits` through `SilGetUserOrgRollupBean` | `SilUser.java:147-150, 537-565` |
| IDIR vs BCeID | Taken from the **user-name prefix**: `getName().startsWith("IDIR")` or `startsWith("BCEID")`. The constants `BCEID`, `BCTSTST` and `IDIR` are defined. | `ca/bc/gov/mof/results/biz/standards/StandardsButtonManager.java:36-38, 301-310, 387, 395` |
| BCTS-as-client user | `isMinistryUser && user_client != ""` (the variable `asBctsClientUser`). RESULTS treats this user as a licensee. | `ca/bc/gov/mof/results/biz/BaseButtonManager.java:44`; class comment `ResultsUser.java:22-26` |
| BCTS TSO user | `isMinistryUser && org_level == "T"` | `BaseButtonManager.java:45` |
| VIEWALLCLIENTS | A WebADE action. If held, `canAccessClient` returns true for any client. | `User.java:352-384` |

**User context sent to PL/SQL with every opening GET/SAVE (the "tombstone").** `initTombstoneFromUser` sets the parameters below (`ca/bc/gov/mof/results/web/frame/ResultsAction.java:195-205`). This is how licensee read-scoping is enforced: the PL/SQL filters on these values. Java does **not** filter opening reads.
- `P_USER_IS_MINISTRY_IND` = `Y` or `N`
- `P_USERID` = WebADE user name
- `P_USER_ORG_UNIT_NO`
- `P_USER_CLIENT_LOCN_CODE`
- `P_USER_CLIENT_NUMBER`

The same parameters are declared on the MAINLINE procedures, for example `ca/bc/gov/mof/results/data/pkgdefinitions/Results301OpeningInquiry.java:55-59` and `Results325Milestones.java:55-59`. Other screens set them directly: 105 (`Results105ActivitySearchForm.java:468`), 110 (`Results110StdUnitSrchForm.java:239`) and 341 (`Results341AnnualSilvAccompAction.java:147-154`).

Search-form defaults:
- A non-ministry user has the client field locked to their own client (`protectClient=true`) on 201 (`Results201InboxSrchForm.java:453-462`) and on 301 (`Results301OpeningInquiryForm.java:911-925`).
- A ministry user defaults `P_ADMIN_DISTRICT_NO` to their org unit on 201.
- Inbox search sends `P_USER_TYPE` = `L` or `M` (`Results201InboxSrchForm.java:495-502`).
- District-level (`D`) users default the org unit on 105, 520, 525 and 530 (`Results105FieldManager.java:32-43`; `project/ProjectSearchFieldManager.java:44-55`; `project/MaintainProjectsFieldManager.java:102-113`; `treatmentregime/TreatmentRegimeListFieldManager.java:34-44`).

#### 2.3 Opening ownership check

`BaseButtonManager.getOpeningSecurity(user, openingId, openingClient, openingOrgUnit, licenceNo)` is at `ca/bc/gov/mof/results/biz/BaseButtonManager.java:41-127`. The rules are evaluated in order:

| # | Condition | Result | Line |
|---|---|---|---|
| 1 | The opening has no client, and the user is ministry but not BCTS-as-client | ENABLE | 50-56 |
| 2 | `user_client` equals the opening client (case-insensitive) | ENABLE | 62-64 |
| 3 | The user is ministry and not BCTS-as-client, the user org unit differs from the opening org unit, and the org level is not `H` | DISABLE. Exception: org level `R` and `SIL_GET_USER_ORG_ROLLUP(openingOrgUnit)` equals the user org unit, which leaves ENABLE. | 69-93 |
| 4 | BCTS TSO user (org level `T`) and openingId is not blank | ENABLE only if `RESULTS_GET_BCTS_ORG_UNIT_NO(opening_id)` equals the user org unit; otherwise DISABLE. This **overrides** rule 3. | 100-113 |
| 5 | The result is DISABLE and openingId is not blank: if the licence number is blank | ENABLE | 117-122 |
| 6 | ...otherwise `RESULTS_GET_OPEN_CATEGORY(opening_id)` is checked | ENABLE if the category is in {BLFS, BLML, CONT, EXCLU, FG, NDFS, NDVML, NREQ, SMPEX, SMPFS, SMPML, SPEX, P87} ("PTweb#36678", "BCEID allowable categories"); otherwise DISABLE | 123, 132-153 |
| 7 | Any other case, including a **non-ministry user whose client does not match** | ENABLE (falls through) | 69, 126 |

There are two wrappers.

**a) `BaseButtonManager.getSaveEnabled(rUser, actionName)`** (`:156-190`). DISABLE if `!canPerformAction(screenName + "/" + actionName)`; otherwise the result of getOpeningSecurity. It has **no** system-admin bypass. It is used by 310, 311, 312, 317, 325, the standards screens, the projects screens and the treatment-regime screens.

**b) `ResultsForm.getSaveEnabled(bean, rUser, licence, fullActionName)`** (`ca/bc/gov/mof/results/web/frame/ResultsForm.java:345-385`). It returns:
- DISABLE if the action is not permitted;
- ENABLE if the user is a system admin;
- otherwise getOpeningSecurity, but only when the bean is an `OpeningHeader`. Other beans stay ENABLE.

The result is cached in the form field `openingSecurity`. Forms 320, 321 and 321-Edit also cache it per `forest_file_id` through `prevForestFileId`/`userOwnsData`. Sources: `Results320ForestCovSummForm.java:312-322`, `Results321OpenForestCovForm.java:607-616`, `Results321OpenForestCovEditForm.java:752-757`.

Other jurisdiction helpers:
- `ResultsAbstractButtonManager.getHasDistJurisdiction(d)` returns true unless the org level is `D`; for `D` it requires `user_org_unit.equals(d)` (`ca/bc/gov/mof/results/biz/ResultsAbstractButtonManager.java:108-118`).
- The `ResultsAbstractButtonManager` getters `getEnableAddNew`, `getEnableDetails` and `getEnableSave` all equal `getIsAuthorized(<action>)`, which is the same as `BaseButtonManager.getSaveEnabled` (`:61-64, 159-191`).

#### 2.4 Viewable categories and app enabled

- **`RESULTS_IS_CATEGORY_VIEWABLE(category)`** returns `'Y'` or `'N'` (`ca/bc/gov/mof/results/data/manager/ResultsViewableOpeningsDataManager.java:43-75`). It is called only by 302 Add Opening (`Results302AddOpeningForm.java:166-176`). When the result is `false`, the extra pre-harvest validators are added through `initValidators(codesManager, isViewableCategory)`. It does **not** gate visibility in Java.
- **`SIL_IS_APP_ENABLED(P_APPLICATION_ACRONYM)`** is declared (`ca/bc/gov/mof/sil/common/data/pkgdefinitions/PkgSilCommonFunctions.java:52-57`; bean `ca/bc/gov/mof/sil/common/data/beans/SilIsAppEnabledBean.java`), but **no Java code calls it**. The legacy Java has no "app disabled" gate.

#### 2.5 District options (515)

- Save is granted to SA and AP only (action matrix).
- The org-unit drop-down is the `results.lookup.orgUnitFiltered` code list, filtered by the user's org units (`Results515DistrictOptionsForm.java:181`).
- The search org unit defaults to `user_org_unit` (`:155`).
- `hasMultipleOrgUnits()` is true for a system admin or for a user with more than one org unit (`:218-235`).
- `getSaveEnabled()` requires `orgUnitNo` to be non-blank (`:264-266`).
- The GET call is `RESULTS_DISTRICT_OPTIONS` with `P_ACTION=GET`. The error `sil.error.usr.required*` is silently mapped to a blank org (`ca/bc/gov/mof/results/biz/OracleDistrictOptionsManager.java:25-80`).
- The revision count is carried in the hidden field `districtOptions.revisionCount` (`webapp/results515DistrictOptions.jsp`).

---

### 3. State machines

#### 3.1 Opening status (`OPENING.OPENING_STATUS_CODE`)

The codes known to Java are defined as `Constants.CODES_OPENING_STATUS { AMD, APP, DFT, SUB, AMG, RMD, FG, RET }` (`ca/bc/gov/mof/sil/common/util/Constants.java:12-14`). `RMD` is legacy ("RMD will support legacy", `Results301OpeningInquiryForm.java:724`). `PND` does not appear in Java.

| From | To | Trigger (screen / `P_ACTION`) | Who | Java guards | Source |
|---|---|---|---|---|---|
| (new) | DFT or other (PL/SQL) | 302 Save, `P_ACTION=SAVE` on Results_302 | SA, AP, DE, UP | Save is disabled unless `canPerformAction("RESULTS302ADDOPENINGACTION/Save")` | `web/action/Results302AddOpeningAction.java:114`; `web/form/Results302AddOpeningForm.java:399-401` |
| DFT | (PL/SQL; presumably APP) | 201 Inbox "Accept" on an Opening-type row; `P_ACTION=ACCEPT` on `Results_201_Inbox_Srch` with `P_OPENING_STATUS_CODE` = row status and `P_OP_REVISION_COUNT`. A confirm popup (`webapp/confirmAccept.htm`) reads "I am authorized to commit the license holder to these standards…". | WebADE Accept (SA, AP, DE, UP), **and** (sysadmin **or** `user_org_unit == record admin district`) | Accept is visible only for type `Opening` with status `DFT` | `web/action/Results201InboxSrchAction.java:257-286, 394-410`; `biz/Results201ButtonManager.java:36-51`; `biz/Results201FieldManager.java:61-68` |
| DFT | (deleted) | 201 Delete, `P_ACTION=REMOVE` with `P_OP_REVISION_COUNT`, `P_CBOA_REVISION_COUNT` and `P_SSU_REVISION_COUNT` | SA, AP, DE, UP | Delete is visible only for type `Opening` with status `DFT` | `Results201InboxSrchAction.java:288-307, 1044-1085`; `Results201FieldManager.java:88-96` |
| any but RET/AMG | (deleted) | 301 Delete, `P_ACTION=REMOVE` on `Results_301_Opening_Inquiry` | SA, or AP whose `user_org_unit == opening org_unit_no` | See the 301 table (4.1) | `Results301OpeningInquiryAction.java:230-238, 380`; `Results301OpeningInquiryForm.java:683-714` |
| any but RMD/RET/SUB/AMG | RET | 301 Retire. `P_ACTION=CHANGE_STATUS` with `P_OPENING_STATUS_CODE='RET'`, then an email. | SA, or AP in the same district | `getRetireDisabled`; `performKeyChangedTest` | `Results301OpeningInquiryAction.java:245-252, 420-445`; `Results301OpeningInquiryForm.java:716-748` |
| APP ↔ FG | user-selected | 301 Save with the edited `saveBean.p_opening_status_code` drop-down | `hasAuthority(APPROVAL)` (SA, AP) | The drop-down is enabled only if the net area (`p_nar_area`) is 0 or blank **and** the status is APP or FG | `Results301OpeningInquiryForm.java:1026-1053`; `webapp/results301OpeningInquiry.jsp:78-80` |
| APP | AMD | 310 "Amendment Request" / "Major Amendment". `P_ACTION=AMENDMENT` on `RESULTS_310_STOCKING_STDS`. This creates the amendment copy rows. The action is skipped (a plain GET is done instead) when the status is already AMD or SUB. | SA, AP, DE, UP | `isMajorAmendmentButtonEnabled` (4.3) | `Results310StockingStdsAction.java:167-188, 440-470` |
| AMD | SUB | 310 "Submit Amendment" (confirm popup `confirm310SubmitAmendment.htm`) or 201 "Submit" on an Amendment row. `P_ACTION=SUBMIT` on `Results_201_Inbox_Srch` with `P_OPENING_STATUS_CODE` and `P_OP_REVISION_COUNT`. A submission email is sent with status `"SUB"`. | SA, AP, DE, UP | 310: status == AMD, not AMG, plus opening security. 201: Submit is visible for Amendment + AMD. | `Results310StockingStdsAction.java:281-284, 487-525, 555-561`; `biz/Results310ButtonManager.java:190-206`; `Results201FieldManager.java:46-59`; `Results201InboxSrchAction.java:1616-1640` |
| SUB | APP | 201 Approve (Amendment): `P_ACTION=ACCEPT` with `P_OPENING_STATUS_CODE`, `P_OP_REVISION_COUNT` and `P_UPDATE_USERID`. `P_AUDIT_EVENT_ID` is returned. The "approved" email is sent with status `APP`. Batch approve ("Approve Selected") uses the same code. | SA, AP | Approve is visible only for status SUB or AMG and requires WebADE Approve (4.6) | `Results201InboxSrchAction.java:518-570, 1142-1170, 1557-1560` |
| SUB | AMD | 201 Reject / "Not Approve" (Amendment): `P_ACTION=REJECT` with `P_REJECT_NOTE`. The "rejected" email is sent with status `AMD`. | SA, AP, PR | Not Approve is visible for SUB or AMG | `Results201InboxSrchAction.java:818-868, 1561-1564` |
| AMD (proposal) | APP (proposal deleted) | 312 "Delete Amendment" | SA, AP, DE, UP | Status == AMD (`Results312ButtonManager.java:40-43`); the PL/SQL error is `results.web.usr.database.record.deleteAfterSubmitted` | `Results312SsAmendRqstAction.java:257` |
| APP | APP (in-place MIN/VAR/COR/SPA audit) | 310 Correction, Minor Amendment, Approved Variation or Site Plan Amendment. The Java action re-reads the status with `RESULTS_GET_OPEN_STATUS(opening_id)`. If the status is not `APP`, the error `results.web.usr.database.record.openingInAmdStatus` is raised: "Corrections and Minor Amendments cannot be applied to openings that are currently being amended." Otherwise the user moves to 311 with audit code VAR, COR, MIN or SPA. | SA, AP, DE, UP | 4.3 | `Results310StockingStdsAction.java:190-204, 420-437` |
| APP | AMG | 345 "Submit Amalgamation": `P_ACTION=SAVE` on `RESULTS_345_OPEN_AMALG` with `P_OPENING_IDS_LIST` (primary first), then an email. Message: "Amalgamation submission succeeded. Request now under review by the district manager." | SA, AP, DE, UP | Primary and list selection are enabled only when status == APP. Submit is enabled when a primary is chosen and at least one opening is listed. The info message is `results.web.warning.amalgamate.approve.status.only`. | `Results345OpenAmalgAction.java:183-193, 232-250, 311-314`; `Results345OpenAmalgForm.java:442-455, 468-496` |
| AMG | (old openings removed; new opening created) | 210 or 201 Approve (Amalgamate): `P_ACTION=APPROVE` on `results_210_amalg_app`. `P_NEW_OPENING_ID` is returned and a JMS `SpatialAgentMessenger.amalgamateOpening` is sent **before** the commit. Email: "Approved"/"Deleted". | SA, AP | 210: `hasAuthority(SA) or canPerformAction("RESULTS210AMGAPPACTION/Approve")` | `Results210AmgAppAction.java:180-215`; `Results210AmgAppForm.java:173-177`; `Results201InboxSrchAction.java:573-669` |
| AMG | APP | 210 or 201 Not Approve (Amalgamate): `P_ACTION=REJECT` with `P_REJECT_NOTE`. Message: " Amalgamation Rejection succeeded. An email has been sent to notify the submission user. All openings have been updated to APP." | SA, AP, PR | 210: SA or `canPerformAction(".../Not Approve")` | `Results210AmgAppAction.java:280-315`; `Results210AmgAppForm.java:179-183`; `Results201InboxSrchAction.java:870-930` |

**Status-based locks shared by every opening sub-screen.** RET and AMG are read-only almost everywhere (section 4). SUB blocks SU and layer editing on 311 and 312 (`StockingStandardButtonManager.java:85-88, 120-123, 142-145, 171-172, 195-198, 226-227`; `Results312SsAmendRqstForm.java:1255-1265`).

Forest cover delete and create are blocked in AMG, AMD, DFT, SUB and RET (`Results320ForestCovSummForm.java:329-358`). The code comment reads "CEST: RESULTS-128 Delete FC is not allowed for opening with status AMG, AMD, SUB or DFT".

#### 3.2 Standards regime (505 / 205 / 201 Standards rows)

**Table:** `STANDARDS_REGIME.STANDARDS_REGIME_STATUS_CODE`, values DFT, SUB and APP.

**Procedures:** `RESULTS_505_STDS_PROPOSAL.{GET, SAVE, COPY, SUBMIT, REMOVE, APPROVE, REJECT, *_ATTACHMENT, *_BGC_ITEM}` (`data/manager/StandardsDataManager.java:172-920`).

**Commit handling:** each call commits or rolls back itself through `endStatement(conn, errors)`. This differs from the BasicStore screens, where the action commits.

| From | To | Trigger | Who / guard | Source |
|---|---|---|---|---|
| (new) | DFT | 505 Save: `SAVE(... revision_count)`, with `UpdateUserId` = the user | `StandardsButtonManager.getEnableSave` (4.7) | `biz/standards/StandardsManager.java:60-64`; `Results505StdsProposalAction.java:181-187, 449-470` |
| DFT | (deleted) | 505 Delete: `REMOVE(id, user, rev)` | WebADE Delete, `getEnableSave`, and status DFT | `StandardsButtonManager.java:157-166`; `StandardsManager.java:120-125` |
| DFT | SUB | 505 Submit or 201 Submit on a Standards row: `SUBMIT(id, user, rev)` | WebADE Submit, status DFT, `getEnableSaveNonFsp`, and a layer selected (`p_standards_regime_layer_id` not blank) | `StandardsButtonManager.java:168-176`; `StandardsDataManager.java:405-440`; `Results201InboxSrchAction.java:451-476` |
| SUB | APP | 205, 505 or 201 Approve: `APPROVE(id, effective, expiry, submittedBy, audit_event_id INOUT, user, rev)` | WebADE Approve and status SUB, and (SA, or AP with `getEnableSave`). 201 re-reads the record and only approves if it is still SUB, because the same regime can appear several times (one row per client). | `StandardsButtonManager.java:230-250`; `StandardsDataManager.java:847-890`; `Results201InboxSrchAction.java:671-720` |
| SUB | DFT (presumed; PL/SQL) | Reject / Not Approve: `REJECT(..., reject_note, ...)` | WebADE Not Approve and status SUB, and (SA; or AP or PR with `get205SaveEnabled`) | `StandardsButtonManager.java:255-279`; `StandardsDataManager.java:901-950`; `Results201InboxSrchAction.java:932-977` |
| APP | APP (edit) | 205 "Edit" on an APP regime | `get205EditEnabled` = SA or AP. `getEditEnabled()` on the form returns **false** when the regime is FSP-linked and the user is SA or AP. The expiry date is editable only when it is FSP-linked, the status is APP, and the user is AP or SA. The effective date is locked when FSP-linked (`RESULTS_STANDARDS_LINKED_FSP`). | `StandardsButtonManager.java:289-292`; `Results505StdsProposalForm.java:97-100, 1252-1279` |
| any | Pre-approved | Pre-Approve (PR role): `RESULTS_INBOX_PREVIEW_PKG`, `P_ACTION=SAVE`, with `p_standards_regime_id` and `p_previewer_comment` | Preview is visible when not approve-enabled, the user is PR, `ripId` is blank, and `get205SaveEnabled` is true. The PL/SQL error is `results.web.usr.database.record.already_preapproved`: "The selected record had already been pre-approved." | `StandardsButtonManager.java:346-352`; `Results505StdsProposalAction.java:1133-1160` |

Saving an APP regime that is in use prompts with `webapp/confirm505SaveApprovedRecord.jsp`: "The Standards Regime you are attempting to modify is in use by existing Stocking Standards. If you modify the Regime, the changes will not be carried through to the Stocking Standards that use this Regime."

#### 3.3 FRPA silviculture relief application (108)

**Column:** `P_SILV_RELIEF_APPL_STATUS_CODE`. **Package:** `Results_108_FRPA_App.MAINLINE`.

| From | To | Java sets | Who / guard | Source |
|---|---|---|---|---|
| (new) / DFT | DFT | status=`DFT`, `P_ACTION=SAVE` | Save enabled when the status is blank or DFT, the user is SA, AP or DE, **and** `getSaveEnabled(...,"RESULTS325MILESTONESACTION/Save")`. Note the 325 action is checked, not the 108 one. | `Results108FRPAAppAction.java:196-201, 471-473`; `Results108FRPAAppForm.java:1012-1031` |
| DFT | SUB | status=`SUB`, `P_SUBMITTED_BY_USERID`=user, `P_SUBMITTED_DATE`=system date, `P_ACTION=SAVE`, then a submission email | Submit enabled when the application id exists and Save is enabled. Validator: if the opening is AMD or SUB, an amendment number is required. The error `result.web.error.amendment.required` reads "The opening status is AMD - Amendment. An Amendment Number must be included in the application in order to Submit". | `Results108FRPAAppAction.java:211-216, 598-630`; `Results108FRPAAppForm.java:184-197, 1002-1010` |
| SUB | APP | status=`APP`, `P_APPROVED_BY_USERID`, `P_APPROVED_DATE`, `P_ACTION=APPROVE` | `canPerformAction("RESULTS108FRPAAPPACTION/Approve")` (SA, AP). The 201 path does the same after a GET (`Results201InboxSrchAction.java:723-787`). | `Results108FRPAAppAction.java:221-226, 636-670`; `Results108FRPAAppForm.java:1071-1074` |
| SUB | DFT | status=`DFT`, `P_ACTION=REJECT`. 201 also sends `P_REJECT_COMMENT`; the 108 screen does not. | `canPerformAction(".../Not Approve")` (SA, AP, PR) | `Results108FRPAAppAction.java:217-218, 704-735`; `Results201InboxSrchAction.java:979-1040` |
| DFT | (deleted) | `P_ACTION=DELETE` | SA, AP, DE, UP | `Results108FRPAAppAction.java:235-240, 860` |
| — | activities | `SAVE ITEM` / `DELETE ITEM` | Save Activity requires an application id, status DFT, the user SA, AP or DE, and the 325 Save permission | `Results108FRPAAppForm.java:970-994`; `Results108FRPAAppAction.java:749, 827` |

#### 3.4 Milestone declarations (325)

**Package:** `RESULTS_325_MILESTONES.MAINLINE`. The milestone types include FG and NR (no-regen); RG and PH are also referenced (`Results301OpeningInquiryForm.java:1076-1130`).

| Transition | Java | Who / guard | Source |
|---|---|---|---|
| undeclared → declared, or edit a declared date or offsets | `P_ACTION=SAVE_ITEM`. `P_DECLARED_USERID` is set to the current user **only if** `p_declared_date` differs from `originalDeclaredDate`; otherwise the existing `declared_userid` is kept. Changed milestone comments are saved in the same transaction. | The row Update button uses `getUpdateIsEnabled(existInd, type)` (table below). Save on the screen: `getSaveDisabled` is true for RET or AMG, for no Save permission, or when the `saveBean` revision count is blank (no row selected). | `Results325MilestonesAction.java:162-169, 337-410`; `Results325MilestonesForm.java:547-556` |
| FG/regen declaration authorization | Before Update the JSP compares the hidden `authorizationToken.{openingId, licenceNumber, userId}` with the current opening. If they differ, it shows `results326AuthorizationConfirm.jsp`: "I am authorized by the holder of the silviculture obligations to make this submission and I confirm that I have the appropriate professional designation to make this submission." Confirming posts `Authorized`, which stores the token in the session key `ca.bc.gov.mof.results.web.form.results325MilestoneForm.authorizationToken`, so the prompt is not repeated for the same opening, licence and user in this session. | SA, AP, DE (`.../Authorized`) | `webapp/results325Milestones.jsp:42-72, 204-206`; `Results325MilestonesAction.java:178-182`; `Results325MilestonesForm.java:583-602, 624-684` |
| declared → undeclared | `P_ACTION=undeclare` (lower case) with `P_UNDECLARE_NOTE` from the popup. The note is required and capped at 1980 characters (`webapp/getUndeclareReason.jsp`). | `getUndeclareIsEnabled` (table below) | `Results325MilestonesAction.java:174-177, 300-330` |
| validator | If the user is DE, `declaredUserId` is not blank, the declared user is not the current user, **and** both the opening client and the user client are set and differ, the error `results.web.error.user.declared_date.declared` is raised: "Declared Date can only be updated by the declared user, or user's default client matches the opening's client." | — | `Results325MilestonesForm.java:175-199` |

**325 button rules** (`biz/Results325ButtonManager.java`):

| Button | Disabled when (any) | Otherwise |
|---|---|---|
| Update (row) `:63-99` | Opening status RET or AMG; `exist_ind=='N'` (no forest cover with SUs) and type FG or NR; status not APP and not FG; user not SA, AP or DE | `getSaveEnabled(user,"Save")` → `RESULTS325MILESTONESACTION/Save` plus opening security |
| Undeclare `:117-165` plus form `:407-414` | RET or AMG; status not APP and not FG; row not declared (`declaredUserId` blank); user is DE **and** not the declared user **and** both clients are set and differ; user not SA, AP or DE | `getSaveEnabled(user,"Save")` |
| Declared-date calendar | Status RET (`Results325MilestonesForm.java:541-545`) | enabled |

PL/SQL errors related to declarations:
- `results.web.usr.database.record.MilestoneNR` / `MilestoneRG`: "Obligations cannot be modified because milestones have been declared."
- `results.error.usr.milestones.declared`
- `results.web.usr.database.record.cannot.amendSU.milestone.FG`: "Cannot amend SUs that have FG declared."
- `...cannot.deleteSU.milestone.FG`

#### 3.5 Amalgamation (345 submit, 210 approve/reject)

These rows are covered in 3.1. 210-specific rules:
- `getIsPreviewVisible`: not approve-enabled, the user is PR, `rip_id` is blank, and `user_org_unit == opening org_unit_no` (`Results210AmgAppForm.java:188-193`).
- Pre-Approve: `RESULTS_INBOX_PREVIEW_PKG`, `P_ACTION=SAVE` (`Results210AmgAppAction.java:238`).
- An email is recorded with `P_ACTION=EMAIL` on `results_210_amalg_app` (`Results210AmgAppAction.java:401`).

#### 3.6 Silviculture project status (525)

The codes are `PLN`, `ACT`, `COM` and `CAN` (`data/beans/ProjectBean.java:19-22`). A new project defaults to PLN (`Results525MaintainProjectForm.java:443`). The status is chosen by the user; Java validation is in `biz/project/MaintainProjectsValidationManager.java:193-242`:

| Condition | Forbidden status | Message |
|---|---|---|
| 0 activities | ACT, COM | "There are no Activities associated with this project so project status cannot be Active or Complete." |
| All activities have a completion date | PLN, ACT | "All associated Activities have a Completion Date so project status cannot be Planned or Active." |
| Any activity has a completion date | PLN | "One or more associated Activities has a Completion Date so project status cannot be Planned." |
| Any activity lacks a completion date | COM, CAN | "One or more Activity does NOT have a completion date so project status cannot be Complete or Cancelled." |

Further rules:
- Delete is disabled when the project status is ACT or COM, when the project has activities, or when the project is not yet saved (`MaintainProjectsButtonManager.java:120-153`). The PL/SQL error is `results.web.usr.database.record.ProjDelStatus`.
- Add Activity is disabled when the status is CAN or the project is unsaved (`:168-193`). The PL/SQL error is `results.web.usr.database.record.ActvtyProjStatus`.

#### 3.7 Inbox / submission records (201)

The row types are `Opening`, `Amendment`, `Amalgamate`, `Standards` and `Relief`. The row statuses come from the source record. Details routing (`Results201InboxSrchAction.java:167-245`):

| Row | Goes to |
|---|---|
| Amendment | 310 |
| Amalgamate | 210 |
| Relief | 108 |
| Opening with status SUB or DFT | 301 |
| Standards with status SUB | 205 (review) |
| Standards with status DFT | 505 (edit) |

**Validator.** The status search criterion cannot be APP: `results.web.error.usr.entry.not.allowed` "Openings of status APP are not viewable on this screen please select another status." (`Results201InboxSrchForm.java:101-112`).

**201 visibility and enablement** (`biz/Results201FieldManager.java`, `web/form/Results201InboxSrchForm.java:513-575`):

| Button | Visible when | Enabled when |
|---|---|---|
| Submit | (Amendment + AMD) or (Standards + DFT) `:46-59` | `getSaveEnabled(user,"Submit")` (WebADE; opening security with blank opening ⇒ effectively the role) |
| Accept | Opening + DFT `:61-68` | SA, or `user_org_unit == row admin district` (`Results201ButtonManager.java:36-51`) |
| Approve | status SUB or AMG **and** enabled `:71-86` | WebADE Approve (SA, AP) |
| Not Approve | status SUB or AMG `:143-151` | WebADE Not Approve (SA, AP, PR) |
| Pre-Approve | user PR, approve not enabled, row org unit ∈ user's org units, `rip_id` blank, status SUB or AMG `:98-140` | WebADE Pre-Approve (PR) |
| Approve-checkbox / Approve Selected | `p_preapproved_ind=='Y'` (`getBulkApproveIsVisible`) and status SUB or AMG `:23-44` | WebADE Approve Selected (SA, AP) |
| Delete | Opening + DFT `:88-96` | WebADE Delete |
| History | always | Opens event tracking 610 with type `S` (Standards) or `O` (Opening) (`Results201InboxSrchAction.java:309-334`) |

---

### 4. Per-screen enable/disable rules (edit locks)

"Sec(X)" below means `ResultsForm.getSaveEnabled(..., "X")`: the WebADE action check, then the SA bypass, then opening security from 2.3. "BSec(X)" means `BaseButtonManager.getSaveEnabled`: the WebADE action check and opening security, with no SA bypass.

#### 4.1 301 Opening Inquiry (`web/form/Results301OpeningInquiryForm.java`)

| Control | Rule | Line |
|---|---|---|
| (empty) | `beanIsEmpty` = the `saveBean` revision count is blank | 678-681 |
| Save disabled | empty, **or** status RET or AMG, **or** not Sec(`RESULTS301OPENINGINQUIRYACTION/Save`) | 750-758 |
| Add disabled | not Sec(`.../Add`) | 760-764 |
| Delete enabled | not empty, status not RET or AMG, user SA or AP, and if AP then `user_org_unit == opening org_unit_no` | 683-714 |
| Retire disabled | empty, **or** status RMD, RET, SUB or AMG, **or** user not SA or AP, **or** user AP with a different org unit | 716-748 |
| Opening status drop-down enabled | net area 0 or blank, `hasAuthority(APPROVAL)`, status APP or FG | 1026-1053 |
| SP exempt indicator editable | `hasAuthority(SYSTEM_ADMIN)` only | 1055-1065 |

#### 4.2 Opening sub-screens

| Screen | Control | Enabled when | Source |
|---|---|---|---|
| 305 Multi-tenure | Save | status not RET or AMG, and Sec(`RESULTS305MULTITENUREACTION/Save`) | `Results305MultiTenureForm.java:393-401` |
| 315 Activities | Add Activity, Add Disturbance, Copy Regime, Delete | status not RET or AMG, opening loaded, and Sec(each action) | `Results315ActivitiesForm.java:238-288` |
| 315 | Delete column shown | status not RET | `:274-278` |
| 315 | Details | status not AMG and opening loaded | `:290-295` |
| 316 Disturbance | Save | opening loaded and Sec(`.../Save`) | `Results316DisturbRsltsForm.java:644-648` |
| 316 | Delete | revision count not blank and Sec(`.../Delete`) | `:651-655` |
| 316 | "Disturbance complete" disabled | ATU completion date blank and the indicator is `N` | `:657-661` |
| 317 Activity | Save | `getUserPermission`, then `getEnableSave` (BSec "Save", screen `RESULTS317MNTACTRSLTSACTION`) | `biz/Results317ButtonManager.java:75-90` |
| 317 | Delete | activity unit id exists, BSec("Delete"), `getUserPermission`, and **not** (planting-stock rows exist and the revision count is set) | `:48-72` |
| 317 | Remove | BSec("Delete") and `getUserPermission` | `:31-46` |
| 317 | `getUserPermission` | false only if not SA **and** not district jurisdiction over the tombstone `new_org_unit_no` **and** the user client is blank | `:92-99` |
| 317 | Project id field | PU or SA | `biz/Results317FieldManager.java:22-29` |
| 317 | Planned fields | disabled when `resultsInd=='Y'` and the activity unit exists | `:31-39` |
| 317 | Base codes | disabled once a silviculture base code is set | `:41-48` |
| 320 FC summary | New FC | opening loaded, status not AMG, AMD, DFT, SUB or RET, Sec(`RESULTS321OPENFORESTCOVEDITACTION/Save`), and (category not `FT*` or a disturbance exists) | `Results320ForestCovSummForm.java:329-343, 352-358` |
| 320 | Delete FC | there are rows, the user is **SA**, and the status is valid as for New | `:345-350` |
| 321 FC | Save FC | opening loaded, status not AMG or RET, `opening_land_status_date` blank (current FC only), and Sec(.../Save) | `Results321OpenForestCovForm.java:584-617` |
| 321-Edit | Save | forest file id set and Sec(.../Save) | `Results321OpenForestCovEditForm.java:733-758` |
| 321-Edit | Standard-unit id | editable only while blank | `:1033-1036` |
| 329 FC history | Update | Sec(`RESULTS321OPENFORESTCOVEDITACTION/Save`) | `Results329ForestCoverHistForm.java:298-301` |
| 341 Annual accomplishments | Save, Update, Delete | Custom rule (`Results341AnnualSilvAccompForm.java:420-473`): disabled if the WebADE action is denied; SA is always enabled; a ministry user with no client in a different org unit, not at org level `H`, is disabled; a non-ministry user whose client ≠ the row client is disabled; a ministry user **with** a client (BCTS) is disabled when `sb_fund_ind=='N'` | |
| 401 Attachments | Description | status not RET | `Results401AttachmentsForm.java:366-369` |
| 401 | Browse | status not RET or AMG | `:371-376` |
| 401 | Save | status not RET or AMG, opening loaded, Sec(.../Save) | `:378-385` |
| 401 | Delete | status not RET, loaded, Sec(.../Delete) | `:392-397` |
| 401 | View | loaded, Sec(.../View) | `:387-390` |
| 131/132 Comments | Add or Save | comment type ≠ `STOCKING`, **status description** ≠ the RET or AMG description, and Sec(Add New or Save) | `Results131CommentListForm.java:186-196`; `Results132CommentEditorForm.java:170-181` |
| 325 comment editor | Save | Sec(`RESULTS325MILESTONESCOMMENTEDITORACTION/Save`) | `Results325MilestonesCommentEditorForm.java:130-133` |

#### 4.3 310 Stocking standards (buttons route to 311 or 312)

Every 310 button is first disabled when the status is RET or AMG (`Results310StockingStdsForm.java:339-425`, and again inside `biz/Results310ButtonManager.java`). The table gives the further conditions; the call is `getSaveEnabled(rUser, <label>)`, which is BSec.

| Button (audit code) | Extra conditions | Source |
|---|---|---|
| Site Plan Amendment (SPA) | regime id present, status APP, and (SU id present or `spatial_required_ind != 'Y'`); BSec("Minor Amendment") | `Results310ButtonManager.java:58-80`; `Results310StockingStdsForm.java:339-346` |
| Approved Variation (VAR) | SU id present, regime id present, status APP, **and** `milestoneDatesAcceptable()` (no FG milestone of this SU whose `due_late_date` (yyyy-MM) is before today); BSec("Approved Variation") | `Results310ButtonManager.java:84-106`; form `:357-365, 380-405` |
| Correction (COR) | no regime id, status APP, and (SU id present or not spatial-required); BSec("Correction") | `Results310ButtonManager.java:111-134` |
| Minor Amendment (MIN) | SU id present, no regime id, status APP; BSec("Minor Amendment") | `:138-161`; form `:348-355` |
| Major Amendment / Amendment Request | status SUB, AMD or APP, no regime id, (SU present or not spatial-required), and `milestoneDatesAcceptable()`; BSec("Major Amendment") | `:166-187`; form `:367-377` |
| Submit Amendment | status AMD (not AMG); BSec("Submit Amendment") | `:190-206` |
| Site-plan vs silviculture button groups shown | Site-plan group when the regime id is present; silviculture group when it is absent | form `:318-337` |
| Submit button / "Amendment proposed" link shown | status AMD or SUB | form `:284-316` |

The 310 confirm popups are `confirm310AmendmentNoApproval.htm` (VAR, SPA, COR, MIN), `confirm310AmendmentWithApproval.htm` (Major) and `confirm310SubmitAmendment.htm`. The JSP sends the audit code in the hidden field `auditActionValue` (`webapp/results310StockingStds.jsp:288, 295-333, 351-389`).

#### 4.4 311 Approved variation / minor amendment, and 312 amendment request

The audit code is `AMD` for 312 (`Results312SsAmendRqstForm.java:615-622`). For 311 it is `ResultsBucket.p_311_audit_mode_value` ∈ {VAR, COR, MIN, SPA} (`Results311AppVarForm.java:776-782, 1361-1370`).

**Buttons** (`biz/StockingStandardButtonManager.java`, `biz/Results311ButtonManager.java`, `biz/Results312ButtonManager.java`). The final check in every row is BSec(label):

| Button | Enabled when (all) | Source |
|---|---|---|
| Add SU (`Add_Su`) | `hasAuthority(UPDATE)`; `spatial_required_ind != 'Y'`; audit ∈ {COR, AMD, SPA}; status ≠ SUB; BSec | `:159-178` |
| Delete SU (`Delete_Su`) | as Add, plus an SU id is present | `:208-233` |
| Save SU (`Save_Su`) | `hasAuthority(UPDATE)`; list size ≥ 1; status ≠ SUB; BSec | `:183-201` |
| Child panels (ecology, species and similar) | `hasAuthority(UPDATE)`; audit ≠ MIN; status ≠ SUB; SU id present; BSec | `:108-131` |
| Layer child buttons | as above, plus a layer id exists | `:71-101` |
| Save Comment (311) | SU id present and BSec | `:55-59` |
| Copy Layer | the layer has any stocking value; for 312 the status must also be AMD | `Results311ButtonManager.java:20-35`; `Results312ButtonManager.java:23-38` |
| Delete Amendment (312) | status AMD and BSec("Delete Amendment") | `Results312ButtonManager.java:40-43` |
| Species drop-lists | editable only while the species code is blank, and child buttons are enabled | `StockingStandardsAmndFieldManager.java:120-128`; `Results311AppVarForm.java:1336-1346` |
| 312 server-side `allowSave` | false when the opening status is SUB | `Results312SsAmendRqstForm.java:1255-1265` |

**Field locks after declarations** (`biz/StockingStandardsAmndFieldManager.java`, plus 311 overrides in `biz/Results311FieldManager.java`):

| Field | Disabled when | Line |
|---|---|---|
| Offset radio buttons | regen, no-regen **or** FG declared date present | 45-55 |
| Regen offset | regen or no-regen declared | 58-67 |
| No-regen offset | FG or regen declared | 69-77 |
| Regen early/late offset | no-regen or FG declared | 81-90 |
| No-regen early/late offset | regen, no-regen or FG declared | 94-104 |
| Standards regime id | FG declared | 108-116 |
| 311: all of the above | audit == MIN and no new regime id (`getEnableChildPanels`) | `Results311FieldManager.java:38-70` |
| 311: standards regime id | additionally only for audit SPA or MIN | `Results311FieldManager.java:75-83` |
| Copy-layer checkbox | a layer is selected, it is not `I`, and the index matches | 131-144 |

#### 4.5 Standards (505 / 205)

`StandardsButtonManager` is at `biz/standards/StandardsButtonManager.java`. Its screen name is `RESULTS505STDSPROPOSALACTION` or `RESULTS205STDSPROPOSALACTION`.

| Control | Rule | Line |
|---|---|---|
| Save | not BSec("Save") → false; org level `T` (TSO) → true; SA → true; **FSP-linked (`fspIdList` non-empty) → false**; new record → true; otherwise `matchesOrgUnit()` (user org ∈ regime org list) or `matchesClient()` (user client ∈ regime client list) | 73-119, 411-444 |
| Submit | BSec("Submit"), status DFT, the same rule as Save without the FSP and TSO checks (`getEnableSaveNonFsp`), and a layer selected | 122-176 |
| Delete | BSec("Delete"), Save, status DFT | 157-166 |
| Copy | BSec("Copy"), a layer selected, and not (non-SA and FSP-linked) | 178-191 |
| Layer species / Delete Layer / Copy Layer | Save and a layer selected (Delete Layer also needs BSec) | 193-208, 354-375 |
| Client fields (`Select Client`) | SA only, and Save | 210-225 |
| Org/client selection | TSO with BSec(Save) → true; SA, or name starts with `BCEID`, or user has a client → Save; IDIR → false | 378-401 |
| 205 Copy | SA; IDIR user with AP, DE or UP; BCEID user with DE or UP | 294-313 |
| 205 save (for review) | status APP or SUB **and** (SA, or AP or PR with an org or client match) | 314-332 |
| Approve visible | approve-enabled, or (not approve-enabled and not preview-visible) | 337-341 |

#### 4.6 Projects, treatment regimes, activity maintenance

The project screens use BSec with screen `RESULTS525MAINTAINPROJECTACTION` (`biz/project/MaintainProjectsButtonManager.java`):
- `getUserPermission` is false only if the user is not SA, has no district jurisdiction over the project org, **and** has a blank client (`:325-331`).
- Add New is also disabled for PV (`:84-103`).
- Update requires a project status (`:253-272`).
- Save Update Row requires an activity in edit (`:207-226`). Its action `.../Save Update` is **absent** from ACTION_LNK.
- Project type and org unit are editable only before the first save (`biz/project/MaintainProjectsFieldManager.java:39-42, 120-123`).
- 520 Select: BSec("Select") (`biz/project/ProjectSearchButtonManager.java:40-43`).

Treatment regimes (`biz/treatmentregime/*`) require **`isMinistryUser`** for Save, Update, Delete, Remove and Cancel (licensees can never edit). `getUserPermission` is SA or district jurisdiction (`TreatmentRegimeDetailsButtonManager.java:397-404`; `TreatmentRegimeListButtonManager.java:209-216`).

Opening-linked regimes (`openingId != ""`) are read-only: Save, Update, Delete and Cancel are hidden, and Recalculate and Copy are shown (`TreatmentRegimeDetailsButtonManager.java:96-98, 149-151, 207-209, 261-263, 295-297, 342-344, 392-394`; `TreatmentRegimeDetailsFieldManager.java:35-122`; `TreatmentRegimeListButtonManager.java:78-80, 101-103, 145-147, 193-195`).

Other regime rules:
- Delete is disabled when the regime has activities (`Details:80`) or `hasActivityIn=='Y'` (`List:199-204`).
- Copy requires at least one activity with a planned date (`Details:166-196`).
- List Save and Cancel require an org unit (`List:72-74, 96-98`).

510 Activity maintenance: Save is SA only (ACTION_LNK), and is enabled only for a new xref (`biz/Results510FieldManager.java:16-18`).

120 objective search: base codes are disabled when opened from 317 (`biz/Results120FieldManager.java:28-34`). 105 activity search: org unit is disabled when a project id is entered (`biz/Results105FieldManager.java:21-24`).

#### 4.7 FRPA 108 controls

These are covered in 3.3. In addition:
- `getIsPreviewVisible`: not approve-enabled, the user is PR, and `rip_id` is blank (`Results108FRPAAppForm.java:1052-1058`).
- Approve-visible is `!previewVisible` (`:1063-1066`).

---

### 5. Concurrency, stale data and audit

#### 5.1 Optimistic locking (`revision_count`)

**Mechanism.** Every GET returns a `REVISION_COUNT` (or `P_REVISION_COUNT`, or per-table counts). It is stored in the **session-scoped** Struts form bean and sent back unchanged as an IN parameter on SAVE, REMOVE, SUBMIT, APPROVE and REJECT. 69 action mappings use `scope="session"` and 3 use `scope="request"` (`webapp/WEB-INF/struts-config.xml`).

**Where the comparison happens.** Java never compares revision counts. The PL/SQL compares them and returns an error key in `P_ERROR_MESSAGE`:
- `results.web.usr.database.record.modified`: "Another user has modified this data, please reload data before making changes. (Table {2} Package/procedure {0},{1})"
- `...record.modified2`: "Another user has modified this data, please reload data before making changes."
- `sil.web.usr.database.record.modified[.no.params]`
- `results.web.usr.database.record.modified.inbox`: "Data has been modified since the search results were generated. Click 'Search' to reselect data and then retry the operation."
- `results.web.usr.database.opening.status.changed`: "The opening status has been modified by another user. Please reselect data."

These keys are at properties lines 110-112, 236 and 267-269.

**Error string format** (`ca/bc/gov/mof/sil/webade/db/PackageErrorMessageParser.java:39-70`; `PackageErrorMessage.java`):
- Messages are separated by `;`, and each is `key[:p1,p2,...]`.
- A parameter `~W` makes the message a warning, `~M` makes it info, and `~E` (or anything else) makes it an error.
- At most 4 parameters are passed to Struts (`ca/bc/gov/mof/sil/struts/DBAction.java:110-250`).
- `parseToErrors` returns true if any message is parsed, warnings included. In the 3-argument overload warnings go to `UserMessages`, but the call **still returns true**, so the caller rolls back. Only `parseToErrorsWarnings` returns `errors.size() > 0` (`:135-201`).

**Transaction pattern.** `BasicStore store = new BasicStore("ca.bc.gov.mof", userid, getAction(...))`, then `store.put(bean)`. On no errors the action commits; otherwise it rolls back. The Standards and SilvRelief data managers commit inside `endStatement`.

**Revision counts carried per area:**

| Area | Carried values | Source |
|---|---|---|
| Opening header | `P_REVISION_COUNT` on 301 (`Results301OpeningInquiry.java:104`) | |
| Inbox | `P_OP_REVISION_COUNT`, `P_CBOA_REVISION_COUNT`, `P_SSU_REVISION_COUNT`, copied from the search row before ACCEPT, SUBMIT or REMOVE | `Results201InboxSrch.java:42-44`; `Results201InboxSrchAction.java:267-269, 298-301, 535-541` |
| 310 submit | `P_OP_REVISION_COUNT` = `getP_revision_count_op()` | `Results310StockingStdsAction.java:497` |
| 311/312 | hidden `saveBean.p_revision_count_ssu`, `p_revision_count_ssua`, `dataBean/saveBean.p_opening_revision_count` | `webapp/results311AppVar.jsp`, `webapp/results312SsAmendRqst.jsp` |
| 325 | hidden `saveBean.p_revision_count` per row | `webapp/results325Milestones.jsp` |
| 341, 401 | hidden `saveBean.p_revision_count` per row | JSPs |
| 505 | hidden revision counts on attachments, BGC zones and preferred/acceptable species. Child saves also pass the **parent** `standardsRevisionCount`. | `data/manager/StandardsDataManager.java:621-645, 687-704, 738-762, 797-814` |
| 108 | header `P_REVISION_COUNT` (parameter 84) plus attachment revision and parent revision | `data/manager/SilvReliefApplicationDataManager.java:235, 496-543, 589-608, 738` |
| Activities, projects, treatment regimes | `revision_count` / `atu_revision_count` | `data/manager/ActivityDataManager.java:349, 419, 486, 538, 589, 639, 764-771`; `ProjectDataManager.java:529, 582`; `TreatmentRegimeDataManager.java:212, 265` |
| District options | hidden `districtOptions.revisionCount` | |

**"Is new" detection uses a blank revision count:**
- 301 `beanIsEmpty` (`Results301OpeningInquiryForm.java:678-681`)
- 316 Delete (`Results316DisturbRsltsForm.java:653`)
- 325 Save (`Results325MilestonesForm.java:555`)
- 317 Delete (`Results317ButtonManager.java:67`)
- `isEmpty` checks in `data/beans/ProjectBean.java:838`, `ActivityBean.java:1224`, `TreatmentRegime.java:440` and `PlantingStockBean.java:317`

**Java-side stale-data checks:**

| Check | Rule | Source |
|---|---|---|
| Key-changed test | Before Save, Delete, Retire, Submit, Approve and similar, the tombstone keys in the bucket are compared with the posted keys. On a mismatch: `results.web.error.user.keychanged` "Opening criteria has changed. Please reselect data." and `userAction='keyChanged'`. Called from 24 places. | `ResultsAction.java:207-277` |
| 311 entry | If the bucket SU id ≠ the SU id returned by the GET: `sil.web.usr.database.record.modified.no.params`, forward `modifiedRecord` | `Results311AppVarAction.java:162-169` |
| 310 paging | List size changed: `results.web.error.usr.result_set_changed` "The result set has changed since your last transaction."; pager beyond end: `sil.web.usr.database.recordSet.modified.no.params` "Data has modified, please reload data before making changes." | `Results310StockingStdsAction.java:350-372` |
| 310 before Amendment Request on AMD/SUB | A fresh GET "to ensure that 312 can not update an old record" | `:173-178` |
| 310 before MIN/COR/VAR/SPA | Live status re-read through `RESULTS_GET_OPEN_STATUS` (3.1) | |
| 201 standards approve/reject | Re-reads the regime and acts only if it is still `SUB` (protects against duplicate rows and batch double-processing) | `Results201InboxSrchAction.java:697, 958` |

**Double submit and Back button** (client-side only; there are no Struts tokens; `saveToken`/`isTokenValid` are unused):
- `setSubmit*()` calls `onClickDisableAllButtons(null, true)` before `form.submit()` (`webapp/javascript/submit.js:64-105, 265-300`).
- `history.forward(-1)` blocks Back (`submit.js:5`).
- The bucket flag `requery201` re-runs the inbox search on return (`Results201InboxSrchAction.java:158-164`).

**Session-level state.** These are not DB locks:
- `ResultsBucket` (a session "bucket") carries the selected opening, SU, standards and relief ids and the tombstone keys between screens.
- `SessionActionFormList` holds the form beans.
- `SessionManager` holds a per-user-name DB session (`SessionManager.java:23, 47-68`). Two concurrent browser sessions for the same user name share one DB session record, and the later login evicts the earlier one (`SilRequestProcessor.java:379-383`).

There is no application-level record locking or checkout.

#### 5.2 Audit columns and history

- **Java passes only user ids.** It passes `P_UPDATE_USERID` (178 call sites), `P_USERID` (tombstone) and `UpdateUserId` (Standards, SilvRelief and Activity managers, for example `StandardsManager.java:62, 108, 122, 254, 271`). Entry and update **timestamps** and `ENTRY_USERID` are never set by Java. They are only read back, for example `Results301OpeningInquiryBeanJDBCAdaptor.java:107` and `ResultsInboxPreviewPkgBeanJDBCAdaptor.java:34-37`. The packages populate them. The user id is the WebADE name **including the domain prefix** (for example `IDIR\USER`). `ResultsUser.stripDomain`/`sameUserName` exist for comparisons (`ResultsUser.java:335-355`).
- **Declaration audit fields**:
  - `P_DECLARED_USERID`: see 3.4.
  - `P_SUBMITTED_BY_USERID`/`P_SUBMITTED_DATE` and `P_APPROVED_BY_USERID`/`P_APPROVED_DATE`: 108 (`Results108FRPAAppAction.java:607-608, 645-646`; `Results201InboxSrchAction.java:307-308`).
  - `P_REJECT_NOTE`, `P_REJECT_COMMENT` and `P_UNDECLARE_NOTE`.
- **Audit events (`RESULTS_AUDIT_EVENT`)**:
  - PL/SQL creates the events. Java receives `P_AUDIT_EVENT_ID` (INOUT) from 201 ACCEPT and REJECT, 210 APPROVE, 301 CHANGE_STATUS and standards APPROVE and REJECT (`Results201InboxSrch.java:46`; `Results301OpeningInquiry.java:120`; `StandardsDataManager.java:866-890, 921-950`).
  - After sending a notification email, Java calls `RESULTS_SET_EMAIL_SENT_IND(P_RESULTS_AUDIT_EVENT_ID, P_USER_ID=<recipient>, P_EMAIL_SENT_IND)` in its own transaction (`biz/EmailNotification.java:418, 434-458`; `data/pkgdefinitions/ResultsCommonFunctions.java:95-106`).
- **History screens are read-only in Java** (each is GET only):

| Screen | Call | Source |
|---|---|---|
| 610/615 event tracking | `P_ACTION=GET` | `Results610EventTrackHistAction.java:172`; `Results615EventTrackDetAction.java:107` |
| 313/314 standards history | `RESULTS_313_STOCKING_STD_HIS.GET`, `RESULTS_314_STCKNG_STD_HIS_DET.GET` | `data/manager/StandardsUnitDataManager.java:68, 153` |
| 329 forest cover history | GET | `Results329ForestCoverHistAction.java:211` |

  All history rows are written by PL/SQL or triggers as side effects of the actions above. The event-tracking type is `S` (standards regime) or `O` (opening) (`Results201InboxSrchAction.java:309-334`).

---

### 6. Session handling

- **Timeout.** `<session-timeout>60</session-timeout>` (minutes) (`webapp/WEB-INF/web.xml:198-200`). The welcome page with `?sessionExpired=true` shows "Your RESULTS session has expired. When you have been inactive on RESULTS for more than {maxInactiveInterval/60} minutes, the server discards your unsaved data and logs you out of RESULTS." (`webapp/results000Welcome.jsp:8-17`). The `sessionExpiredPage` forward goes to `/results000WelcomeAction.do?sessionExpired=true` (`struts-config.xml:253`) and is triggered by `checkCriticalError.jsp:33-38` when an error key contains `session-expired`. No Java code adds that key; the Java only adds `sil.web.error.session-invalid` (`SilRequestProcessor.java:295, 361`).
- **Session death.** When the HTTP session is unbound, `SessionDeathMonitor` (stored in the session) notifies `SessionScrubber`. The scrubber removes the per-user DB session from `SessionManager`, then clears the search request/response, error handler and CodesManager (`ca/bc/gov/mof/sil/http/SessionDeathMonitor.java`, `SessionScrubber.java`; registration at `SilRequestProcessor.java:311-315`).
- **`SessionMonitor`** (`ca/bc/gov/mof/results/utils/SessionMonitor.java`) is a development-only debug dumper ("Remove before migration from development"). It is not referenced anywhere and has no runtime behaviour.
- **Default client location.** When the context parameter `enable-default-client-location=TRUE` is set and the user may have a client location but none is set, every request forwards to `defaultClientLocation` (Sil98) (`SilRequestProcessor.java:89-128`).

---

### 7. Ambiguous or suspicious legacy behaviour (decide before porting)

1. **`getOpeningSecurity` falls through to ENABLE for licensees** whose client does not match the opening (`BaseButtonManager.java:69, 126`). The comment at `:51-52` says client users cannot save openings with no client, but the code enables them. Licensee write-scoping therefore depends on PL/SQL checks such as `results.web.usr.database.record.cannotSaveLicence` ("User is not authorized for update on this licence."). The same applies to read scoping through `P_USER_CLIENT_NUMBER`.
2. **`ResultsUser.getUser_org_unit()` returns the selected organization's `getOrganizationCode()`** (`ResultsUser.java:75-77`). For a BCeID (client) selection this is probably the client number, not an org unit. It throws a NullPointerException if no organization is selected.
3. **`performKeyChangedTest` has dead comparisons.** The client number and opening field 1 are compared with themselves (`ResultsAction.java:250, 254`), so changes to those keys are never detected.
4. **`Results317FieldManager.resultsUser` is `static`** (`Results317FieldManager.java:13`). Concurrent users overwrite each other's user, which affects the Project-id field enablement.
5. **The 108 Save, Submit and Save Activity buttons check `RESULTS325MILESTONESACTION/Save`** (SA, AP, DE) and also require SA, AP or DE (`Results108FRPAAppForm.java:993, 1030`). Yet ACTION_LNK grants `RESULTS108FRPAAPPACTION/Save` to UP. UP users see the buttons disabled.
6. **The authorization string is the button label verbatim.** "Reject" (108, 505, 201) is not in ACTION_LNK (only "Not Approve" is). 345 labels such as "Add To Amalgamation List" and "Select As Primary" differ in case from the DB values ("Add to…", "Select as…"). Whether WebADE `canPerformAction` is case-sensitive decides whether these work. `525/Save Update` is missing entirely.
7. **The two `getSaveEnabled` paths differ.** The form version has an SA bypass and skips opening security for non-`OpeningHeader` beans; the ButtonManager version has neither.
8. **`ResultsUser.thrown_errors`** (no roles, no client or org, multiple roles for a non-ministry user) is populated but never read. The messages are never shown and login is not blocked.
9. **`SIL_IS_APP_ENABLED` is declared but never called.** There is no "application disabled" check in the Java.
10. **Target statuses decided in PL/SQL** cannot be confirmed from Java:
    - 302 initial status;
    - 201 ACCEPT on a DFT opening (probably APP);
    - AMENDMENT (assumed APP→AMD);
    - standards REJECT (assumed SUB→DFT);
    - amalgamation APPROVE (the old openings' final status: the email says "Deleted").

    The email templates confirm SUB, APP and AMD for amendments (`Results201InboxSrchAction.java:1557-1564, 1635`).
11. **`hasAuthority` puts PREVIEW above DECLARATION and UPDATE**, so a preview-only user passes `hasAuthority(UPDATE)` checks in StockingStandardButtonManager. The WebADE action check still blocks them, because PR lacks the 311 and 312 Save actions.
12. **`handleAmendmentReject` calls `store.rollback()` in `finally` after a successful commit** whenever messages exist (`Results201InboxSrchAction.java:860-866`). This is harmless after the commit but reflects muddled intent.
13. **The 325 save can commit the milestone after a failed comment save.** If a comment save fails, the code rolls back and breaks, then still commits the milestone result when that result had no error (`Results325MilestonesAction.java:372-403`).
14. **`parseToErrors` treats warnings (`~W`) as failure**, causing rollback, in every action that uses the 2- or 3-argument form.
15. **345 SAVE is executed with `store.get(...)`, not `put`** (`Results345OpenAmalgAction.java:243`). This works only because the package mapping is the same.
16. **Comment screens 131 and 132 compare the status *description*** with the RET and AMG descriptions from CodesManager, not the codes (`Results131CommentListForm.java:189-194`).

## Calculations and derivations

Java paths below are relative to `source/ear/src/main/java/`. Non-Java paths are given as `resources/...`, `webapp/...` (both under `source/ear/src/main/`) or `jasper-server/...` (under `source/`).

**Main finding:** the legacy Java layer does almost no business arithmetic. NAR, gross area, Exhibit A area, disturbance gross area, forest cover area, polygon area and net area, the 330 land-status totals, the 320 stems/ha values, milestone due dates (early/late), regen delay offsets and "days overdue" all arrive as pre-computed strings from the PL/SQL packages (`RESULTS_320_FOREST_COV_SUMM`, `RESULTS_330...`, `RESULTS_325...`, `RESULTS_601_BATCH_SCRIPT`, ...). The bean fields are plain `String`s that are trimmed and never recomputed (for example `Results320ForestCovSummBean.java:66-68` `total_stems_per_ha`, `total_well_spaced_stems_per_ha`; `Results325MilestonesBean.java:31-34` `p_exhibit_a_area`, `p_disturbance_gross_area`, `p_nar_area`, `p_forest_cover_area`). The JSPs print them with `bean:write` and no `format` attribute (`webapp/results320ForestCovSumm.jsp:122-123`, `webapp/results330LandStatus.jsp:168-180` `total_np`, `total_nsr`, `total_imm`, `total_other`, `grand_total`). **So the new app must reproduce these derivations from the PL/SQL or SQL sources. They are not in this layer.** What the Java layer does compute is listed below.

### Area and total calculations in Java

| # | Rule | Where |
|---|------|-------|
| C1 | **RESULTS335 total NAR (SP map screen).** Sums `net_area` over every SP/SU row, skipping rows where it is `""`. It uses `double` arithmetic and rounds to **1 decimal** with `Math.round(x*10)/10`, which is half-up for positive values. It is rendered with `String.valueOf(double)`, so a whole number shows as `"12.0"`, never `"12"`, and there is no thousands separator. If any value cannot be parsed, the displayed total becomes the literal string `"Number Format Exception"`. The total is only computed when items exist. | `ca/bc/gov/mof/results/web/action/Results335SpmapAction.java:115-117, 232-256`; displayed at `webapp/results335Spmap.jsp:139,180` |
| C2 | **Total planted versus NAR (317, Planting PL / Direct seeding DS).** `narArea3000 = Float.parseFloat(tombstone.p_nar_area) * 3000`. `totalNumberPlanted` is a running `int` sum of `numberPlanted` across planting-stock rows, and the check runs **inside** the loop after each row. PL: error `results.web.error.activity.total_planted.exceeds.nar` if total > NAR*3000. DS: error `...total_planted.exceeds` if total > 99999. A `NumberFormatException`, for example a blank NAR, silently passes. | `ca/bc/gov/mof/results/biz/Results317ValidationManager.java:736-770` |
| C3 | **FRPA s.108 activity area must not exceed NAR.** `Float.parseFloat(p_treatment_amount) > Float.parseFloat(p_nar_area)` gives the error "Activity Regime Area <= Total NAR". It is skipped when either value is blank, and `float` precision is used. | `ca/bc/gov/mof/results/web/form/Results108FRPAAppForm.java:160-182` |
| C4 | **Upper area limit 999,999,999.9** for the treatment amount (108) and the disturbance area (316). Parse errors are swallowed. | `Results108FRPAAppForm.java:134-153`; `ca/bc/gov/mof/results/web/form/Results316DisturbRsltsForm.java:158-176` |
| C5 | **Opening-status edit allowed only when NAR is 0.** A blank NAR is treated as `0.0`. When NAR is > 0, the status field is disabled. Otherwise the user needs approval or sysadmin authority, and the status must be APP or FG. | `ca/bc/gov/mof/results/web/form/Results301OpeningInquiryForm.java:1028-1054` |
| C6 | **330 `getFreeGrowArea()`** returns the hard-coded `50.01` (dead code: no JSP references it). | `ca/bc/gov/mof/results/web/form/Results330LandStatusForm.java:312-317` |
| C7 | **Forest cover delete (320).** The S3 map images are deleted (`GET_IMAGE_GUID_LIST`) **before** `RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER` runs. If the procedure then returns an error, the images are already gone. | `ca/bc/gov/mof/results/web/action/Results320ForestCovSummAction.java:208-230`; `ca/bc/gov/mof/results/data/manager/ResultsForestCoverDataManager.java:98-160` |

### Stocking, milestones and dates

| # | Rule | Where |
|---|------|-------|
| D1 | **310 "milestone dates acceptable".** For the selected SU, the code looks at every milestone of type `FG`. It parses `due_late_date` with pattern `"yyyy-MM"` (lenient, so `yyyy-MM-dd` parses to day 1 of that month) and returns false when `today.after(that date)`. A false result disables the **Approved Variation** and **Major Amendment** buttons. Parse errors are ignored, so the milestone is treated as acceptable. | `ca/bc/gov/mof/results/web/form/Results310StockingStdsForm.java:358-405` |
| D2 | **325 Declared Date must be <= today.** The comparison uses `yyyy-MM-dd` strings built from `new Date()` (server timezone). | `ca/bc/gov/mof/results/web/form/Results325MilestonesForm.java:72, 153-171` |
| D3 | **Early and late offsets.** Java only checks early <= late for regen and no-regen. It never computes due dates (the comments at the cited lines say "Early Regen must be <= Late Regen"). The due early and late dates come from the DB. | `ca/bc/gov/mof/results/biz/standards/StandardsValidationManager.java:148-170`; `Results311AppVarForm.java:406-430`; `Results312SsAmendRqstForm.java:429-450` |
| D4 | **Date helpers (sil).** `formatDate(String)` converts `yyyy-MM-dd` to `dd-MMM-yy`. `getDateDaysFrom` adds `days*86400000` ms (no DST correction). `getDaysFromDate` and `getDaysBetweenDates` compute ms difference / 86,400,000, truncated. `getRelativeDate` and `getRelativeMonth` use `Calendar.add`. No caller in `results/*` uses the day-math helpers. The canonical formats are `yyyy-MM-dd` and `yyyy-MM-dd kk:mm:ss`. | `ca/bc/gov/mof/sil/common/util/DateUtils.java:85-240`; `ca/bc/gov/mof/sil/common/util/Constants.java:7-8`; `ca/bc/gov/mof/results/web/frame/ResultsConstants.java:42` |
| D5 | **Spatial agent message for an activity delete** uses `new Date()` as the land status date. The code has a TODO and the method is unused. | `ca/bc/gov/mof/results/agents/spatialagent/SpatialAgentMessenger.java:117-134` |

### Formatting, precision and display derivations

| # | Rule | Where |
|---|------|-------|
| F1 | **Treatment costs (317)** are formatted after GET with `DecimalFormat("##,###,###.##")`. That gives grouping commas, at most 2 decimals, no trailing zeros, and HALF_EVEN rounding (the DecimalFormat default). For example 1500 becomes `"1,500"` and 12.5 becomes `"12.5"`. Before save, the commas are stripped character by character. | `ca/bc/gov/mof/results/web/form/Results317MntActRsltsForm.java:86, 777-788` (strip) `680-730`; called from `ca/bc/gov/mof/results/web/action/Results317MntActRsltsAction.java:308` |
| F2 | **Planting stock numeric values** sent to the Oracle STRUCT `RESULTS_PLANTING_STOCK_OBJ` go through `DecimalFormat("#############0.###########")`. This strips leading zeros and keeps up to 11 decimals. Non-numeric values pass through unchanged. It applies to ATU id, seq no, number planted, planted beyond transfer limit, bid price per tree, request skey and revision count. | `ca/bc/gov/mof/results/db/struct/PlantingStockFactory.java:29-49, 98-111` |
| F3 | **Default client number** is zero-padded to 8 digits: `DecimalFormat("00000000")`. | `ca/bc/gov/mof/sil/common/web/form/Sil98DefaultClientLocationForm.java:20, 80` |
| F4 | **Opening number normalization** (tombstone search, all screens). Field 1: uppercased and left-padded with spaces to 4. Field 2: uppercased and left-padded with `'0'` to 3. Field 3: becomes `"0.0"` when blank and fields 1, 2 and 4 are all non-blank. Field 4: trimmed; `"0000"` becomes `""`; each leading `0` or space becomes a space; then left-padded with spaces to 4. `TextFormatter.pad` uses `new StringBuffer(char)`, which Java treats as `StringBuffer(int capacity)`, so the pad length is exact. Forest file, CP, timber mark and cut block are uppercased. | `ca/bc/gov/mof/sil/common/business/Opening.java:40-130`; `ca/bc/gov/mof/sil/common/util/TextFormatter.java:40-66`; for example `Results330LandStatusForm.java:277-301` |
| F5 | **Geometry precision.** Opening, SU and FC geometries read from SDO (`OraReader`) use the JTS `PrecisionModel(1000)`, which rounds coordinates to 0.001 before they are sent to the render agent. | `ca/bc/gov/mof/results/mapregen/dao/ResultsMapImageDAO.java:28, 55-57, 94-96` |
| F6 | **Species ordering in a forest cover layer** uses `String.compareTo` on `order`. This is lexicographic, so `"10"` sorts before `"2"`. The sort is reapplied on every `getSpecies()` call. | `ca/bc/gov/mof/results/biz/ForestCoverSpecies.java:19-26`; `ca/bc/gov/mof/results/biz/ForestCoverLayer.java:48-52` |
| F7 | **Code/description split.** Species and damage agent display values are `"CODE - Description"`. The code is the text before the first `" - "`. If there is no separator, the whole string is the code. | `ca/bc/gov/mof/results/data/bridge/Package321Parser.java:154-189` |
| F8 | **Forest cover layer codes** are a fixed matrix. Row 0 is single-layer `I/S/V`. Rows 1-4 are multi-layer `n`, `nS`, `V`. `setMultiLayer` moves layer 0 to layer 4 and relabels it `4/4S/V`. `setSingleLayer` scans from index 4 downward and keeps the **first non-empty** layer, relabelling it `I/S/V`. If every layer is empty, the index reaches -1 and throws `ArrayIndexOutOfBoundsException`. Note that `Layer.index` is never assigned in the constructor, so `setForestCoverLayer` always uses row 0 codes. | `ca/bc/gov/mof/results/biz/Layer.java:24-31, 49-60, 94-110`; `ca/bc/gov/mof/results/biz/ForestCoverPolygon.java:643-685` |
| F9 | **Emptiness rules.** A row is treated as "not entered", and therefore not written, when every field is `""`. `isNew` makes layers non-empty. The polygon `isEmpty` uses a non-short-circuit `&` in two places, which gives the same result. | `ForestCoverLayer.java:249-261`; `ForestCoverSpecies.java:140-151`; `NonMappedArea.java:80-89`; `ForestCoverPolygon.java:563-594`; `ForestCover.java:132-137` |
| F10 | **Polygon comment indicator.** On read: `comment_ind.toLowerCase().startsWith("y")`. On write: `"Y"` only when there is a comment. Otherwise the indicator is left `""`. | `Package321Parser.java:58`; `ca/bc/gov/mof/results/data/bridge/Results321DBWriter.java:51-53` |
| F11 | **Standards Unit lookup.** A polygon's `standardsUnitId` is derived by a linear match of `stocking_standard_unit_id` against `RESULTS_321_OPEN_FOREST_COV.GET_SU`. It is `null` when there is no match. | `ca/bc/gov/mof/results/biz/ForestCover.java:84-96`; `Package321Parser.java:72-73`; `ca/bc/gov/mof/results/data/loader/ForestCoverStore.java:134-144` |
| F12 | **Attachment file size** is shown as raw bytes from an S3 `statObject` (`Long.toString`). It is 0 when the object is missing or on error. | `ca/bc/gov/mof/results/web/action/Results401AttachmentsAction.java:243-248`; `ca/bc/gov/mof/results/fileHandler/ObjectStorageHandler.java:104-122` |
| F13 | **Project map extent (525).** The code iterates over the activities and takes the activity's own bbox, falling back to its opening's bbox. It keeps max(maxX), max(maxY), min(minX) and min(minY), compared with `new Integer(...)`, so non-integer coordinates throw. It emits `&extent=maxX,maxY,minX,minY`. **This order differs from** the tombstone and map screens, which emit `&extent=minX,minY,maxX,maxY`. | `ca/bc/gov/mof/results/web/form/Results525MaintainProjectForm.java:263-359`; `webapp/mapviewurl.jsp:20-37` |
| F14 | **FSP links.** A comma-separated list of FSP ids becomes `<a href="fspLnkAction.do?fsp_id=X&amd_num=N" target="_blank">X</a>` joined by `,`. N = `RESULTS_FSP_AMD_NUM(fsp_id)` and defaults to `"0"`. | `ca/bc/gov/mof/results/utils/FSPLinks.java:18-65`; `ca/bc/gov/mof/results/data/manager/StandardsDataManager.java:128-150` |

### Forest cover save pipeline (online 321 edit, uses XML-submission temp tables)

The pipeline is `ForestCoverStore.write`, and each step short-circuits on failure. The final commit or rollback happens in `put` (`ca/bc/gov/mof/results/data/loader/ForestCoverStore.java:98-127, 319-326`):

1. `RESULTS_XML_SUBMISSION.CLEAR_TEMP_TABLES`, then `RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA` (submitted_by = user, timestamp = `new java.sql.Date(now)`, the other fields blank). Lines 225-267.
2. For each polygon: `RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON`. The DB returns a new `forest_cover_id`. Then `RESULTS_XML_SUBMISSION.ACCUMULATE_NONMAP_AREA` for each non-empty NMA. For each non-empty stratum (`isEmptyIgnoreNew`), `ACCUMULATE_LAYER` returns a layer id, followed by `ACCUMULATE_SPECIES` and `ACCUMULATE_DAMAGE`. Lines 358-433, 664-696; the mappings are in `webapp/WEB-INF/packagemap.xml:1575-1606`. **The error message from `ACCUMULATE_LAYER` is never checked** (lines 664-672).
3. `RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION` returns a cursor of error strings. Lines 269-313.
4. `RESULTS_PROCESS_XML.PROCESS_FOREST_COVER` returns a cursor of errors. An SQLException whose message contains "cursor is invalid" is ignored. Lines 466-512.
5. For each polygon with `includeExhibitAInd = Y`, `ResultsMapImageHandler.processExhibitASpatial(openingId, 0, "FC")` runs (see I3). Lines 339-356.

Error text: `parseMessage` keeps only the text after the last `"]%"`, which is rendered as `results.web.usr.xml-submission.error={0}.` (lines 214-223; `resources/ApplicationResources.properties:375`). The temp tables involved are listed at lines 60-70.

## Integrations

### I1. Email (online, user-triggered)

- **Configuration.** `email-host` and `email-from-address` are context params (`webapp/WEB-INF/web.xml:56-64`). `results-url` is used for deep links (`web.xml:77`). `feedback-email` is at `web.xml:123`.
- **Templates.** Every file under `templates-dirPath=/templates/` (`web.xml:28`) is loaded at servlet start into an in-memory map (`ca/bc/gov/mof/results/web/frame/ResultsServlet.java:75-96`). Subject = the text between `Subject:` and the first `\n`. Body = everything after `Body:` (`ca/bc/gov/mof/results/web/frame/Template.java:35-46`). Placeholders `${X}` are replaced literally, all occurrences, in order (`Template.java:61-80`). `${TO_EMAIL}` and `${TO_RECIPIENT}` are substituted first (`ca/bc/gov/mof/results/biz/EmailNotification.java:361-371`).
- **Recipients** (`EmailNotification.java`):
  - `sendEmailToFPR`: hard-coded org unit **1610** (HFP Forest Practices Branch). The address is `DistrictOptions.inboxNotifierEmail`. Lines 54-108.
  - `sendEmailToHQ`: hard-coded org unit **1617**. Lines 116-170.
  - `sendEmailToDistrict(orgUnitNo)`: lines 179-231.
  - In all three, a blank address produces the warning `results.web.error.noDistrictEmail` and nothing is sent.
  - `sendEmailToUser`: looks up the WebADE `User(application, userId)` email and display name, then updates the audit row via function `RESULTS_SET_EMAIL_SENT_IND` (Y/N). Lines 250-306, 434-458; `webapp/WEB-INF/packagemap.xml:1609-1616`.
- **Failure handling.** `SendFailedException` or `MessagingException` produce the warning `results.web.error.emailError`. They do not roll back the business transaction (lines 391-412).
- **Transport.** Plain-text MIME multipart, one TO address, optional CC list (blanks dropped), header `X-Mailer` = from-address, no SMTP authentication (`ca/bc/gov/mof/results/utils/EmailDelivery.java:101-143, 191-251`).
- **Template use by screen:**

| Template (subject) | Sent from |
|---|---|
| `licenseeAmalgSubmitEmail.txt` (Opening Amalgamation Submission) to user; `districtAmalgSubmitEmail.txt` to district | `Results345OpenAmalgAction.java:437-452` |
| `licenseeAmalgDecisionEmail.txt` to submitter | `Results201InboxSrchAction.java:1293`; `Results210AmgAppAction.java:378` |
| `licenseeAmendSubmitEmail.txt` to user; `districtAmendSubmitEmail.txt` (Opening Amendment Submission) to district | `Results310StockingStdsAction.java:570-583`; `Results201InboxSrchAction.java:1644-1657` |
| `licenseeAmendDecisionEmail.txt` to submitter | `Results201InboxSrchAction.java:1589` |
| `standardsProposalEmail.txt` (Standards Proposal Decision) | `Results201InboxSrchAction.java:1383`; `Results505StdsProposalAction.java:1237` |
| FRPA: `licenseeFrpaSubmitEmail`, `districtFrpaSubmitEmail`, `hqFrpaSubmitEmail` (submit); `licenseeFrpaDecisionEmail`, `hqFrpaDecisionEmail`, `fprFrpaDecisionEmail` (decision); `hqFrpaDeleteEmail` sent to the **district** despite its name | `Results108FRPAAppAction.java:885, 975-993, 1037-1056`; `Results201InboxSrchAction.java:1459-1490` |
| `hqOpeningRemovalEmail.txt` to HQ; `licenseeOpeningRemovalEmail.txt` (Opening Retired) to user | `Results301OpeningInquiryAction.java:537-550` |

  `illrOpeningRemovalEmail.txt` and `addressNotFound.txt` exist under `webapp/templates/` but no code references them. The action classes above are under `ca/bc/gov/mof/results/web/action/`.
- **Deep link format**: `${results-url}?isMenuPick=true&tabscreen=results610EventTrackHistAction.do&screen=results610EventTrackHistAction.do&p_event_tracking_type=O&p_opening_id=<id>` (`Results201InboxSrchAction.java:1586, 1641`). For FRPA the link points to `results108FRPAAppAction.do&p_opening_id=` (`:1455`).

### I2. Attachments and document storage (S3 via MinIO client)

- **Client.** A lazily created singleton. The endpoint is context param `object-storage-end-point`, the bucket is `object-storage-bucket`, the access key is `object-storage-access-id`, and the secret comes from **system property `VAULT_S3_SECRET`** (redacted). These three params are **not** in the checked-in `web.xml`; they are presumably injected at deploy time. `ca/bc/gov/mof/results/fileHandler/ObjectStorageHandler.java:34-50`.
- **Object key.** The object key is a GUID: `UUID` with dashes removed, **uppercased** (32 hex characters). Lines 163-167.
- **Upload.** `putObject` sends the known size, or uses a 10 MB part size when the size is unknown. Content-Type is the browser-supplied value, defaulting to `application/octet-stream`. Lines 28, 124-150.
- **Download.** The handler streams the object with the Content-Type and Content-Length from `statObject`. Lines 52-80.
- **Errors.** All S3 errors are logged and swallowed: save and delete return a boolean that callers ignore.
- **Save order.** The DB metadata row is saved first with no BLOB (`p_attachment_data=null`). S3 upload happens only if the procedure returns no error, then the transaction commits. A failed S3 upload still commits (`Results401AttachmentsAction.java:316-357`; FRPA `Results108FRPAAppAction.java:510-535`; standards `Results505StdsProposalAction.java:1014-1060`). GUIDs are generated only for new rows (`Results401AttachmentsAction.java:322-324`).
- **Content-Disposition.** Opening attachments: `inline; filename=<name>` with no quotes (`Results401AttachmentsAction.java:416-422`). FRPA and standards: `attachment; filename="<name>"` (`Results108FRPAAppAction.java:585-587`; `Results505StdsProposalAction.java:1121-1124`).
- **Size rules.** The opening attachment (401) maximum is `MAX_FILE_UPLOAD_SIZE = 4*1024*1024` (4 MB), with the message "Uploaded attachments cannot be larger than 4 MB." An empty file gives `results.web.error.emptyFile`. Both rules apply only to new rows (`ca/bc/gov/mof/results/web/form/Results401AttachmentsForm.java:71-85`; `ca/bc/gov/mof/results/web/frame/ResultsConstants.java:33`). For FRPA and standards there is only the empty-file check, so no 4 MB limit (`Results108FRPAAppForm.java:1127-1152`; `ca/bc/gov/mof/results/biz/standards/StandardsValidationManager.java:833`). The global Struts multipart limit is `maxFileSize=250M` (`webapp/WEB-INF/struts-config.xml:1507-1512`). Above it, the handler sets `ATTRIBUTE_MAX_LENGTH_EXCEEDED`; the default is 250 MB and files larger than 256 KB are buffered to disk (`ca/bc/gov/mof/results/upload/CommonsMultipartRequestHandler.java:63, 71, 177-190, 274-279`).
- **Count rule.** FRPA allows at most **5** attachments per application (`results.web.error.maxNumAttachments`) (`Results108FRPAAppForm.java:1156-1176`).
- **Description characters.** The FRPA attachment description may not contain `& " ' < > \ #` (`web.xml:117-120` `invalidAttachmentCharacters`, loaded at `ca/bc/gov/mof/sil/struts/MainServlet.java:112-113`). Each offending character is listed in the message (`Results108FRPAAppForm.java:1186-1220`; `ca/bc/gov/mof/results/utils/FrpaAttachmentInvalidCharacters.java`).
- **Filename and type derivation.**
  - 401: the extension is the text from the last `.`. If base + ext exceeds 50 characters, the base is truncated to `50-len(ext)`. A name with no dot is **never truncated**. The `mime_type_code` is the extension without the dot, used only when not already set. The mime type is the browser Content-Type. `Results401AttachmentsAction.java:279-313`.
  - FRPA and standards: base and ext are split at the last `.`. When `len(base) > 50-len(ext)-1`, the name becomes `base[0:50-len(ext)-1] + "." + ext`. A name with no dot then gets a trailing `.`. When there is no new file, the attachment name is set to `""`. `ca/bc/gov/mof/results/biz/silvreliefapplication/SilvReliefApplicationManager.java:82-117`; `ca/bc/gov/mof/results/biz/standards/StandardsManager.java:160-195`.
- **"Virus check".** The file is copied to `uploads-dir` + filename; it counts as clean if it can be read back, and is then deleted. This applies only to 401 and FRPA, not standards. `ca/bc/gov/mof/results/utils/FileUtils.java:31-71`; `Results401AttachmentsAction.java:272`; `Results108FRPAAppAction.java:505`. `uploads-dir` is created and emptied on servlet start (`ResultsServlet.java:135-167`). `tempFileLife=4` hours (`web.xml:111-115`) is not read by any Java code.

### I3. Spatial: map images, render and SEA JMS agents, map viewer

- **JMS** (Oracle AQ via the ESF agent framework), configured in `resources/JMSConfig.xml`. There are three queues, each on `#{results-jms-server}`/`#{results-jms-database}` port 1521, thin driver, passwords redacted:
  - `esf-status-queue` (lines 3-12)
  - `results_rendering_q` (lines 14-23)
  - `results_sea_q` (lines 25-34)

  Java resolves the queue names from WebADE app-config preferences `rendering-queue-name` and `sea-queue-name`; `results-queue-name` is defined but unused (`ResultsConstants.java:47-49`; `ca/bc/gov/mof/sil/webade/Application.java:293-300`).
- **Render request** (`ResultsMapImageHandler.processExhibitASpatial(openingId, submissionId=0, "FC"|"SP")`, `ca/bc/gov/mof/results/mapregen/ResultsMapImageHandler.java:54-79`):
  - The land status date comes from `OpeningDataManager.getLandStatusDate`.
  - For **SP**: `RESULTS_MAP_IMAGE.InitializeOpeningImage(opening, user)`, then `GetOpeningInfo` and `GetSUInfo` build an `Opening` with FORMTYPE_OPENING.
  - For **FC**: `GetOpeningInfo` and `GetFCInfo` build an `Opening` with FORMTYPE_FORESTCOVER, with fields silvPolygonNo, reserve code, stocking status and type, and geometry. The land status date is set, then `InitializeFCImage(opening, landStatusDate, user)` runs.
  - The message is sent only if at least one non-empty geometry exists: the opening boundary or any SU for SP, any FC polygon for FC. Otherwise nothing is sent and no error is raised.
  - The payload is an ESF `ObjectMessage` with submissionId 0, submittedBy = userid and sender `RESULTS`.
  - Sources: `ca/bc/gov/mof/results/mapregen/RenderAgentMessageSender.java:21-130`; `ca/bc/gov/mof/results/mapregen/QueueMessageSender.java:12-39`; `ca/bc/gov/mof/results/mapregen/model/OpeningConverter.java`, `ForestCoverConverter.java`.
  - The procedures `RESULTS_MAP_IMAGE.UpdateOMIRenderCompleteInd` and `UpdateFCMIRenderCompleteInd` are defined for the agent side (`ca/bc/gov/mof/results/mapregen/dao/ResultsMapImageDAO.java:20-26, 199-244`).
- **Triggers:**
  - Save on 311 (approved variation) or 312 (amendment request) when `p_include_exhibit_a_ind=Y` sends SP (`Results311AppVarAction.java:434-437`; `Results312SsAmendRqstAction.java:362-366`). A `HandlerException` shows `results.web.error.exhibit.a.spatial.fail` (`Results311AppVarAction.java:463`).
  - Forest cover save sends FC (see the pipeline above).
- **Amalgamation approval (201)** sends `SpatialAgentMessenger.amalgamateOpening(newOpeningId, list, online, user, landStatusDate)` to **both** the render and SEA queues. `online=false` when `p_xml_submission=Y`. The list entries hold opening id, forest file, CP and block from the function `results_amal_opening_object`. The message is sent **before** `store.commit()`. Sources: `Results201InboxSrchAction.java:604-637, 1196-1240`; `SpatialAgentMessenger.java:90-98, 156-173`. `deleteOpening` and `deleteActivity` are never called.
- **Map screens** (image bytes come from S3 using the image GUID returned by each screen's MAINLINE package):
  - 335 SP: package `RESULTS_335_SPMAP`; bbox function `results_map_bounding_values(opening, 'SP')`.
  - 336 FC: bbox function `results_fcmap_bounding_values(p_forest_cover_map_image_id)`. The image id comes from `RESULTS_GET_LATEST_IMAGE_ID(opening)`, defaulting to 0.
  - 337 Activity: `results_map_bounding_values(opening, 'ACT')`.
  - 342 SP/FC overlay: Content-Type forced to `image/jpeg`; redirects to the "missing" image when the GUID is null.
  - Missing or error images are redirected to `object_base/images/<key>`. 335, 336 and 337 all use the `image.results337.error` key.
  - Sources: `Results335SpmapAction.java:124-160, 162-229`; `Results336MapAction.java:125-165, 168-239`; `Results337ActivityMapAction.java:137-214`; `Results342SpFcOverlayMapAction.java:136-175`; `Results320ForestCovSummAction.java:171-176`; `ResultsForestCoverDataManager.java:191-210`; `resources/ApplicationResources.properties:2-9`.
- **Map viewer link.**
  - URL: `mapview-url` (`web.xml:67`).
  - Tombstone and map screens: `mapview-url + "&extent=minX,minY,maxX,maxY"`, or the bare URL when all four bounds are blank (`webapp/mapviewurl.jsp`).
  - Bbox source: package `ResultsMapView.MAINLINE` with category `SP`; if all four bounds are blank it retries with `FC` (PTWeb 31369). `mapExists=Y` only when all four are present. `ca/bc/gov/mof/results/web/frame/ResultsForm.java:205-251`; `packagemap.xml:680-683`.
  - Project 525 uses the reversed order (F13).

### I4. External application links (redirects only; no server-to-server calls)

- **FTA (`fta-url`, `web.xml:72`).** The link is `?isMenuPick=true&tabscreen=tenureFrameKey&screen=<s>&forest_file=..&cut_block=..&cutting_permit=..`, where `s` depends on what is filled in:
  - licence + CP + block: `fta903CutblkLstAction.do`
  - licence + CP: `fta901CutPermLstAction.do`
  - licence only: `fta100TenureAction.do`
  - action `920`: `fta920AssoClientsAction.do`
  - none of these: no tabscreen or screen, which lands on the FTA welcome page

  Source: `ca/bc/gov/mof/results/web/action/FtaLnkAction.java:60-119`.
- **FSP Tracking (`fspts-url`, `web.xml:92`).** The link is `?fsp_id=X&fsp_amendment_number=N` (`ca/bc/gov/mof/results/web/action/FspLnkAction.java:52-63`).
- **Menu links.** `spar-url` (SPAR), `xml-url` (= `#{esf-url}`, the ESF XML submission site; RESULTS XML file submissions happen **outside** this web app) and `mapview-url` are opened from the menu (`webapp/menu.jsp:10-27`; `webapp/javascript/menuLinks.js:1-26`; `web.xml:82-94`).
- **WebADE** provides app `RESULTS`, user and authority lookups, email address lookup (`User.getEmailAddress`) and app-config preferences. The batch job connects through the privileged action `RESULTS_BATCH_ACTION`, spelled `RESULTSBATCHACTION` in code (`ca/bc/gov/mof/results/batch/DBProcTask.java:37-45`). Session timeout is 60 minutes (`web.xml:199`).

### I5. Reports (JasperReports Server "JCRS"; no Crystal at runtime)

- **Invocation.** The only path is the menu item "JCRS Reports", which opens `#{jcrs-report-url} + "&folderUri=/JCRS/RESULTS/Reports"` in a new window. **No parameters are passed from RESULTS**; users fill in the JasperServer input controls. Sources: `webapp/menu.jsp:12, 24`; `webapp/javascript/menuLinks.js:1-3, 158`; `web.xml:97`. The "Crystal Report Constants" block is empty (`ResultsConstants.java:51`).
- **Report units** in `jasper-server/src/main/resources/resources/JCRS/RESULTS/Reports/` (34 in total, label taken from each unit's `<label>`):
  - Opening Details (`opening_summary_4`, RSLTCore01)
  - NSR changes (CI04)
  - % Permanent Access Structures opening and summary
  - Free Growing obligations
  - Wildlife Tree Retention
  - FDP/FSP Stocking Standards (RDD009 PDF and CSV)
  - Regen/FG assessment (ISSAWM01 PDF and CSV)
  - CSV extracts RDD001-008 and RDD011 (opening, SU/milestone, disturbance, activity, planting, FC inventory, FC silviculture, FC species, milestone)
  - SSU modification summary and detail
  - Amendment status
  - Five-year complete and planning
  - Recipient silviculture accomplishment

  The input controls (for example `P_ORG_UNIT_NO`, `P_OPENING_ID`, `P_CLIENT_NUMBER`, date ranges, `P_FORMAT`) are under `.../RESULTS/Input_Controls/`. The deploy build is `jasper-server/build.xml`, which imports a remote `jasper-reports.xml` aspect.

## Batch and scheduled jobs

### B1. Scheduling

- **Task.** `tasks.xml` registers a single task, `notification-task`, implemented by `ca.bc.gov.mof.results.batch.NotificationTask`. Its schedule is `start-time 2006-08-05T08:00-08:00`, `number-of-occurrences=1`, `period 1s`, `fixed-rate=true`. The comment says "reliance on daily application restart", so the task fires **once per application start** (`resources/tasks.xml:3-12`).
- **Entry point.** `NotificationTask.onNotification` builds `BatchMain(application).start()`, which is a WebADE task-manager extension (`ca/bc/gov/mof/results/batch/NotificationTask.java:12-45`).
- **Day check.** `BatchMain.start` loads `/results_batch.properties`, then:
  - **if today's `Calendar.DAY_OF_WEEK` equals `batch.email.results.overdue.dayofweek`** (default and configured value `1` = Sunday), it runs `extractAllData()`;
  - otherwise it runs `extractDailyData()`;
  - in both cases it then calls `EmailByDistrict(...).generateEmail()`.

  Sources: `ca/bc/gov/mof/results/batch/BatchMain.java:56-80, 82-113`; `resources/results_batch.properties:24-25`.
- **Properties** (`resources/results_batch.properties`):

| Key | Value |
|---|---|
| `batch.email.from` | `NRSApplications@gov.bc.ca` (:17) |
| `batch.email.smtp.server.name` | `testsmtp.csnr.gov.bc.ca` (:20) |
| `batch.email.results.url` | `https://dlvrapps.nrs.gov.bc.ca/ext/results/indexAction.do` (:22) |
| `batch.email.results.overdue.dayofweek` | `1` (:25) |
| `batch.log4j.config.file` | `/log4j.properties` (:30) |
| `batch.email.smtp.server.id` / `.pw` | read in code but absent from the file; SMTP authentication is disabled in code (`ca/bc/gov/mof/results/batch/EmailDelivery.java:174-184`). Note: `BatchMain.java:102` logs the SMTP password at debug level. |

### B2. Data extraction (`DBProcTask`)

- **Weekly (overdue day):** `RESULTS_601_BATCH_SCRIPT.MAINLINE('GET_OVERDUE_AMLG_OPNS', OUT msg, OUT 5 cursors)`. The cursors are:
  1. Overdue opening amalgamations (`OPENING_ID`)
  2. Overdue SSU amendments (`STOCKING_STANDARD_UNIT_ID`)
  3. Overdue FRPA s.108 applications (`SILV_RELIEF_APPLICATION_ID`)
  4. Overdue standards regimes (`STANDARDS_REGIME_ID`)
  5. Submitted amendments

  Each row carries `SUBMITTED_DATE`, `SUBMITTER_NAME`, `DAYS_OVERDUE` (or `DUMMY`), `ORG_UNIT_NO`, `DISTRICT_NAME`, `REGION_NAME`, `DISTRICT_EMAIL_ADDRESS` and `REGION_EMAIL_ADDRESS`, all read as strings. The OUT message is always logged at ERROR level. Sources: `ca/bc/gov/mof/results/batch/DBProcTask.java:52-124`; `ca/bc/gov/mof/results/batch/data/Results601BatchScript*List.java:20-30`.
- **Daily (other days):** `RESULTS_601_BATCH_SCRIPT.GET_SUBMITTED_AMENDMENTS(OUT msg, OUT cursor)` only (`DBProcTask.java:126-162`).
- **Days overdue, the overdue thresholds and the "submitted since" window are all computed in PL/SQL.**
- The result lists are **static** `Vector`s (lines 28-32). On daily runs only the submitted-amendments list is replaced. The other lists keep whatever an earlier run in the same JVM loaded; in practice they are empty because of the restart-per-day model.

### B3. Email composition and sending (`EmailByDistrict`)

- **Grouping.** Rows are grouped by `ORG_UNIT_NO`, keeping first-seen order. The district name and the district/region emails come from the **first** row of each group (`ca/bc/gov/mof/results/batch/EmailByDistrict.java:78-217, 238-244`).
- **Per item text.** Each item renders as `"<LABEL>: id\nSubmitted By: x\nSubmitted Date: d\nDays Overdue: n\n"`. The labels are `Opening Id`, `STOCKING STANDARD UNIT ID`, `SILV RELIEF APPLICATION ID` and `STANDARD REGIME ID`. A blank submitter becomes `"Information is Not Available"`. Lines 254-296.
- **Email 1** (when there are any overdue items):
  - Subject: **"Results Notification of Overdue Inbox Items"**
  - Template: `resultsEmailTemplate.txt`, with placeholders `${DISTRICT_EMAIL} ${REGION_EMAIL} ${DISTRICT_NAME} ${OPENING_ITEMS} ${AMENDMENT_ITEMS} ${FRPA_ITEMS} ${STANDARD_REGIME_ITEMS}`
  - Recipients: **TO district email, CC region email**
  - Sources: lines 21, 313-333; `resources/resultsEmailTemplate.txt`.
- **Email 2** (when there are submitted amendments):
  - Subject: **"Opening Amendment Submission"**
  - Template: `batchDistrictAmendSubmitEmail.txt`, with `${SUBMITTED_AMENDMENTS}`. Each entry is `"\n\nOpening ID: id\nSubmitted By: ..\nSubmitted Date: ..\nLink:\n" + batch.email.results.url + "?isMenuPick=true&tabscreen=results610EventTrackHistAction.do&screen=results610EventTrackHistAction.do&p_event_tracking_type=O&p_opening_id=<id>"`.
  - Recipients: **TO district only, no CC**
  - Sources: lines 22, 298-350; `resources/batchDistrictAmendSubmitEmail.txt`.
- **Send behaviour.** Nothing is sent when the district email is null. The From and X-Mailer values are `batch.email.from`. The body is plain text. Exceptions are logged and the loop moves on to the next district. Sources: `EmailByDistrict.java:355-385`; `ca/bc/gov/mof/results/batch/EmailDelivery.java:85-163`. Templates are read from the classpath, and the placeholder replacement is the same literal routine as the online emails (`ca/bc/gov/mof/results/batch/Template.java:52-79`).

### B4. Other background behaviour inside the web app

- **Servlet start-up** (`ResultsServlet`, load-on-startup 1):
  - empties and recreates `uploads-dir` (`ResultsServlet.java:135-167`)
  - loads the email templates (`ResultsServlet.java:75-96`)
  - loads the FRPA invalid character list (`MainServlet.java:112-113`)
- **Code tables** refresh every `codesmanager-refresh=5` (`web.xml:8-9`; the unit is presumably minutes).
- **No other scheduled jobs** exist in Java. Map rendering, SEA processing and ESF status processing run in external agents fed by the JMS queues above.

## Database access inventory

Scope: every path by which the legacy RESULTS web app (`source/ear/src/main`) reaches Oracle. Java paths are relative to `source/ear/src/main/java/`. In the tables, `results/...` means `ca/bc/gov/mof/results/...` and `sil/...` means `ca/bc/gov/mof/sil/...`. `packagemap.xml:N` means `source/ear/src/main/webapp/WEB-INF/packagemap.xml` line N, at the start of the `<datapackage-mapping>` element.

The "In ddl?" checks below compare against `nr-results/database/ddl/{pkg,fnc,prc}`. All `RESULTS_*` objects have source there, with two exceptions noted in §4. None of the `SIL_*` / `PKG_SIL*` objects have source in this repo; they live in the shared SIL schema.

---

### 1. Call mechanisms

#### 1.1 WebADE-style "bean + package descriptor + packagemap" (most screens)

1. **Mapping.** `webapp/WEB-INF/packagemap.xml` has 199 active `<datapackage-mapping>` elements. Each one maps a **data-class** (bean), or a **lookup-code** for code lists, to a **package-class** (a `GeneralPackageDescriptor` subclass), a **procedure** name, and an **adaptor** class. The optional attribute `call-type="function"` is used 26 times. `PackageMapReader` loads the file. `PackageMap` keeps two hashtables, keyed by data-class (`sil/webade/db/PackageMap.java:33`) and by lookup-code (`:38`). A second mapping for the same data-class **replaces** the earlier one; see `Sil52BgcSearchBean` in §4.
2. **Descriptor.** The descriptor's constructor calls `setName("<PACKAGE>")` and `setProcedureDescriptors(...)`. Each `ProcedureDescriptor(name, Parameter[])` lists the parameters in positional order, each with a JDBC type and IN/OUT/INOUT. Procedure lookup ignores case (`sil/webade/db/GeneralPackageDescriptor.java`, `getProcedureDescriptor`). If the name is `null` (`ResultsCommonFunctions`, `PkgSilCommonFunctions`), the call goes to a standalone schema function.
3. **Building the call.** `sil/webade/db/StoredProcedure.init` resolves the descriptor and builds `PACKAGE.PROCEDURE`, or the bare name when the package is null. `DataAccessImpl.storedProcedure` (`sil/webade/db/DataAccessImpl.java:97-121`) then prepares one of:
   - procedure: `call PKG.PROC(?,?,...)`, one `?` per descriptor parameter;
   - function: `{ ? = call NAME(?,...)}`. All function returns are registered as `VARCHAR` (`:148`) and IN parameters shift by +1.
4. **Parameter values.** Values come from `bean.getKeyValues()`, an `Object[]` in descriptor order (`StoredProcedure.getGetterValuesInDataObject`). There is no name binding; position is everything. Almost every parameter is declared `VARCHAR` / `PARAM_INOUT`, so the PL/SQL receives strings and returns strings. `NUMERIC`/`INTEGER` are used rarely; an empty INTEGER is sent as `0` (`DataAccessImpl.java:567-582`). `BLOB` and `ARRAY` (`SqlArrayWrapper`) are supported (`:586-595`).
5. **P_ACTION.** Each screen package (`RESULTS_nnn_*.MAINLINE`) takes `P_ACTION` as its **first** parameter. The caller sets it with `bean.setP_action("<literal>")` before `store.get/put`. Literals are case- and space-sensitive: `"undeclare"`, `"Sort"`, `"GET DISTURBANCE"`, `"SAVE ITEM"`, `"DELETE ITEM"` are sent exactly as written. Map, sub-list and code-list procedures have no `P_ACTION`.
6. **Store calls.** `sil/webade/db/BasicStore`:
   - `get(bean)` (`BasicStore.java:126`) and `getList(...)` (`:164`) execute, **close the connection in `finally`** and never commit. Reads therefore run in their own short connection, and any DML a "GET" performs is rolled back or discarded on close.
   - `put(bean)` (`:201`) keeps the connection open with `autoCommit=false`. On an exception it calls `rollback()`. Otherwise **the caller must call `store.commit()` or `store.rollback()`**; each closes the connection (`:234-273`).
   - The standard action pattern (e.g. `results/web/action/Results310StockingStdsAction.java:450-474`) is: `put` → `parseToErrors(result.getP_error_message())` → no errors: `commit` and re-GET; errors: `rollback`.
7. **Cursor reading** (`DataAccessImpl.java:145-235`). The last `ORACLE_CURSOR` parameter is registered as `OracleTypes.CURSOR`. Then:
   - If the adaptor implements `OracleCursorAdaptor` (the "header + rows" screens), the adaptor gets the `CallableStatement`. It copies every INOUT scalar back into a header bean with `cs.getString(i)`. **If `P_ERROR_MESSAGE` is non-blank it returns the header without opening the cursor.** Otherwise it iterates the cursor, reads columns **by name** (`rs.getString("COLUMN_NAME")`) and adds item beans to the header (e.g. `results/data/adaptors/Results310StockingStdsBeanJDBCAdaptor.java:83-97`).
   - If the adaptor is a plain `JDBCAdaptor` and a cursor exists, there is one bean per cursor row and **the scalar OUT values, including `P_ERROR_MESSAGE`, are not read**. Code lists and SIL search popups work this way.
   - With no cursor, `adaptor.create(cs)` reads the OUT values. A SQLException whose text contains `record is not on file` is swallowed silently (`:218-235`). Any other SQLException becomes `StoreException("<BR>"+msg+"<BR>")`.
8. **P_ERROR_MESSAGE → UI** (`sil/struts/DBAction.java:109-200`, `sil/webade/db/PackageErrorMessageParser.java`, `PackageErrorMessage.java`):
   - The string is split on `;`. Each token has the form `messageKey[:p1,p2,...]`.
   - A parameter starting with `~` sets the type: `~E` (error, the default), `~W` (warning), `~M` (info).
   - Each message becomes a Struts `ActionMessage(messageKey, up to 4 params)`. The extra parameters are dropped. Keys resolve against `src/main/resources/ApplicationResources.properties`.
   - `parseToErrors(raw, errors)` adds everything as errors. The 3-argument variants send `~W` tokens to `UserMessages` warnings instead.
   - The direct-JDBC managers use a different rule, `ResultsAbstractDataManager.endStatement` (`results/data/manager/ResultsAbstractDataManager.java:144-185`). It **commits if the error string is blank or every `;` token ends with `~W`; otherwise it rolls back**. Java exceptions are converted to `"sil.web.exception.trace:<msg>;"` (`:187-191`).
   - ORA-code fallbacks live in `webapp/WEB-INF/errors.properties`, with codeset `results.web.error` in `panconfig.xml`.
9. **Connections and transactions.**
   - There is no JNDI DataSource. `MainServlet` registers a `WebAdeConnectionPool(getApplication())` under the store id `ca.bc.gov.mof`, taken from context-param `application-main-db` (`sil/struts/MainServlet.java:121`).
   - `BasicStore(storeId, userid, connectionKey)` asks the pool for `application.getConnection(user, connectionKey)`. That call becomes WebADE `getConnectionByAction(userPermissions, new Action(connectionKey))` (`sil/webade/Application.java:170-180`, `results/web/frame/ResultsApplication.java:47-57`).
   - The **connection key is a WebADE action name**. It is either the Struts path without its leading `/` (`DBAction.getAction(mapping)`, `sil/struts/DBAction.java:36-51`), `"POPULATE_FORM"` (code lists, functions, `FunctionStore`, `getConnection()` in managers), or the procedure name for managers (e.g. `"RESULTS_505_STDS_PROPOSAL.SAVE"`, `StandardsDataManager.java:296`).
   - WebADE maps action → role → the pooled **proxy DB account** for that role, and refuses the connection if the user's roles do not grant the action (rows in `database/dml/webade/RESULTS_action*.sql`).
   - Every WebADE connection runs `ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,'` (`sil/webade/Application.java:179`).
   - `BasicStore.getConnection()` and `ResultsAbstractDataManager.getConnection()` set `autoCommit(false)`.
   - The batch job uses `getConnectionByPriviledgedAction(new Action("RESULTSBATCHACTION"))` (`results/batch/DBProcTask.java:36-43`) and **never commits** explicitly.
10. **User identity passed to PL/SQL.** The DB session user is the role's proxy account, and no `CLIENT_IDENTIFIER`/proxy session is set. The end user is passed **as data**:
    - `P_USERID` / `P_UPDATE_USERID` / `P_SUBMITTED_BY` / `P_ENTRY_USERID` = `user.getName()` (the WebADE/IDIR/BCeID user id). Often it is set explicitly before `put`, e.g. `Results310StockingStdsAction.java:451`.
    - `ResultsAction.initTombstoneFromUser` (`results/web/frame/ResultsAction.java:195-205`) fills the tombstone security context on every opening-level call: `P_USER_IS_MINISTRY_IND` (`Y`/`N`), `P_USERID`, `P_USER_ORG_UNIT_NO`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE`. The PL/SQL uses these for row-level authorisation.
11. **Code lists.**
    - `CodesManager` (`sil/webade/db/CodesManager.java:298-330`) calls `CodeStore.getCodeList(ExtCodeBean)` under action `"POPULATE_FORM"`. That resolves `packageMap.getLookupMapping(lookupCode)` and forces adaptor `ExtCodeBeanJDBCAdaptor` (`ExtCodeBean.java:94-100`).
    - The procedure has a single INOUT cursor (plus an IN filter for `*_FILTER*` variants). Columns are read **positionally**: 1=code, 2=description, 3=effective_date, 4=expiry_date (`ExtCodeBeanJDBCAdaptor.create(ResultSet)`). `ExtCodeBean.isValid()` = now > effective and now < expiry, which drives the validity marker in the UI.
    - Unfiltered lists are cached per lookup-code with a shelf life from context-param `codesmanager-refresh` (=5, `ResultsServlet.java:60`). Filtered lists are **not cached**.
12. **Functions.** A function is called with `BasicStore.get(functionBean)`. Its adaptor is `FunctionJDBCAdaptor` (`sil/webade/db/FunctionJDBCAdaptor.java`), which reads `cs.getString(1..n)` until "invalid column". The caller then uses `((FunctionBean)r).getValues()[0]` (e.g. `results/web/action/Results310StockingStdsAction.java:424-430`).

#### 1.2 Direct JDBC managers (`results/data/manager/*DataManager.java`)

The managers extend `ResultsAbstractDataManager`.

- **Connection:** `application.getConnection(user, "<PKG.PROC>")` with autoCommit off.
- **Calls:** hand-written `{call PKG.PROC(?,...)}` or `{call ? := FUNC(?)}`.
- **Results:** positional `registerOutParameter`, several OUT cursors per call, and Oracle `STRUCT`/`ARRAY` objects (§3).
- **Ending:** `endStatement(conn, errors)` commits or rolls back (rule in §1.1 item 8), then the connection is closed.
- **Callers:** business managers in `results/biz/**` (`StandardsManager`, `ProjectManager`, `TreatmentRegimeManager`, `SilvReliefApplicationManager`, `StandardsUnitManager`, `ActivityManager`) or actions directly.

#### 1.3 Other mechanisms

- **`FunctionStore`** (`results/data/loader/FunctionStore.java:41-69`) builds `{call NAME(?,...)}` from a `Parameter[]`. It uses `setObject` for IN, `registerOutParameter` for OUT, and **ignores INOUT**. It returns the open `CallableStatement`. The caller must `close()`.
- **`ForestCoverStore`** (`results/data/loader/ForestCoverStore.java`) extends `BasicStore` and runs the forest-cover save as **one transaction**:
  1. `clearTempTables` (`:225`)
  2. `writePolygons` (`:358`)
  3. `validateSubmission` (`:269`)
  4. `processSubmission` (`:466`)
  5. `processExhbitASpatial` (`:339`)

  It finishes with `commit()` if all succeed, else `rollback()` (`:98-128`).
- **`ResultsMapImageDAO`** (`results/mapregen/dao/ResultsMapImageDAO.java`, via `OracleStoredProcedure.getPrepareCallSql` `{ [? =] call PKG.Proc(...) }`). It runs on the **caller's connection**, inside the 311/312 save or the forest-cover transaction.
- **`DBProcTask`** (`results/batch/DBProcTask.java`): the batch e-mail extract.
- **`TableDump`** (`results/data/loader/TableDump.java:35-38`): debug `select *` over temp tables. It is only reachable from `ForestCoverStore.debugDumpTables`, which is never called (`:436`).
- **`BlobBasicStore`/`BlobStoredProcedure`/`BlobDataAccessImpl`** (`results/data/*`, `sil/common/data/*`) are a copy of `BasicStore`/`DataAccessImpl` with BLOB/ARRAY handling. They are **not used**: `Results401AttachmentsAction.java:36` imports `BlobBasicStore` but never instantiates it.
- **`CodePackageDescriptor`** (`sil/webade/db/CodePackageDescriptor.java`) would map any `GET_x` to `PKG_SPR_CODE_LISTS.GET_x(P_x cursor)`. **No packagemap entry uses it**, so it is dead (inherited from the SPAR framework).

---

### 2. Master call table

#### 2.1 Screen packages via bean + packagemap (`BasicStore`)

The connection key is the Struts action path unless stated otherwise. "Descr." = descriptor class `setName` line.

| DB object | Descriptor (file:line) / packagemap | Bean | Java caller(s) (setP_action / store call) | P_ACTION values | Purpose |
|---|---|---|---|---|---|
| `RESULTS_105_ACTIVITY_SEARCH.MAINLINE` | `results/data/pkgdefinitions/Results105ActivitySearch.java:60` / `packagemap.xml:1158` | Results105ActivitySearchBean | `results/web/action/Results105ActivitySearchAction.java:223,256` | GET, ASSIGN_ACTIVITIES | Activity search; assign activities to a project |
| `RESULTS_108_FRPA_APP.MAINLINE` | `Results108FrpaApp.java:113` / `:1166` | Results108FrpaAppBean | `results/web/action/Results108FRPAAppAction.java:303,385,445,473,610,648,682,714,749,827,860` | GET, GET DISTURBANCE, SAVE, APPROVE, REJECT, SAVE ITEM, DELETE ITEM, DELETE | FRPA s.108 silviculture relief application |
| `RESULTS_108_FRPA_AMENDMENTS.MAINLINE` | `Results108FrpaAmendments.java:30` / `:1174` | Results108FrpaAmendmentsBean | `Results108FRPAAppAction.java:367` (second use at :417 is commented out) | GET | FSP amendment list for the s.108 application |
| `RESULTS_110_STD_UNIT_SRCH.MAINLINE` | `Results110StdUnitSrch.java:56` / `:1182` | Results110StdUnitSrchBean | `Results110StdUnitSrchAction.java:187` | GET | Standards-unit search |
| `RESULTS_120_OBJECTIVE_SEARCH.MAINLINE` | `Results120ObjectiveSearch.java:27` / `:1190` | Results120ObjectiveSearchBean | `Results120ObjectiveSearchAction.java:144` | GET | Objective-code search popup |
| `RESULTS_125_DAMAGE_AGENT_SRCH.MAINLINE` | `Results125DamageAgentSrch.java:28` / `:1198` | Results125DamageAgentSrchBean | `Results125DamageAgentSrchAction.java:132` | GET | Damage-agent search popup |
| `RESULTS_130_COMMENT_SUMMARY.MAINLINE` | `Results130CommentSummary.java:40` / `:1206` | Results130CommentSummaryBean | `Results130CommentSummaryAction.java:138` | GET | Comment summary |
| `RESULTS_131_COMMENT_LIST.MAINLINE` | `Results131CommentList.java:48` / `:1214` | Results131CommentListBean | `Results131CommentListAction.java:179`; `results/data/beans/Results325MilestonesCompositeBean.java:98` | GET | Comment list |
| `RESULTS_132_COMMENT_EDITOR.MAINLINE` | `Results132CommentEditor.java:52` / `:1222` | Results132CommentEditorBean | `Results132CommentEditorAction.java:164,196,238`; `Results325MilestonesCommentEditorAction.java:102`; `Results325MilestonesCompositeBean.java:120` | GET, SAVE, REMOVE | Add/edit/remove comment |
| `RESULTS_201_INBOX_SRCH.MAINLINE` | `Results201InboxSrch.java:55` / `:1230` | Results201InboxSrchBean | `Results201InboxSrchAction.java:364,405,409,535,593,602,743,757,831,887,896,996,1008,1053,1094,1316`; `Results310StockingStdsAction.java:495` (SUBMIT) | GET, ACCEPT, SUBMIT, APPROVE, REJECT, REMOVE, SAVE, EMAIL | Inbox search and submission workflow (accept, submit, approve, reject) |
| `RESULTS_206_STANDARDS.MAINLINE` | `Results206Standards.java:27` / `:1238` | Results206StandardsBean | `Results206StandardsAction.java:123,181,222` | GET, SAVE, REMOVE | Opening default standards selection |
| `RESULTS_210_AMALG_APP.MAINLINE` (`results_210_amalg_app`) | `Results210AmalgApp.java:64` / `:1552` | Results210AmalgAppBean | `Results210AmgAppAction.java:156,190,292,401` | GET, APPROVE, REJECT, EMAIL | Opening amalgamation approval |
| `RESULTS_301_OPENING_INQUIRY.MAINLINE` | `Results301OpeningInquiry.java:133` / `:1246` | Results301OpeningInquiryBean | `Results301OpeningInquiryAction.java:281,335,380,427` | GET, SAVE, REMOVE, CHANGE_STATUS | Opening tombstone view/edit/delete/status change |
| `RESULTS_302_ADD_OPENING.MAINLINE` | `Results302AddOpening.java:53` / `:1538` | Results302AddOpeningBean | `Results302AddOpeningAction.java:114` | SAVE | Create opening |
| `RESULTS_305_MULTI_TENURE.MAINLINE` | `Results305MultiTenure.java:73` / `:1254` | Results305MultiTenureBean | `Results305MultiTenureAction.java:194,254,296` | GET, SAVE, REMOVE | Opening ↔ cut block / tenure links |
| `RESULTS_310_STOCKING_STDS.MAINLINE` | `Results310StockingStds.java:84` / `:1262` | Results310StockingStdsBean | `Results310StockingStdsAction.java:316,450,609` | GET, AMENDMENT | Stocking standards (SU list) view; start amendment |
| `RESULTS_311_APP_VAR.MAINLINE` | `Results311AppVar.java:114` / `:1279` | Results311AppVarBean | `Results311AppVarAction.java:381,496,642,811,859,999,1310,1397` | SAVE_SU, REMOVE_SU, GET, SAVE, REMOVE, SAVE_COMMENT, CONVERT_LAYERS | Edit stocking standards on an opening (pre-approval / variance) |
| `RESULTS_311_SUB_LAYERS.MAINLINE` | `Results311SubLayers.java:48` / `:1295` | Results311SubLayersBean | `Results311AppVarAction.java:749,978` | GET | SU layers for 311 |
| `RESULTS_311_SUB_SPECIES.MAINLINE` | `Results311SubSpecies.java:41` / `:1287` | Results311SubSpeciesBean | `Results311AppVarAction.java:785,1063,1124,1186,1248` | GET, SAVE, REMOVE | SU layer species for 311 |
| `RESULTS_312_SS_AMEND_RQST.MAINLINE` | `Results312SsAmendRqst.java:114` / `:1303` | Results312SsAmendRqstBean | `Results312SsAmendRqstAction.java:341,428,511,678,720,762,901,1202`; `results/web/form/Results312SsAmendRqstForm.java:1390,1402,1414` | GET, GET_COMPARE, SAVE_SU, REMOVE_SU, SAVE, REMOVE, CONVERT_LAYERS | Stocking-standard amendment request |
| `RESULTS_312_SUB_LAYERS_AMD.MAINLINE` | `Results312SubLayersAmd.java:43` / `:1319` | Results312SubLayersAmdBean | `Results312SsAmendRqstAction.java:607,877` | GET | Amendment SU layers |
| `RESULTS_312_SUB_SPECIES_AMD.MAINLINE` | `Results312SubSpeciesAmd.java:36` / `:1311` | Results312SubSpeciesAmdBean | `Results312SsAmendRqstAction.java:643,964,1018,1078,1132` | GET, SAVE, REMOVE | Amendment layer species |
| `RESULTS_315_ACTIVITIES.MAINLINE` | `Results315Activities.java:75` / `:1327` | Results315ActivitiesBean | `Results315ActivitiesAction.java:307,381,436` | Sort, GET, REMOVE | Opening activity list |
| `RESULTS_316_DISTURB_RSLTS.MAINLINE` | `Results316DisturbRslts.java:92` / `:1335` | Results316DisturbRsltsBean | `Results316DisturbRsltsAction.java:245,302,352,440` | GET, SAVE, REMOVE, GET_DEFAULTS | Disturbance (harvest) results |
| `RESULTS_320_FOREST_COV_SUMM.MAINLINE` | `Results320ForestCovSumm.java:72` / `:1351` | Results320ForestCovSummBean | `Results320ForestCovSummAction.java:249` | GET | Forest cover summary list |
| `RESULTS_321_OPEN_FOREST_COV.MAINLINE` | `Results321OpenForestCov.java:106` / `:1359` | Results321OpenForestCovBean | `Results321OpenForestCovAction.java:278-281`; `Results321OpenForestCovEditAction.java:375-380,564`; `results/data/loader/ForestCoverStore.java:200,519` | GET | Forest cover polygon detail (save goes through §2.4) |
| `RESULTS_321_OPEN_FOREST_COV.GET_SU` | `Results321OpenForestCov.java:63` / `:1367` | ResultsSuCodesBean | `results/web/form/Results321OpenForestCovEditForm.java:715`; `ForestCoverStore.java:139` | – | SU ids for the forest-cover SU dropdown |
| `RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON` | `Results321OpenForestCov.java:70` / `:1574` | ForestCoverPolygonDataBean | `ForestCoverStore.java:370-373` | – | Write polygon to temp table `RESULTS_ACCUMU_POLYGON_TEMP` |
| `RESULTS_321_SUB_DAMAGE_AGENT.MAINLINE` | `Results321SubDamageAgent.java:29` / `:1383` | Results321SubDamageAgentBean | `Results321OpenForestCovAction.java:423-426`; `Results321OpenForestCovEditAction.java:609`; `ForestCoverStore.java:565` | GET | FC damage agents |
| `RESULTS_321_SUB_LAYER.MAINLINE` | `Results321SubLayer.java:29` / `:1375` | Results321SubLayerBean | same as above (`:587`, `ForestCoverStore.java:542`) | GET | FC layers |
| `RESULTS_321_SUB_NON_MAPPED.MAINLINE` | `Results321SubNonMapped.java:34` / `:1399` | Results321SubNonMappedBean | same (`:577`, `ForestCoverStore.java:531`) | GET | FC non-mapped areas |
| `RESULTS_321_SUB_SPECIES.MAINLINE` | `Results321SubSpecies.java:29` / `:1391` | Results321SubSpeciesBean | same (`:598`, `ForestCoverStore.java:553`) | GET | FC layer species |
| `RESULTS_325_MILESTONES.MAINLINE` | `Results325Milestones.java:79` / `:1407` | Results325MilestonesBean | `Results325MilestonesAction.java:238,307,348` | GET, undeclare, SAVE_ITEM | Milestone declarations |
| `RESULTS_329_FOREST_COVER_HIST.MAINLINE` | `Results329ForestCoverHist.java:68` / `:1416` | Results329ForestCoverHistBean | `Results329ForestCoverHistAction.java:211` | GET | Forest cover history |
| `RESULTS_330_LAND_STATUS.MAINLINE` | `Results330LandStatus.java:71` / `:1529` | Results330LandStatusBean | `Results330LandStatusAction.java:189` | GET | Land status summary |
| `RESULTS_335_SPMAP.MAINLINE` | `Results335Spmap.java:37` / `:1424` | Results335SpmapBean | `Results335SpmapAction.java:111 (get), :190 (put)` | – (no P_ACTION) | Site-plan map image (BLOB `P_MAP_IMAGE`) and header |
| `RESULTS_336_FC_HIST_MAP.MAINLINE` | `Results336Map.java:40` / `:1432` | Results336MapBean | `Results336MapAction.java:119, :198` | – | Forest cover map image (BLOB) |
| `RESULTS_337_ACTIVITY_MAP.MAINLINE` | `Results337ActivityMap.java:39` / `:1440` | Results337ActivityMapBean | `Results337ActivityMapAction.java:124, :194` | – | Activity treatment-unit map image |
| `RESULTS_341_ANNUAL_SILV_ACCOMP.MAINLINE` | `Results341AnnualSilvAccomp.java:46` / `:1448` | Results341AnnualSilvAccompBean | `Results341AnnualSilvAccompAction.java:144,200,272` | GET, SAVE, REMOVE | Annual silviculture accomplishments (non-opening activities) |
| `RESULTS_342_SP_FC_OVERLAY_MAP.MAINLINE` | `Results342SpFcOverlayMap.java:26` / `:1456` | Results342SpFcOverlayMapBean | `Results342SpFcOverlayMapAction.java:123, :150` | – | SP/FC overlay map GUIDs |
| `RESULTS_345_OPEN_AMALG.MAINLINE` | `Results345OpenAmalg.java:77` / `:1545` | Results345OpenAmalgBean | `Results345OpenAmalgAction.java:240,279` | SAVE, GET | Opening amalgamation request |
| `RESULTS_401_ATTACHMENTS.MAINLINE` | `Results401Attachments.java:77` / `:1464` | Results401AttachmentsBean | `Results401AttachmentsAction.java:203,329,379` | GET, SAVE, REMOVE | Opening attachments (BLOB `P_ATTACHMENT_DATA`) |
| `RESULTS_501_STDS_SRCH.MAINLINE` | `Results501StdsSrch.java:45` / `:1472` | Results501StdsSrchBean | `Results501StdsSrchAction.java:243` | GET | Standards regime search |
| `RESULTS_505_SUB_LAYERS.MAINLINE` | `Results505SubLayers.java:41` / `:1480` | Results505SubLayersBean | `Results505StdsProposalAction.java:348,553,592,656,786,874,971,1139` | GET, SAVE, REMOVE, CONVERT_LAYERS | Standards-regime layers |
| `RESULTS_505_SUB_SPECIES.MAINLINE` | `Results505SubSpecies.java:35` / `:1489` | Results505SubSpeciesBean | `Results505StdsProposalAction.java:362,374,748,836` | GET, SAVE | Standards-regime layer species |
| `RESULTS_510_ACTIVITY_MAINT.MAINLINE` | `Results510ActivityMaint.java:34` / `:1497` | Results510ActivityMaintBean | `Results510ActivityMaintAction.java:96,138` | GET, SAVE | Admin: activity base/technique/method xref maintenance |
| `RESULTS_610_EVENT_TRACK_HIST.MAINLINE` | `Results610EventTrackHist.java:39` / `:1505` | Results610EventTrackHistBean | `Results610EventTrackHistAction.java:172` | GET | Audit event history |
| `RESULTS_615_EVENT_TRACK_DET.MAINLINE` | `Results615EventTrackDet.java:42` / `:1513` | Results615EventTrackDetBean | `Results615EventTrackDetAction.java:107` | GET | Audit event detail |
| `RESULTS_COPY_STND_LAYER.MAINLINE` (`results_copy_stnd_layer`) | `ResultsCopyStndLayer.java:38` / `:1567` | ResultsCopyStndLayerBean | `Results505StdsProposalAction.java:615`; `Results312SsAmendRqstAction.java:809`; `Results311AppVarAction.java:913` | COPY | Copy a stocking layer between layers/regimes |
| `RESULTS_DISTRICT_OPTIONS.MAINLINE` | `ResultsDistrictOptions.java:35` / `:1150` | ResultsDistrictOptionsBean | `results/biz/OracleDistrictOptionsManager.java:40,103` | GET, SAVE | District options (gen. opening number, inbox e-mail), screen 515 |
| `RESULTS_INBOX_PREVIEW_PKG.MAINLINE` | `ResultsInboxPreviewPkg.java:42` / `:1559` | ResultsInboxPreviewPkgBean | `Results202PreviewCommentAction.java:87`; `Results210AmgAppAction.java:238` | GET, SAVE | Inbox "previewed" comment record |
| `RESULTS_MAP_VIEW.MAINLINE` (`Results_Map_View`) | `ResultsMapView.java:31` / `:679` | ResultsMapViewBean | `results/web/frame/ResultsForm.java:214,223` (key `POPULATE_FORM`; SP first, FC fallback) | – | Map extent for the MapView link |
| `RESULTS_XML_SUBMISSION.ACCUMULATE_LAYER` / `ACCUMULATE_NONMAP_AREA` / `ACCUMULATE_SPECIES` / `ACCUMULATE_DAMAGE` | `ResultsXMLSubmission.java:61,49,76,88` / `:1581,1588,1595,1602` | ForestCoverLayerDataBean, NonMappedAreaDataBean, SpeciesDataBean, DamageAgentDataBean | `ForestCoverStore.java:668,677,685,694` | – | Forest-cover save: write temp rows |
| `RESULTS_52_BGC_SEARCH.MAINLINE` | `results/data/pkgdefinitions/sil/Sil52BgcSearch.java:36` / `:525` | `sil/common/data/beans/Sil52BgcSearchBean` (sets `action`, not `p_action`) | `sil/common/web/action/Sil52BgcSearchAction.java:136,141` (through `SilAdapterAction`, path `/sil52BgcSearchAction`) | GET | BGC zone search popup |
| `RESULTS_56_OPEN_TEN_SRCH_V002.MAINLINE` | `results/data/pkgdefinitions/sil/Sil56OpenTenSrch.java:59` / `:561` | Sil56OpenTenSrchBean | `sil/common/web/action/Sil56OpenTenSrchAction.java:152` (subclassed by `results/web/action/Results56OpenTenSrchAction`) | GET | Opening/tenure search popup |
| `RESULTS_21_CLIENT_SEARCH.GET_CLIENT_SEARCH` | `results/data/pkgdefinitions/sil/PkgSil21ClientSearch.java:34` / `:442` | Sil21ClientSearchBean | `sil/common/web/action/Sil21ClientSearchAction.java:62` | – | Client search popup |
| `SIL_001_TENR_SRCH_V002.MAINLINE` | `.../pkgdefinitions/sil/Sil001TenrSrch.java:53` / `:390` | Sil001TenrSrchBean | `sil/common/web/action/Sil001TenureSearchAction.java:164` | GET | Tenure search |
| `SIL_002_MARK_SRCH_V002.MAINLINE` | `Sil002MarkSrch.java:56` / `:398` | Sil002MarkSrchBean | `Sil002MarkSrchAction.java:167` | GET | Timber mark search |
| `SIL_003_CUTBLK_SRCH_V002.MAINLINE` | `Sil003CtBlkSh.java:50` / `:406` | Sil003CtBlkShBean | `Sil003CtBlkShAction.java:172` | GET | Cut block search |
| `SIL_004_MGMT_SRCH_V002.MAINLINE` | `Sil004MgmtSrch.java:30` / `:414` | Sil004MgmtSrchBean | `Sil004MgmtSrchAction.java:123` | GET | Management unit search |
| `SIL_35_SILV_SYS_SRCH_V002.MAINLINE` | `Sil35SilvSysSrch.java:29` / `:571` | Sil35SilvSysSrchBean | `Sil35SilvSysSrchAction.java:132` (via SilAdapterAction) | GET | Silviculture system search |
| `SIL_67_ACTVTY_CODE_SEARCH_V002.MAINLINE` | `Sil67ActivityCodeSearch.java:30` / `:580` | Sil67ActivityCodeSearchBean | `Sil67ActivityCodeSearchAction.java:118` (via SilAdapterAction) | GET | Activity code search |
| `SIL_30_CLIENT_V002.FILL_CLIENT` | `.../sil/PkgSil30Client.java:70` / `:451` | Sil30ClientBean | `sil/common/ui/Sil30ClientDisplayField.java:242` | – | Acronym ↔ client number fill |
| `PKG_SIL30_CLIENT.GET_LOCATION` | `sil/common/data/pkgdefinitions/PkgSil30Client.java:71` / `:460` (lookup `ca.bc.gov.mof.sil.lookup.clientlocation`) | Sil30ClientLocationBean | `sil/common/ui/Sil30ValidatingClientDisplayField.java:96`, `ValidatingClientDisplayField.java:83` | – | Client location list/validation |
| `PKG_SIL30_CLIENT.GET_NURSERY` | same / `:470` (lookup `...nurserylocation`) | Sil30NurseryLocationBean | `Sil30ValidatingClientDisplayField.java:105` | – | Nursery location |
| `PKG_SIL31_REQUEST.VALIDATE_REQUEST_ID` | `PkgSil31Request.java:35` / `:480` | Sil31RequestBean | `sil/common/ui/Sil31RequestDisplayField.java` | – | SPAR request id validation |
| `PKG_SIL32_BEC.EDIT_BEC` | `PkgSil32Bec.java:36` / `:516` | Sil32BecBean | `sil/common/web/form/SilSampleSubSearchForm.java` only | – | BEC edit (effectively unused) |
| `SIL_52_BGC_SEARCH_V002.GET_BGC_SEARCH` | `.../sil/PkgSil52BgcSearch.java:33` / `:372` | Sil52BgcSearchBean | **Overridden** by `:525` (same data-class) | – | Dead mapping |
| `SIL_53_MGMT_UNIT_SEARCH_V002.GET_ORG_MGMT_UNIT_SEARCH` | `.../sil/PkgSil53OrgMgmtUnitSearch.java:29` / `:534` | Sil53OrgMgmtUnitSearchBean | `Sil53ManagementUnitSearchAction.java:83` | – | Org/management-unit search |
| `PKG_SIL54_NURSERY_SEARCH.GET_NURSERY_SEARCH` | `PkgSil54NurserySearch.java:32` / `:543` | Sil54NurserySearchBean | `Sil54NurserySearchAction.java:89` | – | Nursery search |
| `PKG_SIL55_REQUEST_KEY_SEARCH.GET_REQUEST_KEY_SEARCH` | `PkgSil55RequestKeySearch.java:63` / `:552` | Sil55RequestKeySearchBean | `Sil55RequestKeySearchAction.java:250` | – | SPAR request search |
| `PKG_SIL56_OPENINGTENURE_SEARCH.GET_OPENING_TENURE_SEARCH` | `PkgSil56OpeningtenureSearch.java:45` / `:382` | Sil56OpeningTenureSearchBean | `sil/common/data/lists/Sil56OpeningTenureSearchBeanList.java`, `SilSampleSubSearchForm` | – | Legacy opening/tenure search (likely unused) |
| `SIL_98_DFLT_CLIENT_LOCN_V001.GET_DEFAULT` / `SET_DEFAULT` / `GET_LOCATIONS` | `Sil98DefaultClientLocation.java:55` / `:599,598,600` | Sil98Get/Set/GetClientLocations beans | `sil/common/util/ClientLocationManager.java:46,89,132` | – | User's default client location |

#### 2.2 Direct-JDBC calls (`prepareCall`)

All of these are under `results/data/manager/` unless stated. The connection key is the string shown in `getConnection("…")`, usually identical to the procedure name.

| DB object | Call site (file:line) | Java entry points (callers) | Mode / notable params | Purpose |
|---|---|---|---|---|
| `RESULTS_505_STDS_PROPOSAL.GET` | `StandardsDataManager.java:172` | `results/biz/standards/StandardsManager.java:46,90` ← `Results505StdsProposalAction`, `Results311AppVarAction`, `Results312SsAmendRqstAction`, `Results201InboxSrchAction` | OUT err(4) + 5 cursors (regime, org units, clients, attachments, BGC zones) | Load standards regime |
| `RESULTS_505_STDS_PROPOSAL.SAVE` | `StandardsDataManager.java:288` | `StandardsManager.java:63` | IN/OUT id(1); err(21) | Save regime header |
| `RESULTS_505_STDS_PROPOSAL.COPY` | `:355` | `StandardsManager.java:82`; `Results505StdsProposalAction.java:505` | err(6) | Copy regime |
| `RESULTS_505_STDS_PROPOSAL.SUBMIT` | `:406` | `StandardsManager.java:109`; `Results505StdsProposalAction.java:531`; `Results201InboxSrchAction.java:461` | err(4) | Submit for approval |
| `RESULTS_505_STDS_PROPOSAL.REMOVE` | `:453` | `StandardsManager.java:123` | err(5) | Delete regime |
| `RESULTS_505_STDS_PROPOSAL.APPROVE` | `:848` | `StandardsManager.java:255`; `Results505StdsProposalAction.java:1169`; `Results201InboxSrchAction.java:699` | err(8) | Approve regime |
| `RESULTS_505_STDS_PROPOSAL.REJECT` | `:902` | `StandardsManager.java:272`; `Results505StdsProposalAction.java:1191`; `Results201InboxSrchAction.java:960` | err(9) | Reject regime |
| `RESULTS_505_STDS_PROPOSAL.GET_ATTACHMENT_BLOB` | `:501` | `StandardsManager.java:135,147` | OUT BLOB(3) | Download attachment |
| `RESULTS_505_STDS_PROPOSAL.GET_ATTACHMENT_BLOB_FOR_UPDATE` | `:558` | internal to `saveAttachment` (`:621`) | OUT BLOB(7) locator, written by stream | Lock/write attachment BLOB |
| `RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT` | `:622` | `StandardsManager.java:200`; `Results505StdsProposalAction.java:1039` | err(11) | Insert attachment row |
| `RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT` | `:688` | `StandardsManager.java:209` | err(7) | Delete attachment |
| `RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM` | `:739` | `StandardsManager.java:224`; `Results505StdsProposalAction.java:689` | err(13) | Add BGC zone to regime |
| `RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM` | `:798` | `StandardsManager.java:239` | err(6) | Remove BGC zone |
| fn `RESULTS_STANDARDS_LINKED_FSP(p_standards_regime_id)` | `StandardsDataManager.java:55` | `results/web/form/Results505StdsProposalForm.java:89` | returns VARCHAR boolean | Is regime linked to an FSP |
| fn `RESULTS_IS_DEFAULT_STANDARDS(p_standards_regime_id)` | `StandardsDataManager.java:95`; `SilvReliefApplicationDataManager.java:53` | **no callers** | – | Dead |
| fn `RESULTS_FSP_AMD_NUM(p_fsp_id)` | `StandardsDataManager.java:129`; `SilvReliefApplicationDataManager.java:87` | `Results505StdsProposalForm.java:274`; `results/utils/FSPLinks.java:53` | returns NUMBER | Latest FSP amendment number |
| `RESULTS_525_MAINTAIN_PROJECTS.GET` | `ProjectDataManager.java:53,154` | `results/biz/project/ProjectManager.java:116,121`; `Results520ProjectsSearchAction.java:141,152`; `Results525MaintainProjectAction.java:105` | err + project cursor + activities cursor (9 params) | Load silviculture project |
| `RESULTS_525_MAINTAIN_PROJECTS.SAVE` | `ProjectDataManager.java:500` | `ProjectManager.java:149` | 19 params | Save project |
| `RESULTS_525_MAINTAIN_PROJECTS.REMOVE` | `:568` | `ProjectManager.java:169` | 4 params | Delete project |
| `RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM` | `ActivityDataManager.java:522` | `results/biz/activity/ActivityManager.java:96` | 6 params | Update unit bid price of project activity |
| `RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM` | `ActivityDataManager.java:574` | `ProjectManager.java:192` | 5 params | Remove activity from project |
| `RESULTS_520_PROJECT_SEARCH.GET` | `ProjectDataManager.java:248` | `ProjectManager.java:212` | 16 params | Project search |
| `RESULTS_521_OPENING_PROJ_LIST.GET` | `ProjectDataManager.java:320` | `ProjectManager.java:229` | 42 params (tombstone scalars + cursor) | Projects for an opening |
| `RESULTS_317_MNT_ACT_RSLTS.GET` | `ActivityDataManager.java:126` | `Results317MntActRsltsAction.java:288` | IN/OUT `RESULTS_TOMBSTONE_OBJ`(1), ~42 VARCHAR OUT, OUT `RESULTS_PLANTING_STOCK_VAR`, err | Load activity treatment unit (results) |
| `RESULTS_317_MNT_ACT_RSLTS.SAVE` | `ActivityDataManager.java:290` | `Results317MntActRsltsAction.java:343` | IN tombstone STRUCT, IN planting-stock ARRAY (`:350`) | Save activity results |
| `RESULTS_317_MNT_ACT_RSLTS.REMOVE` | `ActivityDataManager.java:395` | `Results317MntActRsltsAction.java:381` | 7 params | Delete activity |
| `RESULTS_531_TRMT_REG_ACT.GET` | `TreatmentRegimeDataManager.java:113` | `results/biz/treatmentregime/TreatmentRegimeManager.java:130,168,256`; `Results531TreatmentRegimeDetailsAction.java:60`; `Results530TreatmentRegimeAction.java:123,157` | 6 params | Treatment regime + activities |
| `RESULTS_531_TRMT_REG_ACT.SAVE` | `ActivityDataManager.java:464` | `TreatmentRegimeManager.java:208`; `Results531TreatmentRegimeDetailsAction.java:189` | 12 params | Save regime activity |
| `RESULTS_531_TRMT_REG_ACT.COPY` | `TreatmentRegimeDataManager.java:302` | `TreatmentRegimeManager.java:241`; `Results531TreatmentRegimeDetailsAction.java:141` | 6 params | Copy regime activities to openings |
| `RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM` | `ActivityDataManager.java:625` | `TreatmentRegimeManager.java:226` | 4 params | Remove regime activity |
| `RESULTS_530_TREATMENT_REGIME.GET` | `TreatmentRegimeDataManager.java:49` | `TreatmentRegimeManager.java:101` | 3 params | Regimes for org unit |
| `RESULTS_530_TREATMENT_REGIME.SAVE` | `:188` | `TreatmentRegimeManager.java:157`; `Results530TreatmentRegimeAction.java:165` | 13 params | Save regime |
| `RESULTS_530_TREATMENT_REGIME.REMOVE` | `:251` | `TreatmentRegimeManager.java:186` | 4 params | Delete regime |
| `RESULTS_313_STOCKING_STD_HIS.GET` | `StandardsUnitDataManager.java:68` | `results/biz/standardsunit/StandardsUnitManager.java:41` ← `Results313StdsHistoryAction` | IN/OUT tombstone STRUCT(1), err, cursor of `RESULTS_STCKNG_EVENT_HIST_OBJ` | SU amendment history list |
| `RESULTS_314_STCKNG_STD_HIS_DET.GET` | `StandardsUnitDataManager.java:153` | `StandardsUnitManager.java:50` ← `Results314StdsHistoryDetailAction` | OUT tombstone(1), event base/compare (5,6), SU base/compare (7,8) STRUCTs | SU history detail compare |
| `RESULTS_310_STOCKING_STDS.GET_SU_LIST` | `StandardsUnitDataManager.java:290` | `Results310StockingStdsAction.java:219` | 3 params | SU id list |
| `RESULTS_108_FRPA_APP.GET_SILV_APP` | `SilvReliefApplicationDataManager.java:132` | `results/biz/silvreliefapplication/SilvReliefApplicationManager.java:47` ← `Results108FRPAAppAction` | 88 params (tombstone scalars + cursors) | Load s.108 application |
| `RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB` | `:365` | `SilvReliefApplicationManager.java:58,70` | OUT BLOB | Download attachment |
| `RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB_FOR_UPDATE` | `:428` | internal (`:516`) | BLOB locator | Write attachment content |
| `RESULTS_108_FRPA_APP.SAVE_ATTACHMENT` | `:498` | `SilvReliefApplicationManager.java:119`; `Results108FRPAAppAction.java:519` | 11 params | Insert attachment |
| `RESULTS_108_FRPA_APP.REMOVE_ATTACHMENT` | `:591` | `SilvReliefApplicationManager.java:128` | 7 params | Delete attachment |
| `RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER` | `ResultsForestCoverDataManager.java:99` | `Results320ForestCovSummAction.java:226` | (opening_id, user_id, err) | Delete all forest cover of opening |
| `RESULTS_320_FOREST_COV_SUMM.GET_IMAGE_GUID_LIST` | `ResultsForestCoverDataManager.java:137` | `Results320ForestCovSummAction.java:218` | cursor | Map image GUIDs (for deletion in the object store) |
| `RESULTS_320_FOREST_COV_SUMM.REMOVE_FC_WITH_LAYERS` | `ResultsForestCoverDataManager.java:55` | **no callers** | – | Dead |
| fn `RESULTS_GET_LATEST_IMAGE_ID(opening_id)` | `ResultsForestCoverDataManager.java:192` | `Results336MapAction.java:108`; `Results320ForestCovSummAction.java:174` | returns id, 0 if none | Latest FC map image id |
| fn `RESULTS_IS_CATEGORY_VIEWABLE(p_category_code)` | `ResultsViewableOpeningsDataManager.java:44` | `results/web/form/Results302AddOpeningForm.java:176` | VARCHAR boolean | Category list filter on Add Opening |
| fn `RESULTS_LAND_STATUS.GET_LAND_STATUS_DATE(opening_id)` | `OpeningDataManager.java:68,113` | `Results201InboxSrchAction.java:634`; `results/mapregen/ResultsMapImageHandler.java:67` (on caller connection) | returns DATE | Land-status date for map render |
| `RESULTS_CODE_LISTS.GET_ALL_ADMIN_ZONE` | `ResultsCodesManager.java:40` | `Results105ActivitySearchForm.java:313`; `Results520ProjectsSearchForm.java:175`; `Results525MaintainProjectForm.java:186` | cursor (not via packagemap) | All district admin zones |
| `RESULTS_601_BATCH_SCRIPT.MAINLINE` | `results/batch/DBProcTask.java:60` | batch (`BatchMain`/`NotificationTask`) | P_ACTION literal `GET_OVERDUE_AMLG_OPNS`; err + 5 cursors (amalgamations, amendments, FRPAs, standards regimes, submitted amendments) | Nightly overdue/notification e-mails |
| `RESULTS_601_BATCH_SCRIPT.GET_SUBMITTED_AMENDMENTS` | `DBProcTask.java:134` | batch daily | err + cursor | Daily submitted-amendment e-mail |

#### 2.3 `FunctionStore` / `ForestCoverStore` / `ResultsMapImageDAO` calls

| DB object | Call site | Params | Purpose / transaction |
|---|---|---|---|
| `RESULTS_MAP_BOUNDING_VALUES` (procedure, called as `{call results_map_bounding_values(?,..)}`) | `Results335SpmapAction.java:144`; `Results337ActivityMapAction.java:152` | IN p_opening_id NUMERIC, IN p_silv_map_category_code; OUT p_max_x, p_max_y, p_min_x, p_min_y | Map extent; key `POPULATE_FORM` |
| `RESULTS_FCMAP_BOUNDING_VALUES` | `Results336MapAction.java:149` | IN p_forest_cover_map_image_id NUMERIC; OUT max/min x/y | FC map extent |
| `RESULTS_AMAL_OPENING_OBJECT` | `Results201InboxSrchAction.java:1220`; `Results210AmgAppAction.java:533` | IN p_opening_id; OUT p_forest_file_id, p_cutting_permit_id, p_cut_block_id | Amalgamation e-mail details |
| `RESULTS_XML_SUBMISSION.CLEAR_TEMP_TABLES` | `ForestCoverStore.java:235` | none | Step 1 of FC save (same connection) |
| `RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA` | `ForestCoverStore.java:253` | 9 params (only 9 of the 10 declared in descriptor `ResultsXMLSubmission.java:100`; `p_user_is_ministry_ind` commented out at `:247`) + OUT p_error_message | Step 1b: submission header |
| `RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION` | `ForestCoverStore.java:284-291` | OUT cursor of error strings | Step 3: each row is shown as `results.web.usr.xml-submission.error` |
| `RESULTS_PROCESS_XML.PROCESS_FOREST_COVER` | `ForestCoverStore.java:477` | OUT cursor of error strings | Step 4: moves temp rows into FOREST_COVER* tables |
| `RESULTS_MAP_IMAGE.InitializeOpeningImage` | `results/mapregen/dao/ResultsMapImageDAO.java:23,159` ← `RenderAgentMessageSender.java:44` | (opening_id, user) + error params | Prep opening map image row before JMS render request |
| `RESULTS_MAP_IMAGE.InitializeFCImage` | `ResultsMapImageDAO.java:24,181` ← `RenderAgentMessageSender.java:75` | (opening_id, land_status_date, user) | Prep FC map image |
| `RESULTS_MAP_IMAGE.GetOpeningInfo` / `GetSUInfo` / `GetFCInfo` | `ResultsMapImageDAO.java:20-22,41,76,118` ← `RenderAgentMessageSender.java:51,52,63,64` | (opening_id) + cursor | Payload for render agent |
| `RESULTS_MAP_IMAGE.UpdateOMIRenderCompleteInd` / `UpdateFCMIRenderCompleteInd` | `ResultsMapImageDAO.java:25-26,203,226` | – | **Not called by the web app** (render agent side) |

Trigger chain for the map image calls: `ResultsMapImageHandler.processExhibitASpatial` is invoked from `Results311AppVarAction.java:437` and `Results312SsAmendRqstAction.java:365` (type "SP", using `store.getConnection()` of the uncommitted `put`), and from `ForestCoverStore.java:341` (type "FC").

#### 2.4 Forest-cover save sequence

`Results321OpenForestCovEditAction.java:451,526` → `ForestCoverStore.put` runs everything on one connection and one transaction:

1. `CLEAR_TEMP_TABLES`
2. `USER_SUBMISSION_DATA`
3. Per polygon `RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON`, then per NMA / layer / species / damage `RESULTS_XML_SUBMISSION.ACCUMULATE_*`. Each returns `P_ERROR_MESSAGE`. The layer call returns a new layer id that is passed to species and damage.
4. `RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION`
5. `RESULTS_PROCESS_XML.PROCESS_FOREST_COVER`
6. Map-image initialisation and JMS message
7. commit, or rollback on any error

Temp tables are listed at `ForestCoverStore.java:60-70`: `RESULTS_ACCUMU_POLYGON_TEMP`, `RESULTS_ACCUMU_NONMAP_TEMP`, `RESULTS_ACCUMU_LAYER_TEMP`, `RESULTS_ACCUMU_SPECIES_TEMP`, `RESULTS_ACCUMU_DAMAGE_TEMP`, `RESULTS_VAL_XML_SUBS_TEMP`, `RESULTS_PRO_XML_SUBS_TEMP`, `RESULTS_TOMBSTONE_TEMP`.

#### 2.5 Code lists

Two descriptors are in use:

- `RESULTS_CODE_LISTS` (`results/data/pkgdefinitions/ResultsCodeLists.java:253`). Source is in `database/ddl/pkg/RESULTS_CODE_LISTS.pks`; the table column below is **verified** from that body.
- `SIL_CODE_LISTS_V002` (`results/data/pkgdefinitions/sil/PkgSilCodeLists.java:330`). Not in this repo; the table column is inferred from the name.

Every procedure is `PROC(P_<x> IN OUT ref_cursor)` returning (code, description, effective_date, expiry_date), except where a filter IN parameter is shown. "Used by" lists the first literal references to the lookup-code. "none" means no string literal was found; the list may be unused or referenced through a constant.

**RESULTS_CODE_LISTS**

| Procedure | Lookup-code (packagemap line) | Table(s) in body | Used by |
|---|---|---|---|
| GET_SILV_BASE_CODE | results.lookup.baseCodes (719) | silv_base_code | Results105ActivitySearchForm:263, Results108FRPAAppForm:442, Results510ActivityMaintForm:124, Results120ObjectiveSearchForm:103 |
| GET_SILV_TECHNIQUE_CODE | results.lookup.techniqueCodes (727) | silv_technique_code | Results105/341/108/510 forms |
| GET_DN_TECHNIQUE_CODE | results.lookup.dnTechniqueCodes (735) | silv_activity_xref (DN base) | Results316DisturbRsltsForm:376 |
| GET_SILV_METHOD_CODE | results.lookup.methodCodes (743) | silv_method_code | Results105/341/108/510 forms |
| GET_SILV_ACT_MEASURE_CODE | results.lookup.activityMeasurementCodes (751) | silv_activity_measurement_code | Results510ActivityMaintForm:127 |
| GET_SILV_RES_OBJ_CD | results.lookup.resObjectiveCodes (759) | silv_reserve_objective_code | Results321OpenForestCovEditForm:269 |
| GET_OPEN_CATEGORY_CODE | results.lookup.categoryCodes (767) | open_category_code | Results105ActivitySearchForm:267, Results302AddOpeningForm:185-189 |
| GET_AGE_CLASS_CODE | results.lookup.ageClassCodes (775) | age_class_code | Results302AddOpeningForm:253, Results301OpeningInquiryForm:456 |
| GET_DISTURBANCE_CODE | results.lookup.disturbanceCodes (783) | disturbance_code | Results316DisturbRsltsForm:380 |
| GET_FOR_COV_LAY_CODE | results.lookup.forCovLayCodes (791) | forest_cover_layer_code | none |
| GET_HEIGHT_CLASS_CODE | results.lookup.heightClassCodes (799) | height_class_code | Results302AddOpeningForm:256, Results301OpeningInquiryForm:459 |
| GET_OPENING_STAT_CODE | results.lookup.openingStatCodes (807) | opening_status_code | Results132CommentEditorForm:172, Results201InboxSrchForm:282, Results131CommentListForm:189 |
| GET_AUDIT_ACTION_CODE | results.lookup.auditActionCodes (815) | results_audit_action_code | none |
| GET_RES_AUDIT_ACT_CD | results.lookup.resAuditActCodes (823) | results_audit_action_code | none |
| GET_SILV_COMM_SRC_CD | results.lookup.silvCommSrcCodes (831) | silv_comment_source_code | none |
| GET_SILV_COMM_TYP_CD | results.lookup.silvCommTypCodes (839) | silv_comment_type_code | none |
| GET_SILV_COMM_TYP_FILTER (IN P_SILV_COMM_SRC_CD) | results.lookup.silvCommTypCodesFiltered (847) | silv_comment_type_code (+xref) | Results131CommentListForm:170 |
| GET_SILV_CUT_PHASE_CD | results.lookup.silvCutPhaseCodes (855) | silv_cut_phase_code | Results316DisturbRsltsForm:379 |
| GET_SILV_DAM_AGEN_CD | results.lookup.silvDamAgenCodes (863) | silv_damage_agent_code | Results321OpenForestCovEditForm:275 |
| GET_SILV_FUND_SRCE_CD | results.lookup.silvFundSrceCodes (871) | silv_fund_srce_code | Results105/341/108/317 forms |
| GET_SILV_IMAGE_TYPE_CD | results.lookup.silvImageTypeCodes (879) | silv_image_type_code | none |
| GET_SILV_MAP_CATEG_CD | results.lookup.silvMapCategCodes (887) | silv_map_category_code | none |
| GET_SILV_MILE_TYPE_CD | results.lookup.silvMileTypeCodes (895) | silv_milestone_type_code | none |
| GET_SILV_OBJECTIVE_CD | results.lookup.silvObjectiveCodes (903) | silv_objective_code | Results105ActivitySearchForm:266, Results531TreatmentRegimeDetailsForm:100, Results317MntActRsltsForm:308 |
| GET_SILV_RESERVE_CD | results.lookup.silvReserveCodes (911) | silv_reserve_code | Results321OpenForestCovEditForm:268 |
| GET_SILV_SYSTEM_CD | results.lookup.silvSystemCodes (919) | silv_system_code | Results316DisturbRsltsForm:377 |
| GET_SILV_SYS_VAR_CD | results.lookup.silvSysVarCodes (927) | silv_system_variant_code | Results316DisturbRsltsForm:378 |
| GET_SILV_TREE_SP_CD | results.lookup.silvTreeSpCodes (935) | silv_tree_species_code | Results505/501/312/311 forms |
| GET_STATUTE_CD | results.lookup.regulationCodes (943) | silv_statute_code | Results505StdsProposalForm:476 |
| GET_SITE_CLASS_CD | results.lookup.siteClassCodes (951) | site_class_code | Results321OpenForestCovEditForm:270 |
| GET_SITE_INDX_SRC_CD | results.lookup.siteIndexSrcCodes (959) | site_index_source_code | Results321/302/301 forms |
| GET_STNDS_REG_STAT_CD | results.lookup.stndsRegStatCodes (967) | standards_regime_status_code | Results501StdsSrchForm:213 |
| GET_STOCKING_CLASS_CD | results.lookup.stockingClassCodes (975) | stocking_class_code | Results302/301 forms |
| GET_STOCKING_LAYER_CD | results.lookup.stockingLayerCodes (983) | stocking_layer_code | none |
| GET_STOCKING_STATUS_CD | results.lookup.stockingStatusCodes (991) | stocking_status_code | Results321/302/301 forms |
| GET_STOCKING_TYPE_CD | results.lookup.stockingTypeCodes (999) | stocking_type_code | Results321OpenForestCovEditForm:274 |
| GET_TREE_COV_PATT_CD | results.lookup.treeCovPattCodes (1007) | tree_cover_pattern_code | Results321OpenForestCovEditForm:272 |
| GET_TREE_SIZE_UNIT_CD | results.lookup.treeSizeUnitCodes (1015) | tree_size_unit_code | Results505/312/311 forms |
| GET_TREE_SPECIES_CD | results.lookup.treeSpeciesCodes (1023) | tree_species_code | Results321/302/301 forms |
| GET_TSA_NUMBER_CD | results.lookup.tsaNumberCodes (1031) | tsa_number_code | none |
| GET_TSB_NUMBER_CD | results.lookup.tsbNumberCodes (1048) | tsb_number_code | Results301OpeningInquiryForm:468 |
| GET_ADMIN_ZONE_ORG (IN P_ORG_UNIT_FILTER) | results.lookup.adminZoneCodes (1040) | silv_admin_zone | Results301OpeningInquiryForm:623 |
| GET_ORG_UNIT_FILTERED (IN P_ORG_UNIT_FILTER) | results.lookup.orgUnitFiltered (1521) | org_unit | Results505StdsProposalForm:473, Results515DistrictOptionsForm:181 |
| GET_FRPA_DISTURBANCE_LIST (IN P_OPENING_ID_FILTER) | results.lookup.frpaDisturbanceList (1088) | activity_treatment_unit | Results108FRPAAppForm:420 |
| GET_FOR_CVR_OBS_DATE (IN P_OPENING_ID_FILTER) | results.lookup.getForCvrObsDate (1096) | forest_cover, forest_cover_archive | Results108FRPAAppForm:421 |
| GET_BASE_TECH_METH_XREF | results.lookup.baseTechMethXref (1056) | silv_activity_xref | `results/taglib/SilvBaseTechMethFundFilterTag.java:32` |
| GET_BASE_TECH_METH_XREF_341 | results.lookup.baseTechMethXref.341 (1627) | silv_activity_xref | Results341AnnualSilvAccompForm:202, results341AnnualSilvAccomp.jsp:221 |
| GET_BASE_FUND_XREF | results.lookup.baseFundXref (1064) | silv_base_funding_xref | SilvBaseTechMethFundFilterTag:33 |
| GET_BASE_FUND_XREF_341 | results.lookup.baseFundXref.341 (1072) | silv_base_funding_xref | results341AnnualSilvAccomp.jsp:222 |
| GET_FISCAL_CD | results.lookup.fiscalCodes (1080) | derived fiscal years (`'F'||fiscal_year||…`) | Results341AnnualSilvAccompForm:206 |
| GET_SILV_SYS_VAR_PHASE_XREF | results.lookup.silvSysVarPhaseXref (1104) | silv_system_xref | SilvSystemVariantPhaseFilterTag:117 |
| GET_SILV_BASE_OBJECTIVE_XREF | results.lookup.silvBaseObjectiveXref (1112) | silv_base_objective_xref | SilvBaseTechMethFundFilterTag:242 |
| GET_STOCKING_STS_TYPE_XREF | results.lookup.stockingStatusTypeXref (1120) | stocking_status_type_xref | StockingStatusTypeFilterTag:118 |
| GET_PROJECT_STATUS_CODE | results.lookup.projectStatus (1128) | silv_project_status_code | Results520ProjectsSearchForm:100, Results525MaintainProjectForm:109 |
| GET_CREW_CONTRACT_HIRE_CODE | results.lookup.CrewHire (1635) | crew_contract_hire_code | Results525MaintainProjectForm:108 |
| GET_UNIT_BID_CODE | results.lookup.UnitBidCodes (1643) | unit_bid_code | Results525MaintainProjectForm:110 |
| GET_ALL_ADMIN_ZONE (direct JDBC, §2.2) | – | silv_admin_zone | ResultsCodesManager |

**SIL_CODE_LISTS_V002** (shared SIL schema; packagemap lines 7-291)

| Procedure | Lookup-code | Likely table | Used by |
|---|---|---|---|
| GET_ORG_UNIT_CODE_ONLY | sil.lookup.orgUnitCodeOnly | org_unit | none |
| GET_MGMT_UNIT_TYPE_CODE | sil.lookup.mgmtUnitTypeCode | mgmt_unit_type_code | Sil004MgmtSrchForm:69 |
| GET_DISTRICT_ORG_UNIT_CODE | sil.lookup.districtOrgUnitCode | org_unit (districts) | Results105/520/341/525 forms (9 refs) |
| GET_LAND_DISTRICT_CODE | sil.lookup.landDistrictCode | land_district_code | Sil002MarkSrchForm:413 |
| GET_MARK_STATUS_CODE | sil.lookup.markStatusCode | mark_status_code | Sil002MarkSrchForm:412 |
| GET_PRIMARY_ID_CODE | sil.lookup.primaryIdCode | (timber mark primary id) | Sil002MarkSrchForm:414 |
| GET_ORG_UNIT | sil.lookup.orgunit | org_unit | 27 refs (Results329/321/505 forms …) |
| GET_SILV_ADMIN_ZONE | sil.lookup.silvAdminZone | silv_admin_zone | Sil55/Sil56 forms |
| GET_BLOCK_STATUS | sil.lookup.blockStatus | block_status_code | Sil56OpenTenSrchForm:381, Sil003CtBlkShForm:414 |
| GET_OPEN_CATEGORY | sil.lookup.openCategory | open_category_code | Sil56OpenTenSrchForm:382 |
| GET_OPENING_STATUS | sil.lookup.openingStatus | opening_status_code | Sil56OpenTenSrchForm:383 |
| GET_RESPONSIBILITY | sil.lookup.responsibility | – | Sil56OpeningTenureSearchForm:60 |
| GET_ISIS_FUND_SRCE | sil.lookup.isisFundSrce | – | Sil56OpeningTenureSearchForm:61 |
| GET_REQUEST_TYPE, GET_INTENDED_USE, GET_SPR_REQUEST_STATUS, GET_SPR_TENURE, GET_SPAR_FUND_SRCE, GET_VEGETATION, GET_GENETIC_CLASS, GET_EXCEPTION_CAUSE, GET_SEEDLING_STOCK_TYPE, GET_SEEDLING_CONTAINER, GET_SEEDLING_STOCK_AGE, GET_SEED_PLAN_ZONE, GET_PLANTING_SEASON | sil.lookup.requestType … plantingSeason | SPAR code tables | Sil55RequestKeySearchForm:341-355 |
| GET_ORG_UNIT_FILTERED (IN P_ORG_UNIT_FILTER) | sil.lookup.orgUnitFiltered | org_unit | none |
| GET_SILV_BASE_CODE | sil.lookup.baseCodes | silv_base_code | Results520/525/521/313 forms |
| GET_TENURE_APP_TYPE_CODE | sil.lookup.tenureTypeCodes | tenure_app_type_code | Sil001TenureSearchForm:319 |
| GET_FILE_STATUS_CODE | sil.lookup.fileStatusCodes | (tenure file status) | none |
| GET_FILE_SOURCE_CODE | sil.lookup.fileSourceCodes | – | Sil001TenureSearchForm:320 |
| GET_FILE_CLIENT_TYPE_CODE | sil.lookup.fileClientTypeCodes | – | Sil001TenureSearchForm:321, Sil002MarkSrchForm:416 |
| GET_FILE_TYPE_CODE | sil.lookup.fileTypeCodes | – | none |
| GET_FILE_TYPE_FILTERED (IN P_TENURE_TYPE) | sil.lookup.filteredFileTypeCodes | – | Sil001TenureSearchForm:369, Sil002MarkSrchForm:461 |
| GET_FILE_STATUS_FILTERED (IN P_TENURE_TYPE) | sil.lookup.fileStatusFiltered | – | Sil001TenureSearchForm:370 |
| GET_SALVAGE_TYPE_CODE | sil.lookup.salvageTypeCode | salvage_type_code | Sil002MarkSrchForm:415 |

Declared in the descriptor but not mapped: `GET_ISIS_PRESC_STATUS`.

#### 2.6 Validation and lookup functions

All are called as `{ ? = call NAME(...)}`, returning VARCHAR, through `FunctionJDBCAdaptor`. The connection key is `"POPULATE_FORM"` unless noted.

**RESULTS functions** (descriptor `results/data/pkgdefinitions/ResultsCommonFunctions.java`, `setName(null)` at :118; source in `database/ddl/fnc`)

| Function (descr. line) | Arguments | Bean / packagemap line | Java callers | Notes |
|---|---|---|---|---|
| RESULTS_GET_ACT_XREF_ID (:49) | P_BASE, P_TECHNIQUE, P_METHOD | CheckActivityXrefIdBean / 607 | `results/web/form/Results108FRPAAppForm.java:321`, `Results341AnnualSilvAccompForm.java:106` | Validates base/technique/method combination |
| RESULTS_ACTIVITIES_EXIST (:56) | P_OPENING_ID | CheckActivityOpeningBean / 616 | none | Unused |
| RESULTS_VALIDATE_BGC (:21) | P_BGC_CODE, P_SUBZONE_CODE, P_VARIANT_CODE, P_PHASE_CODE, P_BEC_SITE_SERIES_CD, P_BEC_SITE_SERIES_PHASE_CD, P_BEC_SERAL | `sil/common/data/beans/CheckBgcBean` / 625 | `sil/common/validators/BecValidatorSet.java:100` | BEC validation on all BEC-entry screens |
| RESULTS_GET_BASE_OBJ_COUNT (:43) | P_BASE_CODE, P_OBJECTIVE_CODE | CheckResultsBaseObjectiveBean / 634 | none | Unused |
| RESULTS_VALID_LOT_SPECIES (:32) | P_LOT_NUMBER, P_VEGETATION_CODE | CheckResultsLotSpeciesBean / 643 | none | Unused |
| RESULTS_CHECK_LOT_NUMBER | – | CheckResultsLotNumberBean / 652 | none | **Broken mapping**: descriptor has no such entry (it has `RESULTS_GET_LOT_NUMBER` :38) |
| RESULTS_GET_CMT_TYPE_SRC_XREF (:73) | P_SILV_COMMENT_SOURCE_CODE, P_SILV_COMMENT_SOURCE_TYPE | CheckCommentTypeSourceBean / 661 | `Results131CommentListForm.java:56` | Validates comment type for source |
| RESULTS_VALID_BASE_FUND (:15) | P_BASE_CODE, P_FUND_SOURCE_CODE | CheckResultsBaseFundBean / 670 | `Results341AnnualSilvAccompForm.java:77` | Validates base/funding combination |
| RESULTS_GET_OPEN_CATEGORY (:79) | P_OPENING_ID | ResultsGetOpenCategoryBean / 687 | `results/biz/BaseButtonManager.java:134` | Button enablement |
| RESULTS_GET_OPEN_STATUS (:84) | P_OPENING_ID | ResultsGetOpenStatusBean / 696 | `Results310StockingStdsAction.java:424` | Minor amendment allowed only when the status is `APP` |
| RESULTS_GET_SP_SPATIAL_DATE (:89) | P_OPENING_ID | ResultsGetSpSpatialDateBean / 705 | none | Unused |
| RESULTS_GET_SILV_SYS_XREF_ID (:66) | P_METHOD_CODE, P_VARIANT_CODE, P_PHASE_CODE | CheckSilvSystemBean / 1141 | none | Unused |
| RESULTS_SET_EMAIL_SENT_IND (:95) | P_RESULTS_AUDIT_EVENT_ID, P_USER_ID, P_EMAIL_SENT_IND | ResultsSetAuditEmailSentBean / 1609 | `results/biz/EmailNotification.java:443` | Function with a side effect (flags audit event as e-mailed) |
| RESULTS_GET_BCTS_ORG_UNIT_NO (:61) | P_OPENING_ID | ResultsGetBctsOrgUnitBean / 1618 | `BaseButtonManager.java:102` | BCTS TSO user must match the opening's BCTS org unit |
| RESULTS_IS_BC_TIMBER_SALES (:107) | P_OPENING_ID | (no mapping; `ResultsIsBCTimberSalesBean`/adaptor exist) | none | Unused |
| RESULTS_GET_LOT_NUMBER (:38) | P_LOT_NUMBER | (no mapping) | none | Unused |

The direct-JDBC functions are listed in §2.2: `RESULTS_STANDARDS_LINKED_FSP`, `RESULTS_IS_DEFAULT_STANDARDS`, `RESULTS_FSP_AMD_NUM`, `RESULTS_GET_LATEST_IMAGE_ID`, `RESULTS_IS_CATEGORY_VIEWABLE`, `RESULTS_LAND_STATUS.GET_LAND_STATUS_DATE`.

**SIL functions** (descriptor `sil/common/data/pkgdefinitions/PkgSilCommonFunctions.java`, `setName(null)` at :233; shared SIL schema)

| Function (descr. line) | Arguments | Bean / packagemap line | Java callers |
|---|---|---|---|
| SIL_GET_USER_ORG_ROLLUP (:42) | P_USER_ORG_NO | SilGetUserOrgRollupBean / 304 | `sil/common/web/frame/SilUser.java:436`; `results/biz/BaseButtonManager.java:80` |
| SIL_GET_USER_REGION (:58) | P_USER_ORG_NO | SilGetUserRegionBean / 313 | `SilUser.java:463` |
| SIL_GET_ORG_DESC (:74) | P_USER_ORG_NO | SilGetOrgUnitBean / 322 | `Results314StdsHistoryDetailAction.java:146` |
| SIL_GET_CLIENT_NAME (:17) | P_CLIENT_NUMBER | SilGetClientNameBean / 331 | Many forms: Results105/108/110/301/305/310/317/401/501/505 forms, Sil56OpenTenSrchForm |
| SIL_GET_ORG_LEVEL (:92) | P_USER_ORG_NO | SilGetOrgLevelBean / 340 | `SilUser.java:268` |
| SIL_EDIT_FILE_ID (:140) | P_FOREST_FILE_ID | SilEditFileIdBean / 349 | `Sil002MarkSrchForm.java:155`, `Sil003CtBlkShForm.java:188,247` |
| SIL_EDIT_MANAGED_BY_FILE_CP (:110) | P_FOREST_FILE_ID, P_CP_ID | SilEditManagedByFileCpBean / 358 | `Sil002MarkSrchForm.java:154`, `Sil003CtBlkShForm.java:189,248` |
| SIL_GET_ROLLUP_REGION_NO (:66) | P_USER_ROLLUP_CODE | SilGetRollupRegionNoBean / 423 | `SilUser.java:472` |
| SIL_EDIT_MGMT_UNIT (:119) | P_MGMT_TYPE, P_MGMT_UNIT | SilEditMgmtUnitBean / 432 | `Sil001TenureSearchForm.java:181`, `Sil002MarkSrchForm.java:215` |
| SIL_GET_USER_TYPE (:33) | P_CLIENT_NUMBER, P_CLIENT_LOCN_CODE | SilGetUserTypeBean / 489 | `SilUser.java:424` |
| SIL_GET_SB_FUND_IND (:177) | P_FOREST_FILE_ID | SilGetSbFundInd / 498 | none |
| SIL_GET_SB_FUNDED_IND (:186) | P_FOREST_FILE_ID | SilGetSbFundedInd / 507 | none |

Declared but not mapped: `SIL_GET_CLIENT_ACRONYM`, `SIL_IS_APP_ENABLED`, `SIL_GET_ORG_UNIT_CODE`, `SIL_EDIT_TIMBER_MARK`, `SIL_EDIT_CUTBLOCK_ID`, `SIL_GET_REGION_NO`, `SIL_CHECK_USER_ORG_AUTHORITY`, `SIL_GET_ORG_UNIT_NO`, `SIL_GET_ORG_COAST_INTERIOR`, `SIL_GET_REGION_ORG_UNITS`, `SIL_VALIDATE_BGC`.

---

### 3. Oracle object types (STRUCT / ARRAY)

All are in schema `THE` and are used only by direct-JDBC managers. The framework path supports `ARRAY` only through `SqlArrayWrapper`, which no mapped bean uses.

| Type name | Java class (file:line) | Kind | Attributes (positional order) | Used in |
|---|---|---|---|---|
| `THE.RESULTS_TOMBSTONE_OBJ` | `results/db/struct/TombstoneFactory.java:37` (NUM_ATTRIBUTES=38) | STRUCT, IN and OUT | p_org_unit_no, p_opening_status_code, p_opening_status_desc, p_client_number, p_client_locn_code, p_client_name, p_opening_number_1..4, p_opening_id, p_licensee_opening_id, p_forest_file_id, p_cutting_permit_id, p_timber_mark, p_cut_block_id, p_exhibit_a_area, p_disturbance_gross_area, p_nar_area, p_forest_cover_area, p_new_org_unit_no, p_new_client_number, p_new_client_locn_code, p_new_opening_number_1..4, p_new_opening_id, p_new_licensee_opening_id, p_new_forest_file_id, p_new_cutting_permit_id, p_new_timber_mark, p_new_cut_block_id, p_user_is_ministry_ind, p_userid, p_user_client_number, p_user_client_locn_code, p_user_org_unit_no. `toBean` maps by attribute name through `SilBeanUtils.populateBeanFromOracleStruct`. | `RESULTS_317_MNT_ACT_RSLTS.GET/SAVE` (`ActivityDataManager.java:145,155,214`), `RESULTS_313_STOCKING_STD_HIS.GET` (`StandardsUnitDataManager.java:85,94,109`), `RESULTS_314_STCKNG_STD_HIS_DET.GET` (`:174,183,200`) |
| `THE.RESULTS_PLANTING_STOCK_OBJ` | `results/db/struct/PlantingStockFactory.java:66` (18 attrs) | STRUCT (array element) | activity_treatment_unit_id, results_ind, plant_rslt_seq_no, silv_tree_species_code, silv_tree_species_desc, number_planted, planted_no_beyond_xfer_limit, climate_based_seed_xfer_ind, bid_price_per_tree, seedlot_number, veg_lot_id, request_skey, item_id, revision_count, spar_request_id, seedling_container_code, seedling_stock_age_code, seedling_stock_type_code. Numeric strings have leading zeros stripped before binding (`:35-40`). | element of the array below |
| `THE.RESULTS_PLANTING_STOCK_VAR` | `results/db/array/PlantingStockArrayFactory.java:33` | VARRAY of RESULTS_PLANTING_STOCK_OBJ | – | OUT in 317 GET (`ActivityDataManager.java:199,260`), IN in 317 SAVE (`:350`) |
| `THE.RESULTS_STCKNG_EVENT_HIST_OBJ` | `results/db/struct/StockingEventStructWrapper.java:37` | STRUCT (OUT) | stocking_event_history_id, amendment_id, action_code, amendment_number, su_count, total_nar, submitted_by_userid, esf_submission_id, amendment_event_timestamp, approved_by_userid, approved_date, revision_count, opening_id, action_description (14 read; `NUM_ATTRIBUTES=23` declared) | 313 cursor rows; 314 OUT params 5, 6 |
| `THE.RESULTS_STCKNG_HIS_DETAILS_OBJ` | `results/db/struct/StandardsUnitStructWrapper.java:32` | STRUCT (OUT) | stocking_event_history_id, stocking_standard_unit_id, su_id, standards_regime_id, net_area, max_soil_disturbance, variance_ind, regen_delay_offset_yrs, regen_obligation_ind, no_regen_early_offset_yrs, no_regen_late_offset_yrs, free_growing_early_offset_yrs, free_growing_late_offset_yrs, amendment_rationale_comment, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count, standards_regime_name, expiry_date, standards_objective, geographic_description, bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series_cd, bec_seral, bec_site_series_phase_cd, **layers** (nested collection of RESULTS_STCKNG_LYR_ARC_OBJ) | 314 OUT params 7, 8 |
| `THE.RESULTS_STCKNG_LYR_ARC_OBJ` | `results/db/struct/StandardsLayerStructWrapper.java:32` | STRUCT (nested) | layer_id, layer_code, target_stocking, min_horizontal, min_preferred, min_post_spacing, max_post_spacing, max_coniferous, relative_height, tree_size_unit_code, residual_basal_area, min_stocking_standard, **species** (nested collection of RESULTS_STKNG_LYR_SPCS_ARC_OBJ; `results_stkng_lyr_spcs_arc_var` per `results/data/beans/StandardsLayerBean.java:419`) | inside HIS_DETAILS |
| `THE.RESULTS_STKNG_LYR_SPCS_ARC_OBJ` | `results/db/struct/StandardsSpeciesStructWrapper.java:31` | STRUCT (nested) | species_code, species_desc, min_height, preferred_ind | inside layer |

The nested collection type names for layers and species (other than the `..._var` hint) are not referenced in Java; they are read through `java.sql.Array.getArray()`.

---

### 4. Direct SQL, dead code and other findings

**Direct SQL**

- `ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,'` runs on every WebADE connection (`sil/webade/Application.java:179`).
- `select * from <temp table>` in `results/data/loader/TableDump.java:35-38`, debug only and never called.
- No other `prepareStatement`/`createStatement`/inline DML exists. All business reads and writes go through PL/SQL.

**Broken or dead mappings and descriptors**

- `CheckResultsLotNumberBean` → `RESULTS_CHECK_LOT_NUMBER` (`packagemap.xml:652`). `ResultsCommonFunctions` has no such descriptor, so `getProcedureDescriptor` returns null and the call would NPE. The bean is never used. A function `RESULTS_CHECK_LOT_NUMBER.FNC` does exist in ddl.
- `Sil99UserOrgDefaultBean` → `results.data.pkgdefinitions.sil.Sil99UserOrgDefault` (`packagemap.xml:589`). **Neither the bean nor the descriptor class exists.** The only caller is commented out (`sil/common/web/frame/SilUser.java:497-520`, comment mentions table `MOF_USER_ORG_DEFAULT`).
- Duplicate data-class `Sil52BgcSearchBean`: `packagemap.xml:372` (`SIL_52_BGC_SEARCH_V002.GET_BGC_SEARCH`) is overwritten by `:525` (`RESULTS_52_BGC_SEARCH.MAINLINE`). **The effective call is `RESULTS_52_BGC_SEARCH.MAINLINE`.**
- The forest-cover polygon is written with `RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON` (`packagemap.xml:1574`), **not** `RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON`. That descriptor (`ResultsXMLSubmission.java:16`) is unused. `P_GEOMETRY` is passed as VARCHAR.
- Descriptors with no packagemap entry:
  - `Results311SsAmendRqst` (`Results_311_Ss_Amend_Rqst`)
  - `Results210AmalgApp.GET_MILESTONE_INFORMATION`
  - `Results317MntActRslts` (the descriptor is mapped at `packagemap.xml:1343`, but `Results317MntActRsltsBean` is never instantiated; screen 317 uses `ActivityDataManager`)
  - `Results310SubLayer` (mapped at :1271, bean held by `Results310StockingStdsForm.java:176`, never executed)
  - all of `sil/common/data/pkgdefinitions/{PkgSilCodeLists (PKG_SIL_CODE_LISTS), PkgSil21ClientSearch, PkgSil52BgcSearch, PkgSil53OrgMgmtUnitSearch, Sil001..004, Sil35, Sil52, Sil56OpenTenSrch, Sil67}`, which are superseded by the `_V002` copies under `results/data/pkgdefinitions/sil/`
  - `PkgSil60BgcMaintDetails`/`PkgSil60BgcMaintenance` (`PKG_SIL60_*`): actions `Sil60*Action` exist with P_ACTION GET/GET_SITE_SERIES/SAVE/SAVE_SITE_SERIES/REMOVE/REMOVE_SITE_SERIES (`sil/common/web/action/Sil60BgcMaintDetailsAction.java:121-309`), but there is no packagemap entry and no struts mapping
  - `Sil25ResearchProjSrch` (`sil_25_research_proj_srch`): action exists (`Sil25ResearchProjSrchAction.java:131`, GET), no mapping
  - `CodePackageDescriptor` (`PKG_SPR_CODE_LISTS`)
- Functions mapped but never called: `RESULTS_ACTIVITIES_EXIST`, `RESULTS_GET_BASE_OBJ_COUNT`, `RESULTS_VALID_LOT_SPECIES`, `RESULTS_GET_SP_SPATIAL_DATE`, `RESULTS_GET_SILV_SYS_XREF_ID`, `SIL_GET_SB_FUND_IND`, `SIL_GET_SB_FUNDED_IND`.
- Direct-JDBC methods with no callers:
  - `isDefaultStandardsID` (both managers)
  - `ResultsForestCoverDataManager.removeForestCoverWithLayers` (`REMOVE_FC_WITH_LAYERS`)
  - `ActivityDataManager.getActivity`, whose body is commented out (`ActivityDataManager.java:57-118`, a `RESULTS_525_MAINTAIN_PROJECTS.GET` 7-param variant) and which returns an empty bean
- `RESULTS_MAP_IMAGE.UpdateOMIRenderCompleteInd`/`UpdateFCMIRenderCompleteInd` are defined in the DAO but not called by the web app.
- Unused infrastructure: `BlobBasicStore`/`BlobStoredProcedure`/`BlobDataAccessImpl` (two copies); `DBAction.handleDBMaintenance*`/`DBMaintenance`, which only wrappers in `ResultsAction`/`SilAction` reference; `DBBeanActionManager` (hard-coded `"EXPECTED_RECEIPT_CONT"`, a SPAR leftover).

**Objects not found in this repo's `database/ddl`**

- `RESULTS_56_OPEN_TEN_SRCH_V002` (no file).
- `RESULTS_320_FOREST_COV_SUMM.GET_IMAGE_GUID_LIST` is missing from `database/ddl/pkg/RESULTS_320_FOREST_COV_SUMM.PKS`. It is only in `scripts/4_36_00/00/ddl/pkg/RESULTS_320_FOREST_COV_SUMM.pks`, so use the newer script as the source of truth.
- All `SIL_*`, `PKG_SIL*`, `SIL_CODE_LISTS_V002` and `SIL_98_DFLT_CLIENT_LOCN_V001` objects are external, in the shared SIL schema.

**Behaviour a re-implementation must preserve**

1. Read-only calls (`store.get`) never commit. If a GET path performs DML in PL/SQL (e.g. audit), it is discarded when the connection closes. Whether uncommitted work is rolled back or committed on close depends on the WebADE pool wrapper/driver; this is not verifiable from this repo.
2. Writes through beans commit only when `P_ERROR_MESSAGE` is blank. **A `~W` warning in a bean-path save causes a rollback** when the action uses `parseToErrors(raw, errors)`, because every token is treated as an error. The managers instead commit when all tokens end in `~W`. Each action decides; check the per-screen sections.
3. Several screens call two packages on **one** connection before committing:
   - 311/312 save with map-image init
   - 201 SUBMIT after a 310 AMENDMENT is a separate store and commit
   - the forest-cover pipeline
4. Code lists are filtered client-side by effective/expiry dates, not in SQL; expired codes are still returned (`ExtCodeBean.isValid`).
5. Batch `RESULTS_601_BATCH_SCRIPT` uses a privileged action connection and does not commit.

---

### 5. Flat list of distinct PL/SQL objects invoked

Mapped or called objects only; dead descriptors listed in §4 are excluded except where marked `(dead)`. External SIL-schema objects are marked `[SIL]`.

```
PKG_SIL30_CLIENT.GET_LOCATION [SIL]
PKG_SIL30_CLIENT.GET_NURSERY [SIL]
PKG_SIL31_REQUEST.VALIDATE_REQUEST_ID [SIL]
PKG_SIL32_BEC.EDIT_BEC [SIL]
PKG_SIL54_NURSERY_SEARCH.GET_NURSERY_SEARCH [SIL]
PKG_SIL55_REQUEST_KEY_SEARCH.GET_REQUEST_KEY_SEARCH [SIL]
PKG_SIL56_OPENINGTENURE_SEARCH.GET_OPENING_TENURE_SEARCH [SIL]
RESULTS_105_ACTIVITY_SEARCH.MAINLINE
RESULTS_108_FRPA_AMENDMENTS.MAINLINE
RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB
RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB_FOR_UPDATE
RESULTS_108_FRPA_APP.GET_SILV_APP
RESULTS_108_FRPA_APP.MAINLINE
RESULTS_108_FRPA_APP.REMOVE_ATTACHMENT
RESULTS_108_FRPA_APP.SAVE_ATTACHMENT
RESULTS_110_STD_UNIT_SRCH.MAINLINE
RESULTS_120_OBJECTIVE_SEARCH.MAINLINE
RESULTS_125_DAMAGE_AGENT_SRCH.MAINLINE
RESULTS_130_COMMENT_SUMMARY.MAINLINE
RESULTS_131_COMMENT_LIST.MAINLINE
RESULTS_132_COMMENT_EDITOR.MAINLINE
RESULTS_201_INBOX_SRCH.MAINLINE
RESULTS_206_STANDARDS.MAINLINE
RESULTS_210_AMALG_APP.MAINLINE
RESULTS_21_CLIENT_SEARCH.GET_CLIENT_SEARCH
RESULTS_301_OPENING_INQUIRY.MAINLINE
RESULTS_302_ADD_OPENING.MAINLINE
RESULTS_305_MULTI_TENURE.MAINLINE
RESULTS_310_STOCKING_STDS.GET_SU_LIST
RESULTS_310_STOCKING_STDS.MAINLINE
RESULTS_311_APP_VAR.MAINLINE
RESULTS_311_SUB_LAYERS.MAINLINE
RESULTS_311_SUB_SPECIES.MAINLINE
RESULTS_312_SS_AMEND_RQST.MAINLINE
RESULTS_312_SUB_LAYERS_AMD.MAINLINE
RESULTS_312_SUB_SPECIES_AMD.MAINLINE
RESULTS_313_STOCKING_STD_HIS.GET
RESULTS_314_STCKNG_STD_HIS_DET.GET
RESULTS_315_ACTIVITIES.MAINLINE
RESULTS_316_DISTURB_RSLTS.MAINLINE
RESULTS_317_MNT_ACT_RSLTS.GET
RESULTS_317_MNT_ACT_RSLTS.REMOVE
RESULTS_317_MNT_ACT_RSLTS.SAVE
RESULTS_320_FOREST_COV_SUMM.GET_IMAGE_GUID_LIST
RESULTS_320_FOREST_COV_SUMM.MAINLINE
RESULTS_320_FOREST_COV_SUMM.REMOVE_FC_WITH_LAYERS (dead)
RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER
RESULTS_321_OPEN_FOREST_COV.ACCUMULATE_POLYGON
RESULTS_321_OPEN_FOREST_COV.GET_SU
RESULTS_321_OPEN_FOREST_COV.MAINLINE
RESULTS_321_SUB_DAMAGE_AGENT.MAINLINE
RESULTS_321_SUB_LAYER.MAINLINE
RESULTS_321_SUB_NON_MAPPED.MAINLINE
RESULTS_321_SUB_SPECIES.MAINLINE
RESULTS_325_MILESTONES.MAINLINE
RESULTS_329_FOREST_COVER_HIST.MAINLINE
RESULTS_330_LAND_STATUS.MAINLINE
RESULTS_335_SPMAP.MAINLINE
RESULTS_336_FC_HIST_MAP.MAINLINE
RESULTS_337_ACTIVITY_MAP.MAINLINE
RESULTS_341_ANNUAL_SILV_ACCOMP.MAINLINE
RESULTS_342_SP_FC_OVERLAY_MAP.MAINLINE
RESULTS_345_OPEN_AMALG.MAINLINE
RESULTS_401_ATTACHMENTS.MAINLINE
RESULTS_501_STDS_SRCH.MAINLINE
RESULTS_505_STDS_PROPOSAL.APPROVE
RESULTS_505_STDS_PROPOSAL.COPY
RESULTS_505_STDS_PROPOSAL.GET
RESULTS_505_STDS_PROPOSAL.GET_ATTACHMENT_BLOB
RESULTS_505_STDS_PROPOSAL.GET_ATTACHMENT_BLOB_FOR_UPDATE
RESULTS_505_STDS_PROPOSAL.REJECT
RESULTS_505_STDS_PROPOSAL.REMOVE
RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT
RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM
RESULTS_505_STDS_PROPOSAL.SAVE
RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT
RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM
RESULTS_505_STDS_PROPOSAL.SUBMIT
RESULTS_505_SUB_LAYERS.MAINLINE
RESULTS_505_SUB_SPECIES.MAINLINE
RESULTS_510_ACTIVITY_MAINT.MAINLINE
RESULTS_520_PROJECT_SEARCH.GET
RESULTS_521_OPENING_PROJ_LIST.GET
RESULTS_525_MAINTAIN_PROJECTS.GET
RESULTS_525_MAINTAIN_PROJECTS.REMOVE
RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM
RESULTS_525_MAINTAIN_PROJECTS.SAVE
RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM
RESULTS_52_BGC_SEARCH.MAINLINE
RESULTS_530_TREATMENT_REGIME.GET
RESULTS_530_TREATMENT_REGIME.REMOVE
RESULTS_530_TREATMENT_REGIME.SAVE
RESULTS_531_TRMT_REG_ACT.COPY
RESULTS_531_TRMT_REG_ACT.GET
RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM
RESULTS_531_TRMT_REG_ACT.SAVE
RESULTS_56_OPEN_TEN_SRCH_V002.MAINLINE
RESULTS_601_BATCH_SCRIPT.GET_SUBMITTED_AMENDMENTS
RESULTS_601_BATCH_SCRIPT.MAINLINE
RESULTS_610_EVENT_TRACK_HIST.MAINLINE
RESULTS_615_EVENT_TRACK_DET.MAINLINE
RESULTS_ACTIVITIES_EXIST (fn, mapped, unused)
RESULTS_AMAL_OPENING_OBJECT
RESULTS_CHECK_LOT_NUMBER (fn, broken mapping)
RESULTS_CODE_LISTS.GET_ADMIN_ZONE_ORG
RESULTS_CODE_LISTS.GET_AGE_CLASS_CODE
RESULTS_CODE_LISTS.GET_ALL_ADMIN_ZONE
RESULTS_CODE_LISTS.GET_AUDIT_ACTION_CODE
RESULTS_CODE_LISTS.GET_BASE_FUND_XREF
RESULTS_CODE_LISTS.GET_BASE_FUND_XREF_341
RESULTS_CODE_LISTS.GET_BASE_TECH_METH_XREF
RESULTS_CODE_LISTS.GET_BASE_TECH_METH_XREF_341
RESULTS_CODE_LISTS.GET_CREW_CONTRACT_HIRE_CODE
RESULTS_CODE_LISTS.GET_DISTURBANCE_CODE
RESULTS_CODE_LISTS.GET_DN_TECHNIQUE_CODE
RESULTS_CODE_LISTS.GET_FISCAL_CD
RESULTS_CODE_LISTS.GET_FOR_COV_LAY_CODE
RESULTS_CODE_LISTS.GET_FOR_CVR_OBS_DATE
RESULTS_CODE_LISTS.GET_FRPA_DISTURBANCE_LIST
RESULTS_CODE_LISTS.GET_HEIGHT_CLASS_CODE
RESULTS_CODE_LISTS.GET_OPENING_STAT_CODE
RESULTS_CODE_LISTS.GET_OPEN_CATEGORY_CODE
RESULTS_CODE_LISTS.GET_ORG_UNIT_FILTERED
RESULTS_CODE_LISTS.GET_PROJECT_STATUS_CODE
RESULTS_CODE_LISTS.GET_RES_AUDIT_ACT_CD
RESULTS_CODE_LISTS.GET_SILV_ACT_MEASURE_CODE
RESULTS_CODE_LISTS.GET_SILV_BASE_CODE
RESULTS_CODE_LISTS.GET_SILV_BASE_OBJECTIVE_XREF
RESULTS_CODE_LISTS.GET_SILV_COMM_SRC_CD
RESULTS_CODE_LISTS.GET_SILV_COMM_TYP_CD
RESULTS_CODE_LISTS.GET_SILV_COMM_TYP_FILTER
RESULTS_CODE_LISTS.GET_SILV_CUT_PHASE_CD
RESULTS_CODE_LISTS.GET_SILV_DAM_AGEN_CD
RESULTS_CODE_LISTS.GET_SILV_FUND_SRCE_CD
RESULTS_CODE_LISTS.GET_SILV_IMAGE_TYPE_CD
RESULTS_CODE_LISTS.GET_SILV_MAP_CATEG_CD
RESULTS_CODE_LISTS.GET_SILV_METHOD_CODE
RESULTS_CODE_LISTS.GET_SILV_MILE_TYPE_CD
RESULTS_CODE_LISTS.GET_SILV_OBJECTIVE_CD
RESULTS_CODE_LISTS.GET_SILV_RESERVE_CD
RESULTS_CODE_LISTS.GET_SILV_RES_OBJ_CD
RESULTS_CODE_LISTS.GET_SILV_SYSTEM_CD
RESULTS_CODE_LISTS.GET_SILV_SYS_VAR_CD
RESULTS_CODE_LISTS.GET_SILV_SYS_VAR_PHASE_XREF
RESULTS_CODE_LISTS.GET_SILV_TECHNIQUE_CODE
RESULTS_CODE_LISTS.GET_SILV_TREE_SP_CD
RESULTS_CODE_LISTS.GET_SITE_CLASS_CD
RESULTS_CODE_LISTS.GET_SITE_INDX_SRC_CD
RESULTS_CODE_LISTS.GET_STATUTE_CD
RESULTS_CODE_LISTS.GET_STNDS_REG_STAT_CD
RESULTS_CODE_LISTS.GET_STOCKING_CLASS_CD
RESULTS_CODE_LISTS.GET_STOCKING_LAYER_CD
RESULTS_CODE_LISTS.GET_STOCKING_STATUS_CD
RESULTS_CODE_LISTS.GET_STOCKING_STS_TYPE_XREF
RESULTS_CODE_LISTS.GET_STOCKING_TYPE_CD
RESULTS_CODE_LISTS.GET_TREE_COV_PATT_CD
RESULTS_CODE_LISTS.GET_TREE_SIZE_UNIT_CD
RESULTS_CODE_LISTS.GET_TREE_SPECIES_CD
RESULTS_CODE_LISTS.GET_TSA_NUMBER_CD
RESULTS_CODE_LISTS.GET_TSB_NUMBER_CD
RESULTS_CODE_LISTS.GET_UNIT_BID_CODE
RESULTS_COPY_STND_LAYER.MAINLINE
RESULTS_DISTRICT_OPTIONS.MAINLINE
RESULTS_FCMAP_BOUNDING_VALUES
RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION
RESULTS_FSP_AMD_NUM (fn)
RESULTS_GET_ACT_XREF_ID (fn)
RESULTS_GET_BASE_OBJ_COUNT (fn, mapped, unused)
RESULTS_GET_BCTS_ORG_UNIT_NO (fn)
RESULTS_GET_CMT_TYPE_SRC_XREF (fn)
RESULTS_GET_LATEST_IMAGE_ID (fn)
RESULTS_GET_OPEN_CATEGORY (fn)
RESULTS_GET_OPEN_STATUS (fn)
RESULTS_GET_SILV_SYS_XREF_ID (fn, mapped, unused)
RESULTS_GET_SP_SPATIAL_DATE (fn, mapped, unused)
RESULTS_INBOX_PREVIEW_PKG.MAINLINE
RESULTS_IS_CATEGORY_VIEWABLE (fn)
RESULTS_IS_DEFAULT_STANDARDS (fn, dead)
RESULTS_LAND_STATUS.GET_LAND_STATUS_DATE (fn)
RESULTS_MAP_BOUNDING_VALUES
RESULTS_MAP_IMAGE.GETFCINFO
RESULTS_MAP_IMAGE.GETOPENINGINFO
RESULTS_MAP_IMAGE.GETSUINFO
RESULTS_MAP_IMAGE.INITIALIZEFCIMAGE
RESULTS_MAP_IMAGE.INITIALIZEOPENINGIMAGE
RESULTS_MAP_IMAGE.UPDATEFCMIRENDERCOMPLETEIND (dead in web app)
RESULTS_MAP_IMAGE.UPDATEOMIRENDERCOMPLETEIND (dead in web app)
RESULTS_MAP_VIEW.MAINLINE
RESULTS_PROCESS_XML.PROCESS_FOREST_COVER
RESULTS_SET_EMAIL_SENT_IND (fn)
RESULTS_STANDARDS_LINKED_FSP (fn)
RESULTS_VALIDATE_BGC (fn)
RESULTS_VALID_BASE_FUND (fn)
RESULTS_VALID_LOT_SPECIES (fn, mapped, unused)
RESULTS_XML_SUBMISSION.ACCUMULATE_DAMAGE
RESULTS_XML_SUBMISSION.ACCUMULATE_LAYER
RESULTS_XML_SUBMISSION.ACCUMULATE_NONMAP_AREA
RESULTS_XML_SUBMISSION.ACCUMULATE_SPECIES
RESULTS_XML_SUBMISSION.CLEAR_TEMP_TABLES
RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA
SIL_001_TENR_SRCH_V002.MAINLINE [SIL]
SIL_002_MARK_SRCH_V002.MAINLINE [SIL]
SIL_003_CUTBLK_SRCH_V002.MAINLINE [SIL]
SIL_004_MGMT_SRCH_V002.MAINLINE [SIL]
SIL_30_CLIENT_V002.FILL_CLIENT [SIL]
SIL_35_SILV_SYS_SRCH_V002.MAINLINE [SIL]
SIL_53_MGMT_UNIT_SEARCH_V002.GET_ORG_MGMT_UNIT_SEARCH [SIL]
SIL_67_ACTVTY_CODE_SEARCH_V002.MAINLINE [SIL]
SIL_98_DFLT_CLIENT_LOCN_V001.GET_DEFAULT [SIL]
SIL_98_DFLT_CLIENT_LOCN_V001.GET_LOCATIONS [SIL]
SIL_98_DFLT_CLIENT_LOCN_V001.SET_DEFAULT [SIL]
SIL_CODE_LISTS_V002.GET_BLOCK_STATUS [SIL]
SIL_CODE_LISTS_V002.GET_DISTRICT_ORG_UNIT_CODE [SIL]
SIL_CODE_LISTS_V002.GET_EXCEPTION_CAUSE [SIL]
SIL_CODE_LISTS_V002.GET_FILE_CLIENT_TYPE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_FILE_SOURCE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_FILE_STATUS_CODE [SIL]
SIL_CODE_LISTS_V002.GET_FILE_STATUS_FILTERED [SIL]
SIL_CODE_LISTS_V002.GET_FILE_TYPE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_FILE_TYPE_FILTERED [SIL]
SIL_CODE_LISTS_V002.GET_GENETIC_CLASS [SIL]
SIL_CODE_LISTS_V002.GET_INTENDED_USE [SIL]
SIL_CODE_LISTS_V002.GET_ISIS_FUND_SRCE [SIL]
SIL_CODE_LISTS_V002.GET_LAND_DISTRICT_CODE [SIL]
SIL_CODE_LISTS_V002.GET_MARK_STATUS_CODE [SIL]
SIL_CODE_LISTS_V002.GET_MGMT_UNIT_TYPE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_OPENING_STATUS [SIL]
SIL_CODE_LISTS_V002.GET_OPEN_CATEGORY [SIL]
SIL_CODE_LISTS_V002.GET_ORG_UNIT [SIL]
SIL_CODE_LISTS_V002.GET_ORG_UNIT_CODE_ONLY [SIL]
SIL_CODE_LISTS_V002.GET_ORG_UNIT_FILTERED [SIL]
SIL_CODE_LISTS_V002.GET_PLANTING_SEASON [SIL]
SIL_CODE_LISTS_V002.GET_PRIMARY_ID_CODE [SIL]
SIL_CODE_LISTS_V002.GET_REQUEST_TYPE [SIL]
SIL_CODE_LISTS_V002.GET_RESPONSIBILITY [SIL]
SIL_CODE_LISTS_V002.GET_SALVAGE_TYPE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_SEEDLING_CONTAINER [SIL]
SIL_CODE_LISTS_V002.GET_SEEDLING_STOCK_AGE [SIL]
SIL_CODE_LISTS_V002.GET_SEEDLING_STOCK_TYPE [SIL]
SIL_CODE_LISTS_V002.GET_SEED_PLAN_ZONE [SIL]
SIL_CODE_LISTS_V002.GET_SILV_ADMIN_ZONE [SIL]
SIL_CODE_LISTS_V002.GET_SILV_BASE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_SPAR_FUND_SRCE [SIL]
SIL_CODE_LISTS_V002.GET_SPR_REQUEST_STATUS [SIL]
SIL_CODE_LISTS_V002.GET_SPR_TENURE [SIL]
SIL_CODE_LISTS_V002.GET_TENURE_APP_TYPE_CODE [SIL]
SIL_CODE_LISTS_V002.GET_VEGETATION [SIL]
SIL_EDIT_FILE_ID [SIL fn]
SIL_EDIT_MANAGED_BY_FILE_CP [SIL fn]
SIL_EDIT_MGMT_UNIT [SIL fn]
SIL_GET_CLIENT_NAME [SIL fn]
SIL_GET_ORG_DESC [SIL fn]
SIL_GET_ORG_LEVEL [SIL fn]
SIL_GET_ROLLUP_REGION_NO [SIL fn]
SIL_GET_SB_FUNDED_IND [SIL fn, mapped, unused]
SIL_GET_SB_FUND_IND [SIL fn, mapped, unused]
SIL_GET_USER_ORG_ROLLUP [SIL fn]
SIL_GET_USER_REGION [SIL fn]
SIL_GET_USER_TYPE [SIL fn]
```

Defined but not invoked (for the catalogue diff):

- `RESULTS_XML_SUBMISSION.ACCUMULATE_POLYGON`
- `RESULTS_210_AMALG_APP.GET_MILESTONE_INFORMATION`
- `RESULTS_311_SS_AMEND_RQST.MAINLINE`
- `RESULTS_310_SUB_LAYER.MAINLINE`
- `RESULTS_IS_BC_TIMBER_SALES`
- `RESULTS_GET_LOT_NUMBER`
- `SIL_52_BGC_SEARCH_V002.GET_BGC_SEARCH` (overridden)
- `PKG_SIL60_BGC_MAINTENANCE.MAINLINE`
- `PKG_SIL60_BGC_MAINT_DETAILS.MAINLINE`
- `SIL_25_RESEARCH_PROJ_SRCH.MAINLINE`
- `PKG_SIL_CODE_LISTS.*`
- `PKG_SPR_CODE_LISTS.*`
- `SIL_CODE_LISTS_V002.GET_ISIS_PRESC_STATUS`
- the 11 unmapped `SIL_*` functions listed in §2.6
- the non-`_V002` SIL search packages (`SIL_001_TENR_SRCH`, `SIL_002_MARK_SRCH`, `SIL_003_CUTBLK_SRCH`, `SIL_004_MGMT_SRCH`, `Sil_35_Silv_Sys_Srch`, `SIL_52_BGC_SEARCH`, `Sil_56_Open_Ten_Srch`, `Sil_67_Activity_Code_Search`, `pkg_sil21`/`52`/`53` under `sil/common`)

## Consolidated list of ambiguous rules and suspected legacy bugs

This list collects the ambiguities from the sections above; each section has the details and citations. For each item, decide explicitly whether the new app reproduces the legacy behaviour ("bug-compatible") or fixes it.

**Authorization and state**
- **Licensee ownership is not enforced in Java.** `BaseButtonManager.getOpeningSecurity` (`results/biz/BaseButtonManager.java:41`) returns *enabled* for a licensee whose client doesn't match the opening, so licensee write protection relies entirely on PL/SQL.
- **The key-changed test compares two keys with themselves.** `ResultsAction.performKeyChangedTest` compares the client number and opening part 1 with themselves (`ResultsAction.java:250`, `:254`), so changes to those two keys are never detected.
- **`Results317FieldManager` keeps the user in a static field.** Concurrent users can overwrite each other.
- **108 Save/Submit check the wrong permission.** They check the 325 Save permission, so UP users who hold 108 Save still see the buttons disabled.
- **Authorization depends on exact button labels.** "Reject" is missing from the action matrix, the 345 labels differ in case from the DB rows, and "Save Update" on 525 is missing.
- **Two versions of `getSaveEnabled` disagree.** Only the form version lets system admins bypass the ownership check.
- **Some checks never surface.** The no-roles and no-client/org validation errors are collected but never shown. `SIL_IS_APP_ENABLED` is mapped but never called.
- **Several target statuses are decided only in PL/SQL:** the initial status from 302, inbox Accept, AMENDMENT, standards Reject, and what happens to the old openings on amalgamation approve.
- **The role hierarchy ranks PREVIEW above UPDATE.**
- **Multi-row save on 201 treats a `~W` warning as failure** and rolls back.
- **325 can commit a milestone after its comment save failed.**
- **345 Submit saves through `store.get`**, a read call that doesn't commit itself.
- **131/132 compare status descriptions, not codes.**

**Validation**
- **18 message keys used by live code are missing from the bundle.** Among them are `sil.error.usr.required.field`, `results.web.error.usr.required.field`, `results.error.badFile` and `sil.web.error.usr.searchempty`. A missing key renders as `System Error. Contact Support.<key>,<params>`.
- **Tombstone minimum-criteria set:**
  - It checks opening part 2 twice and never checks part 3.
  - "Opening is mandatory." can fire even when Opening Id alone meets the minimum criteria.
- **Validators that never run:**
  - 317 and 321-edit install validators that their `validate()` overrides never call.
  - 521 uses field names without the `p_` prefix.
  - 531's duplicate-activity check compares object identity, so it never fires.
- **317:**
  - "Total Stems per Ha" is required only when the base is `PS`, although the comments say pruning is `PR`.
  - Number Planted is required on every row.
  - The NAR-based caps are skipped when NAR is blank.
  - Lot numbers are padded before they are validated.
- **Message text doesn't match the code:**
  - 105's date labels are inverted.
  - `searchCriteriaRequired` says "two criteria" but the code requires one.
  - Sil003's managed-by message has its arguments inverted.
  - The 311/312 no-regen fields are labelled "(Freegrow)".
  - 321 says ReEntry year is "1-character" but the check is 4 digits.
- **325:** a comment says the declared date must be ≥ today, but the code enforces ≤ today.
- **311 and 312 differ:** their regen-required conditions differ, and their rationale limits differ (1950 vs 2000).
- **316 compares dates as strings.** 531's "today" is captured when the form is first set up.
- **Objective-code duplicates:** case-sensitive in 317, case-insensitive in 531.
- **Some lookup validators have no `packagemap.xml` mapping:** timber mark, cut block and lot number. They probably fail at runtime with a System Exception.

**Data mapping**
- **The repo's DDL is older than production.** `RESULTS_PLANTING_STOCK_OBJ` has 17 attributes in the repo, but Java sends 18 (`CLIMATE_BASED_SEED_XFER_IND`). Verify both this type and the stocking-event wrapper against the live DB.
- **Names differ between Java and the columns:** BEC_SITE_SERIES_PHASE_CD vs `BEC_SITE_TYPE`, org unit vs `OPENING.ADMIN_DISTRICT_NO`, and regulation vs `SILV_STATUTE_CODE`.
- **`ActivityBean.activityUnitId` is overloaded.** It holds either an activity treatment unit ID or a treatment-regime activity ID, depending on the screen.

**Calculations, integrations and batch**
- **Unparseable NAR on 335.** The screen shows the literal text "Number Format Exception".
- **`getFreeGrowArea()` is hard-coded to 50.01** and appears to be dead code.
- **Forest cover delete order.** S3 images are deleted before the DB delete, so a failed delete leaves the images gone.
- **A failed S3 upload is ignored** while the DB row still commits.
- **The amalgamation JMS message is sent before the commit.**
- **`ACCUMULATE_LAYER` errors are never checked.** In addition, `Layer.index` is never set.
- **Map viewer extent order.** Screen 525 sends the extent in reversed order.
- **`tasks.xml` scheduling.** The job is configured to run once, starting in 2006. In practice it fires once per application start, and the design relies on a daily restart.
- **`DBProcTask` uses static lists** that are never cleared between runs.
- **The batch job never commits.**
