# FAM role setup

Create nine RESULTS roles in FAM, named exactly as the legacy WebADE roles, in TEST and PROD. The app signs users in
through BC Gov SSO and reads their FAM roles from the token (`client_roles` for the client id checked as `azp`). It
recognises only these nine names, each optionally followed by an organisation scope suffix.

Because the names match legacy, every WebADE role assignment maps one-to-one to a FAM grant at cutover
([cutover.md](cutover.md) P10, P11). The only change is where the organisation lives: WebADE stored it on the
assignment, FAM puts it in the role name's scope suffix.

What each role can do, screen by screen and button by button: [rbac.md](rbac.md). In plain language, with which
role to grant: [rbac-guide.md](rbac-guide.md).

Code: `backend/.../security/ResultsRoles.java` (names, ranking), `FamRoles.java` (suffix parsing),
`util/RequestUtil.java` (client, district, ministry user). Legacy: `nr-results` `ResultsUser.java:38-54`,
`database/dml/webade/RESULTS_action_lnk.sql`; role behaviour in [legacy/screens.md](legacy/screens.md) §1.3 and §2.2.

> **Update:** the roles actually created in FAM are listed in [results-roles.md](results-roles.md): 15 roles, with
> six `_CLIENT` and `_HQ` variants of four of the nine below, because FAM cannot require an optional scope. That doc also
> covers how they differ from legacy. Where it disagrees with the "nine roles" wording here, it wins.

## 1. Roles to create

The name must match exactly. Trim the description if FAM limits its length.

