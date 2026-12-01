# Parity testing

## SQL check

The backend issues its SQL straight against the shared Oracle `THE` schema, and none of it runs against Oracle in CI (the unit and MockMvc tests mock the DAOs or use H2). The SQL check takes every statement the backend can issue and has Oracle parse and resolve it with `EXPLAIN PLAN`, without running it. It catches unknown tables and columns, missing grants, syntax errors and some type mismatches before a user does.

### What it checks

- **Static statements**: every string constant in the compiled classes under `ca.bc.gov.nrs.results.api` that is a complete `SELECT`/`INSERT`/`UPDATE`/`DELETE`/`MERGE`/`WITH` statement. Text blocks and constant concatenations are compiled into single constants, so they are checked whole.
- **Dynamic statements**: classes whose SQL constants are only fragments (`" AND x = :x"`) or templates (`"FROM the." + table`) build their statements at runtime. `DynamicSqlDriver` builds each of these classes on a fake JDBC `DataSource` that records statements, calls every method with generated inputs, and records each statement Spring sends to the driver. `SqlSamples` adds hand-written inputs for the builders whose branches need related values: inbox (`Inbox201Dao`), project search (`Proj520Query`), opening, standards-unit and standards searches, tombstone, code lists, audit identifiers and Exhibit A geometry. Statements where a generated value ended up in the SQL text, such as a table name built from `"Y"`, are dropped as artefacts.
- **Coverage**: the report lists every fragment or template whose text appears in no recorded statement. Those runtime statements were not checked.

Each statement is sent as `EXPLAIN PLAN SET STATEMENT_ID = 'SQLCHK…' FOR <statement>`. Spring named parameters (`:name`) and JDBC `?` placeholders become Oracle binds (`:b1`, `:b2`, …), which `EXPLAIN PLAN` accepts unbound. If the driver rejects unbound binds, the run switches to `NULL` in their place and says so under "Run" in the report. DML is explained, not executed. The only rows written are this run's `PLAN_TABLE` rows (normally `SYS.PLAN_TABLE$`, a global temporary table). The test deletes them by statement id and rolls back, so it leaves nothing behind. The report records where `PLAN_TABLE` resolved for the run.

Statements that `EXPLAIN PLAN` cannot take (`LOCK TABLE`, PL/SQL blocks, `{call}`, DDL, `RETURNING … INTO`) are listed as skipped, not failed. `SELECT … FOR UPDATE` is explained normally.

### Run it

Prerequisites:

- BC Gov VPN.
- `backend/src/main/resources/application-local.properties`, copied from `application-local.properties.example`, with the TEST database host, service, user and password, and the Oracle truststore (see the example file). Only the datasource starts; the rest of the application does not.
- The database user needs the grants listed in docs/migration-plan.md, open question Q4: SELECT/INSERT/UPDATE/DELETE on the RESULTS tables, the sequences, `V_CLIENT_PUBLIC`, `ORG_UNIT` and the FTA tables read. `EXPLAIN PLAN` needs the same privileges the statement would need to run, so a missing grant shows up as `ORA-01031` or `ORA-00942`.

From `backend/`:

```sh
RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=SqlCheckOracleIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
```

Without `RESULTS_IT_DB=true` the test is skipped. It takes a few minutes: roughly 1,500 statements, one round trip each. The test fails when any statement fails, so it can gate a pipeline that has database access.

To see which statements would be checked without a database, run the unit tests in `ca.bc.gov.nrs.results.api.parity.sql`. `SqlCatalogTest` builds the full catalog offline.

### Read the report

The run writes `backend/target/parity/sql-check.md` and `sql-check.json` (under `<build.dir>/parity` when `-Dbuild.dir` is set). It also prints a one-paragraph summary.

