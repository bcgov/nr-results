# Projects (phase 10): RESULTS520, 521, 525

Silviculture projects: search (520), the projects of an opening (521, opening tab "Projects") and maintenance
(525, with its project units, Add Activity and project comments). Specs: [legacy/screens.md](legacy/screens.md)
"P520" / "P521" / "P525"; [legacy/plsql-catalog.md](legacy/plsql-catalog.md) `RESULTS_520_PROJECT_SEARCH`,
`RESULTS_521_OPENING_PROJ_LIST`, `RESULTS_525_MAINTAIN_PROJECTS`, `RESULTS_SILVICULTURE_PROJECT`,
`RESULTS_105_ACTIVITY_SEARCH.assign_activities`. SQL is unverified against Oracle.

## Backend (`ca.bc.gov.nrs.results.api.projects`)

| Class | Legacy |
|---|---|
| `SilvProjectKey` | `ProjectBeanKey`, `build_project_id`, `ProjectIdValidator` |
| `SilvProjectSql` | `get_completion_date`, `get_total_bid_price`, the 520/521 row columns (SQL) |
| `SilvProjectFigures` | the other `get_*` derived figures and `MaintainProjectsFieldManager` labels |
| `SilvProjectRules` | `RESULTS_SILVICULTURE_PROJECT.validate` (+ `set_add_defaults`, `set_change_defaults`, `validate_remove`) |
| `Proj520Rules` / `Proj520Query` / `Proj520Service` | `ProjectSearchValidationManager`, `RESULTS_520_PROJECT_SEARCH.get`, `handleGet` |
| `Proj521Service` | `RESULTS_521_OPENING_PROJ_LIST.GET` (tombstone view security, then `get_list`) |
| `Proj525Rules` / `Proj525Dao` / `Proj525Service` | `MaintainProjectsValidationManager`, `getUserPermission`, `RESULTS_525_MAINTAIN_PROJECTS` get/save/remove/save_item/remove_item, `assign_activities` |
| `opening.comment.SilvProjectCommentService` | RESULTS131/132 for source PROJ (reuses `CommentService` / `CommentDao`) |

Activity writes (`save_item`, `remove_item`) go through the phase 5 core (`AtuDraft` + `AtuStore.change`, so
post-save re-derives the project status, R57, and recalculates the opening milestones) under an opening UPD event
(`AtuAudit.setupAudit`). Project writes audit with project events: "Project record entry" (add), "Project details
modified" (change), DEL "Project deleted".

## Endpoints (`/api/v1/results`)

| Method + path | Gate (WebADE) |
|---|---|
| `GET /projects/search/defaults` | `RESULTS520PROJECTSSEARCHACTION` |
| `POST /projects/search` | `…520…/Search` + `RESULTS_520_PROJECT_SEARCH.GET` |
| `GET /openings/{id}/projects` | `RESULTS521OPENINGPROJECTSACTION` + `RESULTS_521_OPENING_PROJ_LIST.GET` |
| `GET /projects/new` | `RESULTS525MAINTAINPROJECTACTION` |
| `GET /projects/lookup?projectId=` | `…525…/Go` + `RESULTS_525_MAINTAIN_PROJECTS.GET` |
| `GET /projects/{id}` | `…525…` + `.GET` |
| `POST /projects`, `PUT /projects/{id}` | `…525…/Save` + `.SAVE` |
| `POST /projects/{id}/delete` | `…525…/Delete` + `.REMOVE` |
| `PUT /projects/{id}/units/{atuId}` | `…525…/Save Update` + `.SAVE_ITEM` |
| `POST /projects/{id}/units/{atuId}/remove` | `…525…/Remove` + `.REMOVE_ITEM` |
| `POST /projects/{id}/units` (Add Activity) | `…525…/Add Activity` + `RESULTS105ACTIVITYSEARCHACTION/Select` |
| `/projects/{id}/comments[...]` | the RESULTS131/132 gates of the opening comment endpoints |

The service re-checks `getUserPermission` (System Admin, district jurisdiction over the project's org unit, or a
client number) and Add Activity's state (saved, not Cancelled) on the server (S9 convention).

## Frontend

- `/projects/search/*` → `pages/projects/ProjectSearchRoutes` (`ProjectSearchPanel`); `ProjectLookupModal` is the
  RESULTS317 Project Id magnifier.
- `/projects/maintain/*` → `MaintainProjectRoutes`: `` / `new` (blank), `:projectId`, `:projectId/comments/*`
  (`CommentRoutes` with owner `PROJ` and a `scope`, outside the opening shell).
- Opening tab `projects` → `pages/opening/projects/OpeningProjectsTab`.

## Decisions

- **R25** (ruling pending, built as recommended): Add Activity sends the project revision; a stale project rolls the
  assignment back with `record.modified2`.
- **R7**: `remove_item` and `save_item` on a stale or vanished activity throw `record.modified2` (legacy discarded or
  silently skipped).
- Kept as legacy: `assign_activities` writes no audit and does not re-derive either project's status; comment
  orphaning on project delete (R47); "Total Actual On-Site Cost" label nearly always shown; the first 520 menu entry
  starts without defaults.
- Not ported: 525 Map View (external map viewer on the `*_MAP_IMAGE` bounding boxes; live maps are phase 10 MAPS).