| # | Role name (FAM = legacy WebADE) | Description |
|---|---|---|
| 1 | `RESULTS_SYSTEM_ADMIN` | RESULTS system administrator (HQ). Full access to every screen and opening in every organisation, including activity code maintenance, projects, forest cover delete and the SP Exempt field. Includes all Approval permissions. |
| 2 | `RESULTS_APPROVAL` | District approver / district manager. Approves or rejects amendments, standards proposals, amalgamations and s.108 relief applications; deletes and retires openings; maintains district options, for their own org unit. Includes all Declaration permissions. |
| 3 | `RESULTS_PREVIEW` | District pre-approver. Pre-Approves / Not Approves inbox items and adds preview comments for approvers. Must be granted with another RESULTS role (e.g. Update or Declaration) to open the inbox. |
| 4 | `RESULTS_DECLARATION` | Forest professional (licensee or ministry). Declares and undeclares milestones and manages s.108 attachments. Includes all Update permissions. |
| 5 | `RESULTS_UPDATE` | Data entry (licensee or district). Creates and updates openings, tenures, stocking standards and amendments, activities, disturbances, forest cover, comments and attachments, annual silviculture, amalgamation submissions, standards proposals and treatment regimes. (RESULTS XML submissions go through ESF, which checks the user's WebADE roles.) |
| 6 | `RESULTS_REPORTING` | Reporting user. Read-only access to searches, openings, the inbox, event tracking and reports, plus the client and treatment-regime lookups. |
| 7 | `RESULTS_VIEW_ONLY` | Read-only access to RESULTS searches, openings, the inbox, data submissions, standards, event tracking and reports. Cannot change anything. |
| 8 | `RESULTS_PROJECT_UPDATE` | Silviculture project manager. Creates and maintains projects, project units and unit bid prices (screens 520, 521, 525), and sets the project id on activities. |
| 9 | `RESULTS_PROJECT_VIEW` | Silviculture project viewer. Read-only access to project search, opening projects and project details (screens 520, 521, 525). |

## 2. Ranking and project roles

The seven main roles are ranked; holding one includes every role below it, so a user needs only their highest. As in
legacy, Preview ranks above Declaration, but on its own it cannot open the inbox.

```mermaid
flowchart TB
  SA[RESULTS_SYSTEM_ADMIN<br/>HQ administrator] --> AP[RESULTS_APPROVAL<br/>District approver]
  AP --> PR[RESULTS_PREVIEW<br/>Pre-approver]
  PR --> DE[RESULTS_DECLARATION<br/>Forest professional]
  DE --> UP[RESULTS_UPDATE<br/>Data entry]
  UP --> RP[RESULTS_REPORTING<br/>Reporting]
  RP --> VO[RESULTS_VIEW_ONLY<br/>Read only]
  subgraph Project roles: outside the ranking, project screens only
    PU[RESULTS_PROJECT_UPDATE]
    PV[RESULTS_PROJECT_VIEW]
  end
```

An arrow means "includes all permissions of". The two project roles never include, and are never included by, a
ranked role. System Admin is the only ranked role that reaches the project screens without one.

## 3. Scopes

Each grant carries the user's organisation as a suffix on the role name:

| Who | Suffix | Example |
|---|---|---|
| Licensee (BCeID Business) | `_FOREST_CLIENT-nnnnnnnn` (8-digit client number) | `RESULTS_UPDATE_FOREST_CLIENT-00012345` |
| Ministry district | `_DISTRICT-<org unit code>` | `RESULTS_APPROVAL_DISTRICT-DCK` |
| Ministry region | `_REGION-<code>` | `RESULTS_VIEW_ONLY_REGION-KOOTENAY_BOUNDARY` |
| HQ | none | `RESULTS_APPROVAL` |

The app accepts any of the nine roles with or without a scope. Which roles get which scope is a FAM setup decision;
this follows legacy's pattern:

| Role | Licensee (client) | Ministry (district) | Unscoped |
|---|---|---|---|
| `RESULTS_SYSTEM_ADMIN` | – | – | Yes (HQ; sees every organisation) |
| `RESULTS_APPROVAL` | – | **Required** (approves only in own district) | HQ approvers only |
| `RESULTS_PREVIEW` | – | **Required** (pre-approves in the record's district) | – |
| `RESULTS_DECLARATION` | Yes | Yes | HQ only |
| `RESULTS_UPDATE` | Yes | Yes | HQ only |
| `RESULTS_REPORTING` | Yes | Yes | Yes |
| `RESULTS_VIEW_ONLY` | Yes | Yes | Yes |
| `RESULTS_PROJECT_UPDATE` | – | – | Yes (project screens ignore organisation) |
| `RESULTS_PROJECT_VIEW` | – | – | Yes |

- **Licensee roles** are set up in FAM as client-scoped roles, so FAM appends the client number when a delegated
  admin grants access. Users see and change only their own clients' openings; a user holding several clients picks
  which one they are acting for (the active-organisation header).
- **District scope** is the ministry user's org unit (confirmed with FAM, Q2). Approval actions and editing
  district-owned openings depend on it.
- **Unscoped** users are treated as HQ ministry users with no org unit: they read everything their role allows, but
  an unscoped grant never counts as belonging to a specific organisation
  ([business-decisions.md](business-decisions.md) SEC3).
- An IDIR user who also holds a client-scoped grant is legacy's BCTS-as-client user and is treated as a licensee for
  ownership checks.

## 4. Loading grants

Every current legacy user is granted in FAM before go-live, from an export of PROD WebADE ([cutover.md](cutover.md)
P11).

1. Create the nine roles for RESULTS in FAM, in TEST and in PROD, attached to the RESULTS CSS integration whose
   client id the backend checks (`KEYCLOAK_CLIENT_ID`).
2. Export the RESULTS role assignments from PROD WebADE: user, role, and the org unit or forest client on each.
3. Recreate each assignment as a FAM grant:
    - licensee user → the role with `_FOREST_CLIENT-nnnnnnnn` for each client held;
    - ministry user with an org unit → the role with `_DISTRICT-<code>` (regions `_REGION-<code>`);
    - HQ user → the role unscoped.
4. Who grants: the business area's FAM admin for ministry roles; each licensee's FAM delegated admin for licensee
   roles, or FAM support bulk-loads from the export.
5. Sign in on TEST with one user per role and one BCeID licensee and check each sees the expected screens.

A user only needs their highest ranked role. Preview and the project roles are the exception: they are granted
alongside a main role.

## 5. Open points

- **Region scope is not used.** The only reader of `_REGION-` was the XML upload check (`XmlGrant`), removed with the
  upload (December 2026: ESF stays); on every screen a region-scoped user behaves as an unscoped HQ user. If the
  WebADE export shows region-level users who need region rights on screens, that is a code change.
- **The licensee column follows legacy's pattern; the code doesn't enforce it.** Confirm the real role-by-organisation
  combinations from the WebADE export. The app would accept a licensee holding Approval or Preview, but legacy gives
  no sign of it.
- **Project-only users (Q17).** Project roles have no comment or Add Activity grants, as in legacy: only System Admin
  can add activities to a project. Business ruling pending ([business-decisions.md](business-decisions.md)).
