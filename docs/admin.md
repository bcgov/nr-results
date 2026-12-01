# Admin: Activity Codes (RESULTS510), District Options (RESULTS515), Reports

Ported in phase 10. Legacy specs: docs/legacy/screens.md AD510, AD515 and "R Reports and printables";
nr-results `database/ddl/pkg/RESULTS_510_ACTIVITY_MAINT.pks` and `RESULTS_DISTRICT_OPTIONS.PKS`.
SQL is unverified against Oracle.

## RESULTS510 Activity Maintenance (`/admin/activity-codes`)

- Backend `admin/activitycodes` (`Act510*`), `controller/v1/Act510Controller`.
- `GET /api/v1/results/admin/activity-codes?baseCode=&techniqueCode=` (`RESULTS510ACTIVITYMAINTACTION/Go`): the
  SILV_ACTIVITY_XREF rows of a base (and technique), ordered base, technique NULLS FIRST, method NULLS FIRST.
- `POST /api/v1/results/admin/activity-codes` (`.../Save`): no id adds a base/technique/method combination
  (duplicate check with NVL'd technique and method: "This Base, Technique and Method combination already exists.");
  an id changes the unit cost only, with the revision check. Returns the list re-read with the last Go criteria.
- Every RESULTS510 action is granted to RESULTS_SYSTEM_ADMIN only.
- Code lists: a Save evicts the cached lists built from SILV_ACTIVITY_XREF (`results.lookup.baseTechMethXref`,
  `.341`, `dnTechniqueCodes`) after commit. Legacy CodesManager (per session, refreshed every 5 minutes) would have
  shown the change within 5 minutes; the browser keeps its own copy for the page's lifetime, as legacy kept it
  for the session.
- Not audited: no trigger or audit table, and the package turned RESULTS auditing off.

## RESULTS515 District Options (`/admin/district-options`)

- Backend `admin/districtoptions` (`Dist515*`), `controller/v1/Dist515Controller`. RESULTS_APPROVAL and
  RESULTS_SYSTEM_ADMIN.
- `GET .../admin/district-options/context`: the District drop-down (`results.lookup.orgUnitFiltered` with the
  user's org unit), whether it is enabled (System Admin), and the default district (the user's own).
- `GET .../admin/district-options?orgUnitNo=` (`/Go`), `POST .../admin/district-options` (`/Save`):
  RESULTS_DISTRICT_PROFILE (GEN_OPENING_NUMBER_IND, INBOX_NOTIFIER_EMAIL_ADDRESS). No revision adds the row.
- Server-side access (legacy only filtered the drop-down): own org unit, or a System Admin's drop-down entries.

## Reports (`/reports`)

Frontend only. Legacy Reports > JCRS Reports opened `jcrs-report-url&folderUri=/JCRS/RESULTS/Reports`; the page
links `VITE_JCRS_REPORTS_URL` with that folder, lists the 31 JCRS reports and CSV extracts, and points to the
printables in RESULTS screens (Opening Summary Report on RESULTS301, map pages, the 312 amendment print). Legacy
had no CSV export inside RESULTS; `RESULTS701REPORTACTION` was never mapped and is not ported.
