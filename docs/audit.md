# Audit trail (Java replacement for RESULTS_AUDIT and the audit triggers)

Decision D10: the app writes `RESULTS_AUDIT_EVENT` and `RESULTS_AUDIT_DETAIL` itself. It never
touches `RESULTS_GLOBALS`, so the 25 legacy `RESULTS_*_AR_IUD_TRG` triggers stay silent (their
gates are closed in a fresh session) and nothing is written twice. Spec:
[legacy/plsql-catalog.md §2.1](legacy/plsql-catalog.md).

## Pieces (`backend/src/main/java/ca/bc/gov/nrs/results/api/audit/`)

| Class | Replaces |
|---|---|
| `AuditService.startEvent` | `RESULTS_AUDIT.INSERT_AUDIT_EVENT`, including status lookups, the `ES` tolerance and the reuse rules (AMD open event; COR and UPD/VAR/MIN/MIL/SPA/197 same truncated-time text as `SYSDATE`, i.e. the same second: D11) |
| `AuditContext` (bound to the transaction) | `RESULTS_GLOBALS`. Cleared when the transaction ends, so state can't leak between requests as the package globals could |
| `AuditService.record(table, op, oldRow, newRow)` | The audit trigger on that table: gate, business identifier, one detail per audited column |
| `AuditTables` | Each trigger's gate (OPN / AMD / REG / EN) and business identifier, quoted from the trigger |
| `AuditRules` + `audit/trigger-columns.csv` | Each trigger's per-column rules: which columns, compare semantics (NVL sentinel, day compare, raw compare), value formatting |
| `OracleText` | Oracle text conversions: `TO_CHAR(number)` (`.5`), `CONVERT_TO_CHAR_TRUNC_TIME` (`YYYY-MM-DD[ HH:MI:SS AM]`), `trim_long_string` |
| `auditRegimeChange`, `auditFrpa197RegimeChange`, `deleteEmptyEvent`, `setEmailSentInd` | The matching `RESULTS_AUDIT` procedures |

`trigger-columns.csv` (872 rules, 22 tables) is generated, not hand-written:
`python3 -I tools/audit-spec/generate.py ../nr-mof-db`. The generator parses the trigger
source and fails on any construct it doesn't recognise. Counts match the catalogue.

## Using it in a DAO/service

Inside the `@Transactional` service method, at the point the legacy routine called
`INSERT_AUDIT_EVENT`:

```java
audit.startEvent(AuditEventRequest.forOpening(openingId, "UPD", "Opening/related details were modified.", user));
Map<String, Object> before = dao.readRowForUpdate(openingId);   // full row, upper-case column names
dao.update(...);
Map<String, Object> after = dao.readRow(openingId);
audit.record("OPENING", "U", before, after);
```

Call `record` after every insert, update and delete on an audited table, whether or not an event
is active: with no event it does nothing, like the triggers with auditing off. Call `stop()`
where legacy called `RESET_ALL; SET_AUDITING_ENABLED_IND('N')`.

## Legacy behaviour kept on purpose

- NULL vs sentinel changes are not audited (e.g. NULL → 0 on numbers; NULL → '0' on
  `CUT_BLOCK_OPEN_ADMIN` string columns compared with `NVL(x,0)`).
- `:NEW != :OLD` compares skip changes to or from NULL.
- Some dates compare by day only (CBOA disturbance/harvest dates, `OPENING.APPROVE_DATE`,
  milestone dates, project dates).
- A value over 250 characters fails the save (`AuditValueTooLongException`), as ORA-06502 did.
- Identifier lookups that find no row fail the save, as the triggers' `SELECT ... INTO` did.

## Geometry audit (`api/geometry/`)

`GeoAudit` replaces the three BEFORE-row geometry triggers `RESULTS_OG/ATUG/SSG_AR_IUD_TRG` and
`RESULTS_AUDIT.INSERT_AUDIT_GEOM_DETAIL`: one `RESULTS_AUDIT_DETAIL` row (column `GEOMETRY`, values
`'Spatial'`: I new, U old and new, D old) plus a `RESULTS_AUDIT_GEOMETRY` snapshot copied with
`INSERT ... SELECT` from the geometry row (the geometry never leaves the database; the row's
`update_userid` / `update_timestamp` go in as both entry and update values). Gate EN: whenever an
event is active, whatever the opening status. Business identifiers as the triggers: `Opening Id: n`,
`ATU Id: n`, `SU Id: n` (and `SU Id: ` with no id on an SU geometry delete, the trigger read `:NEW`).

| Call | When |
|---|---|
| `inserted(table, key)` | right after the INSERT (snapshot of the new row) |
| `beforeDelete(table, key)` | right before the DELETE (snapshot of the old row) |
| `updated(table, key, before, after, geometryChanged)` | right after the UPDATE; audited only if a compared column changed (NVL sentinels as the trigger) or the geometry changed (`SDO_GEOM.RELATE(old,'EQUAL',new,0.0005) = 'FALSE'`, evaluated in SQL before the UPDATE); `attributes(table, key)` reads the compared columns |

Callers: `GeoExhibitA` (Exhibit A copies, 301/302/311), `AtuStore.remove`, `Su311Dao.removeSu`,
`OpeningDeleteCascade` (steps 4, 11f, 23). `FOREST_COVER_GEOMETRY`, `STOCKING_STANDARD_AMD_GEOMETRY`
and the archive geometry tables have no audit trigger.

The snapshot holds the stored geometry, i.e. after any `*_BR_IU_TRG` rectify; legacy's firing order
between the two BEFORE triggers was undefined.

## Open

- `ACTIVITY_TREATMENT_UNIT.ATU_START_DATE` is the one date the trigger converted implicitly, so
  its audit text follows the legacy session's `NLS_DATE_FORMAT`. Configured by
  `results.audit.legacy-nls-date-format` (default `dd-MMM-yy`, Oracle's AMERICA default);
  confirm against existing `RESULTS_AUDIT_DETAIL` rows for that column (migration plan Q4).
