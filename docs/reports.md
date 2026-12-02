# Reports (in-process JasperReports)

Legacy RESULTS ran its reports and CSV extracts on the shared NRS JasperReports Server (**JCRS**,
folder `/JCRS/RESULTS/Reports`, opened from menu *Reports > JCRS Reports*), and RESULTS301's
"Opening Summary Report" link opened the JCRS *Opening Details* report for the current opening
(docs/legacy/screens.md "R Reports and printables"). The new application generates the same reports
**inside the backend** with JasperReports 6.21.5, as the sister apps nr-hbs and nr-fsp-new do; the
SQL approach follows nr-fta (plain SQL in the JRXML). JCRS is no longer used: there is no JCRS URL to
configure.

## Rules

1. **No PL/SQL.** Every legacy JRXML called a report procedure (`{call RSLTRPT_...}`,
   `SQRL_RSLT_RPT_PKG_M...`) returning a cursor. Each port rewrites the procedure's logic (and the
   scalar helper functions it calls) as **plain SQL in the JRXML** (`<queryString language="sql">`)
   against the THE tables and views, reproducing its columns, filters, ordering, labels and quirks.
   Built-in Oracle functions are fine; packages, procedures and PL/SQL functions are not.
   `ReportTemplatesTest` refuses a non-`sql` query language, a `{call`/`BEGIN` query, and a
   `java.sql.ResultSet` (cursor) parameter.
2. **No unsafe SQL text substitution.** Bind values with `$P{}`; multi-select lists with
   `$X{IN, column, P_X}` on a `java.util.Collection` parameter (replaces the legacy
   `SQRL_*_HUB_FUNC_PKG` comma-list splitting). The only `$P!{}` allowed is an **OPERATOR** prompt,
   which the engine whitelists (`=`, `<`, `<=`, `>`, `>=`, legacy `lov_operators`).
3. **Java expressions** (`language="java"` on every JRXML); no Groovy.
4. **Same report.** Layout, labels, columns and fonts stay as legacy. `Arial` is Liberation Sans
   (`fonts/arial.xml`, a JasperReports font extension, as nr-fta); `DejaVu Sans` (the CSV
   layouts) comes from `jasperreports-fonts`. Both are embedded in the PDF.
5. **Port the version the legacy menu linked** (the table at the end), not the unlinked 2021
   multi-select variants (`RDD009_PDF`/`_CSV`, `RSLTActivity02_...`).

## Engine

| Piece | What it does |
|---|---|
| `report/ReportCatalog` | Reads every `reports/results/<id>/report.json` at startup (Jackson 3) into an immutable catalog; validates it. An invalid report is logged and skipped at startup; the unit test fails on it. |
| `report/ReportService` | Compiles (and caches) each report; fills it on a connection of the application datasource; exports PDF or CSV; serves prompt choices. |
| `report/ReportParameterConverter` | Request prompt values → fill parameters, by prompt type and the JRXML parameter's class. |
| `report/ReportCaller` | Identity parameters from the access token (never the request). |
| `controller/v1/ReportController` | The endpoints below. |

- **Compile.** On first use (and in the background after startup, `results.reports.warm-compile`;
  errors are logged, never fatal) the main JRXML is compiled and cached; the report's subreports and
  every `_shared/*.jrxml` are compiled to `.jasper` files in `<work-dir>/<id>/`, and `_images/` is
  copied to `<work-dir>/_images/`. `results.reports.work-dir` (`REPORTS_WORK_DIR`) defaults to
  `${java.io.tmpdir}/results-reports`; on OpenShift it is `/temp/results-reports` on the `/temp`
  emptyDir (the root file system is read-only).
- **Fill.** One pooled connection, marked read-only (every query is a SELECT); JDBC query timeout
  `results.reports.query-timeout-seconds` (240, the route times out at 300); fetch size 500; a
  swap-file virtualizer in the work dir so large extracts don't fill the heap; at most
  `results.reports.max-concurrent` fills at once (2), later runs wait up to
  `results.reports.queue-timeout-seconds` (60) and then get 503. A run with no pages is refused
  with JCRS's "The report is empty." (422).