- **Counts**: statements checked, split into static and dynamic; ok, failed and skipped; fragments not covered.
- **Run**: database user, current schema, where `PLAN_TABLE` resolved, the bind mode, and how many plan rows were removed.
- **Failures by class**: grouped by the class that owns the constant, or that issued the statement for dynamic SQL. Each failure shows the ORA code and message and the statement as written in the code. `sql-check.json` (`notOk[].checkedSql`) also has the bind-rewritten statement that was explained. Common codes:
  - `ORA-00942` table or view does not exist: a wrong table name, or a missing SELECT grant or synonym.
  - `ORA-00904` invalid identifier: a wrong or misspelled column name.
  - `ORA-01031` insufficient privileges: a grant is missing (Q4).
  - `ORA-00932` / `ORA-01722` type mismatches. With unbound binds Oracle assumes every bind is `VARCHAR2`, so a few mismatches may be reported that do not occur at runtime with typed binds. Check the Java bind type before changing SQL.
  - `ORA-00933` / `ORA-00936` / `ORA-00907` syntax errors.
  - `ORA-01039` insufficient privileges on underlying objects of the view: an `EXPLAIN PLAN` artifact, not a
    runtime error. Explaining a query over a view (`V_CLIENT_PUBLIC`, `CLIENT_ACRONYM`) needs grants on the view's
    base table, which the app user does not have; a real SELECT through the view works. Caution: Oracle reports
    01039 first, so it can hide a real `ORA-00942` in the same statement (a base table that is not granted, as
    `THE.FOREST_CLIENT` was). For those statements, check the other tables they read.
  - `ORA-00911` invalid character on a statement containing `%1$s`: a `String.format` template the catalog could not
    fill; harmless. Likewise a static SELECT-list fragment whose subquery contains `FROM` (StandardsUnitSearchDao)
    can be explained on its own and fail with `ORA-00923`; check the built statements under it instead.
- **Skipped**: statements `EXPLAIN PLAN` cannot take, for a manual check.
- **Dynamic SQL not covered**: fragments and templates that no recorded statement contains. To cover one, add a sample to `SqlSamples` with inputs that reach that branch. The table under it lists every class that builds SQL at runtime. "Driver notes" lists classes the driver could not build and calls that timed out.

When a **dynamic** statement fails, first check that it can really be built that way: generated inputs can produce combinations that the service layer never sends. If the statement is an artefact, tighten the taint rules in `DynamicSqlDriver` or cover the class with a sample. Fix the code only if the statement can really occur.

## Legacy parity

The legacy PL/SQL packages are still installed on TEST, where the old app still runs. The legacy parity tests call them and the new services on the same data and compare the results field by field. This is the `*IT` parity test from docs/migration-plan.md, "Porting conventions" item 7. Code: `backend/src/test/java/ca/bc/gov/nrs/results/api/parity/legacy`.

- **Read parity** (`LegacyReadParityIT`): for each sampled opening and each screen, it calls the screen's legacy GET procedure the way the Struts action did (`P_ACTION='GET'`, `P_NEW_OPENING_ID`, and the user's tombstone parameters). It then calls the new service bean with the same test user and diffs the two. Screens covered: tombstone, 301, 305, 310 (plus the layers of each SU), 313, 315, 316 (each disturbance), 317 (each activity, including the tombstone object and the planting-stock VARRAY), 320, 321 (current and latest archived, plus the four sub-packages for each polygon), 325, 329, 330, 401, 521, 610, 615 (recent events), 201 (a few inbox criteria) and 501 (a few regimes).
- **Write parity** (`LegacyWriteParityIT`): each scenario makes the same change twice from the same starting data. It runs once through the legacy procedure and once through the new service, each in its own transaction. For each run it captures the before and after rows of the touched tables and the `RESULTS_AUDIT_EVENT` / `RESULTS_AUDIT_DETAIL` rows created, then rolls back. It then compares the two runs' effects and their outcomes (the error keys). Scenarios:

  | Scenario | Change |
  |---|---|
  | `W305-prime` | 305 Save makes a second tenure the prime licence |
  | `W315-remove` | 315 Delete of a planned activity |
  | `W325-declare` | 325 Save declares a PH milestone today |
  | `W132-comment` | 132 Save adds an opening comment |
  | `W317-amount` | 317 Save changes a planned activity's planned amount (legacy GET, then SAVE with the GET's values) |

Without Oracle, the comparison, normalisation, diff, safety-check and report code runs as ordinary unit tests (`*Test` in the same package).

### Run it

Prerequisites are the same as for the SQL check: VPN, plus `application-local.properties` pointing at **TEST**. The legacy packages exist only there. The database user also needs EXECUTE on the legacy packages and SELECT on `ALL_SOURCE`, `ALL_DEPENDENCIES`, `ALL_TRIGGERS`, `ALL_ARGUMENTS`, `ALL_TYPE_ATTRS` and `ALL_COLL_TYPES`, which are normally visible for granted objects.

From `backend/`:

```sh
# read parity (read-only)
RESULTS_IT_DB=true SPRING_PROFILES_ACTIVE=local ./mvnw -B verify -Dit.test=LegacyReadParityIT \
    -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false

# write parity (needs the extra flag; every run is rolled back)
RESULTS_IT_DB=true RESULTS_IT_WRITE=true SPRING_PROFILES_ACTIVE=local ./mvnw -B verify \
    -Dit.test=LegacyWriteParityIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false
```

