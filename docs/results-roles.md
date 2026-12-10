# RESULTS roles in FAM

The 15 roles created for RESULTS in FAM, and how they differ from legacy RESULTS. The setup steps, ranking and
grant loading are in [fam-roles.md](fam-roles.md); this doc is the role list. What each role can do (every screen,
button and rule) is in [rbac.md](rbac.md); a plain-language version for business areas, FAM delegated
administrators and the help desk is [rbac-guide.md](rbac-guide.md).

## 1. Why 15 roles, not 9

Legacy RESULTS had nine WebADE roles. A WebADE assignment carried the user's organization (district or forest
client), so one role served every kind of user.

In FAM a role's scope is fixed when the role is created: it requires a district, a region, a forest client, or
nothing. A role cannot require an optional scope. Four of the nine legacy roles (Declaration, Update, Reporting, View Only) are held by more than one kind of user
(ministry district, licensee, HQ), so each of those is split into one FAM role per kind of holder.

## 2. Role list

Scope is what FAM requires when a role is granted. Region is not required on any role (§4).

| Role code | Name | Description | Scope |
|---|---|---|---|
| `RESULTS_SYSTEM_ADMIN` | Administrator | System administrator (HQ). Full access to every screen and opening in every organization. | None |
| `RESULTS_APPROVAL` | District Approver | District approver / district manager. Approves or rejects amendments, standards proposals, amalgamations and s.108 relief applications. | District |
| `RESULTS_PREVIEW` | District Preview | District pre-approver. Can Pre-Approve / Not Approve inbox items and add preview comments for approvers. | District |
| `RESULTS_DECLARATION` | Forest Professional | Forest professional (licensee or ministry). Declares and undeclares milestones (with the 326 authorization) and manages s.108 attachments. Includes all Update permissions. | District |
| `RESULTS_DECLARATION_CLIENT` | Licensee Forest Professional | Licensee forest professional. Declares and undeclares milestones and manages s.108 attachments for their forest client. Includes all Data Entry permissions. | Forest client |
| `RESULTS_UPDATE` | District Data Entry | District data entry. Creates and updates openings, tenures, stocking standards, activities, forest cover, comments and attachments for their district. | District |
| `RESULTS_UPDATE_CLIENT` | Licensee Data Entry | Licensee data entry. Creates and updates openings, stocking standards, activities, forest cover, comments and attachments for their forest client. | Forest client |
| `RESULTS_REPORTING` | District Reporting | District reporting user. Read-only access to searches, openings, the inbox, event tracking and reports for their district. | District |
| `RESULTS_REPORTING_CLIENT` | Licensee Reporting | Licensee reporting user. Read-only access to searches, openings, the inbox, event tracking and reports for their forest client. | Forest client |
| `RESULTS_REPORTING_HQ` | HQ Reporting | HQ reporting user. Read-only access to searches, openings, the inbox, event tracking and reports across all organizations. | None |
| `RESULTS_VIEW_ONLY` | District View Only | District read-only user. Can view searches, openings, the inbox, submissions, standards, event tracking and reports. Cannot change anything. | District |
| `RESULTS_VIEW_ONLY_CLIENT` | Licensee View Only | Licensee read-only user. Can view their forest client's openings, searches, submissions and reports. Cannot change anything. | Forest client |
| `RESULTS_VIEW_ONLY_HQ` | HQ View Only | HQ read-only user. Can view searches, openings, the inbox, submissions, standards, event tracking and reports across all organizations. Cannot change anything. | None |
| `RESULTS_PROJECT_UPDATE` | Project Manager | Silviculture project manager. Creates and maintains projects, project units and unit bid prices, and sets the project id on activities. | None |
| `RESULTS_PROJECT_VIEW` | Project Viewer | Silviculture project viewer. Read-only access to project search, opening projects and project details. | None |

A suffixed role keeps the rank of its base role ([fam-roles.md](fam-roles.md) §2): `RESULTS_UPDATE_CLIENT` ranks as
`RESULTS_UPDATE`, `RESULTS_VIEW_ONLY_HQ` as `RESULTS_VIEW_ONLY`, and so on.

## 3. Differences from legacy RESULTS

| Area | Legacy RESULTS | New RESULTS |
|---|---|---|
| Number of roles | 9 WebADE roles | 15 FAM roles. The nine legacy names are kept; four of them gain six `_CLIENT` or `_HQ` variants between them. |
| Where the organization lives | On the WebADE assignment | In the role granted: FAM appends it to the role name at grant time (e.g. `RESULTS_UPDATE_CLIENT_FOREST_CLIENT-00012345`, `RESULTS_UPDATE_DISTRICT-DCK`). |
| Who a role serves | One role for every kind of holder | One role per kind of holder: district, licensee (forest client) or HQ. |
| Optional scope | A role could be assigned with or without an organization | Not possible in FAM. A role requires its scope or has none. |
| Region scope | Used by the XML upload check only | Not required on any role. The upload check is gone (ESF stays). A region-scoped user would behave as unscoped HQ. |
| Names | Role codes only | Each role also has a display name (shown on pickers and permission pills) and a description. |
| Screen and button access | `ACTION_LNK` grant matrix per WebADE role | Unchanged: the same matrix, applied to the base role of each FAM role. |

Legacy sources: `nr-results` `ResultsUser.java:38-54`, `database/dml/webade/RESULTS_action_lnk.sql`, and
[legacy/screens.md](legacy/screens.md) §1.3 and §2.2.

## 4. Which role to grant at cutover

| Legacy assignment | FAM role to grant |
|---|---|
| Licensee user (forest client on the assignment) | The `_CLIENT` role, with each client held. Roles with no `_CLIENT` variant are not granted to licensees. |
| Ministry user with an org unit | The base role (district-scoped), with the org unit. |
| HQ user, Reporting or View Only | The `_HQ` role. |
| HQ user, System Admin | `RESULTS_SYSTEM_ADMIN`. |
| HQ user, Approval | `RESULTS_APPROVAL`, which requires a district (see §5). |
| Project roles | `RESULTS_PROJECT_UPDATE` / `RESULTS_PROJECT_VIEW`, alongside a main role. |

## 5. Open points

- **Backend mapping not done yet.** The backend recognises only the nine base names
  ([ResultsRoles.java](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsRoles.java)). The six
  `_CLIENT` and `_HQ` roles must be mapped to their base roles before users granted them get access.
- **RBAC drift test, with the mapping.** In the same change, add a unit test that fails CI when the action tables in
  [rbac.md](rbac.md) differ from `webade-action-grants.csv`, and update rbac.md §2.2 ("Today" column).
- **No unscoped Declaration or Update.** [fam-roles.md](fam-roles.md) §3 allows HQ-only holders, but no HQ variant
  was created for them. Confirm from the PROD WebADE export whether any exist; if so, add `_HQ` variants.
- **HQ Approval and Preview.** Both require a district. An HQ approver without an org unit has no matching role
  except System Admin. Confirm from the export.