- **Export.** PDF through the default exporter (OpenPDF). CSV through `JRCsvExporter` with its
  defaults (`,` between fields, newline between records, UTF-8): no legacy JRXML set CSV export
  properties, so JCRS used the same defaults. HTML (JCRS's on-screen view) is not offered.

### Endpoints

| Endpoint | Purpose |
|---|---|
| `GET /api/v1/results/reports` | The catalog: `id`, `title`, `group`, `formats`, `legacyLocation`, `prompts` (`name`, `label`, `type`, `multi`, `required`, `defaultValue`), without the option SQL. |
| `GET /api/v1/results/reports/{id}/prompts/{name}/options` | `[{value, label}]` for a LIST (its SQL, run with no binds, or its static list) or OPERATOR prompt. Cached 5 minutes (`reportOptions`). |
| `POST /api/v1/results/reports/{id}` `{format: "PDF"\|"CSV", parameters: {NAME: value}}` | Runs and downloads `<id>.pdf` / `<id>.csv` (`Content-Disposition: attachment`). `format` defaults to the report's first. |
| `GET /api/v1/results/openings/{openingId}/summary-report` | RESULTS301 "Opening Summary Report": runs `opening_summary_4` as PDF with `p_opening_id` and `p_dist_num` (the admin district), the prompts legacy put on the JCRS URL, after the screen's view check. 404 until `opening_summary_4` is in the catalog; the screen hides the button until then. |

Errors: unknown report or prompt 404; prompt problems **400** in the business-rule shape
(`subErrors[]` with the legacy key, `field` = prompt name and the legacy text: "{label} is
required.", "{label} must be numeric.", "{label} must be a valid date in the format YYYY-MM-DD.",
"Invalid {label}."); a template or database failure 500 with a generic message (logged in full).

### Security

`@PreAuthorize(ResultsAuthorities.MINISTRY_REPORTS)` on the catalog, options and run endpoints: any
main role (`RESULTS_VIEW_ONLY` and above) **and an IDIR (ministry) sign-in**; the menu and route guard
hide the page from BCeID users the same way. Licensees are refused because none of the 31 legacy
report procedures scoped rows to the caller's clients, so a licensee would see every client's data
(user decision, 2026-12-01). Licensees keep RESULTS301's Opening Summary Report,
which checks its WebADE button action `RESULTS301OPENINGINQUIRYACTION/Summary Report` and that the
user may view the opening.

Why: legacy put *Reports > JCRS Reports* in the menu for every signed-in user
(`nr-results/source/ear/src/main/webapp/javascript/menuLinks.js`, `Menu8`, no role check; the
link is `jcrs-report-url` from `web.xml`), and docs/legacy/screens.md's role table lists Reports for
`RESULTS_VIEW_ONLY` and `RESULTS_REPORTING`; it was not a WebADE action, so the ACTION_LNK matrix
has no grant for it. JCRS's own folder permissions are not in the JCRS export
(`source/jasper-server`). Project-only roles (`RESULTS_PROJECT_VIEW`/`_UPDATE`) are refused,
because nothing shows they could reach JCRS. What a licensee sees *inside* a report is the report
query's business: the engine still passes `P_USER_CLIENTS` and `P_IS_MINISTRY`, which no ported
report uses (none of the legacy procedures did).

## Layout (the contract a report port fills)

```
backend/src/main/resources/reports/results/
  _shared/RSLTRPT_HEADER.jrxml             JCRS Jrxml/ title bands, ported (plain SQL)
  _shared/RSLTRPT_HEADER_landscape.jrxml
  _images/BC_Govt_Logo.png, gov3_bc_logo.png, logo_flnro, results_bc_logo, results_bc_logo2.jpg   (JCRS Images/, names kept)
  <ID>/report.json
  <ID>/<ID>.jrxml                          main report
  <ID>/<SUB>.jrxml                         its subreports
```

`<ID>` is the legacy unit name without `.rpt` (letters, digits, `_`, `-`), equal to the folder name
and `report.json`'s `id`; it is the URL id and the download file name. Folders starting with `_` are
not reports.

```json
{
  "id": "RDD001", "title": "RSLTExtract01 - CSV - Opening Report", "group": "Extracts",
  "formats": ["CSV"], "main": "RDD001.jrxml", "subreports": [],
  "legacyLocation": "JCRS/RESULTS/Reports/RDD001",
  "prompts": [
    {"name": "P_ORG_UNIT", "label": "Org Unit Multi", "type": "LIST", "multi": true, "required": true,
     "options": {"sql": "SELECT org_unit_no, org_unit_code || ' - ' || org_unit_name FROM the.org_unit ORDER BY 2"}},
    {"name": "P_INCLUDE_TSB", "label": "Include all associated Timber Supply Blocks Ind", "type": "LIST",
     "required": true, "default": "N",
     "options": {"values": [{"value": "Y", "label": "Yes"}, {"value": "N", "label": "No"}]}},
    {"name": "P_FROM_DATE", "label": "Disturbance Start From Date (YYYY-MM-DD)", "type": "DATE"},
    {"name": "P_LICENCE", "label": "License Number", "type": "TEXT"},
    {"name": "P_SI_OPERATOR", "label": "Site Index Operator", "type": "OPERATOR", "required": true, "default": ">="}
  ]
}
```

- `formats`: `PDF` and/or `CSV`, the first is the default. `main`, `subreports`: file names in the
  folder. `group`: the heading on the Reports page. Prompts are listed in legacy input-control order,
  with the legacy labels; `multi` and `required` default to false.
- `default` (optional): the legacy input control's default, used when a request leaves the prompt
  out or blank (a comma list for a multi LIST). RESULTS301 runs `opening_summary_4` with only
  `p_opening_id`/`p_dist_num`, so that report's required indicator prompts need defaults.
- Request values that are not prompts of the report are ignored (legacy URLs carried extras such as
  `p_dist_num`).

### Prompts

| `type` | Input (Reports page) | Value passed to the fill |
|---|---|---|
| `TEXT` | text box | `String` (a number if the parameter is numeric); blank = null |
| `NUMBER` | text box | converted to the parameter's class (`Integer`, `Long`, `BigDecimal`, `Double`...; `String` keeps the text) |
| `DATE` | date picker, `YYYY-MM-DD` | `java.util.Date` (local midnight) by default; `java.sql.Date`, `Timestamp`, `LocalDate` or `String` (ISO) if the parameter is declared so |
| `BOOLEAN` | Yes/No select | `Boolean` for a Boolean parameter, otherwise `"Y"`/`"N"` |
| `LIST` | single: combo box; `multi`: filterable multi-select | single: as TEXT; multi: a `java.util.List` of the parameter's `nestedType` (default `String`) for `$X{IN}`; an empty selection is an empty list (`$X{IN}` then matches everything) |
| `OPERATOR` | select (legacy `lov_operators` labels) | the operator `String`, only `=` `<` `<=` `>` `>=`: the one value a JRXML may paste with `$P!{}` |

`options` (LIST only) is exactly one of `sql` (the legacy `Input_Controls/Queries` query as plain
SQL: value in column 1, label in column 2; no binds, no `;`) or `values` (a static legacy list
such as `lov_Yes_No`; requested values must be in it).

### Engine-supplied parameters

Declare only the ones a JRXML uses (`isForPrompting="false"`); a prompt can't use these names, so a
request can't set them.

| Parameter | Class | Value |
|---|---|---|
| `SUBREPORT_DIR` | `String` | `<work-dir>/<id>/`: the report's compiled subreports and the `_shared` ones |
| `SUBREPORT_EXT` | `String` | `.jasper` |
| `IMAGE_DIR` | `String` | `<work-dir>/_images/` |
| `P_USER_ID` | `String` | the caller's legacy user id, `IDIR\JSMITH` / `BCEID\x` (`RequestUtil.getCurrentAuditUserId()`, the value RESULTS writes to audit columns), replacing `$P{LoggedInUser}.getUsername()` |
| `P_USER_CLIENTS` | `java.util.Collection` | the caller's forest client numbers (`String`); empty for a ministry user |
| `P_IS_MINISTRY` | `Boolean` | legacy `isMinistryUser` (`RequestUtil.isMinistryUser()`) |
| `P_MAPVIEW_URL` | `String` | MapView base URL for report map links, replacing `CRS_GET_MAPVIEW_URL('1','RESULTSRPT')` / `RSLT_REPORT_PACKAGE.p_mapview_url_base`: `results.mapview.url` (`MAPVIEW_URL`), else the legacy `REPORT_GROUP_PARAMETER` row (read once), else `""`. Set only for reports that declare it. |

In a JRXML: `<subreportExpression>$P{SUBREPORT_DIR} + "RSLTRPT_HEADER_landscape" + $P{SUBREPORT_EXT}</subreportExpression>`
with `<connectionExpression>$P{REPORT_CONNECTION}</connectionExpression>`, and
`<imageExpression>$P{IMAGE_DIR} + "BC_Govt_Logo.png"</imageExpression>`. Replace the legacy
`repo:` URIs and the `SUBREPORT_DIR` default (`($P{REPORT_CONTEXT} != null) ? "repo:" : "I:\\..."`)
this way, and drop `LoggedInUser` (a JasperServer class) for `P_USER_ID`.

## Adding a report

1. Create `backend/src/main/resources/reports/results/<ID>/` with the JCRS JRXML(s)
   (`Reports/<UNIT>_files/*.data` in `nr-results/source/jasper-server/.../JCRS/RESULTS`), renamed
   `.jrxml`, and a `report.json` from the unit's input controls (`Reports/<UNIT>.xml`,
   `Input_Controls/`, `Input_Controls/Queries`, `Input_Controls/Lists`).
2. Convert the JRXML: procedure call → plain SQL (rules above); `language="java"`; JCRS-only
   constructs → engine parameters; cite the legacy procedure (nr-mof-db file) in a JRXML comment.
3. Run the template test (it compiles every `reports/results/**/*.jrxml`, validates every
   `report.json`, checks the hard rules and that each prompt is a parameter of the main report of a
   fitting class). Use your own build dir when builds run side by side:

   ```
   cd backend && ./mvnw -B test -Dtest=ReportTemplatesTest -Dbuild.dir=target-<you>
   ```

4. Fill it against TEST with an Oracle IT (needs the VPN and
   `backend/src/main/resources/application-local.properties`; never print its password). Extend
   `ReportOracleITSupport` (src/test/java/.../report), which loads the catalog and fills on the
   local profile's datasource as a ministry user (override `caller()` for a licensee):

   ```java
   class Rdd001OracleIT extends ReportOracleITSupport {
     @Test
     void fills() {
       String csv = csv("RDD001", Map.of("P_ORG_UNIT", List.of("1817"), "P_FROM_DATE", "2020-01-01"));
       assertThat(csv.lines()).hasSizeGreaterThan(1);
     }
   }
   ```

   ```
   cd backend && RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=Rdd001OracleIT -Dtest=none \
     -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-<you>
   ```

   `pdf(...)` / `csv(...)` / `run(...)` assert at least one page and write the file to
   `backend/target/reports-it/` to compare with JCRS output. `ReportEngineOracleIT` is the engine's
   own smoke test (fixture in `src/test/resources/reports/results-oracle-it/`).
5. `./mvnw -B -DskipITs verify -Dbuild.dir=target-<you>` stays green. The report appears on the
   Reports page as soon as it is in the catalog.

`ReportServiceSampleTest` runs the whole engine on H2 with the test-only `SAMPLE` report
(`src/test/resources/reports/results-sample/SAMPLE`): a working example of every prompt type,
`$X{IN}`, a whitelisted `$P!{}`, a subreport, the shared header, an image and the identity
parameters.

## Frontend

`frontend/src/pages/reports/ReportsPage.tsx` lists the catalog by group (`?report=<id>` selects
one), renders the prompt form from the prompt definitions (required prompts marked `*` and checked
before running), and downloads the file on *Run report*. An empty catalog shows "No reports
available". RESULTS301's *Opening Summary Report* button appears once `opening_summary_4` is in the
catalog.

## Legacy menu → report id

The 31 entries of the legacy JCRS folder as the menu listed them (titles are JCRS's own, typos
included), and the id each port uses.