| Variable | Default | Meaning |
|---|---|---|
| `RESULTS_IT_DB` | unset (skipped) | `true` to run any Oracle test |
| `RESULTS_IT_WRITE` | unset (skipped) | `true` to also run the write parity |
| `RESULTS_PARITY_OPENINGS` | none | Comma-separated opening ids. They are compared first, and the write scenarios try them first. |
| `RESULTS_PARITY_SAMPLE` | `1` | Openings picked automatically per category. The categories are each status (APP/AMD/SUB/AMG/DFT/FG/RET), activities and disturbances, planting, forest cover, archived forest cover, declared milestones, several tenures, standards amendments and attachments. `0` uses only the configured ids. |
| `RESULTS_PARITY_CHILD_LIMIT` | `5` | Maximum child cases per opening (SUs, ATUs, polygons, events) |
| `RESULTS_PARITY_SCREENS` | all | Comma-separated screen or scenario ids to run, e.g. `315,316,W305-prime` |
| `RESULTS_PARITY_USER` | `PARITY_TEST` | IDIR name of the synthetic test user (written only inside rolled-back transactions) |
| `RESULTS_PARITY_ROLES` | `RESULTS_SYSTEM_ADMIN` | The user's FAM roles, comma-separated with scopes, e.g. `RESULTS_DECLARATION_DISTRICT-DCK` or `RESULTS_UPDATE_FOREST_CLIENT-00012345`. Both sides get the same user context (ministry flag, org unit, client). |
| `RESULTS_PARITY_STRICT` | `false` | `true` fails the test when there is any unexpected difference. By default the tests only write the reports. |
| `RESULTS_PARITY_REVIEWED_COMMITS` | none | Objects whose COMMIT was reviewed and is not on a read path. Applies to reads only; the write parity never honours it. |

### Safety rules

- **Read-only by default.** Legacy GETs still write the `RESULTS_TOMBSTONE_TEMP` temporary table and the package globals. Each legacy call and each new call therefore runs in its own transaction, which is always rolled back.
- **Writes** run only with `RESULTS_IT_WRITE=true`. Each side runs in a `REQUIRES_NEW` transaction that is marked rollback-only before anything runs. After every scenario the test re-reads the watched tables and **fails hard** if they differ from the starting rows. Mail is switched off (`results.mail.send-enabled=false`). After-commit hooks never fire because nothing commits.
- **No committing code is called.** Before a package is used, the test reads the live source (`ALL_SOURCE`) of the package, of everything it depends on in `THE` (transitively through `ALL_DEPENDENCIES`) and, for writes, of the enabled triggers on the watched tables. It refuses the package if that source contains `COMMIT`, `ROLLBACK` (other than `ROLLBACK TO` a savepoint), `PRAGMA AUTONOMOUS_TRANSACTION` or dynamic DDL. Refusals show as skipped cases in the report.
  - The static check of nr-mof-db found only `RESULTS_401_ATTACHMENTS` (COMMIT after its insert and update) and `RESULTS_601_BATCH_SCRIPT` (an autonomous `set_email_sent_ind`); see `docs/legacy/plsql-catalog.md`, "Commit / transaction behaviour". 401 is allowed for its GET only (`ParitySupport.READ_REVIEWED`) and is never used for writes.
- The test user is synthetic. Its id lands only in audit columns of rows that are rolled back.

### Read the reports

The runs write `read-parity.md` / `.json` and `write-parity.md` / `.json` to `<build dir>/parity` (`backend/target/parity` by default). Use `-Dparity.report.dir=...` to write them elsewhere.

- **Summary**: one row per screen or scenario, with these columns:
  - cases and skipped cases
  - **Unexpected**: differences that count against parity
  - **Expected (register)**: differences matched by the allow-list
  - **Order**: same rows in a different order
  - **Format only**: same value written differently
  - **Unmapped**: fields with no counterpart
- **Unexpected differences**. Each one has the case (opening, ATU, polygon), where it was found and both values. Where names `P_X ~ path` for a scalar, `P_RESULTS[key=value].field` for a cursor cell, or `TABLE[PK=..].COLUMN` / `TABLE inserted[...]` for a write effect. The kinds are:
  - `VALUE`: the values differ
  - `MISSING_ROW`: a legacy row the new service lacks
  - `EXTRA_ROW`: a new row legacy lacks
  - `ERROR`: one side failed, or the two sides gave different message keys. A legacy exception such as an unhandled NO_DATA_FOUND counts here.
  - `EXCEPTION`: the new call threw a non-rule exception, or the starting data changed between the two runs