| Legacy title | Output | JCRS unit | Report id |
|---|---|---|---|
| RLSTActivity02 - Silviculture Five Year Planning Report | PDF/HTML | `RSLTRPT_5_YR_PLANNING.rpt` | `RSLTRPT_5_YR_PLANNING` |
| RLSTCore01-Opening Details_Report | PDF/HTML | `opening_summary_4` | `opening_summary_4` |
| RLSTCore05-Achievement of Ministry Free Growing Obligations Under Forest Stand Management Fund | PDF/HTML | `RSLTRPT_RSLT_FG_OBLIG.rpt` | `RSLTRPT_RSLT_FG_OBLIG` |
| RLSTCore07-RESULTS FDP and FSP Stocking Standards Report | PDF/HTML | `RDD009-PDF` | `RDD009-PDF` |
| RSLTActivity01 - Silviculture Five Year Complete Report | PDF/HTML | `RSLTRPT_5_YR_COMPLETE.rpt` | `RSLTRPT_5_YR_COMPLETE` |
| RSLTActivity03 - Recipient Silviculture Accomplishment in RESULTS | PDF/HTML | `RSLTRPT_REC_SIL_ACC.rpt` | `RSLTRPT_REC_SIL_ACC` |
| RSLTCore02-Changes in the Not Satisfactorily Restored (NRS) to Crown Land | PDF/HTML | `CI04` | `CI04` |
| RSLTCore03-% Permanent Access Structures - Summary Report | PDF/HTML | `RSLTRPT_RSLT_PAS_SUMMARY.rpt` | `RSLTRPT_RSLT_PAS_SUMMARY` |
| RSLTCore04-% Permanent Access Structures | PDF/HTML | `RSLTRPT_RSLT_PAS_OPENING.rpt` | `RSLTRPT_RSLT_PAS_OPENING` |
| RSLTCore06-Wildlife Tree Retention1 | PDF/HTML | `RSLTRPT_RSLT_WLDLF_TREE_RTN1A.rpt` | `RSLTRPT_RSLT_WLDLF_TREE_RTN1A` |
| RSLTExtract01 - CSV - Opening Report | CSV | `RDD001` | `RDD001` |
| RSLTExtract02 - CSV-Standards Units and Milestones Report | CSV | `RDD002` | `RDD002` |
| RSLTExtract03 - CSV - Disturbance Report | CSV | `RDD003` | `RDD003` |
| RSLTExtract04 - CSV - Activity Report | CSV | `RDD004` | `RDD004` |
| RSLTExtract05 - CSV - Planting Report | CSV | `RDD005` | `RDD005` |
| RSLTExtract06 - CSV - Forest Cover Inventory Report | CSV | `RDD006` | `RDD006` |
| RSLTExtract07-CSV-Forest Cover Silviculture Report1 | CSV | `RDD007` | `RDD007` |
| RSLTExtract08-CSV-Forest Cover Tree Species Report1 | CSV | `RDD008` | `RDD008` |
| RSLTExtract09-CSV-RESULTS FDP and FSP Stocking Standards Report1 | CSV | `RDD009-CSV` | `RDD009-CSV` |
| RSLTExtract10-CSV-Milestone Report1 | CSV | `RDD011` | `RDD011` |
| RSLTExtract11-CSV-Regeneration/Free Growing Assessment Report1 | CSV | `ISSAWM01_CSV` | `ISSAWM01_CSV` |
| RSLTExtract12-CSV-Stocking Standards Unit Modifications Summary Report | CSV | `RSLTRPT_SSU_MOD_SUMMARY_CSV.rpt` | `RSLTRPT_SSU_MOD_SUMMARY_CSV` |
| RSLTExtract13-CSV-Stocking Standards Unit Modifications Detail Report | CSV | `RSLTRPT_SSU_MOD_DETAIL_CSV.rpt` | `RSLTRPT_SSU_MOD_DETAIL_CSV` |
| RSLTExtract14-CSV-% Permanent Access Structures - Opening Report | CSV | `RSLTRPT_RSLT_PAS_OPENING_CSV.rpt` | `RSLTRPT_RSLT_PAS_OPENING_CSV` |
| RSLTExtract15-CSV-Wildlife Tree Retention | CSV | `RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV.rpt` | `RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV` |
| RSLTExtract16-CSV-Recipient Silviculture Accomplishments in RESULTS | CSV | `RSLTRPT_REC_SIL_ACC_CSV.rpt` | `RSLTRPT_REC_SIL_ACC_CSV` |
| RSLTMilestone01-Regeneration/Free Growing Report | PDF/HTML | `ISSAWM01` | `ISSAWM01` |
| RSLTMilestone02-Regeneration/Free Growing Assessment Report | PDF/HTML | `ISSAWM01_PDF` | `ISSAWM01_PDF` |
| RSLTSU01-Stocking Standards Unit Modifications Summary Report | PDF/HTML | `RSLTRPT_SSU_MOD_SUMMARY.rpt` | `RSLTRPT_SSU_MOD_SUMMARY` |
| RSLTSU02-Stocking Standards Unit Modifications Detila Report | PDF/HTML | `RSLTRPT_SSU_MOD_DETAIL.rpt` | `RSLTRPT_SSU_MOD_DETAIL` |
| RSLTSU03-Amendment Status Report (and Variance Status Report) | PDF/HTML | `RSLTRPT_RSLT_AMEND_STATUS.rpt` | `RSLTRPT_RSLT_AMEND_STATUS` |

## Open items

- `opening_summary_4` (RESULTS301): its map subreports fetch S3 presigned image URLs at fill time
  (outbound HTTPS from the backend pod) — see the report inventory, decision 2.
- `REPORT_GROUP_PARAMETER` must be readable by the application's database user for the MapView
  fallback; otherwise set `MAPVIEW_URL`.
- Very long reports may still exceed the 300 s route timeout; make them asynchronous if that happens.
- The JVM's metaspace is capped at 200 MB (backend/Dockerfile); 31 compiled reports with their
  expression classes should fit, but watch it after all reports are ported.

### WP2 notes

**Round 2 filter changes (bug fixes per the user's rule; WP3 align).** For every multi-select in the
SQRL filter: an empty list **or a list containing the -All- value** (`*`, and `-1` for Org Unit) means
no filter — a `pm_x_all` flag on **every** Collection prompt, and every list predicate is
`($P{pm_x_all} = 'Y' OR $X{IN, col, pm_x})`. Org Unit: a picked region selects its districts
(`o.admin_district_no IN (SELECT ou.org_unit_no FROM the.org_unit ou WHERE $X{IN, ou.org_unit_no, pm_org_unit} OR $X{IN, ou.rollup_region_no, pm_org_unit})`).
Date ranges: `($P{from} IS NULL OR col >= TRUNC($P{from})) AND ($P{to} IS NULL OR col < TRUNC($P{to}) + 1)` —
the whole To day counts, no 9999-12-21 cap, and a NULL date never passes a given bound (RDD001's
`NVL(col, 0001-01-01)` dropped). Legacy behaviour these replace: `*` and regions matched nothing,
`-1` only counted alone, BETWEEN stopped at the To day's midnight.

**Shared SQRL opening filter (RDD001–RDD008), legacy semantics.** Source: nr-mof-db
`scripts/THE/PACKAGE_BODIES/V9.01162__SQRL_RSLT_RPT_PKG_M.sql`; line numbers below are
`RSLTRPT_RDD001_JR` (7–409), the other procs repeat the same blocks (RDD002 411–1076, RDD003
1079–1464, RDD004 1466–1946). Each legacy JRXML passed every multi-select as
`Collection.toString()` minus the brackets (`"a, b"`, `""` when nothing is picked → NULL), and
the proc added `JOIN TABLE(sqrl_*_hub_func_pkg.fc_x('a, b')) ON NVL(vw.code,-1) = NVL(col,-1)`
only when the string was not NULL. `fc_x` returns the listed codes **that exist in the code
table** (`REGEXP_SUBSTR(str,'[^, ]+')`), so the join is exactly `col IN (picked codes)`. Tables:
`the.rslt_opening_polygon rop JOIN the.opening o ON rop.opening_id = o.opening_id` (public synonyms
`cab_opening_polygon`, `cwa_opening`, `cwa_forest_mgmt_unit`, `cnb_activity_treatment_poly`,
`cab_standards_unit_poly` = `the.rslt_opening_polygon`, `the.opening`, `the.forest_mgmt_unit`,
`the.rslt_activity_treatment_poly`, `the.rslt_standards_unit_poly`).

| Prompt | Proc lines | Plain SQL (with the round 2 changes above) |
|---|---|---|
| `pm_org_unit` | 110–112, 303–305 | admin district, region roll-up (above) |
| `pm_district` | 307–309 | `o.geo_district_no` |
| `pm_open_category`, `pm_opening_status`, `pm_file_type` | 311–317, 351–353 | `rop.opening_category_code`, `rop.opening_status_code`, `rop.file_type_code` |
| `pm_zone`, `pm_subzone` | 355–361 | case-insensitive, checked against `biogeoclimatic_catalogue`: `UPPER(rop.generalized_bgc_zone_code) IN (SELECT UPPER(bc.bec_zone_code) FROM the.biogeoclimatic_catalogue bc WHERE $X{IN, bc.bec_zone_code, pm_zone})`; subzone with `bc.subzone` |
| `pm_variant` | 363–365 | `rop.generalized_bgc_variant IN (SELECT bc.variant FROM the.biogeoclimatic_catalogue bc WHERE $X{IN, bc.variant, pm_variant})` |
| `pm_management_unit` + `p_tsb_ind` (Y/N, NULL = N) | 104–108, 319–349 | key `NVL(mgmt_unit_id,'NULL')||'-'||mgmt_unit_type_code` (the prompt value, e.g. `01-U`, `01B-V`) computed in inline views (`$X{IN}` splits its column part on `,` `;` `|`); with TSB = Y each picked TSA (`…-U`) also selects every TSB (`V`) whose id starts with the TSA's first two characters. **Fix:** the proc expanded only the first picked TSA (later values kept a leading space) |
| TSB output columns | 223–235 | `CASE WHEN $P{p_tsb_ind} = 'Y' AND rop.mgmt_unit_type_code = 'V' THEN …` copied verbatim |
| `p_license_number`, `p_client_number` | 96–102, 371–377 | `($P{p} IS NULL OR rop.forest_file_id = $P{p})`, `rop.client_number`; exact match |
| date ranges | 147–181, 379–389 | round 2 form above |
| `v_database_name` | 94 | `SYS.DATABASE_NAME` = global name: `(SELECT global_name FROM global_name)` |

No proc has an ORDER BY (row order undefined; parity compares row sets). No proc scopes by the caller.

**WP2 reports** (`RDD001`–`RDD004`, `RSLTRPT_RSLT_PAS_OPENING`, `RSLTRPT_RSLT_PAS_OPENING_CSV`). Parity:
`parity/Wp2ReportParityOracleIT` (legacy proc vs the filled JRXML, field by field; each fix is a case that
asserts the intended difference — the legacy side run with an input that legacy handled the intended way and/or
filtered to the intended rows), fills: `parity/Wp2ReportsOracleIT`.

- `THE.RSLT_OPENING_POLYGON` picks `denudation_1/2_*`, `site_prep_1/2_*`, `planting_1/2_*`, … with
  `row_number() over (partition by opening_id, silv_base_code order by atu_start_date nulls last)`; with several
  activities without a start date the pick is arbitrary and changes with the plan (legacy is as unstable). The
  parity test compares without those columns only when the full row set differs.
- **RDD002 fixes.** (a) One row per standards unit with the milestone of the chosen Milestone Type
  (`LEFT JOIN stocking_milestone sm ON … AND sm.silv_milestone_type_code = $P{p_milestone_type}`); the proc
  joined every milestone of the unit, so each unit came out 3–4 times with identical values except
  `extent_feasible_declared_ind` (TEST: one milestone row per unit and type). The population is unchanged:
  units with at least one milestone row (the proc's inner join), kept. (b) Declared to the Extent Practicable =
  Both means no filter (the proc's `IF p_dep_ind is NOT NULL or p_dep_ind <> 'B'` filtered on `'B'` and returned
  nothing); Y/N now test the chosen milestone's indicator (the proc: any milestone of the unit).
  **Kept:** Post Harvest ignores the Milestone Due dates — deliberate: RESULTS gives PH no due date (the
  milestone code sets PH due dates NULL, docs/legacy/plsql-catalog.md "PH -> both due dates NULL"), the view has
  no post-harvest due column, and the proc's PH branch (lines 1039–1052) has no due-date filter.
- **RDD004.** Activity Type Both applies technique/method/fund source to the completed **and** the planned
  columns (both must match; the legacy duplicate alias runs). `TRIM()` (JasperReports functions extension) →
  `String.trim()`.
- **PAS opening fixes.** -All- (`-1` org unit, `*` TSO / management unit) anywhere in the list = all (the proc only
  took it alone); a Client Number of `*` = all (as `RSLTRPT_RSLT_PAS_OPENING_PRM_M` treats it; the main proc
  filtered on `'*'`); the disturbance start range applies only when a date is given (the proc compared with
  0001-01-01 / 9999-12-31 defaults, so openings without a disturbance start date never appeared) and the
  update window and disturbance range include their whole To day; picking an opening category other than -All-
  made the proc fail with ORA-00936 (`,'FTML,P87',` with the commas outside the quotes) — the port filters on
  the categories. **Kept (cosmetic):** header values (`PARAM_*` as the proc built them, e.g. the org-unit code
  list of effective units), the inner `ORDER BY` (forest file, CP, timber mark, block, map image; MPV grouping
  not offered). Unchanged semantics: org filter is the opening's `org_unit_no` rolled up to a picked region or
  district; client = owner (`O`) link of the block, or agent (`A`) link when the block has no owner;
  `FOREST_CLIENT` is read through `THE.V_CLIENT_PUBLIC` (no grant on the table).
- No WP2 procedure scopes by the caller (the Reports page becomes ministry-only).

### WP5 notes

Silviculture activity and NSR reports: `RSLTRPT_5_YR_PLANNING` (the 2016 single-select unit the menu linked, not
the unlinked 2021 `RSLTActivity02_...`), `RSLTRPT_5_YR_COMPLETE`, `RSLTRPT_REC_SIL_ACC` (PDF, subreports
`RSLTRPT_REC_SIL_ACC_PRM` / `_SUB`) and `RSLTRPT_REC_SIL_ACC_CSV` (same query as the PDF), `CI04`. Each JRXML
names the nr-mof-db procedure it replaces; the header procedures (`*_PRM`, `*_PRM_D`, `*_PRM_M`) are folded into
the main query, and `CURRENT_SERVER`, `RESULTS_FORMATTED_MAPSHEET`, `RLSTRPT_GET_LINEWORK_CODE`,
`RESULTS_SILVICULTURE_PROJECT.GET_PROJECT_ID`, `SIL_DATE_CONVERSION.CONVERT_TO_DATE` and the `RSLT_REPORT_PACKAGE`
MapView constants (around `P_MAPVIEW_URL`) are inlined.

- **"All" sentinels.** The procedures treated no selection, or *only* the "-All-" entry (`-1` for org units,
  `*` elsewhere), as all; `-All-` together with other values filtered on the others. The multi-select ports keep that
  with `*_all` String parameters (`"Y"` when the Collection is empty or is exactly that one value) next to the
  `$X{IN}`. The `pm_*_string` parameters (Collection as JasperServer passed it, `"a, b"`) stay, because the headers
  print them.
- **FOREST_CLIENT** is read through `THE.V_CLIENT_PUBLIC` (same columns; the application user has no grant on
  FOREST_CLIENT).
- **CI04 `DB_NAME`.** `RSLTRPT_NSR_JR_M` selected `(SELECT name FROM v$database)`; the application user cannot read
  `V$DATABASE` (ORA-00942 on TEST). It is now `SYS_CONTEXT('USERENV','CON_NAME')`, what every other RESULTS report
  prints as "Database" (`THE.CURRENT_SERVER`); no grant. In a pluggable database this is the PDB name
  (e.g. `FORTMP1`) where `V$DATABASE.NAME` was the container's name.
- **Prompts.** `RSLTRPT_5_YR_PLANNING`'s required single-selects default to `*` (-ALL-, the first entry, which
  JasperServer preselected); `P_FORMAT` (a Crystal leftover the procedure ignored) is not a prompt.
  `RSLTRPT_5_YR_COMPLETE`'s unit-local text control `P_ORG` (value went nowhere) is not a prompt. Its Admin Zone list
  (`CRS_DIST_ADMIN_ZONE_CD_PD_MULTI`) cascaded on the org unit selection with `$X{IN}`; option queries take no binds,
  so it lists every zone (what JasperServer listed with no org unit selected).
- **Legacy bugs fixed** (rule: fix crashes, empty/wrong-row filters, ignored or wrong-column prompts, overflows; keep
  labels, header text, display values and ordering):
  - `CI04`: the Geo District prompt filtered the opening's `org_unit_no`; it filters `geo_district_no` (61k TEST
    openings differ). A Client Number of `*` matched nothing; it is all. The client lookup joined CUT_BLOCK_CLIENT
    R/O and FOREST_FILE_CLIENT A into the opening rows (a block or file with two such clients counted its NSR twice);
    the same COALESCE(R, O, A) test is an `EXISTS`. `LEFT JOIN org_unit oub ON pfu.bcts_org_unit = ou.org_unit_no`
    (would have multiplied rows by all of ORG_UNIT on a match) joins on `oub.org_unit_no`.
  - `RSLTRPT_5_YR_PLANNING`, `RSLTRPT_5_YR_COMPLETE`: the client lookup outer-joined FOR_CLIENT_LINK A/O into the
    activity rows, so a file with two A clients counted its activities twice in every total (TEST: A70026, W0271); the
    same NVL(O, A) test is an `EXISTS`.
  - `RSLTRPT_REC_SIL_ACC(_CSV)`: `PARAM_FUND_SRCE_CODE` / `PARAM_SILV_BASE_CODE` were swapped (CSV columns); each now
    carries its own prompt. Completion and submission ranges: a From without a To matched nothing and a To without a
    From was ignored; each bound now applies on its own, and the To day is included whole (`update_timestamp` has a
    time; legacy stopped at its midnight); the SUB subreport likewise. More than one Inter Agency Number (`a, b`)
    crashed legacy (ORA-00932 from the header procedure's extra column); the port lists every number's activities.
  - Crashes the procedures had on long input (VARCHAR2 header variables, e.g. a client number over 8 characters in
    `RSLTRPT_5_YR_PLANNING_PRM`, a management-unit list over 255 characters) cannot happen in SQL.
- **Kept (display only):** 5-year planning prints `*` as the admin zone for -ALL-, never fills
  `PARAM_MAN_UNIT_DESC`, and shows the admin zone name only when an org unit and a zone are chosen (a header lookup; it
  filters no rows); 5-year complete names a code only when one value is selected; CI04 header codes joined with `;`
  and `MANAGEMENT_UNIT` = 'use prompt'; REC_SIL_ACC `*_DESC` = 'do same as org if needed'; "-All-" together with other
  values filters on the others. Ordering as legacy, plus `activity_treatment_unit_id` as REC_SIL_ACC's last
  tie-breaker (legacy order within ties was undefined).
- **Not changed, open:** one TEST opening has two `opening_prime_licence_ind = 'Y'` rows in CUT_BLOCK_OPEN_ADMIN, so
  every report here counts it twice, as legacy did; which licence is "prime" is a data question.
- **Licensee scoping:** none of these procedures filtered by the caller (the user id was only printed), so the ports
  do not use `P_USER_CLIENTS` / `P_IS_MINISTRY`; the Reports page is ministry-only (coordinator decision).
- **Parity** (`report/parity/Wp5ReportParityOracleIT`, TEST): every port's query against the legacy procedure with
  the same prompts, rows equal column by column and in order (REC_SIL_ACC: same rows and ORDER BY key sequence; CI04
  without `DB_NAME`). Each fix is asserted against a reference: REC_SIL_ACC against legacy with the two columns
  swapped back, the open-ended ranges against legacy run with 0001-01-01 / 9999-12-31, the To-day fix against legacy
  run to the next day cut at the To day, several Inter Agency Numbers against legacy per number; CI04's `*` client
  against legacy without a client, the Geo District fix (legacy finds nothing for DKA + geo district 17, the port
  returns rows within DKA's totals); 5-year complete DSS 2000 (duplicate A link): totals at most legacy's, some lower.
  `Wp5ReportsOracleIT` fills each report through the engine (PDF / CSV).

### WP1 notes

Reports: `opening_summary_4` (RLSTCore01 Opening Details, main + 20 subreports), `RSLTRPT_RSLT_WLDLF_TREE_RTN1A`
(PDF) + `RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV`, `RSLTRPT_RSLT_PAS_SUMMARY`.

- **Opening Details / RESULTS301.** The JRXML passes NULL for every search input of `RSLTRPT_OPENING_SUMMARY_JR`
  except the opening id, so only its `'OPENING'` branch is reachable; that branch is the main query (DIST_/REGN_
  columns NULL, dates unused, no opening id = "The report is empty."). The button's legacy URL
  (`results.opening.summary.report.url` = `.../flow.html?_flowId=viewReportFlow&reportUnit=/JCRS/RESULTS/Reports/opening_summary_4`
  + `&p_opening_id=&p_dist_num=`, nr-results `playbooks/vars/custom/*.yaml`) set nothing else, so JCRS used the
  JRXML defaults: `report.json` defaults `p_comments_ind` N, `p_map_image_ind` Y, `p_atu_details` N (legacy
  `lov_Yes_No`, not mandatory). There is no Org Unit prompt in this unit (screens.md's list is another version).
  `p_opening_id` is a NUMBER prompt (legacy text box; a non-number now gets "must be numeric" instead of ORA-01722).
- **Live maps (`P_MAP_RENDERER`, USER DECISION).** Legacy's three map subreports showed pre-rendered images through
  S3 presigned URLs (`GET_S3_PARAMS` + `APP_FDSUTIL.GET_S3_PRESIGNED_URL`; not migrated; on TEST the procedures even
  fail with ORA-01403 for lack of the `APPLICATION_PREFERENCE` row). The engine now supplies
  `P_MAP_RENDERER` (`java.util.function.BiFunction<String, String, java.awt.Image>`, a JDK type so no application
  class appears in a JRXML; set only for reports that declare it, null when no renderer bean): `report/map/ReportMapRenderer`
  (`apply(openingId, kind)`) loads the live map screens' layers (`maps.MapGeoDao`, GeoJSON in WGS84) and
  `report/map/OpeningMapPainter` draws them with JTS + Java2D in Web Mercator, fitted with the live map's 24 px
  padding, with `mapConfig.ts`'s colours/weights and labels: `SITE_PLAN` = RESULTS335 (opening red, standards units
  yellow with SU id), `FOREST_COVER[:YYYY-MM-DD]` = RESULTS336 (polygons black with polygon number; current, or that
  land status day current/archived as RESULTS336 decides), `ACTIVITY:<atuId>` = RESULTS337. 1050 x 675 px (the
  legacy 350 x 225 pt image at 3x). Basemap: the live map's DataBC web mercator tiles
  (`results.reports.basemap-url`, default the frontend's `DEFAULT_BASEMAP_URL`; empty = none;
  `results.reports.basemap-timeout-ms` 4000) via `report/map/HttpTileSource` (LRU cache; after a failure it rests 5
  minutes); unreachable = geometry only. Never fails a report: no geometry or any error = null, and the layout prints
  its legacy "No map image stored" note. Each map subreport computes the image once per row (`MAP_IMAGE` variable).
  The pod needs egress to `maps.gov.bc.ca` for the basemap. Tests: `report/map/ReportMapRendererTest` (fixture
  geometry, PNGs in `target/report-maps/`); `Wp1ReportsOracleIT` writes real maps to `target/reports-it/map-*.png`.
- **Map rows.** Legacy listed one map per image row; new data has no rendered images (USER DECISION Q12), so each map
  subreport keeps the legacy image rows and adds the live-map case: site plan, the opening when it has an
  OPENING_GEOMETRY; activity, each other ATU with an ACTIVITY_TREATMENT_GEOMETRY (after the imaged ones); forest
  cover, the latest land status date when it has no image row and the opening has FOREST_COVER_GEOMETRY. The FC
  query no longer joins FOREST_COVER_MAP_IMAGE_CONTENT (unreadable by the application user, and only the image used
  it). The `*MAPIMAGEURL` columns are NULL.
- **Opening Details, kept (cosmetic):** client number/location "first link" lookups (ROWNUM / cut-block order), code
  descriptions NULL unless exactly one row matches, 9-character one-line SU/FC columns (longer values cut), a NULL
  milestone offset printed "null:", the milestone rule join on category only (one rule per category on TEST, so no
  repeated rows). **Fixed (round 2, legacy bugs):** (a) RSLTRPT_OSHDR_CLIENT_NUMBER's `NVL(CUTTING_PERMIT_ID, '?')`
  never matched a licence without cutting permit, so the owner link was skipped for the agent ('A') link while the
  location came from the owner: now `' '` like the location lookup (no TEST opening hits it: parity unchanged);
  (b) helper overflows that legacy turned into NULL now return the value: client name (VARCHAR2(123), main, Admin and
  the three map subreports), current amendment (VARCHAR2(45), Admin), the one-line SU/FC columns (VARCHAR2(2000),
  site plan / forest cover maps; LISTAGG ... ON OVERFLOW TRUNCATE past 4000), the stocking species list (FORHTH_03);
  no TEST data reaches these lengths, so parity is unchanged; (c) the ATU summary's map image indicator was 'Y' only
  for MORE THAN ONE image (RSLTRPT_GET_ATU_MAP_IMAGE_IND `> 1`): now 'Y' when the ATU has a map in the report's ATU
  map section (an image or ACTIVITY_TREATMENT_GEOMETRY); `Wp1OsParityCOracleIT` checks it against an independent
  count; (d) ATU Details no longer lists every ATU in the database for a blank opening id (asserted empty). Groovy → Java: string `==` → `equals`, the
  CP/Mark text's two parts now concatenated (`+`; Groovy did not concatenate), `.take(4)` null-safe, ATU_COUNT test
  null-safe. **Attachments:** FILE_SIZE is blank: `OPENING_ATTACHMENT.ATTACHMENT_DATA` is gone (content in object
  storage); the size would have to come from object storage.
- **Wildlife Tree Retention** (PDF + CSV, one query): multi-selects are `$X{IN}`; "all" (no selection, or only the
  `-1` / `*` -All- entry) is `p_*_all`. **Fixed (round 2):** the "Disturbance End Date From/To" prompts filter
  DISTURBANCE_END_DATE (legacy filtered the start date); the Org Unit filter uses OPENING.ADMIN_DISTRICT_NO, the
  district the report prints (legacy used OPENING.ORG_UNIT_NO, NULL on ~40% of TEST openings and equal to the admin
  district everywhere else, so those openings were never found). Kept: client location applies only with a client
  number (a location code alone, e.g. "00", identifies no client, so filtering on it alone would not give a
  meaningful row set); the WTR % tolerance (default 100) compares the unrounded percentage (display rounding only).
  Also fixed: a WTR value over 3 characters
  (`VARCHAR2(3)`) or an unknown client number no longer fails the report. MapView link base = `P_MAPVIEW_URL`.
  `$X{}` column tokens can't contain `,` `;` `|` (JasperReports' token separators) nor appear in SQL comments, hence
  the `MU_KEY` inline-view columns.
- **PAS Summary:** same query for main and subreport, as legacy; ORDER BY DISTURB_YEAR, ROLLUP_REGION_CODE added (the
  procedure had none; the layout sorts by them).
- **Licensee scoping:** none of these procedures filtered by the caller (only `P_USER_ID` printed), so neither do
  the ports. Decided: the Reports page is ministry-only; licensees reach `opening_summary_4` only through RESULTS301,
  which keeps the screen's opening view check.
- **Parity** (TEST, `report/parity/`): `Wp1ReportParityOracleIT` (PAS: 48 rows; WTR: 5 prompt combinations up to 2520
  rows, PDF and CSV; Opening Details main on 8 openings; the 3 map subreports on 8 openings against the procedures'
  SELECTs verbatim minus the S3 URL in `src/test/resources/reports/wp1-parity/`, FC one-line/submission columns
  recomputed in Java because the application user has no EXECUTE on those functions; WTR cases with end dates or org
  units compare against the legacy rows fetched without those filters and filtered as intended in the test, and print
  what legacy itself returned), `Wp1OsParity{A,B,C}OracleIT`
  (the other 17 subreports on 8-10 openings each). All PASS (same rows; order equal except within ties of the
  procedures' own ORDER BY). `Wp1ReportsOracleIT` fills every report (PDF/CSV) and the 301 call
  (`p_opening_id` + `p_dist_num` only).

### WP4 notes

Regeneration / free-growing milestones and FSP stocking standards: `RDD009-PDF` / `RDD009-CSV` (the 2016
single-select units the menu linked, JCRS `RDD009-002dPDF` / `-002dCSV`, not the unlinked 2021 `RDD009_PDF` /
`_CSV`), `RDD011`, `ISSAWM01_CSV` / `ISSAWM01_PDF` (one query), `ISSAWM01` (was Groovy). Each JRXML's query comment
names the nr-mof-db procedure and helper functions it replaces:

| Report | Procedure (scripts/THE/PROCEDURES) | Helpers inlined |
|---|---|---|
| RDD009-PDF/-CSV | `V7.02566__RSLTRPT_RDD009_JR` | `CURRENT_SERVER`, `RSLTRPT_FTASCLT_CLIENT_NAME`, `RSLTRPT_REGIME_SPECIES` (LISTAGG by `species_order`) |
| RDD011 | `V7.02571__RSLTRPT_RDD011_JR_M` | `CURRENT_SERVER` |
| ISSAWM01_CSV/_PDF | `V7.02587__RSLTRPT_REGEN_FREEGROW_JR_M` | `CURRENT_SERVER`, `RSLT_REPORT_PACKAGE` MapView constants around `P_MAPVIEW_URL` |
| ISSAWM01 | `V7.02585__RSLTRPT_REGEN_FG_DUE_YEAR_JR_M` | `CURRENT_SERVER`, `RSLTRPT_FTASCLT_CLIENT_NUMBER` / `_LOCN`, `RSLTRPT_OSHDR_CLIENT_LOCN_CODE`, `RSLTRPT_GET_CLIENT_NAME`, `RSLTRPT_GET_COMMENCEMENT_DATE`, `RSLTRPT_ADD_YEARS`, `RSLTRPT_GET_SSU_MILESTONE_DT2`, `RLSTRPT_GET_LINEWORK_CODE`, MapView constants |

- **Literal substitution removed (intended fix).** ISSAWM01_CSV/_PDF and RDD011 pasted the zone / subzone / variant /
  open category / milestone type lists into the procedure call with `'$P!{pm_x}'` (`Collection.toString()`), and the
  procedures concatenated every prompt into dynamic SQL (RDD011 even pasted the client number unquoted). All are now
  bound: `$P{}` and `$X{IN}`. Zone / subzone / variant were compared case-insensitively; the list values are
  upper-case zones, lower-case subzones and upper-case variants (`BEC_CODE_TABLE`), so the ports use
  `$X{IN, UPPER(se.bgc_zone_code), pm_zone}`, `LOWER(...subzone...)`, `UPPER(...variant...)` (same matches for every
  listed value; `STOCKING_ECOLOGY` holds mixed-case codes).
- **"-All-" entries.** Derived `*_sel` Collections (empty = no filter) when the list holds *only* the -All- entry
  (`-1` org unit, `*` management unit / opening category); `-All-` with other values filters on the others, as the
  procedures that knew the sentinel did. `pm_org_unit_all` (Y/N) picks the header text `All`.
- **`$X{IN}` and comments.** JasperReports parses `$P{...}`, `$P!{...}` and `$X{...}` inside SQL comments too; keep
  them out of query comments. `$X{IN}` columns can't contain commas: the management-unit key is
  `CASE WHEN mgmt_unit_id IS NULL THEN 'NULL' ELSE mgmt_unit_id END || '-' || mgmt_unit_type`.
- **Dates.** java.util.Date prompts are compared as `TRUNC(CAST($P{d} AS DATE))` (the procedures round-tripped them
  through NLS text, i.e. day precision; the CAST keeps a NULL bind typed as a date). ISSAWM01's year prompts stay
  Strings (`YYYY-MM-DD`, `TO_DATE` as the procedure did).
- **FOREST_CLIENT** (in REGEN_FREEGROW's legislation view) is read as `V_CLIENT_PUBLIC` (an unfiltered view of it;
  the application user has no grant on the table).
- **Legacy behaviour kept** (cosmetic, ordering, or intended): RDD009 has no ORDER BY in the procedure (the layout
  sorts; the port's ORDER BY is the procedure's commented-out one, for ties only) and its plan name is the latest APP
  / amendment-0 plan, else the lowest amendment; RDD011 compares the client number as a number (`1271` finds
  `00001271`), REGEN_FREEGROW as text; ISSAWM01 uses LIKE prefixes for the client number / location / upper-case
  name, its fixed opening-category list, a received date replacing the due date at the same end, and `MIN()` where a
  helper took the first row of an unordered cursor.
- **Legacy bugs fixed** (user decision: fix crashes, filters that return nothing or the wrong rows, ignored prompts,
  helper overflows; each is asserted against the legacy procedure in the parity IT):
  - RDD009: Org Unit `-1` (-All-) = all org units (the procedure only knew `*` and failed with ORA-01403); Default
    District Standards Ind `B` (Both) = no filter (the procedure returned nothing); species lists over 2000
    characters are kept (`RSLTRPT_REGIME_SPECIES` overflowed its VARCHAR2(2000) and returned NULL). FSP ID /
    amendment are NUMBER prompts (a non-number was ORA-01722).
  - RDD011: a list holding only its -All- entry (Org Unit `-1`, Management Unit / Opening Category `*`) = no filter
    (the procedure found nothing); Org Unit matches the opening's admin district by region or district rollup, as the
    other milestone reports (the procedure compared `org_unit_no` only, so a region found nothing).
  - ISSAWM01_CSV/_PDF: Opening Category `*` alone = all; the **Geo District** prompt now filters (admin district's
    region or district rollup in the list, the procedure's unreachable `v_district_where`) and `P_DISTRICT_NAME` lists
    the effective district codes (`v_district_name`); legacy ignored the prompt because `p_district <> ''` is never
    true in Oracle. The damage LISTAGG truncates (`ON OVERFLOW TRUNCATE`) instead of failing past 4000 characters.
  - ISSAWM01: Declared Ind `Y` keeps declared milestones (the procedure compared the value with the quoted text
    `'Y'`, so Yes returned the undeclared ones); the map link `url_path` (and the unused `spatial_tool_header_str1` /
    `_footer_str1`) are plain URLs: the procedure turned every `&` / `%` into `'&'` / `'%'` and padded `url_path` to
    1000 characters, so the PDF's map links were broken; Forest File is compared upper-cased and trimmed (a
    lower-case entry found nothing); damage LISTAGG as above; Opening Category is a Collection (the legacy JRXML
    declared a String for a multi-select control); Groovy → Java with null-safe `Double.valueOf` /
    `SimpleDateFormat` (Groovy threw on a NULL gross area or offset date).
- **Licensee scoping:** none of the four procedures filtered by the caller (`p_userid` was only printed), so the ports
  do not use `P_USER_CLIENTS` / `P_IS_MINISTRY` (the Reports page is ministry-only).
- **Parity** (`report/parity/Wp4ReportParityOracleIT`, TEST): legacy procedure vs port with the same prompts, same
  columns and same rows (multiset; REGEN_FREEGROW and ISSAWM01 also the same sequence of their ORDER BY keys;
  `MONTHS_BETWEEN(SYSDATE, ...)` columns within 0.001): 23 parity cases, all PASS (RDD009 5, 356 to 61,087 rows;
  RDD011 5, 23 to 1,209; REGEN_FREEGROW 5, 0 to 461, ISSAWM01_PDF's query asserted identical to the CSV's; ISSAWM01 8,
  6 to 411; ISSAWM01's legacy URL columns compared after removing the quoting and padding). Each fixed bug is
  asserted too (`INTENDED` lines, 8 checks, all PASS): the legacy procedure fails / returns nothing / ignores the
  prompt, and the port equals the legacy run that expresses the intent (RDD009 `-1` = no org unit, `B` = no
  indicator; RDD011 region 1910 = its org units, `-1` = no org unit; REGEN Geo District 43+30 = Org Unit 43+30 with
  `P_DISTRICT_NAME` the district codes, `*` = no category; ISSAWM01 Declared Y rows all declared and Y + N = all,
  `' a49653 '` = `A49653`, URLs without quotes or padding). `Wp4ReportsOracleIT` fills each report through the engine
  (PDF / CSV), including the -All- / Both / Declared Y / Geo District / management-unit paths.

### WP3 notes

Units: `RDD005`–`RDD008` (`SQRL_RSLT_RPT_PKG_M.RSLTRPT_RDD00n_JR`, CSV) and `RSLTRPT_RSLT_FG_OBLIG`
(`RSLTRPT_RSLT_FG_OBLIG_M` + `CURRENT_SERVER`, PDF). Each JRXML is the JCRS one; only the parameters and the query
change, and the query is the procedure rewritten as plain SQL. Bands, fields, labels and CSV columns are as
legacy. Rule applied (user decision): legacy **bugs are fixed**: crashes, filters that select nothing or the wrong
rows, prompts that are ignored, and helper overflows. **Cosmetic quirks are kept**: labels, header text, display
values, and the lack of ORDER BY in the extracts.

- **Opening filter** (shared with WP2): `$X{IN}` on the Collection prompts replaces the `sqrl_*_hub_func_pkg`
  splitters. The `*_all` flags cover org unit, open category, management unit, zone, subzone and variant. Zone,
  subzone and variant use catalogue sub-selects (zone and subzone with UPPER). TSB output columns are as legacy,
  `(SELECT global_name FROM global_name)` replaces `SYS.DATABASE_NAME`, and date ranges are as WP2's round 2
  (`col >= TRUNC(from)`, `col < TRUNC(to) + 1`, a NULL date never passes a given bound). The fixes are listed below. They match WP2's round 2: -All- anywhere, region roll-up and dates; WP2 puts an
  `_all` flag on every list, which is equivalent here because only Opening Category and Management Unit have `*`. `$X{}` takes `;` as the token separator when `;`
  is the first of `,;|` in the clause text (`net.sf.jasperreports.query.chunk.token.separators=,;|`). So the
  management-unit key is written in place as
  `$X{IN;NVL(rop.mgmt_unit_id,'NULL')||'-'||rop.mgmt_unit_type_code;pm_management_unit}`, with no inline view.
  The TSB parity cases confirm it.
- **Fixes in every WP3 extract** (RDD005–RDD008):
  - Org unit **-All- (`-1`) anywhere** in the selection means all. Legacy did this only when it was alone; with
    other units the `-1` was dropped.
  - A **picked region selects its districts**: `o.admin_district_no IN (org units whose org_unit_no or
    rollup_region_no is picked)`. Legacy compared the region number with `admin_district_no` and got nothing.
  - **-All- (`*`) in Opening Category or Management Unit** means all. Legacy matched nothing for `*`.
  - **Every picked TSA expands** to its TSBs when *Include TSBs* = Y. Legacy expanded only the first; the next
    ones kept a leading blank.
  - **Date ranges include the whole To day**, with no `9999-12-21` cap (as WP2). Legacy `BETWEEN` stopped at the
    To day's midnight.
  - **No VARCHAR2 limits** on picked lists and values (legacy raised ORA-06502 on long selections, e.g.
    `vm_genetic_class` 10, `vm_opening_status` 50).
  - **Operators** (site index, total or well-spaced stems, species %) are `OPERATOR` prompts pasted with `$P!{}`.
    Values are `NUMBER` prompts bound as text. Legacy pasted both into the SQL.
- **RDD005**: `p_activity_type` is **no longer a prompt**. `THE.RSLT_PLANTING_POLY` holds only completed plantings
  (`results_ind = 'Y'`, no planned dates; all 339,321 rows on TEST have a completion date), so Planned/Both had
  nothing to select, and the procedure never read the prompt. It stays a non-prompt parameter (`"Completed"`) for
  its CSV column.
- **RDD006**: `pm_management_unit` (with TSB) **now filters**; legacy never copied it into its variable. The
  **layer, Total Stems and Species prompts now apply**: `p_layer` is `pm_layer` as the legacy comma string, and
  the JCRS unit had passed a `p_layer` that no input control set. As in the procedure, the conditions apply to
  every picked layer (I, 1–4).
- **RDD007**: dropped the extra `rfcsp.'||p_layer||'_well_spaced…` block. It pasted the layer list into a
  column name: an Oracle error for layer S or several layers, and a duplicate of the per-layer filter otherwise.
- **RDD008**: the management unit (with TSB) **now filters both branches**. Legacy filtered the inventory layers
  only, without expansion; the silviculture join went into an overwritten `v_sql`. It also reads
  `THE.FOREST_COVER_LAYER_SPECIES`: the legacy synonym `CWA_FOREST_COVER_LAYER_SP` now resolves to the view
  `THE.RSLT_FOREST_COVER_SPECIES` (columns `FCS_*`), so the procedure fails with ORA-00904 on TEST.
- **FG_OBLIG**: org filter = openings of units whose `rollup_region_no` or `rollup_dist_no` is picked (as
  legacy). -All- anywhere means all (fix, as above). The database name is `SYS_CONTEXT('USERENV','CON_NAME')`
  without `CURRENT_SERVER`'s VARCHAR2(18) overflow to `DB???` (fix). The To date includes its whole day (fix). Kept: the header lists the picked units'
  current codes joined with `;`, and `P_DISTURB_*` are `YYYY-MM-DD` Strings. The years are listed in order;
  legacy grouped without ordering.
- **Licensee scoping**: none of these procedures scoped by user, so the ports don't either (the Reports page
  becomes ministry-only).
- **Parity** (`report/parity/Wp3ReportParityOracleIT`, TEST): the engine run's bound SQL is replayed and compared
  with the legacy cursor on all columns, as multisets. The comparison tolerates one source of nondeterminism:
  `RSLT_OPENING_POLYGON`'s activity slot columns pick by ROW_NUMBER over tied `atu_start_date`, so they vary from
  run to run in legacy too. All other columns are compared.
  - Fixed behaviour is asserted. Some fixes are checked against legacy given an equivalent working selection:
    -All- + district against -All- alone, `*` category against no category, `*` management unit against none,
    and region against the licence alone after first asserting legacy returns 0 rows. The others are checked as
    a strict subset (RDD006 layers and management unit), a superset (two TSAs), legacy failing (RDD007
    multi-layer), or a changed row set (RDD008 management unit).
  - RDD008's reference is the procedure's generated SQL (dbms_output) with the broken synonym pointed at the
    base table.
  - TEST has no FG milestones on FTLEVY/FTFSM openings, so FG_OBLIG is compared empty-vs-empty and then with
    the category list swapped to FTML/FTWL in both queries.
  - `Wp3ReportsOracleIT` fills each report through the engine.

### WP6 notes

Stocking-standard unit modifications and amendment status: `RSLTRPT_SSU_MOD_DETAIL` (+ `_CSV`),
`RSLTRPT_SSU_MOD_SUMMARY` (+ `_CSV`), `RSLTRPT_RSLT_AMEND_STATUS`. Parity with the legacy procedures:
`report/parity/Wp6ReportParityOracleIT`; engine fills: `report/Wp6ReportsOracleIT`.

- **SSU detail** replaces the pipelined `RSLTRPT_SSU_MOD_DETAIL_PKG_M.RSLTRPT_SSU_MOD_DETAIL_TBLFN`
  (opening → event → SU → layer → species cursor loops, current vs previous archived event) with one
  set-based query: `LEAD` over the opening's event ids finds the previous event, each loop level is a CTE
  keyed by that loop's cursor parameters, `LEFT JOIN`s give the "no child rows → one row with nulls" rows,
  `ROW_NUMBER`s reproduce each cursor's `ORDER BY`. Same rows in the same order on TEST; the only order
  differences are ties the legacy cursors left undefined (13 archived events hold two rows with the same
  `STANDARDS_UNIT_ID`). PDF and CSV share the query; the CSV's single-select prompts feed it through
  derived `P_*_LIST` parameters.
- **Licensee scoping:** none, as legacy (no procedure used the user id to filter). To confirm with the
  business.
- **Legacy bugs fixed** (each asserted as an intended difference by the parity IT):
  - SSU summary: the Opening Status filter compared `OPEN_CATEGORY_CODE` with the selected statuses, so
    any status selection returned no rows; it now filters `OPENING_STATUS_CODE`.
  - SSU detail, summary and the rationale subreport: the To event date is inclusive (legacy compared
    `ENTRY_TIMESTAMP` with midnight of the To day, leaving that day's events out).
  - SSU detail: the cutting permit is upper-cased, as the summary and amendment status do (legacy only
    trimmed it, so a lower-case entry found nothing).
  - SSU summary CSV: it had no Event Code prompt (always all events); it now prompts Event Code as the PDF
    does, and the `P_EVENT_CODE` column, which printed the opening status selection, prints it. Include Comments was prompted but ignored; with Y the new last column `RATIONALE` carries the
    comments the PDF's rationale subreport prints, per event row (`SU: comment`, joined with ` | `, newest
    first); with N it is empty.
  - Amendment status: a client location without a client number now filters (legacy ignored it);
    the submitted / approved To dates are inclusive; the client-number lookup's
    `NVL(cutting_permit_id,'?')` (never equal to the `' '` it was compared with) uses `' '` like the
    location lookup (no row changes on TEST); the client name is no longer NULLed past 123 characters
    (the helper's `VARCHAR2(123)` overflow; it cannot occur with today's column sizes).
  - Amendment status parameter subreport: no longer fails when the selected opening categories exceed
    17 characters.
- **Cosmetic legacy quirks kept:** the detail CSV uses single-select category/status/event prompts while
  the PDF uses multi-selects; the summary's Opening Category column shows the prompt text or `All` and
  Opening Status shows `_`; CSV parameter columns print the collection text (`[-1]`); amendment status `TSO_CODE` is the last
  selected TSO and the parameter band's `TSO_NAME` is `'All'` with quotes; the amendment status procedure
  had no `ORDER BY` (the layout sorts); order ties the legacy cursors left undefined.
- **Deviations:** Opening Id is a NUMBER prompt (legacy text; a non-number failed in Oracle);
  `LOGON_USERID`/`P_USER_ID` is the engine's `IDIR\USER` form (a long id such as the IT account's wraps
  over the header's Database line); the amendment status parameter subreport reads `V_CLIENT_PUBLIC`
  (the app user cannot read `FOREST_CLIENT`; same columns).
- **Parity** (`report/parity/Wp6ReportParityOracleIT`, TEST, 13 tests): each legacy procedure is called with
  the parameters the legacy JRXML passed, and the ported JRXML's query runs through JasperReports' own JDBC
  query executer with its parameter defaults evaluated; rows are compared column by column and in order.
  For the SSU reports the legacy procedure is run to To + 1 day, which equals the inclusive To date because
  no stocking event sits exactly on midnight (the test checks this). Same rows in the same order for 9 SSU
  detail PDF, 3 detail CSV, 6 summary PDF and 2 summary CSV cases, the rationale and both parameter
  subreports. Amendment status (7 cases) and its detail subreport are compared as multisets (the
  procedures had no `ORDER BY`); with a To date, legacy's rows plus any rows dated on the To day.
  Intended differences asserted: status filter (legacy 0 rows, now 211), inclusive To date (detail
  192 → 199 rows, summary 13 → 14, extras all on the To day), lower-case cutting permit, client location
  alone (legacy 74 rows unfiltered, now 1), the CSV `P_EVENT_CODE` column (the Event Code, not `[APP]`), and the CSV `RATIONALE` column holding all 25 comments of the
  legacy rationale subreport. The ported detail query ran faster than the pipelined function on large
  runs (e.g. 19,011 rows in 60 s against 79 s, fetching over the VPN). `Wp6ReportsOracleIT` (7 tests)
  fills all five reports through the engine.