- **Order differences** are listed apart. Several legacy cursors had no reliable order (R59), so check whether the screen's order matters before treating one as a bug.
- **Expected differences (register)**: differences matched by `src/test/resources/parity/expected-differences.json`, with the register id and note. A unit test checks that every id cited there is a row of the decision register in docs/migration-plan.md marked Fix, Fixed or Change.
- **Format-only differences**: values that are equal once normalised. Blanks and nulls, numbers (`1.50` = `1.5`, thousands separators, leading blanks), dates (JDBC `2020-01-31 00:00:00.0` = `2020-01-31`, AM/PM and ISO forms) and `Y`/`Yes`/`true` each count as equal. They matter only where the screen shows the text as is.
- **Unmapped fields**: legacy outputs with no new field, and new fields with no legacy output. Most are screen-only flags or inputs echoed back. Turn them into an alias or an ignore in the screen mapping.
- **Write effects**: a scenario compares, per table:
  - which rows were updated, and their after values
  - which rows were deleted
  - which rows were inserted. Generated keys become `<TABLE#n>` and the columns that reference them follow. Timestamps inside the run window become `<now>` or `<today>`. `ENTRY_TIMESTAMP` and `UPDATE_TIMESTAMP` are ignored.

  The "Skipped / informational" section gives each table's effect counts for both sides. Legacy's Java form validators are not run on the legacy side, because the procedure is called directly. A value that only the legacy form would have rejected therefore shows up as an `ERROR` difference.

The screen mappings and sample SQL were written without access to Oracle. Expect the first run to report some mapping noise ("Unmapped fields", or a cursor column under another name) that needs fixing in `ReadScreens` before the differences can be trusted.

### Add a screen or a scenario

- **Parameter list**: `src/test/resources/parity/legacy-procs/<PACKAGE>.txt` holds one `NAME KIND MODE` line per parameter under `[PROCEDURE]`, in call order. The kinds are `VARCHAR`, `NUMBER`, `CURSOR`, `BLOB`, `STRUCT:<type>` and `ARRAY:<type>`.
  - Most files were generated from the nr-results package descriptors (`data/pkgdefinitions`), which are exactly what legacy bound, by position.
  - `RESULTS_TOMBSTONE`, `_313`, `_317` and `_521` were generated from the nr-mof-db package specs.
  - Copy the descriptor or spec for a new package. The test logs a mismatch with `ALL_ARGUMENTS` as an informational finding.
- **Read screen**: add a `ReadScreen` to `ReadScreens.all()`:
  - `ReadScreen.opening(id, description, (ctx, openingId) -> cases)` runs once per sampled opening. Use `ReadScreen.global` for a search.
  - Each `Case` is a legacy call (signature plus inputs, usually `tombstoneGet(id, user)` plus the screen's keys), the new service call (`ctx.bean(Service.class)...`) and a `ScreenMapping`.
  - Matching names (`P_NAR_AREA` ↔ `narArea`, `SILV_BASE_CODE` ↔ `silvBaseCode`) need nothing. Use `alias` for renamed outputs and `list(cursor, listPath, keyFields...)` to pair a cursor with a list. `column` renames a cursor column. `ignoreLegacy`, `ignoreModern`, `ignoreColumns` and `ignoreFields` cover fields with no counterpart. Use `unorderedList` where order means nothing.
- **Write scenario**: add a `WriteScenario` to `WriteScenarios.all()`:
  - a `prepare` query that keeps the `/*OPENINGS*/` marker, so the configured openings are tried first
  - the tables the change can touch. Rows that leave the opening must stay inside the predicate. `openingTables()` already adds OPENING, CUT_BLOCK_OPEN_ADMIN, CUT_BLOCK, STOCKING_MILESTONE and the audit tables.
  - the legacy call, made exactly as the Struts action made it
  - the new service call with the same input

  Before adding one, check the package in nr-mof-db `PACKAGE_BODIES` (by file name) for `COMMIT` or `AUTONOMOUS_TRANSACTION`. The run checks again against the live source and refuses the package if it finds either.
- **Deliberate difference**: add a rule to `expected-differences.json` with the register id, the screen and the narrowest `location` / `legacy` / `modern` regexes that match it, plus a note. The regexes are Java regexes and must match the whole value. Only cite rows marked Fix, Fixed or Change.
