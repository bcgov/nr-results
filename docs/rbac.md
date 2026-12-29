# RESULTS role-based access control (RBAC)

What each RESULTS role can do, in legacy RESULTS (WebADE) and in RESULTS modernized (FAM): every screen, every
button or action, and the extra conditions behind them (organisation, opening status, screen rules).

> **Keep this in sync.** This document describes code. When you change any of the following, update the matching
> rows here in the same pull request:
>
> - [webade-action-grants.csv](../backend/src/main/resources/security/webade-action-grants.csv) (who holds an action);
> - an `@PreAuthorize` gate on a controller;
> - a frontend gate (`can(...)`, `leafAllowed`, `isPathAllowed`, the opening tabs);
> - a service rule or data-scope check listed under a screen;
> - the FAM role list ([results-roles.md](results-roles.md)).
>
> If the change alters what a role can do in everyday terms, also update the plain-language
> [rbac-guide.md](rbac-guide.md) (task tables, role cards, help desk).
>
> A drift test that fails CI when this file and the grants disagree is planned ([Follow-ups](#11-follow-ups)).

Related documents: [rbac-guide.md](rbac-guide.md) (this document in plain language, for business areas, FAM
delegated administrators and the help desk), [results-roles.md](results-roles.md) (the 15 FAM roles), [fam-roles.md](fam-roles.md) (FAM
setup and scopes), [legacy/screens.md](legacy/screens.md) (legacy behaviour, including
[Appendix C](legacy/screens.md#appendix-c-webade-role-x-action-matrix), the source matrix), and the security rows
S1–S19 of [migration-plan.md](migration-plan.md).

## Contents

1. [How access is decided](#1-how-access-is-decided)
2. [Roles](#2-roles)
3. [What each role adds](#3-what-each-role-adds)
4. [Who can open which screen](#4-who-can-open-which-screen)
5. [Data scope: which records](#5-data-scope-which-records)
6. [Approval workflow](#6-approval-workflow)
7. [Legacy and modernized compared](#7-legacy-and-modernized-compared)
8. [Quirks and gaps](#8-quirks-and-gaps)
9. [Per-screen action reference](#9-per-screen-action-reference)
10. [API endpoints without an action gate](#10-api-endpoints-without-an-action-gate)
11. [Follow-ups](#11-follow-ups)
12. [Sources](#12-sources)

## 1. How access is decided

Legacy and modernized use the same three layers. The difference is mostly where each layer is enforced: legacy
disabled buttons, while modernized also re-checks on the server.

```mermaid
flowchart TD
  A["Sign in (legacy: WebADE; modernized: FAM through BC Gov SSO)"] --> B{"Holds a RESULTS role?"}
  B -- no --> U["Unauthorized page"]
  B -- yes --> C{"BCeID user with several forest clients, none picked?"}
  C -- yes --> O["Pick the organisation to act for"]
  O --> D
  C -- no --> D{"Layer 1: is the action granted to any role held?"}
  D -- no --> X["Menu item hidden, route refused, API 403"]
  D -- yes --> E{"Layer 2: role-rank gate (some endpoints only)"}
  E -- fails --> X
  E -- passes --> F{"Layer 3: record rules (view, edit, write fence, status, screen rules)"}
  F -- fails --> Y["Button disabled, or the save refused with the legacy message"]
  F -- passes --> Z["Allowed"]
```

| Layer | What it checks | Legacy | Modernized |
|---|---|---|---|
| 1. Action grant | The WebADE action (`RESULTS310STOCKINGSTDSACTION` for the screen, `RESULTS310STOCKINGSTDSACTION/Save` for a button) is granted to **any** role the user holds. Grants are a union: no role inherits another's grants. | `ACTION_LNK` table, `user.canPerformAction` in Struts actions and JSPs | Same 3692 grants, ported verbatim to [webade-action-grants.csv](../backend/src/main/resources/security/webade-action-grants.csv). API: `@PreAuthorize("@webade.can('…')")` ([WebadeActions.can](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/WebadeActions.java#L50)). UI: `can(action)` from `/me` ([MeContext](../frontend/src/context/me/MeContext.tsx#L27)) |
| 2. Role rank | `hasAuthority(role)`: the user's highest role ranks at or above `role` (see [2.1](#21-legacy-roles-webade)) | `ResultsUser.hasAuthority` in Java rules | `hasRole(...)` on some endpoints ([ResultsAuthoritiesConverter](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsAuthoritiesConverter.java#L29), [ResultsAuthorities](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsAuthorities.java#L19)); `minRole` on menu leaves ([leafAllowed](../frontend/src/routes/routePaths.ts#L57)) |
| 3. Record rules | Whether this user may see or change **this** record: organisation ([section 5](#5-data-scope-which-records)), opening status, and per-screen rules ([section 9](#9-per-screen-action-reference)) | Mostly by disabling buttons; PL/SQL checked some | The same rules, also re-checked on the server when saving ([S9](migration-plan.md#L207)–[S18](migration-plan.md#L216)) |

In modernized, the frontend hides or disables, and the backend refuses. The frontend mirrors the backend so that
users don't see buttons that would fail. The backend is the authority.

## 2. Roles

### 2.1 Legacy roles (WebADE)

Legacy RESULTS has 9 roles. The organisation (district, region or forest client) was attached to the WebADE
assignment, so one role served district, licensee and HQ users.

| Code | Role | Grants | Held by |
|---|---|---|---|
| VO | `RESULTS_VIEW_ONLY` | 444 | Read-only users |
| RP | `RESULTS_REPORTING` | 441 | Read-only users who also run reports |
| UP | `RESULTS_UPDATE` | 641 | Data entry |
| DE | `RESULTS_DECLARATION` | 659 | Forest professionals (declare milestones, s.108 relief) |
| PR | `RESULTS_PREVIEW` | 11 | District pre-approvers; always held **with** another role |
| AP | `RESULTS_APPROVAL` | 677 | District approvers |
| SA | `RESULTS_SYSTEM_ADMIN` | 740 | HQ administrators |
| PV | `RESULTS_PROJECT_VIEW` | 33 | Silviculture project viewers; held with a main role |
| PU | `RESULTS_PROJECT_UPDATE` | 46 | Silviculture project managers; held with a main role |

The rank used by layer 2 is below. It only answers "is the user at least X?". It does **not** pass grants up the
chain: PREVIEW ranks above DECLARATION but holds only 11 actions. The project roles are outside the rank.

```mermaid
flowchart BT
  VO["VIEW_ONLY"] --> RP["REPORTING"] --> UP["UPDATE"] --> DE["DECLARATION"] --> PR["PREVIEW"] --> AP["APPROVAL"] --> SA["SYSTEM_ADMIN"]
  PV["PROJECT_VIEW"] --> PU["PROJECT_UPDATE"]
```

The rank is `ResultsRoles.HIERARCHY` ([ResultsRoles](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsRoles.java#L51)). The
user's **effective role** is the highest main role held; some rules check it rather than the roles held (see
[section 8](#8-quirks-and-gaps)).

### 2.2 Modernized roles (FAM)

FAM fixes a role's scope when the role is created, so the 9 roles become 15. Each of the 6 new variants stands for a
base role with a different kind of holder. Details: [results-roles.md](results-roles.md).

| FAM role | Base role (grants) | Scope | Holder | Target behaviour | Today |
|---|---|---|---|---|---|
| `RESULTS_SYSTEM_ADMIN` | SA | none | HQ | Everything, every organisation | Works. See [gap G1](#8-quirks-and-gaps) for saving openings |
| `RESULTS_APPROVAL` | AP | district | District approver | AP grants, approvals in own district | Works |
| `RESULTS_PREVIEW` | PR | district | District pre-approver | PR grants, pre-approve in own district | Works |
| `RESULTS_DECLARATION` | DE | district | Ministry forest professional | DE grants, own district | Works |
| `RESULTS_DECLARATION_CLIENT` | DE | forest client | Licensee forest professional | DE grants, own client's openings | **Not mapped**: the holder has no RESULTS role and sees the unauthorized page |
| `RESULTS_UPDATE` | UP | district | District data entry | UP grants, own district | Works |
| `RESULTS_UPDATE_CLIENT` | UP | forest client | Licensee data entry | UP grants, own client's openings | **Not mapped** |
| `RESULTS_REPORTING` | RP | district | District reporting | RP grants, read-only | Works |
| `RESULTS_REPORTING_CLIENT` | RP | forest client | Licensee reporting | RP grants, own client's data | **Not mapped** |
| `RESULTS_REPORTING_HQ` | RP | none | HQ reporting | RP grants, every organisation | **Not mapped** |
| `RESULTS_VIEW_ONLY` | VO | district | District read-only | VO grants | Works |
| `RESULTS_VIEW_ONLY_CLIENT` | VO | forest client | Licensee read-only | VO grants, own client's data | **Not mapped** |
| `RESULTS_VIEW_ONLY_HQ` | VO | none | HQ read-only | VO grants, every organisation | **Not mapped** |
| `RESULTS_PROJECT_UPDATE` | PU | none | Project manager | PU grants; project screens ignore organisation | Works |
| `RESULTS_PROJECT_VIEW` | PV | none | Project viewer | PV grants | Works |

"Not mapped": both the backend and the frontend keep only roles whose base name is one of the 9
([ResultsRoles.canonicalRoleFor](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsRoles.java#L91),
[authUtils.canonicalRoleFor](../frontend/src/context/auth/authUtils.ts#L120)). `RESULTS_UPDATE_CLIENT`
parses to the base `RESULTS_UPDATE_CLIENT`, which is not one of them, so it is dropped. Once mapped, each variant
behaves exactly as its base role in every table below. Only its scope differs ([section 5](#5-data-scope-which-records)).

The base roles still accept any scope, so a district-scoped `RESULTS_UPDATE` and a client-scoped one both work
today. This is how licensees are served until the variants are mapped.

## 3. What each role adds

The main roles nest **almost** fully: each holds nearly everything the role below it holds, plus more. The table
counts the exceptions. Expand a row for the exact actions; section 9 explains each action.

| Role | Compared with | Grants | Adds | Lacks (held by the role compared with) |
|---|---|---|---|---|
| `RESULTS_REPORTING` | `RESULTS_VIEW_ONLY` | 441 | 4 | 7 |
| `RESULTS_UPDATE` | `RESULTS_REPORTING` | 641 | 202 | 2 |
| `RESULTS_DECLARATION` | `RESULTS_UPDATE` | 659 | 18 | 0 |
| `RESULTS_APPROVAL` | `RESULTS_DECLARATION` | 677 | 19 | 1 |
| `RESULTS_SYSTEM_ADMIN` | `RESULTS_APPROVAL` | 740 | 63 | 0 |
| `RESULTS_PROJECT_UPDATE` | `RESULTS_PROJECT_VIEW` | 46 | 13 | 0 |

<details><summary><code>RESULTS_REPORTING</code> vs <code>RESULTS_VIEW_ONLY</code>: +4 / −7</summary>

- Adds: `RESULTS317MNTACTRSLTSACTION/searchClient`, `RESULTS530TREATMENTREGIMEACTION/Delete`, `RESULTS530TREATMENTREGIMEACTION/Go`, `RESULTS530TREATMENTREGIMEACTION/Update`
- Lacks: `RESULTS_108_FRPA_APP.GET_SILV_APP`, `RESULTS210AMGAPPACTION`, `RESULTS310STOCKINGSTDSACTION/Amendment Request`, `RESULTS312SSAMENDRQSTACTION`, `RESULTS321OPENFORESTCOVEDITACTION/Add NMA`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Cancel`, `RESULTS_GET_LATEST_IMAGE_ID`

</details>

<details><summary><code>RESULTS_UPDATE</code> vs <code>RESULTS_REPORTING</code>: +202 / −2</summary>

- Adds: `RESULTS108FRPAAPPACTION/Add New`, `RESULTS108FRPAAPPACTION/Delete`, `RESULTS108FRPAAPPACTION/Delete Activity`, `RESULTS108FRPAAPPACTION/Save`, `RESULTS108FRPAAPPACTION/Save Activity`, `RESULTS108FRPAAPPACTION/Select Disturbance`, `RESULTS108FRPAAPPACTION/Submit`, `RESULTS108FRPAAPPACTION/Update Activity`, `RESULTS108FRPAAPPACTION/spMap`, `RESULTS_108_FRPA_APP.GET_SILV_APP`, `RESULTS131COMMENTLISTACTION/Add New`, `RESULTS132COMMENTEDITORACTION/Add New`, `RESULTS132COMMENTEDITORACTION/Cancel`, `RESULTS132COMMENTEDITORACTION/Delete`, `RESULTS132COMMENTEDITORACTION/Save`, `RESULTS201INBOXSRCHACTION/Accept`, `RESULTS201INBOXSRCHACTION/Delete`, `RESULTS201INBOXSRCHACTION/Submit`, `RESULTS205STDSPROPOSALACTION/Add New`, `RESULTS205STDSPROPOSALACTION/Copy`, `RESULTS205STDSPROPOSALACTION/Go`, `RESULTS210AMGAPPACTION`, `RESULTS301OPENINGINQUIRYACTION/Add`, `RESULTS301OPENINGINQUIRYACTION/Save`, `RESULTS302ADDOPENINGACTION`, `RESULTS302ADDOPENINGACTION/Cancel`, `RESULTS302ADDOPENINGACTION/Save`, `RESULTS305MULTITENUREACTION/Cancel`, `RESULTS305MULTITENUREACTION/Delete`, `RESULTS305MULTITENUREACTION/Save`, `RESULTS305MULTITENUREACTION/Update`, `RESULTS310STOCKINGSTDSACTION/Amendment Request`, `RESULTS310STOCKINGSTDSACTION/Approved Variation`, `RESULTS310STOCKINGSTDSACTION/Correction`, `RESULTS310STOCKINGSTDSACTION/Major Amendment`, `RESULTS310STOCKINGSTDSACTION/Minor Amendment`, `RESULTS310STOCKINGSTDSACTION/Site Plan Amendment`, `RESULTS310STOCKINGSTDSACTION/Submit Amendment`, `RESULTS310STOCKINGSTDSACTION/searchClient`, `RESULTS311APPVARACTION/Copy Layers`, `RESULTS311APPVARACTION/Save`, `RESULTS311APPVARACTION/Save Acceptable`, `RESULTS311APPVARACTION/Save Comment`, `RESULTS311APPVARACTION/Save Layer`, `RESULTS311APPVARACTION/Save Preferred`, `RESULTS311APPVARACTION/Save_Su`, `RESULTS311APPVARACTION/searchSeries`, `RESULTS311APPVARACTION/searchStandards`, `RESULTS312SSAMENDRQSTACTION`, `RESULTS312SSAMENDRQSTACTION/<`, `RESULTS312SSAMENDRQSTACTION/>`, `RESULTS312SSAMENDRQSTACTION/>|`, `RESULTS312SSAMENDRQSTACTION/Add_Su`, `RESULTS312SSAMENDRQSTACTION/Back`, `RESULTS312SSAMENDRQSTACTION/Cancel Acceptable`, `RESULTS312SSAMENDRQSTACTION/Cancel Layer`, `RESULTS312SSAMENDRQSTACTION/Cancel Preferred`, `RESULTS312SSAMENDRQSTACTION/Convert To Multi`, `RESULTS312SSAMENDRQSTACTION/Convert To Single`, `RESULTS312SSAMENDRQSTACTION/Copy Layers`, `RESULTS312SSAMENDRQSTACTION/Delete Acceptable`, `RESULTS312SSAMENDRQSTACTION/Delete Amendment`, `RESULTS312SSAMENDRQSTACTION/Delete Layer`, `RESULTS312SSAMENDRQSTACTION/Delete Preferred`, `RESULTS312SSAMENDRQSTACTION/Delete_Su`, `RESULTS312SSAMENDRQSTACTION/Go`, `RESULTS312SSAMENDRQSTACTION/History`, `RESULTS312SSAMENDRQSTACTION/Save`, `RESULTS312SSAMENDRQSTACTION/Save Acceptable`, `RESULTS312SSAMENDRQSTACTION/Save Layer`, `RESULTS312SSAMENDRQSTACTION/Save Preferred`, `RESULTS312SSAMENDRQSTACTION/Save_Su`, `RESULTS312SSAMENDRQSTACTION/TabLayer1`, `RESULTS312SSAMENDRQSTACTION/TabLayer2`, `RESULTS312SSAMENDRQSTACTION/TabLayer3`, `RESULTS312SSAMENDRQSTACTION/TabLayer4`, `RESULTS312SSAMENDRQSTACTION/TabLayerSingle`, `RESULTS312SSAMENDRQSTACTION/Update Acceptable`, `RESULTS312SSAMENDRQSTACTION/Update Preferred`, `RESULTS312SSAMENDRQSTACTION/first`, `RESULTS312SSAMENDRQSTACTION/last`, `RESULTS312SSAMENDRQSTACTION/next`, `RESULTS312SSAMENDRQSTACTION/prev`, `RESULTS312SSAMENDRQSTACTION/searchSeries`, `RESULTS312SSAMENDRQSTACTION/searchStandards`, `RESULTS312SSAMENDRQSTACTION/|<`, `RESULTS315ACTIVITIESACTION/Add Activity`, `RESULTS315ACTIVITIESACTION/Add Disturbance`, `RESULTS315ACTIVITIESACTION/Copy Regime`, `RESULTS315ACTIVITIESACTION/Delete`, `RESULTS316DISTURBRSLTSACTION/Clear`, `RESULTS316DISTURBRSLTSACTION/Delete`, `RESULTS316DISTURBRSLTSACTION/Save`, `RESULTS316DISTURBRSLTSACTION/searchClient`, `RESULTS316DISTURBRSLTSACTION/searchSystem`, `RESULTS317MNTACTRSLTSACTION/Cancel`, `RESULTS317MNTACTRSLTSACTION/Delete`, `RESULTS317MNTACTRSLTSACTION/Delete Item`, `RESULTS317MNTACTRSLTSACTION/Save`, `RESULTS317MNTACTRSLTSACTION/Save Item`, `RESULTS317MNTACTRSLTSACTION/TechniqueSearch`, `RESULTS317MNTACTRSLTSACTION/Update`, `RESULTS317MNTACTRSLTSACTION/Update Item`, `RESULTS317MNTACTRSLTSACTION/searchMethod`, `RESULTS_317_MNT_ACT_RSLTS.REMOVE`, `RESULTS_317_MNT_ACT_RSLTS.SAVE`, `RESULTS_320_FOREST_COV_SUMM.REMOVE_FC_WITH_LAYERS`, `RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER`, `RESULTS321OPENFORESTCOVEDITACTION/Add Damage`, `RESULTS321OPENFORESTCOVEDITACTION/Add Layer`, `RESULTS321OPENFORESTCOVEDITACTION/Add NMA`, `RESULTS321OPENFORESTCOVEDITACTION/Add Polygon`, `RESULTS321OPENFORESTCOVEDITACTION/Add Silviculture`, `RESULTS321OPENFORESTCOVEDITACTION/Add Species`, `RESULTS321OPENFORESTCOVEDITACTION/Add Veteran`, `RESULTS321OPENFORESTCOVEDITACTION/Delete Damage`, `RESULTS321OPENFORESTCOVEDITACTION/Delete Layer`, `RESULTS321OPENFORESTCOVEDITACTION/Delete Polygon`, `RESULTS321OPENFORESTCOVEDITACTION/Delete Species`, `RESULTS321OPENFORESTCOVEDITACTION/New`, `RESULTS321OPENFORESTCOVEDITACTION/Save`, `RESULTS321OPENFORESTCOVEDITACTION/Save NMA`, `RESULTS321OPENFORESTCOVEDITACTION/golayer`, `RESULTS321OPENFORESTCOVEDITACTION/gomulti`, `RESULTS321OPENFORESTCOVEDITACTION/gosingle`, `RESULTS325MILESTONESACTION/seeComments`, `RESULTS325MILESTONESCOMMENTEDITORACTION/Save`, `RESULTS341ANNUALSILVACCOMPACTION/Cancel`, `RESULTS341ANNUALSILVACCOMPACTION/Delete`, `RESULTS341ANNUALSILVACCOMPACTION/Save`, `RESULTS341ANNUALSILVACCOMPACTION/Update`, `RESULTS341ANNUALSILVACCOMPACTION/searchMethod`, `RESULTS345OPENAMALGACTION`, `RESULTS345OPENAMALGACTION/Add to Amalgamation List`, `RESULTS345OPENAMALGACTION/Back`, `RESULTS345OPENAMALGACTION/Clear`, `RESULTS345OPENAMALGACTION/Go`, `RESULTS345OPENAMALGACTION/History`, `RESULTS345OPENAMALGACTION/Remove`, `RESULTS345OPENAMALGACTION/Select as Primary`, `RESULTS345OPENAMALGACTION/Submit Amalgamation`, `RESULTS345OPENAMALGACTION/searchClient`, `RESULTS345OPENAMALGACTION/searchTenure`, `RESULTS345OPENAMALGACTION/spMap`, `RESULTS401ATTACHMENTSACTION/Delete`, `RESULTS401ATTACHMENTSACTION/Save`, `RESULTS501STDSSRCHACTION/Add New`, `RESULTS505STDSPROPOSALACTION/Add New`, `RESULTS505STDSPROPOSALACTION/Cancel Acceptable`, `RESULTS505STDSPROPOSALACTION/Cancel Attachment`, `RESULTS505STDSPROPOSALACTION/Cancel Bgc`, `RESULTS505STDSPROPOSALACTION/Cancel Layer`, `RESULTS505STDSPROPOSALACTION/Cancel Preferred`, `RESULTS505STDSPROPOSALACTION/Copy`, `RESULTS505STDSPROPOSALACTION/Copy Layers`, `RESULTS505STDSPROPOSALACTION/Delete`, `RESULTS505STDSPROPOSALACTION/Delete Acceptable`, `RESULTS505STDSPROPOSALACTION/Delete Attachment`, `RESULTS505STDSPROPOSALACTION/Delete Bgc`, `RESULTS505STDSPROPOSALACTION/Delete Layer`, `RESULTS505STDSPROPOSALACTION/Delete Preferred`, `RESULTS505STDSPROPOSALACTION/Go`, `RESULTS505STDSPROPOSALACTION/Save`, `RESULTS505STDSPROPOSALACTION/Save Acceptable`, `RESULTS505STDSPROPOSALACTION/Save Bgc`, `RESULTS505STDSPROPOSALACTION/Save Layer`, `RESULTS505STDSPROPOSALACTION/Save Preferred`, `RESULTS505STDSPROPOSALACTION/Submit`, `RESULTS505STDSPROPOSALACTION/Update Acceptable`, `RESULTS505STDSPROPOSALACTION/Update Attachment`, `RESULTS505STDSPROPOSALACTION/Update Bgc`, `RESULTS505STDSPROPOSALACTION/Update Preferred`, `RESULTS505STDSPROPOSALACTION/searchBgc`, `RESULTS505STDSPROPOSALACTION/searchClient`, `RESULTS_505_STDS_PROPOSAL.COPY`, `RESULTS_505_STDS_PROPOSAL.REMOVE`, `RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT`, `RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM`, `RESULTS_505_STDS_PROPOSAL.SAVE`, `RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT`, `RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM`, `RESULTS_505_STDS_PROPOSAL.SUBMIT`, `RESULTS530TREATMENTREGIMEACTION/Save`, `RESULTS_530_TREATMENT_REGIME.REMOVE`, `RESULTS_530_TREATMENT_REGIME.SAVE`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Cancel`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Copy`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Date`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Delete`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Remove`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Save`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Update`, `RESULTS_531_TRMT_REG_ACT.COPY`, `RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM`, `RESULTS_531_TRMT_REG_ACT.SAVE`, `RESULTSOPENINGSINDEX`, `SIL99USERORGDEFAULTACTION`, `SIL99USERORGDEFAULTACTION/Save`, `RESULTS_FSP_AMD_NUM`, `RESULTS_GET_LATEST_IMAGE_ID`, `RESULTS_IS_CATEGORY_VIEWABLE`, `results_get_fsp_with_amd_list`
- Lacks: `RESULTS315ACTIVITIESACTION/searchClient`, `RESULTS317MNTACTRSLTSACTION/searchClient`

</details>

<details><summary><code>RESULTS_DECLARATION</code> vs <code>RESULTS_UPDATE</code>: +18 / −0</summary>

- Adds: `RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB`, `RESULTS_108_FRPA_APP.REMOVE_ATTACHMENT`, `RESULTS_108_FRPA_APP.SAVE_ATTACHMENT`, `RESULTS210AMGAPPACTION/Details`, `RESULTS210AMGAPPACTION/spMap`, `RESULTS315ACTIVITIESACTION/searchClient`, `RESULTS317MNTACTRSLTSACTION/searchClient`, `RESULTS325MILESTONESACTION/Authorized`, `RESULTS325MILESTONESACTION/Cancel`, `RESULTS325MILESTONESACTION/Save`, `RESULTS325MILESTONESACTION/Undeclare`, `RESULTS325MILESTONESACTION/Update`, `RESULTS326AUTHORIZATIONCONFIRMACTION`, `RESULTS326AUTHORIZATIONCONFIRMACTION/Authorized`, `RESULTS326AUTHORIZATIONCONFIRMACTION/Init`, `SIL99USERORGDEFAULTACTION/Go`, `RESULTS_IS_DEFAULT_STANDARDS`, `RESULTS_STANDARDS_LINKED_FSP`
- Lacks: none

</details>

<details><summary><code>RESULTS_APPROVAL</code> vs <code>RESULTS_DECLARATION</code>: +19 / −1</summary>

- Adds: `RESULTS108FRPAAPPACTION/Approve`, `RESULTS108FRPAAPPACTION/Not Approve`, `RESULTS201INBOXSRCHACTION/Approve`, `RESULTS201INBOXSRCHACTION/Approve Selected`, `RESULTS201INBOXSRCHACTION/Cancel`, `RESULTS201INBOXSRCHACTION/Not Approve`, `RESULTS201INBOXSRCHACTION/RejectReason`, `RESULTS205STDSPROPOSALACTION/Approve`, `RESULTS205STDSPROPOSALACTION/Not Approve`, `RESULTS205STDSPROPOSALACTION/Save`, `RESULTS210AMGAPPACTION/Approve`, `RESULTS210AMGAPPACTION/Not Approve`, `RESULTS301OPENINGINQUIRYACTION/Delete`, `RESULTS301OPENINGINQUIRYACTION/Retire`, `RESULTS_505_STDS_PROPOSAL.APPROVE`, `RESULTS_505_STDS_PROPOSAL.REJECT`, `RESULTS515DISTRICTOPTIONSACTION`, `RESULTS515DISTRICTOPTIONSACTION/Go`, `RESULTS515DISTRICTOPTIONSACTION/Save`
- Lacks: `SIL99USERORGDEFAULTACTION/Go`

</details>

<details><summary><code>RESULTS_SYSTEM_ADMIN</code> vs <code>RESULTS_APPROVAL</code>: +63 / −0</summary>

- Adds: `FORESTCOVERTESTACTION`, `FORESTCOVERTESTACTION/<`, `FORESTCOVERTESTACTION/>`, `FORESTCOVERTESTACTION/>|`, `FORESTCOVERTESTACTION/Add NMA`, `FORESTCOVERTESTACTION/Delete NMA`, `FORESTCOVERTESTACTION/Submit`, `FORESTCOVERTESTACTION/|<`, `RESULTS205STDSPROPOSALACTION/Edit`, `RESULTS317MNTACTRSLTSACTION/searchProjectId`, `RESULTS510ACTIVITYMAINTACTION`, `RESULTS510ACTIVITYMAINTACTION/<`, `RESULTS510ACTIVITYMAINTACTION/>`, `RESULTS510ACTIVITYMAINTACTION/>|`, `RESULTS510ACTIVITYMAINTACTION/Cancel`, `RESULTS510ACTIVITYMAINTACTION/Go`, `RESULTS510ACTIVITYMAINTACTION/Save`, `RESULTS510ACTIVITYMAINTACTION/Update`, `RESULTS510ACTIVITYMAINTACTION/first`, `RESULTS510ACTIVITYMAINTACTION/last`, `RESULTS510ACTIVITYMAINTACTION/next`, `RESULTS510ACTIVITYMAINTACTION/prev`, `RESULTS510ACTIVITYMAINTACTION/|<`, `RESULTS520PROJECTSSEARCHACTION`, `RESULTS520PROJECTSSEARCHACTION/Add New`, `RESULTS520PROJECTSSEARCHACTION/Clear`, `RESULTS520PROJECTSSEARCHACTION/Details`, `RESULTS520PROJECTSSEARCHACTION/Search`, `RESULTS520PROJECTSSEARCHACTION/Select`, `RESULTS520PROJECTSSEARCHACTION/Select ORG`, `RESULTS520PROJECTSSEARCHACTION/searchClient`, `RESULTS_520_PROJECT_SEARCH.GET`, `RESULTS521OPENINGPROJECTSACTION`, `RESULTS521OPENINGPROJECTSACTION/Clear`, `RESULTS521OPENINGPROJECTSACTION/Details`, `RESULTS521OPENINGPROJECTSACTION/Go`, `RESULTS521OPENINGPROJECTSACTION/searchClient`, `RESULTS521OPENINGPROJECTSACTION/searchTenure`, `RESULTS_521_OPENING_PROJ_LIST.GET`, `RESULTS525MAINTAINPROJECTACTION`, `RESULTS525MAINTAINPROJECTACTION/Add Activity`, `RESULTS525MAINTAINPROJECTACTION/Add New`, `RESULTS525MAINTAINPROJECTACTION/Back`, `RESULTS525MAINTAINPROJECTACTION/Cancel`, `RESULTS525MAINTAINPROJECTACTION/Comment`, `RESULTS525MAINTAINPROJECTACTION/Delete`, `RESULTS525MAINTAINPROJECTACTION/Details`, `RESULTS525MAINTAINPROJECTACTION/Go`, `RESULTS525MAINTAINPROJECTACTION/Remove`, `RESULTS525MAINTAINPROJECTACTION/Save`, `RESULTS525MAINTAINPROJECTACTION/Save Update`, `RESULTS525MAINTAINPROJECTACTION/Search`, `RESULTS525MAINTAINPROJECTACTION/Select ORG`, `RESULTS525MAINTAINPROJECTACTION/Update`, `RESULTS525MAINTAINPROJECTACTION/searchClient`, `RESULTS525MAINTAINPROJECTACTION/searchProjectId`, `RESULTS_525_MAINTAIN_PROJECTS.GET`, `RESULTS_525_MAINTAIN_PROJECTS.REMOVE`, `RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM`, `RESULTS_525_MAINTAIN_PROJECTS.SAVE`, `RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM`, `RESULTSBATCHACTION`, `SIL99USERORGDEFAULTACTION/Go`
- Lacks: none

</details>

<details><summary><code>RESULTS_PROJECT_UPDATE</code> vs <code>RESULTS_PROJECT_VIEW</code>: +13 / −0</summary>

- Adds: `RESULTS317MNTACTRSLTSACTION/searchProjectId`, `RESULTS525MAINTAINPROJECTACTION/Add Activity`, `RESULTS525MAINTAINPROJECTACTION/Cancel`, `RESULTS525MAINTAINPROJECTACTION/Delete`, `RESULTS525MAINTAINPROJECTACTION/Remove`, `RESULTS525MAINTAINPROJECTACTION/Save`, `RESULTS525MAINTAINPROJECTACTION/Save Update`, `RESULTS525MAINTAINPROJECTACTION/Update`, `RESULTS_525_MAINTAIN_PROJECTS.REMOVE`, `RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM`, `RESULTS_525_MAINTAIN_PROJECTS.SAVE`, `RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM`, `RESULTS_IS_DEFAULT_STANDARDS`
- Lacks: none

</details>

<details><summary><code>RESULTS_PREVIEW</code>: all 11 grants</summary>

- `RESULTS108FRPAAPPACTION/Not Approve`, `RESULTS108FRPAAPPACTION/Pre-Approve`, `RESULTS201INBOXSRCHACTION/Not Approve`, `RESULTS201INBOXSRCHACTION/Pre-Approve`, `RESULTS202PREVIEWCOMMENTACTION`, `RESULTS205STDSPROPOSALACTION/Not Approve`, `RESULTS205STDSPROPOSALACTION/Pre-Approve`, `RESULTS210AMGAPPACTION/Not Approve`, `RESULTS210AMGAPPACTION/Pre-Approve`, `RESULTS_317_MNT_ACT_RSLTS.GET`, `RESULTS505STDSPROPOSALACTION/Save`

</details>

<details><summary><code>RESULTS_PROJECT_VIEW</code>: all 33 grants</summary>

- `RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB`, `RESULTS_108_FRPA_APP.GET_SILV_APP`, `RESULTS_108_FRPA_APP.REMOVE_ATTACHMENT`, `RESULTS_108_FRPA_APP.SAVE_ATTACHMENT`, `RESULTS_317_MNT_ACT_RSLTS.GET`, `RESULTS520PROJECTSSEARCHACTION`, `RESULTS520PROJECTSSEARCHACTION/Add New`, `RESULTS520PROJECTSSEARCHACTION/Clear`, `RESULTS520PROJECTSSEARCHACTION/Details`, `RESULTS520PROJECTSSEARCHACTION/Search`, `RESULTS520PROJECTSSEARCHACTION/Select`, `RESULTS520PROJECTSSEARCHACTION/Select ORG`, `RESULTS520PROJECTSSEARCHACTION/searchClient`, `RESULTS_520_PROJECT_SEARCH.GET`, `RESULTS521OPENINGPROJECTSACTION`, `RESULTS521OPENINGPROJECTSACTION/Clear`, `RESULTS521OPENINGPROJECTSACTION/Details`, `RESULTS521OPENINGPROJECTSACTION/Go`, `RESULTS521OPENINGPROJECTSACTION/searchClient`, `RESULTS521OPENINGPROJECTSACTION/searchTenure`, `RESULTS_521_OPENING_PROJ_LIST.GET`, `RESULTS525MAINTAINPROJECTACTION`, `RESULTS525MAINTAINPROJECTACTION/Add New`, `RESULTS525MAINTAINPROJECTACTION/Back`, `RESULTS525MAINTAINPROJECTACTION/Comment`, `RESULTS525MAINTAINPROJECTACTION/Details`, `RESULTS525MAINTAINPROJECTACTION/Go`, `RESULTS525MAINTAINPROJECTACTION/Search`, `RESULTS525MAINTAINPROJECTACTION/Select ORG`, `RESULTS525MAINTAINPROJECTACTION/searchClient`, `RESULTS525MAINTAINPROJECTACTION/searchProjectId`, `RESULTS_525_MAINTAIN_PROJECTS.GET`, `RESULTS_STANDARDS_LINKED_FSP`

</details>

In words:

- **VIEW_ONLY**: opens and reads almost every screen, runs searches and lookups. Oddly, it also holds a few
  write-looking actions that REPORTING does not (see [section 8](#8-quirks-and-gaps)).
- **REPORTING**: VIEW_ONLY's screens plus the client lookup on 317 and the 530 treatment buttons. It loses
  VIEW_ONLY's odd write actions.
- **UPDATE**: the data-entry role. Creates and changes openings, tenures, stocking standards, activities, forest
  cover, land status, comments and attachments, and submits amendments and standards.
- **DECLARATION**: UPDATE plus milestone declaration (325/326), s.108 relief attachments, amalgamation details
  (210) and the client lookups on 315 and 317.
- **PREVIEW**: only pre-approval. Can Pre-Approve and Not Approve items on 108, 201, 205 and 210, add the
  preview comment (202), and save on 505. It cannot open the inbox alone.
- **APPROVAL**: DECLARATION plus approving and rejecting amendments, standards, amalgamations and s.108
  applications; deleting and retiring openings; and the district standards defaults (515).
- **SYSTEM_ADMIN**: everything, plus administration (510), projects, standards editing on 205, the batch screen and
  the project id on activities.
- **PROJECT_VIEW** and **PROJECT_UPDATE**: the project screens (520, 521, 525) and the project id on activities
  (317). PROJECT_UPDATE can change them.

## 4. Who can open which screen

✓ = the role holds the screen's entry action. Holding the entry action is necessary but not enough: the menu may
also require a minimum role or an IDIR sign-in, and record rules still apply. PR, PV and PU are normally held
alongside a main role, so their own columns are mostly empty.

| Area | Screen | VO | RP | UP | DE | PR | AP | SA | PV | PU |
|---|---|---|---|---|---|---|---|---|---|---|
| Search and lookup screens | [RESULTS56 Opening Search](#results56-opening-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [RESULTS105 Activity Search](#results105-activity-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [RESULTS110 Standards Unit Search](#results110-standards-unit-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [RESULTS120 Objective Search](#results120-objective-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [RESULTS125 Damage Agent Search](#results125-damage-agent-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL21 Client Search](#sil21-client-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL35 Silviculture System Search](#sil35-silviculture-system-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL52 BGC Zone Search](#sil52-bgc-zone-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL67 Activity Code Search](#sil67-activity-code-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL001 Tenure Search (lookup)](#sil001-tenure-search-lookup) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL002 Timber Mark Search (lookup)](#sil002-timber-mark-search-lookup) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL003 Cut Block Search (lookup)](#sil003-cut-block-search-lookup) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Search and lookup screens | [SIL004 Management Unit Search (lookup)](#sil004-management-unit-search-lookup) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 1: RESULTS301 Opening Inquiry (and tombstone)](#tab-1-results301-opening-inquiry-and-tombstone) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS302 Add New Opening](#results302-add-new-opening) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 2: RESULTS305 Multi-Tenure](#tab-2-results305-multi-tenure) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 3: RESULTS310 Stocking Standards](#tab-3-results310-stocking-standards) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS311 Stocking Standard edit (correction / variation / amendments)](#results311-stocking-standard-edit-correction--variation--amendments) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS312 Stocking Standard Amendment Request](#results312-stocking-standard-amendment-request) | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS313 Stocking Standards History](#results313-stocking-standards-history) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS314 Stocking Standard History Details](#results314-stocking-standard-history-details) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 4: RESULTS315 Activities](#tab-4-results315-activities) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS316 Disturbance Results](#results316-disturbance-results) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS317 Maintain Activity Detail](#results317-maintain-activity-detail) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 5: RESULTS521 Opening Projects](#tab-5-results521-opening-projects) |  |  |  |  |  |  | ✓ | ✓ | ✓ |
| Opening screens | [Tab 6: RESULTS320 Forest Cover Summary](#tab-6-results320-forest-cover-summary) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS321 Forest Cover Detail (read-only)](#results321-forest-cover-detail-read-only) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS328 Forest Cover Edit (struts path RESULTS321 edit)](#results328-forest-cover-edit-struts-path-results321-edit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS329 Forest Cover History](#results329-forest-cover-history) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 7: RESULTS325 Milestones](#tab-7-results325-milestones) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS325 Milestone Comment Editor (popup)](#results325-milestone-comment-editor-popup) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS326 Authorization Confirmation (popup)](#results326-authorization-confirmation-popup) |  |  |  | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 8: RESULTS330 Land Status](#tab-8-results330-land-status) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [Tab 9: RESULTS401 Attachments](#tab-9-results401-attachments) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS130 Comment Summary](#results130-comment-summary) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS131 Comment List](#results131-comment-list) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS132 Comment Editor](#results132-comment-editor) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS335 Site Plan Map](#results335-site-plan-map) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS336 Forest Cover Map](#results336-forest-cover-map) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS337 Activity Map](#results337-activity-map) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Opening screens | [RESULTS342 Site Plan / Forest Cover Overlay Map](#results342-site-plan--forest-cover-overlay-map) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Inbox and approvals | [RESULTS201 Inbox Search](#results201-inbox-search) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Inbox and approvals | [RESULTS202 Inbox Pre-Approve Comment (popup)](#results202-inbox-pre-approve-comment-popup) | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |  |  |
| Inbox and approvals | [RESULTS205 Standards Proposal (approval view)](#results205-standards-proposal-approval-view) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Inbox and approvals | [RESULTS206 Standards (popup)](#results206-standards-popup) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Inbox and approvals | [RESULTS210 Amalgamation Approval](#results210-amalgamation-approval) | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Data Submission | [RESULTS341 Annual Silviculture Accomplishments](#results341-annual-silviculture-accomplishments) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Data Submission | [RESULTS345 Opening Amalgamation (submission)](#results345-opening-amalgamation-submission) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Data Submission | [RESULTS108 FRPA s.108 Application](#results108-frpa-s108-application) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Standards administration | [RESULTS501 Standards Search / Admin](#results501-standards-search--admin) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Standards administration | [RESULTS505 Standards Proposal (regime editor)](#results505-standards-proposal-regime-editor) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Projects | [RESULTS520 Projects Search](#results520-projects-search) |  |  |  |  |  |  | ✓ | ✓ | ✓ |
| Projects | [RESULTS525 Maintain Project](#results525-maintain-project) |  |  |  |  |  |  | ✓ | ✓ | ✓ |
| Administration | [RESULTS510 Activity Maintenance (Activity Codes)](#results510-activity-maintenance-activity-codes) |  |  |  |  |  |  | ✓ |  |  |
| Administration | [RESULTS515 District Options](#results515-district-options) |  |  |  |  |  | ✓ | ✓ |  |  |
| Administration | [RESULTS530 Treatment Regime List](#results530-treatment-regime-list) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Administration | [RESULTS531 Treatment Regime Details](#results531-treatment-regime-details) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Event Tracking | [RESULTS610 Event Tracking History](#results610-event-tracking-history) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Event Tracking | [RESULTS610 Event Tracking History (description view)](#results610-event-tracking-history-description-view) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Event Tracking | [RESULTS615 Event Tracking Details](#results615-event-tracking-details) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |
| Reports | [RESULTS701 Reports](#results701-reports) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  |

Reports are not a WebADE screen in modernized: they need any main role **and** an IDIR sign-in
([ResultsAuthorities.MINISTRY_REPORTS](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsAuthorities.java#L26);
[reports.md](reports.md#security)).

## 5. Data scope: which records

The grants say *what* a role may do. Data scope says *on which records*. It is the same for every role, except
that SYSTEM_ADMIN bypasses the edit check.

### 5.1 Who the user is

Built per request by `UserContextService.current()`
([UserContextService](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/UserContextService.java#L31)):

| Fact | Legacy (WebADE) | Modernized (FAM) |
|---|---|---|
| Org unit | Org unit on the assignment | First `_DISTRICT-<code>` scope, looked up in `ORG_UNIT` with its level: `D` district, `R` region, `H` HQ, `T` timber sales office ([RequestUtil.getCurrentDistrictCode](../backend/src/main/java/ca/bc/gov/nrs/results/api/util/RequestUtil.java#L125)). `_REGION-` scopes are not read on screens |
| Forest client | Client on the assignment; multi-client users picked one at sign-in | The client picked on the organisation page, sent as `X-RESULTS-Active-Org-Client-Number` and accepted only if the user holds it; otherwise the first client scope ([RequestUtil](../backend/src/main/java/ca/bc/gov/nrs/results/api/util/RequestUtil.java#L32)) |
| Ministry user | Has an org unit, or has no client | Same rule ([RequestUtil.isMinistryUser](../backend/src/main/java/ca/bc/gov/nrs/results/api/util/RequestUtil.java#L144)) |
| BCTS-as-client | Ministry user who also has a client | IDIR user who also holds a client scope; treated as a licensee for ownership checks |
| Effective role | Highest role held | Same ([RequestUtil.getEffectiveRole](../backend/src/main/java/ca/bc/gov/nrs/results/api/util/RequestUtil.java#L77)) |

### 5.2 Viewing an opening

Every opening screen first runs the view check
([TombstoneService.viewAllowed](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/tombstone/TombstoneService.java#L191), from
`requireViewable`). Failure gives "You do not have the authority to view the selected opening. It belongs to
another licensee." The rules are unchanged from legacy `RESULTS_TOMBSTONE.GET`:

- Ministry users see every opening. A BCTS-as-client user sees openings of their own BCTS org unit.
- Anyone sees openings in a viewable category (`OPEN_VIEWABLE_CATEGORY`, including `P87`) and openings with no
  tenure.
- A licensee sees openings where their client is the cut-block holder (`R`, else `O`), or, with neither, the
  licensee (`A`) of the prime licence.

### 5.3 Changing an opening

Two checks, both from legacy:

| Check | Used for | Rule | Code |
|---|---|---|---|
| Edit check (legacy `getOpeningSecurity`) | Enabling Save, Add, Update and Delete buttons on opening screens | SYSTEM_ADMIN: always. Otherwise enabled when: the opening has no client and the user is ministry; or the user's client is the opening's client; or a ministry user's org unit matches the opening's, or the user is HQ, or a region user and the opening is in the region; a BCTS TSO user must match the opening's BCTS org unit; failing all that, an opening with no licence, or a BCeID-allowed category (`BLFS`, `BLML`, `CONT`, `EXCLU`, `FG`, `NDFS`, `NDVML`, `NREQ`, `SMPEX`, `SMPFS`, `SMPML`, `SPEX`, `P87`) | [TombstoneService.editEnabled](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/tombstone/TombstoneService.java#L265), [OpeningAccessRules.editEnabled](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/OpeningAccessRules.java#L100) |
| Write fence (legacy `RESULTS_OPENING.USER_CAN_UPDATE_OPENING`) | Every opening write, on the server | Viewable category: anyone. BCTS-as-client: owns the file, or matches the BCTS org unit. Ministry: district matches, or the user's org is HQ or the district's region. Licensee: the client owns the file (`A` on the prime licence, or `O`/`R` on the cut block). No SYSTEM_ADMIN bypass | [OpeningAccessRules.canUpdate](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/OpeningAccessRules.java#L56), [OpeningWriteSupport.begin](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/write/OpeningWriteSupport.java#L61) |

Legacy ran the write fence on some writes only. Modernized runs it on every opening write ([S10](migration-plan.md#L208), [S13](migration-plan.md#L211)).

### 5.4 Searches and other records

- **Searches** (56, 105, 110, 201, 501): a licensee's client field is locked to their own client, even when
  searching by opening ID ([S3](migration-plan.md#L202)). Ministry users search everything.
- **Inbox**: Accept needs SYSTEM_ADMIN or the item's district; Pre-Approve needs the item's district. Approve and
  the other inbox writes on openings pass the write fence ([S17](migration-plan.md#L215);
  [Inbox201ButtonRules](../backend/src/main/java/ca/bc/gov/nrs/results/api/inbox/Inbox201ButtonRules.java#L72)).
- **Standards regimes**: Save needs the user's org unit or client to be on the regime (or a new regime), and the
  user to be SYSTEM_ADMIN, a timber sales office user, or the regime to have no FSP. Approve also needs APPROVAL or
  SYSTEM_ADMIN ([screens.md RESULTS205](legacy/screens.md#results205-standards-proposal-approval-view-from-inbox--501)).
- **Projects** (520, 521, 525): the project roles ignore organisation.
- **Reports**: IDIR only. None of the legacy report procedures filtered rows by client, so licensees are refused
  ([reports.md](reports.md#security)).

## 6. Approval workflow

Who moves an item between statuses. Roles are those holding the action; organisation and status rules from
[section 5](#5-data-scope-which-records) still apply. Legacy reference:
[screens.md, Workflow / status transitions](legacy/screens.md#workflow--status-transitions-as-implemented).

### Openings and amendments

```mermaid
stateDiagram-v2
  [*] --> DFT: ESF submission
  DFT --> APP: Accept (inbox) by UP, DE, AP, SA
  DFT --> [*]: Delete (inbox) by UP, DE, AP, SA
  APP --> AMD: Amendment request (310/312) by UP, DE, AP, SA
  AMD --> SUB: Submit (inbox, 310 or 108) by UP, DE, AP, SA
  SUB --> APP: Approve (inbox or 108) by AP, SA
  SUB --> AMD: Not Approve (inbox) by PR, AP, SA
  APP --> RET: Retire (301) by AP, SA
  APP --> AMG: Submit amalgamation (345) by UP, DE, AP, SA
  AMG --> APP: Approve (210 or inbox) by AP, SA
  AMG --> [*]: Not Approve (210 or inbox) by PR, AP, SA
```

On Not Approve of an amalgamation, the new opening is deleted and the old ones return to APP.

### Standards regimes and s.108 relief applications

```mermaid
stateDiagram-v2
  state "Standards regime" as std {
    [*] --> DFT: Add New or Copy (505) by UP, DE, AP, SA
    DFT --> SUB: Submit (505 or inbox) by UP, DE, AP, SA
    SUB --> APP: Approve (205 or inbox) by AP, SA
    SUB --> DFT: Not Approve (205 or inbox) by PR, AP, SA
  }
  state "s.108 relief application" as rel {
    [*] --> RDFT: Save (108) by UP, DE, AP, SA
    RDFT --> RSUB: Submit (108) by UP, DE, AP, SA
    RSUB --> RAPP: Approve (108 or inbox) by AP, SA
    RSUB --> RDFT: Not Approve (108 or inbox) by PR, AP, SA
  }
```

(`RDFT`, `RSUB`, `RAPP` are the relief statuses DFT, SUB and APP.)

### Pre-approval

A PREVIEW user may pre-approve a submitted item (SUB or AMG) on 108, 201, 205 or 210 when **all** of these hold:

- the user holds RESULTS_PREVIEW;
- the user cannot approve (holds neither APPROVAL nor SYSTEM_ADMIN);
- the item's district is the user's org unit;
- the item is not already pre-approved.

Pre-approval records a row in `RESULTS_INBOX_PREVIEW` with an optional comment (202). Approvers can filter the inbox
on pre-approved items and approve them in bulk (Approve Selected). The row is removed when the item is approved or
rejected. Modernized enforces all four conditions on the server ([S17](migration-plan.md#L215)).

## 7. Legacy and modernized compared

### 7.1 What is the same

- **The grants.** The 3692 grants of 756 actions are a verbatim copy of `ACTION_LNK`. A role can
  do in modernized exactly the screens and buttons it could in legacy. Production `ACTION_LNK` is still to be
  compared ([S7](migration-plan.md#L218)).
- **The rank, effective role, view check, edit check and write fence.** Ported rule by rule.
- **Button labels as actions.** Legacy authorised a button by its exact label, so modernized keeps the label as
  the action name, even where a label was never granted ([S6](migration-plan.md#L205)).

### 7.2 What differs

| Area | Legacy | Modernized | Ref |
|---|---|---|---|
| Roles | 9 roles; organisation on the assignment | 15 FAM roles; organisation in the role's scope | [S19](migration-plan.md#L217) |
| Server checks | Most screen rules applied only by disabling buttons; a crafted request could bypass them | Every rule re-checked on the server (status, district, ownership, screen rules) | [S9](migration-plan.md#L207)–[S18](migration-plan.md#L216) |
| Write fence | Some writes only | Every opening write, including Delete and comments | [S10](migration-plan.md#L208), [S13](migration-plan.md#L211) |
| Opening search by ID | Licensees could open any opening by ID from SIL56 | Always limited to the licensee's client | [S3](migration-plan.md#L202) |
| 501 Add New | VIEW_ONLY and REPORTING could press it (the form checked only the screen action) | Follows the grants: hidden for VO and RP | [S8](migration-plan.md#L206) |
| 320 Delete Forest Cover | Shown to SYSTEM_ADMIN only, not checked on the server | SYSTEM_ADMIN checked on the server, plus status locks | [S15](migration-plan.md#L213) |
| Reports | External JCRS/JasperServer; `RESULTS701REPORTACTION` granted but unused | In-app reports for any main role with an IDIR sign-in | [reports.md](reports.md#security) |
| Gates per endpoint | One Struts action per screen | Each endpoint names its action; a few use a role-rank gate instead ([section 10](#10-api-endpoints-without-an-action-gate)) | |

## 8. Quirks and gaps

Kept on purpose, because they are legacy's observable behaviour (change only with a business decision):

- **VIEW_ONLY holds write-looking actions** that REPORTING lacks: 210 entry, 310 Amendment Request, 312 entry,
  321EDIT Add NMA, 531 Cancel, and two database grants. The screens' other rules (edit check, write fence, status)
  still stop a VIEW_ONLY user from changing data.
- **UPDATE lacks `searchClient` on 315 and 317**, which REPORTING has. The client lookup popup is missing for UPDATE.
- **APPROVAL lacks SIL99 Go**, which DECLARATION has.
- **PREVIEW can't open screens alone.** It holds no screen entry action except 202, so a previewer needs another
  role. PREVIEW can also **Not Approve**, not only pre-approve.
- **108 Save and Submit check the 325 milestone action**, so UPDATE users see them disabled ([S5](migration-plan.md#L204)).
- **System Admin who also holds Approval** is limited to their own district for Delete and Retire, because the
  rule checks the Approval role ([S11](migration-plan.md#L209)).
- **Actions granted to no role**: some Appendix C actions (such as `…/Reject` and `…/Remove`) are held by no one,
  so those buttons never enable ([S6](migration-plan.md#L205)). They show as empty rows in section 9.
- **`FORESTCOVERTEST`** is granted to SYSTEM_ADMIN but leads to test code; it has no modernized screen.

Gaps to confirm (not legacy behaviour):

- **G1. Unscoped users and the write fence.** An unscoped grant has no org unit. The write fence's ministry step
  needs one (district match, or an HQ or region org unit), so an unscoped user, including `RESULTS_SYSTEM_ADMIN`
  (scope: none), fails it on district-owned openings outside the viewable categories. The edit check enables the
  buttons for SYSTEM_ADMIN, so the save is refused after the user presses it. Legacy HQ users had an HQ org unit, so
  they passed. Unscoped DECLARATION or UPDATE holders (HQ users, [fam-roles.md](fam-roles.md) §3) fail both
  checks: the edit check also treats their org level `""` as not HQ, so the buttons stay disabled.
  ([OpeningAccessRules.canUpdate](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/OpeningAccessRules.java#L70),
  [OpeningAccessDao](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/OpeningAccessDao.java#L43))
- **G2. The 6 FAM variants are not mapped** ([section 2.2](#22-modernized-roles-fam)).
- **G3. Region scope is not read on screens.** A `_REGION-` user behaves as an unscoped user
  ([fam-roles.md](fam-roles.md#5-open-points)).

## 9. Per-screen action reference

One table per screen, in the order of [legacy/screens.md](legacy/screens.md). Each row is one WebADE action: the
screen's entry action, `(entry)`, then its buttons and database grants. Columns:

- **VO … PU**: ✓ if the role holds the action (legacy and modernized alike).
- **Modernized**: where modernized checks it.
  - `API`: an endpoint's `@PreAuthorize` names the action (listed under "API endpoints").
  - `rule`: a service rule checks the action.
  - `UI`: the frontend hides or disables on it.
  - `client-side`: navigation that never reaches the server (Back, Clear, paging).
  - `lookup`: opens a lookup popup, whose own screen action is checked.
  - `—`: not checked by name. The data is still protected by the screen's entry action and the record rules.

Bullets under a screen heading list its extra conditions, with links to the code.

  - [Application shell and shared actions](#application-shell-and-shared-actions)
  - [Search and lookup screens](#search-and-lookup-screens)
  - [Opening screens](#opening-screens)
  - [Inbox and approvals](#inbox-and-approvals)
  - [Data Submission](#data-submission)
  - [Standards administration](#standards-administration)
  - [Projects](#projects)
  - [Administration](#administration)
  - [Event Tracking](#event-tracking)
  - [Reports](#reports)
  - [Shared data lookups](#shared-data-lookups)

### Application shell and shared actions


#### Application frame (index)

Legacy: [screens.md §1.2](legacy/screens.md#12-screen-hierarchy). Modernized: `/` (app shell).

- Modernized: the app needs a signed-in user with at least one RESULTS role; with none, every URL shows the unauthorized page ([App.tsx:180](../frontend/src/App.tsx#L180)). The side nav hides any entry whose entry action (or `minRole`) the user lacks ([routePaths.ts:57](../frontend/src/routes/routePaths.ts#L57)), and the route guard refuses a typed URL the same way ([access.ts:58](../frontend/src/routes/access.ts#L58)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### RESULTS000 Welcome

Legacy: [screens.md C1](legacy/screens.md#c1-welcome-screen-results000). Modernized: landing page.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### Back navigation (`/backAction`)

Legacy: §0.4. Modernized: browser history (no action check).

- Not checked in modernized: Back is browser history.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

#### Grid paging (`/pagerAction`)

Legacy: §0.5. Modernized: client-side paging (no action check).

- Not checked in modernized: grids page in the browser or with page parameters on the screen's own search endpoint.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

#### Sub-search return (`POPULATE_FORM`)

Legacy: §0.1. Modernized: lookup modals (no action check).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### FTA link (tombstone FTA button)

Legacy: [screens.md C2](legacy/screens.md#c2-opening-tombstone-header-block-on-every-opening-screen). Modernized: tombstone FTA link.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `920` | Open FTA screen 920 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### FSP link

Legacy: [screens.md C2](legacy/screens.md#c2-opening-tombstone-header-block-on-every-opening-screen). Modernized: FSP link.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |

#### SIL99 User Organization Default

Legacy: [screens.md SIL99](legacy/screens.md#sil99-user-organization-default-status). Modernized: `/org-select`.

- Replaced by `/org-select`: a BCeID user with several client scopes picks the active client, sent as header `X-RESULTS-Active-Org-Client-Number`; the backend accepts it only if it is one of the token's clients, otherwise it uses the first ([RequestUtil:100](../backend/src/main/java/ca/bc/gov/nrs/results/api/util/RequestUtil.java#L100)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Go` | Load the record / refresh the screen |  |  |  | ✓ |  |  | ✓ |  |  | — |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### Openings index frame (RESULTSOPENINGSINDEX)

Legacy: [screens.md §1.2](legacy/screens.md#12-screen-hierarchy). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### Openings index frame (RESULTSOPENINGSINDEXACTION)

Legacy: [screens.md §1.2](legacy/screens.md#12-screen-hierarchy). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

#### Openings top frame

Legacy: [screens.md §1.2](legacy/screens.md#12-screen-hierarchy). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### Dashboard

Legacy: [screens.md dead artifacts](legacy/screens.md#dead--unreferenced-artifacts-do-not-port-unless-confirmed). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### Display image (attachment image servlet)

Legacy: [screens.md O401](legacy/screens.md#o401-attachments-results401). Modernized: attachment download.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### WebADE `administerServices`

Legacy: [screens.md Appendix C](legacy/screens.md#appendix-c-webade-role-x-action-matrix). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  |  |  |  | — |

#### Forest cover test screen (dead code)

Legacy: [screens.md dead artifacts](legacy/screens.md#dead--unreferenced-artifacts-do-not-port-unless-confirmed). Modernized: not ported.

- Dead legacy code (System Admin only). Not ported.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  | ✓ |  |  | — |
| `<` | Previous page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `>` | Next page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `>\|` | Last page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `Add NMA` | Add a non-mapped area |  |  |  |  |  |  | ✓ |  |  | — |
| `Delete NMA` | Delete a non-mapped area |  |  |  |  |  |  | ✓ |  |  | — |
| `Submit` | Submit for approval |  |  |  |  |  |  | ✓ |  |  | — |
| `\|<` | First page |  |  |  |  |  |  | ✓ |  |  | client-side |

#### Batch (privileged)

Legacy: [screens.md §1.3](legacy/screens.md#13-entry-points-per-role). Modernized: not ported.

- Privileged legacy batch entry (System Admin only). Not ported as a screen; batch jobs run server-side ([batch.md](batch.md)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  | ✓ |  |  | — |

### Search and lookup screens


#### RESULTS56 Opening Search

Legacy: [screens.md SIL56](legacy/screens.md#sil56-opening-tenure-search). Modernized: `/search/openings` (and `/event-tracking/openings` with `History`).

- A licensee (non-ministry user) is always limited to their own client, including when searching by Opening ID ([S3](migration-plan.md#L202); [OpeningSearchService:64](../backend/src/main/java/ca/bc/gov/nrs/results/api/search/opening/OpeningSearchService.java#L64)).
- `History` (`RESULTS56OPENTENSRCHACTION/History`) is omitted from `/search/openings` and shown only on the Event Tracking entry point (`/event-tracking/openings` → RESULTS610) ([OpeningSearchPanel](../frontend/src/pages/search/OpeningSearchPanel.tsx), [EventTrackingOpeningsPage](../frontend/src/pages/eventTracking/EventTrackingOpeningsPage.tsx); [R87](migration-plan.md#L196)).
- `Details` (`RESULTS56OPENTENSRCHACTION/Details`) is disabled when `OpeningLookup` is launched from Opening Inquiry (`RESULTS301OPENINGINQUIRYACTION`) ([TombstoneHeader](../frontend/src/pages/opening/TombstoneHeader.tsx), [OpeningLookup](../frontend/src/components/search/OpeningLookup.tsx); [R87](migration-plan.md#L196)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI (disabled in RESULTS301 lookup) |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI (`/event-tracking/openings` only) |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /opening-search/defaults` | `can(RESULTS56OPENTENSRCHACTION)` | [OpeningSearchController:33](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningSearchController.java#L33) |
| `POST /opening-search` | `can(RESULTS56OPENTENSRCHACTION)` | [OpeningSearchController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningSearchController.java#L40) |

#### SIL56 Opening/Tenure Search (SIL path)

Legacy: [screens.md SIL56](legacy/screens.md#sil56-opening-tenure-search). Modernized: `/search/openings`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |

#### RESULTS105 Activity Search

Legacy: [screens.md RESULTS105](legacy/screens.md#results105-activity-search-and-activity-search-and-select). Modernized: `/search/activities`.

- Client field locked to the user's client for non-ministry users ([ActivitySearchService:61](../backend/src/main/java/ca/bc/gov/nrs/results/api/search/activity/ActivitySearchService.java#L61)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchBlock` | Lookup popup: cut block | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchMethod` | Lookup popup: activity method | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchProjectId` | Lookup popup: silviculture project | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Select ORG` | Choose an org unit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /activity-search/defaults` | `can(RESULTS105ACTIVITYSEARCHACTION)` | [ActivitySearchController:36](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ActivitySearchController.java#L36) |
| `POST /activity-search` | `can(RESULTS105ACTIVITYSEARCHACTION)` | [ActivitySearchController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ActivitySearchController.java#L43) |

#### RESULTS110 Standards Unit Search

Legacy: [screens.md RESULTS110](legacy/screens.md#results110-standards-unit-search). Modernized: `/search/standards-units`.

- Client field locked to the user's client for non-ministry users ([StandardsUnitSearchService:57](../backend/src/main/java/ca/bc/gov/nrs/results/api/search/stdunit/StandardsUnitSearchService.java#L57)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchBgc` | Lookup popup: BGC zone | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchBlock` | Lookup popup: cut block | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchSeries` | Lookup popup: standards series | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchStandards` | Lookup popup: standards regime | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /standards-unit-search/defaults` | `can(RESULTS110STDUNITSRCHACTION)` | [StandardsUnitSearchController:33](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StandardsUnitSearchController.java#L33) |
| `POST /standards-unit-search` | `can(RESULTS110STDUNITSRCHACTION)` | [StandardsUnitSearchController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StandardsUnitSearchController.java#L40) |

#### RESULTS120 Objective Search

Legacy: [screens.md RESULTS120](legacy/screens.md#results120-objective-search). Modernized: `/search/objectives`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /objective-search` | `can(RESULTS120OBJECTIVESEARCHACTION)` | [ObjectiveSearchController:33](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ObjectiveSearchController.java#L33) |

#### RESULTS125 Damage Agent Search

Legacy: [screens.md RESULTS125](legacy/screens.md#results125-damage-agent-search). Modernized: `/search/damage-agents`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /damage-agent-search` | `can(RESULTS125DAMAGEAGENTSRCHACTION)` | [DamageAgentSearchController:33](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/DamageAgentSearchController.java#L33) |

#### SIL21 Client Search

Legacy: [screens.md SIL21](legacy/screens.md#sil21-client-search). Modernized: `/search/clients`.

- The type-ahead `GET /client-search/suggest` is gated by role, not action (any main role or a project role); non-ministry users only get their own clients ([ClientSearchController:48](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ClientSearchController.java#L48)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /client-search` | `can(SIL21CLIENTSEARCH)` | [ClientSearchController:32](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ClientSearchController.java#L32) |

#### SIL35 Silviculture System Search

Legacy: [screens.md SIL35](legacy/screens.md#sil35-silviculture-system-search). Modernized: `/search/silviculture-systems`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /silviculture-system-search` | `can(SIL35SILVSYSSRCHACTION)` | [SilvSystemSearchController:27](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/SilvSystemSearchController.java#L27) |

#### SIL52 BGC Zone Search

Legacy: [screens.md SIL52](legacy/screens.md#sil52-bgc-zone-search). Modernized: `/search/bgc`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchSeries` | Lookup popup: standards series | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /bgc-search` | `can(SIL52BGCSEARCHACTION)` | [BgcSearchController:32](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/BgcSearchController.java#L32) |

#### SIL67 Activity Code Search

Legacy: [screens.md SIL67](legacy/screens.md#sil67-activity-code-search). Modernized: `/search/activity-codes`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /activity-code-search` | `can(SIL67ACTIVITYCODESEARCHACTION)` | [ActivityCodeSearchController:32](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ActivityCodeSearchController.java#L32) |

#### SIL001 Tenure Search (lookup)

Legacy: [screens.md SIL001](legacy/screens.md#sil001-tenure-search). Modernized: lookup modal.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Refresh` | Refresh | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchMgmt` | Lookup popup: management unit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### SIL002 Timber Mark Search (lookup)

Legacy: [screens.md SIL002](legacy/screens.md#sil002-timber-mark-search). Modernized: lookup modal.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchFile` | Lookup popup: forest file | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchMgmt` | Lookup popup: management unit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |

#### SIL003 Cut Block Search (lookup)

Legacy: [screens.md SIL003](legacy/screens.md#sil003-cut-block-search). Modernized: lookup modal.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchCPFile` | Lookup popup: cutting permit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchFile` | Lookup popup: forest file | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTM` | Lookup popup: timber mark | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### SIL004 Management Unit Search (lookup)

Legacy: [screens.md SIL004](legacy/screens.md#sil004-management-unit-search). Modernized: lookup modal.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

### Opening screens


#### Tab 1: RESULTS301 Opening Inquiry (and tombstone)

Legacy: [screens.md O301](legacy/screens.md#o301-opening-inquiry-results301), [screens.md C2](legacy/screens.md#c2-opening-tombstone-header-block-on-every-opening-screen). Modernized: `/openings/:id/inquiry`.

- Every tab first runs the opening VIEW check (who may see this opening; see [Data scope](#5-data-scope-which-records)). Tombstone endpoints accept any of the 9 tab entry actions (`ANY_OPENING_TAB`, [OpeningTombstoneController:34](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningTombstoneController.java#L34)).
- Save: the opening write fence `USER_CAN_UPDATE_OPENING` ([OpeningWriteSupport:61](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/write/OpeningWriteSupport.java#L61)). The SP Exempt field is saved only for System Admin ([OpeningInquiryService:195](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/inquiry/OpeningInquiryService.java#L195)).
- Opening status drop-down (to APP/FG) is enabled only when NAR area is 0, the user has APPROVAL or higher, and the status is APP or FG ([OpeningInquiryService:315](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/inquiry/OpeningInquiryService.java#L315)).
- Retire and Delete: effective role SYSTEM_ADMIN, or effective role APPROVAL with the user's org unit = the opening's admin district; refused on RET/AMG ([OpeningInquiryService:382](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/inquiry/OpeningInquiryService.java#L382), [OpeningDeleteRules:60](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/delete/OpeningDeleteRules.java#L60); [S9](migration-plan.md#L207), [S11](migration-plan.md#L209)). A System Admin who also holds Approval is held to the district check for Delete ([S11](migration-plan.md#L209)).
- Delete also needs: no active cut blocks, no forest cover, no RESULTS activities and no declared milestones ([OpeningDeleteRules:81](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/delete/OpeningDeleteRules.java#L81)).
- Opening lookup (`OpeningLookup`) launched from the Opening Inquiry header disables the `Details` row action (`RESULTS301OPENINGINQUIRYACTION` exception; [R87](migration-plan.md#L196)).
- Shared Opening header **Download report** + **Actions menu** combo button (all 9 tabs once an opening is loaded; hidden on `/openings` before load; no disabled items and no orphan dividers; [R89](migration-plan.md#L198)):
  - **Download report**: shown only when `can(RESULTS301OPENINGINQUIRYACTION/Summary Report)` and `hasReport('opening_summary_4')` is true.
  - `Site plan map`: shown when `can(RESULTS335SPMAPACTION)`.
  - `Map view`: shown when `VITE_MAPVIEW_URL` is configured (`mapViewUrl(null) !== null`).
  - `FTA`: hidden until its external URL is configured.
  - `History`: shown when `can(<activeTab.action>/History)` **and** `can(RESULTS610EVENTTRACKHISTACTION)`.
  - `Create an opening`: shown when `saveEnabled(RESULTS301OPENINGINQUIRYACTION/Add)` **and** `can(RESULTS302ADDOPENINGACTION)`.
  - `Delete`: shown when `can(RESULTS301OPENINGINQUIRYACTION/Delete)`, `SYSTEM_ADMIN` or `APPROVAL` in the opening's admin district ([S11](migration-plan.md#L213)), and status is not `RET` / `AMG`.
  - `Retire`: shown when `can(RESULTS301OPENINGINQUIRYACTION/Retire)`, effective role `SYSTEM_ADMIN` or `APPROVAL` in the opening's admin district, and status is not `RMD` / `RET` / `SUB` / `AMG`.
  - **Save changes** (primary header button): shown only on the `Opening inquiry` tab (disabled when `!canSave`, including `RET` and `AMG`).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `130Comments` | Open the opening comments (RESULTS130) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Add` | Add a new opening (RESULTS302) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete the opening |  |  |  |  |  | ✓ | ✓ |  |  | API, UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Retire` | Retire the opening (status RET) |  |  |  |  |  | ✓ | ✓ |  |  | API, UI |
| `Save` | Save the opening |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Summary Report` | Run the opening summary report | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `DELETE /openings/{openingId}` | `can(RESULTS301OPENINGINQUIRYACTION/Delete)` | [OpeningDeleteController:36](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningDeleteController.java#L36) |
| `GET /openings/{openingId}/inquiry` | `can(RESULTS301OPENINGINQUIRYACTION)` | [OpeningInquiryController:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningInquiryController.java#L47) |
| `PUT /openings/{openingId}/inquiry` | `can(RESULTS301OPENINGINQUIRYACTION/Save)` | [OpeningInquiryController:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningInquiryController.java#L54) |
| `POST /openings/{openingId}/retire` | `can(RESULTS301OPENINGINQUIRYACTION/Retire)` | [OpeningInquiryController:61](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningInquiryController.java#L61) |
| `GET /openings/{openingId}/summary-report` | `can(RESULTS301OPENINGINQUIRYACTION/Summary Report)` | [OpeningInquiryController:74](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningInquiryController.java#L74) |
| `GET /openings/{openingId}/tombstone` | `can(RESULTS301OPENINGINQUIRYACTION) OR can(RESULTS305MULTITENUREACTION) OR can(RESULTS310STOCKINGSTDSACTION) OR can(RESULTS315ACTIVITIESACTION) OR can(RESULTS521OPENINGPROJECTSACTION) OR can(RESULTS320FORESTCOVSUMMACTION) OR can(RESULTS325MILESTONESACTION) OR can(RESULTS330LANDSTATUSACTION) OR can(RESULTS401ATTACHMENTSACTION)` | [OpeningTombstoneController:49](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningTombstoneController.java#L49) |
| `POST /openings/tombstone-search` | `can(RESULTS301OPENINGINQUIRYACTION) OR can(RESULTS305MULTITENUREACTION) OR can(RESULTS310STOCKINGSTDSACTION) OR can(RESULTS315ACTIVITIESACTION) OR can(RESULTS521OPENINGPROJECTSACTION) OR can(RESULTS320FORESTCOVSUMMACTION) OR can(RESULTS325MILESTONESACTION) OR can(RESULTS330LANDSTATUSACTION) OR can(RESULTS401ATTACHMENTSACTION)` | [OpeningTombstoneController:56](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningTombstoneController.java#L56) |

#### RESULTS302 Add New Opening

Legacy: [screens.md O302](legacy/screens.md#o302-add-new-opening-results302). Modernized: `/openings/new`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Cancel` | Cancel the edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Save` | Create the opening |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /openings` | `can(RESULTS302ADDOPENINGACTION/Save)` | [AddOpeningController:30](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/AddOpeningController.java#L30) |

#### Tab 2: RESULTS305 Multi-Tenure

Legacy: [screens.md O305](legacy/screens.md#o305-multi-tenure-results305). Modernized: `/openings/:id/multi-tenure`.

- Writes run the opening write fence; status locks enforced on the server ([S9](migration-plan.md#L207)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTimber` | Lookup popup: timber mark | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Update` | Edit the row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/tenures` | `can(RESULTS305MULTITENUREACTION)` | [MultiTenureController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MultiTenureController.java#L40) |
| `POST /openings/{openingId}/tenures` | `can(RESULTS305MULTITENUREACTION/Save)` | [MultiTenureController:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MultiTenureController.java#L47) |
| `POST /openings/{openingId}/tenures/{cutBlockOpenAdminId}/delete` | `can(RESULTS305MULTITENUREACTION/Delete)` | [MultiTenureController:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MultiTenureController.java#L54) |

#### Tab 3: RESULTS310 Stocking Standards

Legacy: [screens.md S310](legacy/screens.md#s310-stocking-standards-results310---opening-tab-3). Modernized: `/openings/:id/stocking-standards`.

- Amendment and Submit run the key-changed test and the opening write fence ([S13](migration-plan.md#L211)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Add` | Add (granted to no role) |  |  |  |  |  |  |  |  |  | — |
| `Amendment Request` | Open the amendment request (RESULTS312) | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Approved Variation` | Start an approved variation (RESULTS311) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Correction` | Start a correction (RESULTS311) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Major Amendment` | Start a major amendment (RESULTS312) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Minor Amendment` | Start a minor amendment (RESULTS311) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `searchClient` | Lookup popup: client |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Site Plan Amendment` | Start a site plan amendment (RESULTS311) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Submit Amendment` | Submit the amendment |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `RESULTS_310_STOCKING_STDS.GET_SU_LIST` | Database package call `GET_SU_LIST` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/stocking-standards` | `can(RESULTS310STOCKINGSTDSACTION)` | [StockingStandardsController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L43) |
| `GET /openings/{openingId}/stocking-standards/units/{stockingStandardUnitId}/layers` | `can(RESULTS310STOCKINGSTDSACTION)` | [StockingStandardsController:50](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L50) |
| `POST /openings/{openingId}/stocking-standards/approved-variation` | `can(RESULTS310STOCKINGSTDSACTION/Approved Variation)` | [StockingStandardsController:57](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L57) |
| `POST /openings/{openingId}/stocking-standards/site-plan-amendment` | `can(RESULTS310STOCKINGSTDSACTION/Site Plan Amendment)` | [StockingStandardsController:65](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L65) |
| `POST /openings/{openingId}/stocking-standards/correction` | `can(RESULTS310STOCKINGSTDSACTION/Correction)` | [StockingStandardsController:73](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L73) |
| `POST /openings/{openingId}/stocking-standards/minor-amendment` | `can(RESULTS310STOCKINGSTDSACTION/Minor Amendment)` | [StockingStandardsController:81](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L81) |
| `POST /openings/{openingId}/stocking-standards/amendment` | `can(RESULTS310STOCKINGSTDSACTION/Major Amendment)` | [StockingStandardsController:89](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L89) |
| `POST /openings/{openingId}/stocking-standards/submit-amendment` | `can(RESULTS310STOCKINGSTDSACTION/Submit Amendment)` | [StockingStandardsController:96](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardsController.java#L96) |

#### RESULTS311 Stocking Standard edit (correction / variation / amendments)

Legacy: [screens.md S311](legacy/screens.md#s311-stocking-standard---correction--approved-variation--minor-amendment--site-plan-amendment-results311). Modernized: `/openings/:id/stocking-standards/...`.

- Child writes (layers, species, copy, convert) check status on the server ([S12](migration-plan.md#L210)) and run the write fence ([S13](migration-plan.md#L211)). Convert uses a computed action: `can(RESULTS311APPVARACTION/Convert To Single|Multi)`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Add` | Add a standards unit (button posts `Add_Su`) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add_Su` | Add a standards unit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Acceptable` | Cancel the acceptable-species edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Layer` | Cancel the layer edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Cancel Preferred` | Cancel the preferred-species edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Convert To Multi` | Convert the standards unit to multi-layer | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Convert To Single` | Convert the standards unit to single-layer | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Copy Layers` | Copy layers from another standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete` | Delete the record | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Delete Acceptable` | Delete an acceptable species | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Layer` | Delete a layer | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Preferred` | Delete a preferred species | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete_Su` | Delete a standards unit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save Acceptable` | Save an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Comment` | Save the comment |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Layer` | Save a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Preferred` | Save a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save_Su` | Save the standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchBgc` | Lookup popup: BGC zone | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchSeries` | Lookup popup: standards series |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchStandards` | Lookup popup: standards regime |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `TabLayer1` | Switch to layer tab 1 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer2` | Switch to layer tab 2 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer3` | Switch to layer tab 3 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer4` | Switch to layer tab 4 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayerSingle` | Switch to layer tab Single | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Update Acceptable` | Edit an acceptable species | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update Preferred` | Edit a preferred species | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/stocking-standards/edit` | `can(RESULTS311APPVARACTION)` | [StockingStandardEditController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L43) |
| `GET /openings/{openingId}/stocking-standards/{suId}/edit` | `can(RESULTS311APPVARACTION)` | [StockingStandardEditController:50](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L50) |
| `GET /openings/{openingId}/stocking-standards/edit/regimes/{regimeId}` | `can(RESULTS311APPVARACTION/searchStandards)` | [StockingStandardEditController:58](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L58) |
| `POST /openings/{openingId}/stocking-standards/edit/su` | `can(RESULTS311APPVARACTION/Add_Su) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:65](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L65) |
| `PUT /openings/{openingId}/stocking-standards/{suId}/su` | `can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:72](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L72) |
| `POST /openings/{openingId}/stocking-standards/{suId}/su/delete` | `can(RESULTS311APPVARACTION/Delete_Su) AND role(UPDATE)` | [StockingStandardEditController:80](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L80) |
| `PUT /openings/{openingId}/stocking-standards/{suId}/layers/{layerCode}` | `can(RESULTS311APPVARACTION/Save Layer) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:88](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L88) |
| `POST /openings/{openingId}/stocking-standards/{suId}/layers/{layerCode}/delete` | `can(RESULTS311APPVARACTION/Delete Layer) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:96](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L96) |
| `POST /openings/{openingId}/stocking-standards/{suId}/layers/convert` | `@webade.can('RESULTS311APPVARACTION/' + (#req.direction() == 'SINGLE' ? 'Convert To Single' : 'Convert To Multi')) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:104](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L104) |
| `POST /openings/{openingId}/stocking-standards/{suId}/copy-layers` | `can(RESULTS311APPVARACTION/Copy Layers)` | [StockingStandardEditController:113](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L113) |
| `PUT /openings/{openingId}/stocking-standards/{suId}/layers/{layerCode}/species/preferred` | `can(RESULTS311APPVARACTION/Save Preferred) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:121](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L121) |
| `PUT /openings/{openingId}/stocking-standards/{suId}/layers/{layerCode}/species/acceptable` | `can(RESULTS311APPVARACTION/Save Acceptable) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:129](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L129) |
| `POST /openings/{openingId}/stocking-standards/{suId}/layers/{layerCode}/species/preferred/delete` | `can(RESULTS311APPVARACTION/Delete Preferred) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:137](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L137) |
| `POST /openings/{openingId}/stocking-standards/{suId}/layers/{layerCode}/species/acceptable/delete` | `can(RESULTS311APPVARACTION/Delete Acceptable) AND can(RESULTS311APPVARACTION/Save_Su)` | [StockingStandardEditController:145](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L145) |
| `PUT /openings/{openingId}/stocking-standards/{suId}/rationale` | `can(RESULTS311APPVARACTION/Save Comment)` | [StockingStandardEditController:153](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingStandardEditController.java#L153) |

#### RESULTS312 Stocking Standard Amendment Request

Legacy: [screens.md S312](legacy/screens.md#s312-stocking-standard-amendment-request-results312---major-amendment). Modernized: `/openings/:id/stocking-standards/amendment`.

- Copy / Convert / Discard refused in SUB on the server ([S12](migration-plan.md#L210)); writes run the write fence ([S13](migration-plan.md#L211)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `<` | Previous page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Add_Su` | Add a standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Back` | Back to the previous screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Cancel Acceptable` | Cancel the acceptable-species edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Cancel Layer` | Cancel the layer edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Cancel Preferred` | Cancel the preferred-species edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Convert To Multi` | Convert the standards unit to multi-layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Convert To Single` | Convert the standards unit to single-layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Copy Layers` | Copy layers from another standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Acceptable` | Delete an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Amendment` | Discard the amendment |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Layer` | Delete a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Preferred` | Delete a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete_Su` | Delete a standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `first` | First page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `last` | Last page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `prev` | Previous page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Acceptable` | Save an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Layer` | Save a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Preferred` | Save a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save_Su` | Save the standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchBgc` | Lookup popup: BGC zone | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchSeries` | Lookup popup: standards series |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchStandards` | Lookup popup: standards regime |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `TabLayer1` | Switch to layer tab 1 |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `TabLayer2` | Switch to layer tab 2 |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `TabLayer3` | Switch to layer tab 3 |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `TabLayer4` | Switch to layer tab 4 |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `TabLayerSingle` | Switch to layer tab Single |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Update Acceptable` | Edit an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Update Preferred` | Edit a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `\|<` | First page |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/stocking-amendment` | `can(RESULTS312SSAMENDRQSTACTION)` | [StockingAmendmentController:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L54) |
| `GET /openings/{openingId}/stocking-amendment/regime-defaults/{regimeId}` | `can(RESULTS312SSAMENDRQSTACTION/searchStandards)` | [StockingAmendmentController:62](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L62) |
| `POST /openings/{openingId}/stocking-amendment/su` | `can(RESULTS312SSAMENDRQSTACTION/Save_Su)` | [StockingAmendmentController:69](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L69) |
| `POST /openings/{openingId}/stocking-amendment/su/delete` | `can(RESULTS312SSAMENDRQSTACTION/Delete_Su)` | [StockingAmendmentController:76](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L76) |
| `POST /openings/{openingId}/stocking-amendment/rationale` | `can(RESULTS312SSAMENDRQSTACTION/Save)` | [StockingAmendmentController:83](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L83) |
| `POST /openings/{openingId}/stocking-amendment/layer` | `can(RESULTS312SSAMENDRQSTACTION/Save Layer)` | [StockingAmendmentController:90](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L90) |
| `POST /openings/{openingId}/stocking-amendment/layer/delete` | `can(RESULTS312SSAMENDRQSTACTION/Delete Layer)` | [StockingAmendmentController:97](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L97) |
| `POST /openings/{openingId}/stocking-amendment/layer/convert-to-multi` | `can(RESULTS312SSAMENDRQSTACTION/Convert To Multi)` | [StockingAmendmentController:104](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L104) |
| `POST /openings/{openingId}/stocking-amendment/layer/convert-to-single` | `can(RESULTS312SSAMENDRQSTACTION/Convert To Single)` | [StockingAmendmentController:111](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L111) |
| `POST /openings/{openingId}/stocking-amendment/layer/copy` | `can(RESULTS312SSAMENDRQSTACTION/Copy Layers)` | [StockingAmendmentController:118](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L118) |
| `POST /openings/{openingId}/stocking-amendment/species/preferred` | `can(RESULTS312SSAMENDRQSTACTION/Save Preferred)` | [StockingAmendmentController:125](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L125) |
| `POST /openings/{openingId}/stocking-amendment/species/acceptable` | `can(RESULTS312SSAMENDRQSTACTION/Save Acceptable)` | [StockingAmendmentController:132](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L132) |
| `POST /openings/{openingId}/stocking-amendment/species/preferred/delete` | `can(RESULTS312SSAMENDRQSTACTION/Delete Preferred)` | [StockingAmendmentController:139](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L139) |
| `POST /openings/{openingId}/stocking-amendment/species/acceptable/delete` | `can(RESULTS312SSAMENDRQSTACTION/Delete Acceptable)` | [StockingAmendmentController:146](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L146) |
| `POST /openings/{openingId}/stocking-amendment/discard` | `can(RESULTS312SSAMENDRQSTACTION/Delete Amendment)` | [StockingAmendmentController:153](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingAmendmentController.java#L153) |

#### RESULTS313 Stocking Standards History

Legacy: [screens.md S313](legacy/screens.md#s313-stocking-standards-history-results313). Modernized: `/openings/:id/stocking-standards/history`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `RESULTS_313_STOCKING_STD_HIS.GET` | Database package call `GET` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/stocking-history` | `can(RESULTS313STDSHISTORYACTION)` | [StockingHistoryController:36](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingHistoryController.java#L36) |

#### RESULTS314 Stocking Standard History Details

Legacy: [screens.md S314](legacy/screens.md#s314-stocking-standard-history-details-results314). Modernized: `/openings/:id/stocking-standards/history/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer1` | Switch to layer tab 1 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer2` | Switch to layer tab 2 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer3` | Switch to layer tab 3 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer4` | Switch to layer tab 4 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayerSingle` | Switch to layer tab Single | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `RESULTS_314_STCKNG_STD_HIS_DET.GET` | Database package call `GET` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/stocking-history/{stockingEventHistoryId}` | `can(RESULTS314STDSHISTORYDETAILACTION)` | [StockingHistoryController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StockingHistoryController.java#L43) |

#### Tab 4: RESULTS315 Activities

Legacy: [screens.md A315](legacy/screens.md#a315-activities-results315---opening-tab-4). Modernized: `/openings/:id/activities`.

- Delete refused on RET/AMG openings ([S14](migration-plan.md#L212)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Add Activity` | Add an activity |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Add Disturbance` | Add a disturbance (RESULTS316) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Copy Regime` | Copy a treatment regime into the activities (RESULTS530 copy mode) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ |  | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `seeTrialComments` | Show trial comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/activities` | `can(RESULTS315ACTIVITIESACTION)` | [ActivitiesController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ActivitiesController.java#L40) |
| `GET /openings/{openingId}/activities/{atuId}/summary` | `can(RESULTS315ACTIVITIESACTION)` | [ActivitiesController:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ActivitiesController.java#L47) |
| `DELETE /openings/{openingId}/activities/{atuId}` | `can(RESULTS315ACTIVITIESACTION/Delete)` | [ActivitiesController:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ActivitiesController.java#L54) |

#### RESULTS316 Disturbance Results

Legacy: [screens.md A316](legacy/screens.md#a316-disturbance-results-results316). Modernized: `/openings/:id/activities/disturbance/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchActivityCode` | Lookup popup: activity code | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchClient` | Lookup popup: client |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchSystem` | Lookup popup: silviculture system |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/disturbances/new` | `can(RESULTS316DISTURBRSLTSACTION)` | [DisturbanceController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/DisturbanceController.java#L40) |
| `GET /openings/{openingId}/disturbances/{atuId}` | `can(RESULTS316DISTURBRSLTSACTION)` | [DisturbanceController:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/DisturbanceController.java#L47) |
| `POST /openings/{openingId}/disturbances` | `can(RESULTS316DISTURBRSLTSACTION/Save)` | [DisturbanceController:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/DisturbanceController.java#L54) |
| `PUT /openings/{openingId}/disturbances/{atuId}` | `can(RESULTS316DISTURBRSLTSACTION/Save)` | [DisturbanceController:61](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/DisturbanceController.java#L61) |
| `DELETE /openings/{openingId}/disturbances/{atuId}` | `can(RESULTS316DISTURBRSLTSACTION/Delete)` | [DisturbanceController:69](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/DisturbanceController.java#L69) |

#### RESULTS317 Maintain Activity Detail

Legacy: [screens.md A317](legacy/screens.md#a317-maintain-activity-detail-results317---plannedcompleted-silviculture-activity). Modernized: `/openings/:id/activities/...`.

- Write permission: System Admin, or the user has a client, or is not district-level, or is district-level in the opening's district (403 otherwise; [Act317Service:302](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/activity/maintain/Act317Service.java#L302); [S14](migration-plan.md#L212)).
- The project id field needs PROJECT_UPDATE or System Admin ([S14](migration-plan.md#L212)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Item` | Delete a line item |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Refresh` | Refresh | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Item` | Save a line item |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client |  | ✓ |  | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchMethod` | Lookup popup: activity method |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchProjectId` | Lookup popup: silviculture project |  |  |  |  |  |  | ✓ |  | ✓ | UI |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `TechniqueSearch` | Lookup popup: activity technique |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Update` | Edit the row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update Item` | Edit a line item |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_317_MNT_ACT_RSLTS.GET` | Database package call `GET` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | — |
| `RESULTS_317_MNT_ACT_RSLTS.REMOVE` | Database package call `REMOVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_317_MNT_ACT_RSLTS.SAVE` | Database package call `SAVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/activity-details/new` | `can(RESULTS317MNTACTRSLTSACTION)` | [MaintainActivityController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MaintainActivityController.java#L43) |
| `GET /openings/{openingId}/activity-details/{atuId}` | `can(RESULTS317MNTACTRSLTSACTION)` | [MaintainActivityController:50](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MaintainActivityController.java#L50) |
| `POST /openings/{openingId}/activity-details` | `can(RESULTS317MNTACTRSLTSACTION/Save)` | [MaintainActivityController:57](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MaintainActivityController.java#L57) |
| `PUT /openings/{openingId}/activity-details/{atuId}` | `can(RESULTS317MNTACTRSLTSACTION/Save)` | [MaintainActivityController:64](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MaintainActivityController.java#L64) |
| `DELETE /openings/{openingId}/activity-details/{atuId}` | `can(RESULTS317MNTACTRSLTSACTION/Delete)` | [MaintainActivityController:72](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MaintainActivityController.java#L72) |

#### Tab 5: RESULTS521 Opening Projects

Legacy: [screens.md P521](legacy/screens.md#p521-opening-projects-results521---opening-tab-5). Modernized: `/openings/:id/projects`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  | ✓ | ✓ | ✓ | API, UI |
| `Clear` | Clear the form |  |  |  |  |  |  | ✓ | ✓ | ✓ | client-side |
| `Details` | Open the selected row |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Go` | Load the record / refresh the screen |  |  |  |  |  |  | ✓ | ✓ | ✓ | — |
| `searchClient` | Lookup popup: client |  |  |  |  |  |  | ✓ | ✓ | ✓ | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) |  |  |  |  |  |  | ✓ | ✓ | ✓ | lookup |
| `RESULTS_521_OPENING_PROJ_LIST.GET` | Database package call `GET` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ | ✓ | ✓ | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/projects` | `can(RESULTS521OPENINGPROJECTSACTION) AND can(RESULTS_521_OPENING_PROJ_LIST.GET)` | [Proj521Controller:33](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj521Controller.java#L33) |

#### Tab 6: RESULTS320 Forest Cover Summary

Legacy: [screens.md F320](legacy/screens.md#f320-forest-cover-summary-results320---opening-tab-6). Modernized: `/openings/:id/forest-cover`.

- Delete Forest Cover: System Admin only (no WebADE action exists for it), rows exist and the status allows; checked on the server with a stale-revision check ([Fc320Service:57](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/forestcover/view/Fc320Service.java#L57); [S15](migration-plan.md#L213)).
- New Forest Cover: needs `RESULTS321OPENFORESTCOVEDITACTION/Save` and opening edit security ([Fc320Service:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/forestcover/view/Fc320Service.java#L47)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `fcHistory` | Open forest cover history (RESULTS329) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `fcMap` | Open the forest cover map (RESULTS336) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `fcNew` | New forest cover (RESULTS328) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Select` | Select the row (return it to the calling screen) |  |  |  |  |  |  |  |  |  | — |
| `RESULTS_320_FOREST_COV_SUMM.REMOVE_FC_WITH_LAYERS` | Database package call `REMOVE_FC_WITH_LAYERS` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER` | Database package call `REMOVE_FOREST_COVER` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/forest-cover` | `can(RESULTS320FORESTCOVSUMMACTION)` | [Fc320Controller:32](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Fc320Controller.java#L32) |
| `DELETE /openings/{openingId}/forest-cover` | `can(RESULTS320FORESTCOVSUMMACTION)` | [ForestCoverDeleteController:39](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ForestCoverDeleteController.java#L39) |

#### RESULTS321 Forest Cover Detail (read-only)

Legacy: [screens.md F321](legacy/screens.md#f321-forest-cover-detail-results321-read-only). Modernized: `/openings/:id/forest-cover/detail/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `FCEdit` | Edit the forest cover | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/forest-cover/detail` | `can(RESULTS321OPENFORESTCOVACTION)` | [Fc321Controller:34](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Fc321Controller.java#L34) |

#### RESULTS328 Forest Cover Edit (struts path RESULTS321 edit)

Legacy: [screens.md F328](legacy/screens.md#f328-forest-cover-edit-title-results328---forest-cover-edit-struts-path-results321-edit). Modernized: `/openings/:id/forest-cover/edit/...`.

- Edit locked on AMG/RET; New locked on AMG/AMD/DFT/SUB (or FT without a disturbance), on the server ([S15](migration-plan.md#L213)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Add Damage` | Add a damage agent row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add Layer` | Add a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add NMA` | Add a non-mapped area | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add Polygon` | Add a polygon |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add Silviculture` | Add a silviculture activity (RESULTS317) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add Species` | Add a species row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add Veteran` | Add a veteran layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel NMA` | Cancel the non-mapped-area edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete Damage` | Delete a damage agent row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Delete Layer` | Delete a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Delete NMA` | Delete a non-mapped area | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Delete Polygon` | Delete a polygon |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Delete Species` | Delete a species row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `golayer` | Show the layer view |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `gomulti` | Show the multi-layer view |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `gosingle` | Show the single-layer view |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `New` | New forest cover |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Save NMA` | Save a non-mapped area |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update NMA` | Edit a non-mapped area | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/forest-cover/edit` | `can(RESULTS321OPENFORESTCOVEDITACTION)` | [Fc328Controller:39](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Fc328Controller.java#L39) |
| `GET /openings/{openingId}/forest-cover/edit/new` | `can(RESULTS321OPENFORESTCOVEDITACTION)` | [Fc328Controller:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Fc328Controller.java#L47) |
| `PUT /openings/{openingId}/forest-cover/edit` | `can(RESULTS321OPENFORESTCOVEDITACTION/Save)` | [Fc328Controller:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Fc328Controller.java#L54) |

#### RESULTS329 Forest Cover History

Legacy: [screens.md F329](legacy/screens.md#f329-forest-cover-history-results329). Modernized: `/openings/:id/forest-cover/history`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `map` | Open the map | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) |  |  |  |  |  |  |  |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/forest-cover/history` | `can(RESULTS329FORESTCOVERHISTACTION)` | [Fc329Controller:30](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Fc329Controller.java#L30) |

#### Tab 7: RESULTS325 Milestones

Legacy: [screens.md M325](legacy/screens.md#m325-milestones-results325---opening-tab-7). Modernized: `/openings/:id/milestones`.

- Declare / Save / Undeclare: the user must hold SYSTEM_ADMIN, APPROVAL or DECLARATION (exact roles, not the hierarchy), the opening status must be APP or FG, and the opening must not be RET/AMG ([Ms325Rules:41](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/milestone/screen/Ms325Rules.java#L41); [S16](migration-plan.md#L214)).
- A DECLARATION user may not change or undeclare a milestone another user declared for a different client ([Ms325Rules:101](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/milestone/screen/Ms325Rules.java#L101)).
- Authorize needs both `RESULTS325MILESTONESACTION/Update` and `RESULTS326AUTHORIZATIONCONFIRMACTION/Authorized` (see endpoints).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>\|` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Authorized` | Show the authorization confirmation |  |  |  | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit |  |  |  | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `first` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `last` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `next` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `prev` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Save` | Save milestone declarations |  |  |  | ✓ |  | ✓ | ✓ |  |  | API, rule |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `seeComments` | Show comments |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Undeclare` | Undeclare a milestone |  |  |  | ✓ |  | ✓ | ✓ |  |  | API |
| `Update` | Declare / edit a milestone |  |  |  | ✓ |  | ✓ | ✓ |  |  | API |
| `\|<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/milestones` | `can(RESULTS325MILESTONESACTION)` | [Ms325Controller:37](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Ms325Controller.java#L37) |
| `POST /openings/{openingId}/milestones/authorization` | `can(RESULTS325MILESTONESACTION/Update) AND can(RESULTS326AUTHORIZATIONCONFIRMACTION/Authorized)` | [Ms325Controller:44](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Ms325Controller.java#L44) |
| `PUT /openings/{openingId}/milestones` | `can(RESULTS325MILESTONESACTION/Save)` | [Ms325Controller:51](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Ms325Controller.java#L51) |
| `POST /openings/{openingId}/milestones/undeclare` | `can(RESULTS325MILESTONESACTION/Undeclare)` | [Ms325Controller:58](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Ms325Controller.java#L58) |

#### RESULTS325 Milestone Comment Editor (popup)

Legacy: [screens.md M325](legacy/screens.md#m325-milestones-results325---opening-tab-7). Modernized: milestone comment modal.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Add New` | Create a new record | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### RESULTS326 Authorization Confirmation (popup)

Legacy: [screens.md M325](legacy/screens.md#m325-milestones-results325---opening-tab-7). Modernized: milestone authorization modal.

- Modernized keeps the "authorized" confirmation per browser session; the save must carry `authorized: true` ([S16](migration-plan.md#L214)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  | ✓ |  | ✓ | ✓ |  |  | rule |
| `Authorized` | Confirm the declaration authorization |  |  |  | ✓ |  | ✓ | ✓ |  |  | API |
| `Init` | Open the popup |  |  |  | ✓ |  | ✓ | ✓ |  |  | client-side |

#### Tab 8: RESULTS330 Land Status

Legacy: [screens.md O330](legacy/screens.md#o330-land-status-results330). Modernized: `/openings/:id/land-status`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `FCDetail` | Open the forest cover detail | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/land-status` | `can(RESULTS330LANDSTATUSACTION)` | [OpeningLandStatusController:34](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningLandStatusController.java#L34) |

#### Tab 9: RESULTS401 Attachments

Legacy: [screens.md O401](legacy/screens.md#o401-attachments-results401). Modernized: `/openings/:id/attachments`.

- Writes run the opening write fence; status locks enforced on the server ([S9](migration-plan.md#L207)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `130Comments` | Open the opening comments (RESULTS130) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Cancel` | Cancel the edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `FTA` | Open the FTA record | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Map View` | Open MapView | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `SP Map` | Open the site plan map (RESULTS335) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update` | Edit the row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `View` | View the item | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/attachments` | `can(RESULTS401ATTACHMENTSACTION)` | [OpeningAttachmentController:46](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningAttachmentController.java#L46) |
| `POST /openings/{openingId}/attachments` | `can(RESULTS401ATTACHMENTSACTION/Save)` | [OpeningAttachmentController:53](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningAttachmentController.java#L53) |
| `POST /openings/{openingId}/attachments/{fileId}` | `can(RESULTS401ATTACHMENTSACTION/Save)` | [OpeningAttachmentController:63](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningAttachmentController.java#L63) |
| `DELETE /openings/{openingId}/attachments/{fileId}` | `can(RESULTS401ATTACHMENTSACTION/Delete)` | [OpeningAttachmentController:74](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningAttachmentController.java#L74) |
| `GET /openings/{openingId}/attachments/{fileId}/content` | `can(RESULTS401ATTACHMENTSACTION/View)` | [OpeningAttachmentController:82](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningAttachmentController.java#L82) |

#### RESULTS130 Comment Summary

Legacy: [screens.md O130](legacy/screens.md#o130-comment-summary-results130). Modernized: opening comments.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `commentList` | Open the comment list | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/comments/summary` | `can(RESULTS130COMMENTSUMMARYACTION)` | [OpeningCommentController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L43) |

#### RESULTS131 Comment List

Legacy: [screens.md O131](legacy/screens.md#o131-comment-list-results131). Modernized: opening comments.

- Comment saves run the opening write fence, which legacy did not ([S10](migration-plan.md#L208)); switchable by `CommentService.ENFORCE_UPDATE_FENCE` ([CommentService:30](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/comment/CommentService.java#L30)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Add New` | Create a new record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/comments` | `can(RESULTS131COMMENTLISTACTION) AND can(RESULTS131COMMENTLISTACTION/Go)` | [OpeningCommentController:50](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L50) |
| `GET /openings/{openingId}/comments/new` | `can(RESULTS131COMMENTLISTACTION/Add New) OR can(RESULTS132COMMENTEDITORACTION/Add New)` | [OpeningCommentController:65](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L65) |
| `GET /projects/{projectId:\d+}/comments` | `can(RESULTS131COMMENTLISTACTION) AND can(RESULTS131COMMENTLISTACTION/Go)` | [ProjectCommentController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ProjectCommentController.java#L40) |
| `GET /projects/{projectId:\d+}/comments/new` | `can(RESULTS131COMMENTLISTACTION/Add New) OR can(RESULTS132COMMENTEDITORACTION/Add New)` | [ProjectCommentController:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ProjectCommentController.java#L47) |

#### RESULTS132 Comment Editor

Legacy: [screens.md O132](legacy/screens.md#o132-comment-editor-results132). Modernized: opening comments.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Add New` | Create a new record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/comments/{commentId:\d+}` | `can(RESULTS132COMMENTEDITORACTION)` | [OpeningCommentController:81](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L81) |
| `POST /openings/{openingId}/comments` | `can(RESULTS132COMMENTEDITORACTION/Save)` | [OpeningCommentController:97](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L97) |
| `PUT /openings/{openingId}/comments/{commentId:\d+}` | `can(RESULTS132COMMENTEDITORACTION/Save)` | [OpeningCommentController:104](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L104) |
| `DELETE /openings/{openingId}/comments/{commentId:\d+}` | `can(RESULTS132COMMENTEDITORACTION/Delete)` | [OpeningCommentController:116](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/OpeningCommentController.java#L116) |
| `GET /projects/{projectId:\d+}/comments/{commentId:\d+}` | `can(RESULTS132COMMENTEDITORACTION)` | [ProjectCommentController:55](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ProjectCommentController.java#L55) |
| `POST /projects/{projectId:\d+}/comments` | `can(RESULTS132COMMENTEDITORACTION/Save)` | [ProjectCommentController:63](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ProjectCommentController.java#L63) |
| `PUT /projects/{projectId:\d+}/comments/{commentId:\d+}` | `can(RESULTS132COMMENTEDITORACTION/Save)` | [ProjectCommentController:72](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ProjectCommentController.java#L72) |
| `DELETE /projects/{projectId:\d+}/comments/{commentId:\d+}` | `can(RESULTS132COMMENTEDITORACTION/Delete)` | [ProjectCommentController:83](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ProjectCommentController.java#L83) |

#### RESULTS335 Site Plan Map

Legacy: [screens.md O335](legacy/screens.md#o335--o336--o337--o342-map-display-screens). Modernized: `/maps/...`.

- All map screens run the opening VIEW check.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /maps/site-plan/{openingId}` | `can(RESULTS335SPMAPACTION)` | [MapGeoController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MapGeoController.java#L43) |

#### RESULTS336 Forest Cover Map

Legacy: O336. Modernized: `/maps/forest-cover/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /maps/forest-cover/{openingId}` | `can(RESULTS336MAPACTION)` | [MapGeoController:50](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MapGeoController.java#L50) |

#### RESULTS337 Activity Map

Legacy: O337. Modernized: `/maps/activity/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /maps/activity/{openingId}/{atuId}` | `can(RESULTS337ACTIVITYMAPACTION)` | [MapGeoController:58](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MapGeoController.java#L58) |

#### RESULTS342 Site Plan / Forest Cover Overlay Map

Legacy: O342. Modernized: `/maps/overlay/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /maps/overlay/{openingId}` | `can(RESULTS342SPFCOVERLAYMAPACTION)` | [MapGeoController:65](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MapGeoController.java#L65) |

### Inbox and approvals


#### RESULTS201 Inbox Search

Legacy: [screens.md RESULTS201](legacy/screens.md#results201-inbox-search). Modernized: `/inbox`.

- Row buttons ([Inbox201ButtonRules:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/inbox/Inbox201ButtonRules.java#L43)): Accept needs System Admin or the user's org unit = the item's admin district. Pre-Approve shows only to a PREVIEW holder who lacks `Approve`, in the item's district, not already pre-approved, status SUB/AMG. Approve shows only on SUB/AMG amendment and standards rows. Submit on AMD amendments / DFT standards; Delete and Accept on DFT openings.
- A licensee searches only their own client; a licensee with no client gets no rows. Writes run the opening write fence; approve needs the searched revision; standards approve/reject from the inbox apply 205's rules ([S17](migration-plan.md#L215)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Accept` | Accept a draft opening |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Approve` | Approve an item (row or bulk) |  |  |  |  |  | ✓ | ✓ |  |  | API, rule |
| `Approve Selected` | Approve every ticked row |  |  |  |  |  | ✓ | ✓ |  |  | API |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the reject-reason popup |  |  |  |  |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete a draft opening |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `multiStandards` | Open additional standards (RESULTS506) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Not Approve` | Not approve (reject) |  |  |  |  | ✓ | ✓ | ✓ |  |  | API, rule |
| `Pre-Approve` | Pre-approve (district preview step) |  |  |  |  | ✓ |  |  |  |  | API |
| `Reject` | Reject (no role holds this action) |  |  |  |  |  |  |  |  |  | — |
| `RejectReason` | Enter the rejection reason |  |  |  |  |  | ✓ | ✓ |  |  | — |
| `Remove` | Remove the item |  |  |  |  |  |  |  |  |  | — |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchStandards` | Lookup popup: standards regime | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Submit` | Submit for approval |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /inbox/defaults` | `can(RESULTS201INBOXSRCHACTION)` | [Inbox201Controller:50](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L50) |
| `POST /inbox/search` | `can(RESULTS201INBOXSRCHACTION/Search)` | [Inbox201Controller:57](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L57) |
| `POST /inbox/accept` | `can(RESULTS201INBOXSRCHACTION/Accept)` | [Inbox201Controller:64](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L64) |
| `POST /inbox/approve` | `can(RESULTS201INBOXSRCHACTION/Approve)` | [Inbox201Controller:71](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L71) |
| `POST /inbox/approve-selected` | `can(RESULTS201INBOXSRCHACTION/Approve Selected)` | [Inbox201Controller:78](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L78) |
| `POST /inbox/reject` | `can(RESULTS201INBOXSRCHACTION/Not Approve)` | [Inbox201Controller:85](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L85) |
| `POST /inbox/pre-approve` | `can(RESULTS201INBOXSRCHACTION/Pre-Approve)` | [Inbox201Controller:92](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L92) |
| `POST /inbox/submit` | `can(RESULTS201INBOXSRCHACTION/Submit)` | [Inbox201Controller:99](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L99) |
| `POST /inbox/delete` | `can(RESULTS201INBOXSRCHACTION/Delete)` | [Inbox201Controller:106](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox201Controller.java#L106) |

#### RESULTS202 Inbox Pre-Approve Comment (popup)

Legacy: [screens.md RESULTS202](legacy/screens.md#results202-inbox-pre-approve-comment-popup). Modernized: inbox pre-approve modal.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |  |  | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /inbox/previews/{ripId}` | `can(RESULTS202PREVIEWCOMMENTACTION)` | [Inbox202Controller:28](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Inbox202Controller.java#L28) |

#### RESULTS205 Standards Proposal (approval view)

Legacy: [screens.md RESULTS205](legacy/screens.md#results205-standards-proposal-approval-view-from-inbox--501). Modernized: `/inbox/standards/...`, `/standards/:id/review`.

- Approve: status SUB and (System Admin, or APPROVAL with Save rights: org unit or client matches the regime and it is not FSP-linked). Not Approve: status SUB and (System Admin, or APPROVAL/PREVIEW whose org unit or client matches). Pre-Approve: PREVIEW holder without Approve rights, not already pre-approved ([StandardsRegimeButtons:150](../backend/src/main/java/ca/bc/gov/nrs/results/api/standards/StandardsRegimeButtons.java#L150)).
- Edit: System Admin only. Copy: System Admin, IDIR with APPROVAL/DECLARATION/UPDATE, or BCeID with DECLARATION/UPDATE ([StandardsRegimeButtons:263](../backend/src/main/java/ca/bc/gov/nrs/results/api/standards/StandardsRegimeButtons.java#L263)). The `/standards/:id/review` route needs this screen's entry action ([S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Add New` | Create a new record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Approve` | Approve |  |  |  |  |  | ✓ | ✓ |  |  | API |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Copy` | Copy the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Edit` | Edit the approved regime |  |  |  |  |  |  | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Not Approve` | Not approve (reject) |  |  |  |  | ✓ | ✓ | ✓ |  |  | API |
| `Pre-Approve` | Pre-approve (district preview step) |  |  |  |  | ✓ |  |  |  |  | API |
| `Reject` | Reject (no role holds this action) |  |  |  |  |  |  |  |  |  | — |
| `Save` | Save the approver comment |  |  |  |  |  | ✓ | ✓ |  |  | API |
| `TabLayer1` | Switch to layer tab 1 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer2` | Switch to layer tab 2 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer3` | Switch to layer tab 3 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer4` | Switch to layer tab 4 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayerSingle` | Switch to layer tab Single | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `View` | View the item | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /standards-regimes/{regimeId}/proposal` | `can(RESULTS205STDSPROPOSALACTION) AND can(RESULTS_505_STDS_PROPOSAL.GET)` | [Std205Controller:46](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std205Controller.java#L46) |
| `POST /standards-regimes/{regimeId}/proposal/approve` | `can(RESULTS205STDSPROPOSALACTION/Approve) AND can(RESULTS_505_STDS_PROPOSAL.APPROVE)` | [Std205Controller:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std205Controller.java#L54) |
| `POST /standards-regimes/{regimeId}/proposal/not-approve` | `can(RESULTS205STDSPROPOSALACTION/Not Approve) AND can(RESULTS_505_STDS_PROPOSAL.REJECT)` | [Std205Controller:62](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std205Controller.java#L62) |
| `POST /standards-regimes/{regimeId}/proposal/pre-approve` | `can(RESULTS205STDSPROPOSALACTION) AND can(RESULTS205STDSPROPOSALACTION/Pre-Approve)` | [Std205Controller:71](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std205Controller.java#L71) |
| `GET /standards-regimes/{regimeId}/attachments/{attachId}/content` | `can(RESULTS205STDSPROPOSALACTION/View) AND can(RESULTS_505_STDS_PROPOSAL.GET)` | [Std205Controller:80](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std205Controller.java#L80) |
| `GET /standards-regimes/{regimeId}/review` | `can(RESULTS205STDSPROPOSALACTION) AND can(RESULTS_505_STDS_PROPOSAL.GET)` | [Std505Controller:255](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L255) |
| `PUT /standards-regimes/{regimeId}/review/dates` | `can(RESULTS205STDSPROPOSALACTION/Save) AND can(RESULTS_505_STDS_PROPOSAL.SAVE)` | [Std505Controller:263](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L263) |
| `POST /standards-regimes/{regimeId}/review/copy` | `can(RESULTS205STDSPROPOSALACTION/Copy) AND can(RESULTS_505_STDS_PROPOSAL.COPY)` | [Std505Controller:272](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L272) |

#### RESULTS206 Standards (popup)

Legacy: [screens.md RESULTS206](legacy/screens.md#results206-standards-popup). Modernized: standards modal.

- Now requires a viewable opening ([S17](migration-plan.md#L215)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /openings/{openingId}/standards-units/regimes` | `can(RESULTS206STANDARDSACTION)` | [Std206Controller:28](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std206Controller.java#L28) |

#### RESULTS210 Amalgamation Approval

Legacy: [screens.md RESULTS210](legacy/screens.md#results210-amalgamation-submission-view--approval). Modernized: `/inbox/amalgamations/...`.

- Approve / Not Approve / Pre-Approve check System Admin and PREVIEW membership and that the item is still AMG ([Amg210Access:26](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/amalgamation/Amg210Access.java#L26); [S17](migration-plan.md#L215)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Approve` | Approve |  |  |  |  |  | ✓ | ✓ |  |  | API, rule |
| `Back` | Back to the previous screen |  |  |  |  |  |  |  |  |  | client-side |
| `Details` | Open the selected row |  |  |  | ✓ |  | ✓ | ✓ |  |  | UI |
| `Not Approve` | Not approve (reject) |  |  |  |  | ✓ | ✓ | ✓ |  |  | API, rule |
| `Pre-Approve` | Pre-approve (district preview step) |  |  |  |  | ✓ |  |  |  |  | API, rule |
| `Reject` | Reject (no role holds this action) |  |  |  |  |  |  |  |  |  | — |
| `spMap` | Open the site plan map (RESULTS335) |  |  |  | ✓ |  | ✓ | ✓ |  |  | UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /amalgamations/{amalgamationId}` | `can(RESULTS210AMGAPPACTION)` | [Amg210Controller:45](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg210Controller.java#L45) |
| `POST /amalgamations/{amalgamationId}/approve` | `can(RESULTS210AMGAPPACTION/Approve)` | [Amg210Controller:52](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg210Controller.java#L52) |
| `POST /amalgamations/{amalgamationId}/reject` | `can(RESULTS210AMGAPPACTION/Not Approve)` | [Amg210Controller:59](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg210Controller.java#L59) |
| `POST /amalgamations/{amalgamationId}/pre-approve` | `can(RESULTS210AMGAPPACTION/Pre-Approve)` | [Amg210Controller:66](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg210Controller.java#L66) |

### Data Submission


#### RESULTS341 Annual Silviculture Accomplishments

Legacy: [screens.md RESULTS341](legacy/screens.md#results341-annual-silviculture-accomplishments). Modernized: `/submission/annual-silviculture`.

- View: ministry users, or the licence's 'A' client. Save/Update/Delete: System Admin; otherwise disabled for a ministry user (no client) outside the licence's district unless HQ, for a licensee who is not the licence's client, and for a BCTS user when the licence is not SB-funded ([Annual341Rules:165](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/annualsilv/Annual341Rules.java#L165); [S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save` | Save an accomplishment row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchFile` | Lookup popup: forest file | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchMethod` | Lookup popup: activity method |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Update` | Edit the row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /annual-silviculture` | `can(RESULTS341ANNUALSILVACCOMPACTION/Go)` | [Annual341Controller:39](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Annual341Controller.java#L39) |
| `POST /annual-silviculture/accomplishments` | `can(RESULTS341ANNUALSILVACCOMPACTION/Save)` | [Annual341Controller:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Annual341Controller.java#L47) |
| `PUT /annual-silviculture/accomplishments/{id}` | `can(RESULTS341ANNUALSILVACCOMPACTION/Save) AND can(RESULTS341ANNUALSILVACCOMPACTION/Update)` | [Annual341Controller:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Annual341Controller.java#L54) |
| `DELETE /annual-silviculture/accomplishments/{id}` | `can(RESULTS341ANNUALSILVACCOMPACTION/Delete)` | [Annual341Controller:62](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Annual341Controller.java#L62) |

#### RESULTS345 Opening Amalgamation (submission)

Legacy: [screens.md RESULTS345](legacy/screens.md#results345-opening-amalgamation-submission). Modernized: `/submission/amalgamation`.

- Openings must be APP, viewable and pass the write fence; primary/list rules and row locks on the server ([S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Add to Amalgamation List` | Add an opening to the amalgamation list |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `History` | Open the event history (RESULTS610) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Remove` | Remove the item |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchClient` | Lookup popup: client |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Select as Primary` | Mark the primary opening |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `spMap` | Open the site plan map (RESULTS335) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Submit Amalgamation` | Submit the amalgamation |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /amalgamation-requests/tombstone-search` | `can(RESULTS345OPENAMALGACTION/Go)` | [Amg345Controller:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg345Controller.java#L40) |
| `GET /amalgamation-requests/openings/{openingId}` | `can(RESULTS345OPENAMALGACTION)` | [Amg345Controller:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg345Controller.java#L47) |
| `POST /amalgamation-requests/select-primary` | `can(RESULTS345OPENAMALGACTION/Select as Primary)` | [Amg345Controller:54](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg345Controller.java#L54) |
| `POST /amalgamation-requests/add-to-list` | `can(RESULTS345OPENAMALGACTION/Add to Amalgamation List)` | [Amg345Controller:61](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg345Controller.java#L61) |
| `POST /amalgamation-requests` | `can(RESULTS345OPENAMALGACTION/Submit Amalgamation)` | [Amg345Controller:68](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Amg345Controller.java#L68) |

#### RESULTS108 FRPA s.108 Application

Legacy: [screens.md RESULTS108](legacy/screens.md#results108-frpa-application-s108-silviculture-relief). Modernized: `/submission/frpa-108`.

- Save / Submit / attachments: the user must hold SYSTEM_ADMIN, APPROVAL or DECLARATION **and** `RESULTS325MILESTONESACTION/Save`, so UPDATE users see them disabled although they hold `108/Save` ([ReliefAccess:45](../backend/src/main/java/ca/bc/gov/nrs/results/api/opening/relief/ReliefAccess.java#L45); [S5](migration-plan.md#L204), [S17](migration-plan.md#L215)).
- Editing is locked outside DFT; disturbance, regime and attachment must belong to the application ([S17](migration-plan.md#L215)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Add New` | Create a new record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Approve` | Approve |  |  |  |  |  | ✓ | ✓ |  |  | API, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete Activity` | Delete an activity |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Forest Cover Details` | Open the forest cover detail (RESULTS321) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Frpa Stocking Standard` | Start a FRPA stocking standard | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Not Approve` | Not approve (reject) |  |  |  |  | ✓ | ✓ | ✓ |  |  | API, UI |
| `Pre-Approve` | Pre-approve (district preview step) |  |  |  |  | ✓ |  |  |  |  | API, UI |
| `Reject` | Reject (no role holds this action) |  |  |  |  |  |  |  |  |  | — |
| `Save` | Save the s.108 application |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save Activity` | Save an activity |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchMethod` | Lookup popup: activity method | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `searchTenure` | Lookup popup: tenure (licence / cutting permit) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Select Disturbance` | Pick the disturbance |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `spMap` | Open the site plan map (RESULTS335) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Submit` | Submit the s.108 application |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Update Activity` | Edit an activity |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `View` | View the item | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB` | Database package call `GET_ATTACHMENT_BLOB` (legacy PL/SQL grant) |  |  |  | ✓ |  | ✓ | ✓ | ✓ | ✓ | — |
| `RESULTS_108_FRPA_APP.GET_SILV_APP` | Database package call `GET_SILV_APP` (legacy PL/SQL grant) | ✓ |  | ✓ | ✓ |  | ✓ | ✓ | ✓ | ✓ | — |
| `RESULTS_108_FRPA_APP.REMOVE_ATTACHMENT` | Database package call `REMOVE_ATTACHMENT` (legacy PL/SQL grant) |  |  |  | ✓ |  | ✓ | ✓ | ✓ | ✓ | — |
| `RESULTS_108_FRPA_APP.SAVE_ATTACHMENT` | Database package call `SAVE_ATTACHMENT` (legacy PL/SQL grant) |  |  |  | ✓ |  | ✓ | ✓ | ✓ | ✓ | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `POST /frpa-108/tombstone-search` | `can(RESULTS108FRPAAPPACTION/Go)` | [Frpa108Controller:51](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L51) |
| `GET /frpa-108/openings/{openingId}` | `can(RESULTS108FRPAAPPACTION)` | [Frpa108Controller:58](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L58) |
| `GET /frpa-108/openings/{openingId}/disturbances/{atuId}` | `can(RESULTS108FRPAAPPACTION/Select Disturbance)` | [Frpa108Controller:67](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L67) |
| `POST /frpa-108/openings/{openingId}/applications` | `can(RESULTS108FRPAAPPACTION/Save)` | [Frpa108Controller:74](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L74) |
| `POST /frpa-108/openings/{openingId}/applications/submit` | `can(RESULTS108FRPAAPPACTION/Submit)` | [Frpa108Controller:81](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L81) |
| `DELETE /frpa-108/openings/{openingId}/applications/{applicationId}` | `can(RESULTS108FRPAAPPACTION/Delete)` | [Frpa108Controller:88](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L88) |
| `POST /frpa-108/openings/{openingId}/applications/{applicationId}/regimes` | `can(RESULTS108FRPAAPPACTION/Save Activity)` | [Frpa108Controller:96](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L96) |
| `DELETE /frpa-108/openings/{openingId}/applications/{applicationId}/regimes/{regimeId}` | `can(RESULTS108FRPAAPPACTION/Delete Activity)` | [Frpa108Controller:104](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L104) |
| `POST /frpa-108/openings/{openingId}/applications/{applicationId}/approve` | `can(RESULTS108FRPAAPPACTION/Approve)` | [Frpa108Controller:112](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L112) |
| `POST /frpa-108/openings/{openingId}/applications/{applicationId}/not-approve` | `can(RESULTS108FRPAAPPACTION/Not Approve)` | [Frpa108Controller:120](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L120) |
| `POST /frpa-108/openings/{openingId}/applications/{applicationId}/pre-approve` | `can(RESULTS108FRPAAPPACTION/Pre-Approve)` | [Frpa108Controller:128](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L128) |
| `DELETE /frpa-108/openings/{openingId}/applications/{applicationId}/attachments/{attachmentId}` | `can(RESULTS108FRPAAPPACTION)` | [Frpa108Controller:156](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L156) |
| `GET /frpa-108/openings/{openingId}/applications/{applicationId}/attachments/{attachmentId}/content` | `can(RESULTS108FRPAAPPACTION/View)` | [Frpa108Controller:164](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Frpa108Controller.java#L164) |

### Standards administration


#### RESULTS501 Standards Search / Admin

Legacy: [screens.md S501](legacy/screens.md#s501-standards-search--standards-admin-results501). Modernized: `/admin/standards`, `/search/standards`.

- Add New follows the matrix (hidden for VIEW/REPORTING), where legacy let them press it ([S8](migration-plan.md#L206)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Add New` | Create a new record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Clear` | Clear the form | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `History` | Open the event history (RESULTS610) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Search` | Run the search | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `searchBgc` | Lookup popup: BGC zone | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchClient` | Lookup popup: client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select` | Select the row (return it to the calling screen) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /standards-search/defaults` | `can(RESULTS501STDSSRCHACTION)` | [StandardsSearchController:36](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StandardsSearchController.java#L36) |
| `POST /standards-search` | `can(RESULTS501STDSSRCHACTION)` | [StandardsSearchController:43](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/StandardsSearchController.java#L43) |

#### RESULTS505 Standards Proposal (regime editor)

Legacy: [screens.md S505](legacy/screens.md#s505-standards-proposal-results505---standards-regime-editor). Modernized: `/standards/...`.

- Save: needs the action and then (BCTS timber sales office user, or System Admin, or a not-FSP-linked regime that is new or whose org unit / client matches the user) ([StandardsRegimeButtons:125](../backend/src/main/java/ca/bc/gov/nrs/results/api/standards/StandardsRegimeButtons.java#L125)).
- Delete: Save rights and status DFT. Submit: DFT, a layer, and Save rights. Copy: needs a layer; FSP-linked regimes only for System Admin. Select Client: System Admin only. Default-standards flag: APPROVAL or System Admin ([StandardsRegimeButtons:202](../backend/src/main/java/ca/bc/gov/nrs/results/api/standards/StandardsRegimeButtons.java#L202)).
- PREVIEW holds `505/Save` only to save a pre-approval comment; legacy granted no other 505 action to it.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `<` | Previous page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `<<` | First page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>` | Next page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `>>` | Last page | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Add New` | Create a new record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Acceptable` | Cancel the acceptable-species edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Attachment` | Cancel the attachment edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Bgc` | Cancel the BGC edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Layer` | Cancel the layer edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Cancel Preferred` | Cancel the preferred-species edit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Convert To Multi` | Convert the standards unit to multi-layer | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Convert To Single` | Convert the standards unit to single-layer | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Copy` | Copy the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Copy Layers` | Copy layers from another standards unit |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Delete Acceptable` | Delete an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Delete Attachment` | Delete an attachment |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Delete Bgc` | Delete a BGC row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Delete Layer` | Delete a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Delete Preferred` | Delete a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Go` | Load the record / refresh the screen |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Remove All Clients` | Remove every client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Rmv Selected Clients` | Remove the ticked clients | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Save` | Save the regime (PREVIEW: pre-approval comment) |  |  | ✓ | ✓ | ✓ | ✓ | ✓ |  |  | API |
| `Save Acceptable` | Save an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Save Bgc` | Save a BGC row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Save Layer` | Save a layer |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `Save Preferred` | Save a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `searchBgc` | Lookup popup: BGC zone |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `searchClient` | Lookup popup: client |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | lookup |
| `Select Client` | Add a client | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Submit` | Submit for approval |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `TabLayer1` | Switch to layer tab 1 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer2` | Switch to layer tab 2 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer3` | Switch to layer tab 3 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayer4` | Switch to layer tab 4 | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `TabLayerSingle` | Switch to layer tab Single | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Update Acceptable` | Edit an acceptable species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update Attachment` | Edit an attachment |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update Bgc` | Edit a BGC row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Update Preferred` | Edit a preferred species |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `View` | View the item | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.APPROVE` | Database package call `APPROVE` (legacy PL/SQL grant) |  |  |  |  |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.COPY` | Database package call `COPY` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.GET` | Database package call `GET` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.GET_ATTACHMENT_BLOB` | Database package call `GET_ATTACHMENT_BLOB` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_505_STDS_PROPOSAL.REJECT` | Database package call `REJECT` (legacy PL/SQL grant) |  |  |  |  |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.REMOVE` | Database package call `REMOVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT` | Database package call `REMOVE_ATTACHMENT` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM` | Database package call `REMOVE_BGC_ITEM` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.SAVE` | Database package call `SAVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT` | Database package call `SAVE_ATTACHMENT` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM` | Database package call `SAVE_BGC_ITEM` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_505_STDS_PROPOSAL.SUBMIT` | Database package call `SUBMIT` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /standards-regimes/editor/new` | `can(RESULTS505STDSPROPOSALACTION)` | [Std505Controller:63](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L63) |
| `GET /standards-regimes/{regimeId}/editor` | `can(RESULTS505STDSPROPOSALACTION) AND can(RESULTS_505_STDS_PROPOSAL.GET)` | [Std505Controller:70](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L70) |
| `POST /standards-regimes/editor` | `can(RESULTS505STDSPROPOSALACTION/Save) AND can(RESULTS_505_STDS_PROPOSAL.SAVE)` | [Std505Controller:77](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L77) |
| `PUT /standards-regimes/{regimeId}/editor` | `can(RESULTS505STDSPROPOSALACTION/Save) AND can(RESULTS_505_STDS_PROPOSAL.SAVE)` | [Std505Controller:85](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L85) |
| `POST /standards-regimes/{regimeId}/editor/copy` | `can(RESULTS505STDSPROPOSALACTION/Copy) AND can(RESULTS_505_STDS_PROPOSAL.COPY)` | [Std505Controller:93](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L93) |
| `POST /standards-regimes/{regimeId}/editor/submit` | `can(RESULTS505STDSPROPOSALACTION/Submit) AND can(RESULTS_505_STDS_PROPOSAL.SUBMIT)` | [Std505Controller:101](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L101) |
| `POST /standards-regimes/{regimeId}/editor/delete` | `can(RESULTS505STDSPROPOSALACTION/Delete) AND can(RESULTS_505_STDS_PROPOSAL.REMOVE)` | [Std505Controller:110](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L110) |
| `POST /standards-regimes/{regimeId}/editor/bgc` | `can(RESULTS505STDSPROPOSALACTION/Save Bgc) AND can(RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM)` | [Std505Controller:119](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L119) |
| `PUT /standards-regimes/{regimeId}/editor/bgc/{siteSeriesId}` | `can(RESULTS505STDSPROPOSALACTION/Save Bgc) AND can(RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM)` | [Std505Controller:127](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L127) |
| `POST /standards-regimes/{regimeId}/editor/bgc/{siteSeriesId}/delete` | `can(RESULTS505STDSPROPOSALACTION/Delete Bgc) AND can(RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM)` | [Std505Controller:136](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L136) |
| `POST /standards-regimes/{regimeId}/editor/attachments` | `can(RESULTS505STDSPROPOSALACTION) AND can(RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT)` | [Std505Controller:145](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L145) |
| `POST /standards-regimes/{regimeId}/editor/attachments/{attachId}` | `can(RESULTS505STDSPROPOSALACTION) AND can(RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT)` | [Std505Controller:155](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L155) |
| `POST /standards-regimes/{regimeId}/editor/attachments/{attachId}/delete` | `can(RESULTS505STDSPROPOSALACTION/Delete Attachment) AND can(RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT)` | [Std505Controller:165](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L165) |
| `GET /standards-regimes/{regimeId}/editor/attachments/{attachId}/content` | `can(RESULTS505STDSPROPOSALACTION/View) AND can(RESULTS_505_STDS_PROPOSAL.GET)` | [Std505Controller:174](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L174) |
| `PUT /standards-regimes/{regimeId}/editor/layers/{code}` | `can(RESULTS505STDSPROPOSALACTION/Save Layer)` | [Std505Controller:188](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L188) |
| `POST /standards-regimes/{regimeId}/editor/layers/{code}/delete` | `can(RESULTS505STDSPROPOSALACTION/Delete Layer)` | [Std505Controller:196](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L196) |
| `POST /standards-regimes/{regimeId}/editor/layers/convert` | `can(RESULTS505STDSPROPOSALACTION/Convert To Multi) OR can(RESULTS505STDSPROPOSALACTION/Convert To Single)` | [Std505Controller:204](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L204) |
| `POST /standards-regimes/{regimeId}/editor/layers/{code}/copy` | `can(RESULTS505STDSPROPOSALACTION/Copy Layers)` | [Std505Controller:213](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L213) |
| `PUT /standards-regimes/{regimeId}/editor/layers/{code}/species/preferred` | `can(RESULTS505STDSPROPOSALACTION/Save Preferred)` | [Std505Controller:221](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L221) |
| `PUT /standards-regimes/{regimeId}/editor/layers/{code}/species/acceptable` | `can(RESULTS505STDSPROPOSALACTION/Save Acceptable)` | [Std505Controller:229](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L229) |
| `POST /standards-regimes/{regimeId}/editor/layers/{code}/species/preferred/{species}/delete` | `can(RESULTS505STDSPROPOSALACTION/Delete Preferred)` | [Std505Controller:237](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L237) |
| `POST /standards-regimes/{regimeId}/editor/layers/{code}/species/acceptable/{species}/delete` | `can(RESULTS505STDSPROPOSALACTION/Delete Acceptable)` | [Std505Controller:245](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Std505Controller.java#L245) |

### Projects


#### RESULTS520 Projects Search

Legacy: [screens.md P520](legacy/screens.md#p520-projects-search-results520). Modernized: `/projects/search`.

- Only PROJECT_VIEW, PROJECT_UPDATE and System Admin hold any project action; the main roles (VIEW..APPROVAL) cannot reach Projects.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  | ✓ | ✓ | ✓ | API, UI |
| `Add New` | Create a new record |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Clear` | Clear the form |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Details` | Open the selected row |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Search` | Run the search |  |  |  |  |  |  | ✓ | ✓ | ✓ | API, UI |
| `searchClient` | Lookup popup: client |  |  |  |  |  |  | ✓ | ✓ | ✓ | lookup |
| `Select` | Select the row (return it to the calling screen) |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Select ORG` | Choose an org unit |  |  |  |  |  |  | ✓ | ✓ | ✓ | — |
| `RESULTS_520_PROJECT_SEARCH.GET` | Database package call `GET` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ | ✓ | ✓ | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /projects/search/defaults` | `can(RESULTS520PROJECTSSEARCHACTION)` | [Proj520Controller:39](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj520Controller.java#L39) |
| `POST /projects/search` | `can(RESULTS520PROJECTSSEARCHACTION/Search) AND can(RESULTS_520_PROJECT_SEARCH.GET)` | [Proj520Controller:46](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj520Controller.java#L46) |

#### RESULTS525 Maintain Project

Legacy: [screens.md P525](legacy/screens.md#p525-maintain-project-results525). Modernized: `/projects/maintain`.

- Write permission: System Admin, or the user has a client, or is not district-level, or the project is in their district ([Proj525Rules:141](../backend/src/main/java/ca/bc/gov/nrs/results/api/projects/Proj525Rules.java#L141)).
- PROJECT_VIEW: buttons render but the screen is read-only for them; Add Activity is refused on cancelled or unsaved projects ([S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  | ✓ | ✓ | ✓ | API, UI |
| `Add Activity` | Add activities to the project (RESULTS105 select) |  |  |  |  |  |  | ✓ |  | ✓ | API, UI |
| `Add New` | Create a new record |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Back` | Back to the previous screen |  |  |  |  |  |  | ✓ | ✓ | ✓ | client-side |
| `Cancel` | Cancel the edit |  |  |  |  |  |  | ✓ |  | ✓ | client-side |
| `Comment` | Open the project comments (RESULTS131) |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Delete` | Delete the project |  |  |  |  |  |  | ✓ |  | ✓ | API, UI |
| `Details` | Open the selected row |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Go` | Load the record / refresh the screen |  |  |  |  |  |  | ✓ | ✓ | ✓ | API, UI |
| `Remove` | Remove an activity from the project |  |  |  |  |  |  | ✓ |  | ✓ | API, UI |
| `Save` | Save the project |  |  |  |  |  |  | ✓ |  | ✓ | API, UI |
| `Save Update` | Save the edited unit |  |  |  |  |  |  | ✓ |  | ✓ | API, UI |
| `Search` | Run the search |  |  |  |  |  |  | ✓ | ✓ | ✓ | — |
| `searchClient` | Lookup popup: client |  |  |  |  |  |  | ✓ | ✓ | ✓ | lookup |
| `searchProjectId` | Lookup popup: silviculture project |  |  |  |  |  |  | ✓ | ✓ | ✓ | UI |
| `Select ORG` | Choose an org unit |  |  |  |  |  |  | ✓ | ✓ | ✓ | — |
| `Update` | Edit the row |  |  |  |  |  |  | ✓ |  | ✓ | UI |
| `RESULTS_525_MAINTAIN_PROJECTS.GET` | Database package call `GET` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ | ✓ | ✓ | API |
| `RESULTS_525_MAINTAIN_PROJECTS.REMOVE` | Database package call `REMOVE` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ |  | ✓ | API |
| `RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM` | Database package call `REMOVE_ITEM` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ |  | ✓ | API |
| `RESULTS_525_MAINTAIN_PROJECTS.SAVE` | Database package call `SAVE` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ |  | ✓ | API |
| `RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM` | Database package call `SAVE_ITEM` (legacy PL/SQL grant) |  |  |  |  |  |  | ✓ |  | ✓ | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /projects/new` | `can(RESULTS525MAINTAINPROJECTACTION)` | [Proj525Controller:44](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L44) |
| `GET /projects/lookup` | `can(RESULTS525MAINTAINPROJECTACTION/Go) AND can(RESULTS_525_MAINTAIN_PROJECTS.GET)` | [Proj525Controller:51](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L51) |
| `GET /projects/{projectId:\d+}` | `can(RESULTS525MAINTAINPROJECTACTION) AND can(RESULTS_525_MAINTAIN_PROJECTS.GET)` | [Proj525Controller:58](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L58) |
| `POST /projects` | `can(RESULTS525MAINTAINPROJECTACTION/Save) AND can(RESULTS_525_MAINTAIN_PROJECTS.SAVE)` | [Proj525Controller:65](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L65) |
| `PUT /projects/{projectId:\d+}` | `can(RESULTS525MAINTAINPROJECTACTION/Save) AND can(RESULTS_525_MAINTAIN_PROJECTS.SAVE)` | [Proj525Controller:72](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L72) |
| `POST /projects/{projectId:\d+}/delete` | `can(RESULTS525MAINTAINPROJECTACTION/Delete) AND can(RESULTS_525_MAINTAIN_PROJECTS.REMOVE)` | [Proj525Controller:79](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L79) |
| `PUT /projects/{projectId:\d+}/units/{atuId}` | `can(RESULTS525MAINTAINPROJECTACTION/Save Update) AND can(RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM)` | [Proj525Controller:86](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L86) |
| `POST /projects/{projectId:\d+}/units/{atuId}/remove` | `can(RESULTS525MAINTAINPROJECTACTION/Remove) AND can(RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM)` | [Proj525Controller:94](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L94) |
| `POST /projects/{projectId:\d+}/units` | `can(RESULTS525MAINTAINPROJECTACTION/Add Activity) AND can(RESULTS105ACTIVITYSEARCHACTION/Select)` | [Proj525Controller:102](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Proj525Controller.java#L102) |

### Administration


#### RESULTS510 Activity Maintenance (Activity Codes)

Legacy: [screens.md AD510](legacy/screens.md#ad510-activity-maintenance-results510---admin--activity-codes). Modernized: `/admin/activity-codes`.

- System Admin only, as in legacy ([S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  |  | ✓ |  |  | UI |
| `<` | Previous page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `>` | Next page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `>\|` | Last page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `Cancel` | Cancel the edit |  |  |  |  |  |  | ✓ |  |  | UI |
| `first` | First page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `Go` | Load the record / refresh the screen |  |  |  |  |  |  | ✓ |  |  | API, UI |
| `last` | Last page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `next` | Next page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `prev` | Previous page |  |  |  |  |  |  | ✓ |  |  | client-side |
| `Save` | Save |  |  |  |  |  |  | ✓ |  |  | API, UI |
| `searchBgc` | Lookup popup: BGC zone |  |  |  |  |  |  |  |  |  | lookup |
| `searchClient` | Lookup popup: client |  |  |  |  |  |  |  |  |  | lookup |
| `Update` | Edit the row |  |  |  |  |  |  | ✓ |  |  | UI |
| `\|<` | First page |  |  |  |  |  |  | ✓ |  |  | client-side |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /admin/activity-codes` | `can(RESULTS510ACTIVITYMAINTACTION/Go)` | [Act510Controller:36](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Act510Controller.java#L36) |
| `POST /admin/activity-codes` | `can(RESULTS510ACTIVITYMAINTACTION/Save)` | [Act510Controller:44](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Act510Controller.java#L44) |

#### RESULTS515 District Options

Legacy: [screens.md AD515](legacy/screens.md#ad515-district-options-results515---admin--district-options). Modernized: `/admin/district-options`.

- A user edits only their own district; System Admin picks any district ([S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen |  |  |  |  |  | ✓ | ✓ |  |  | API, UI |
| `Go` | Load the record / refresh the screen |  |  |  |  |  | ✓ | ✓ |  |  | API, UI |
| `Save` | Save the district options |  |  |  |  |  | ✓ | ✓ |  |  | API, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /admin/district-options/context` | `can(RESULTS515DISTRICTOPTIONSACTION)` | [Dist515Controller:42](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Dist515Controller.java#L42) |
| `GET /admin/district-options` | `can(RESULTS515DISTRICTOPTIONSACTION/Go)` | [Dist515Controller:49](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Dist515Controller.java#L49) |
| `POST /admin/district-options` | `can(RESULTS515DISTRICTOPTIONSACTION/Save)` | [Dist515Controller:56](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/Dist515Controller.java#L56) |

#### RESULTS530 Treatment Regime List

Legacy: [screens.md AD530](legacy/screens.md#ad530-treatment-regime-list-results530---admin--treatment-regimes). Modernized: `/admin/treatment-regimes`.

- Maintain (Save/Update/Delete, 531 writes): ministry user and (System Admin, or district jurisdiction: a district-level user only in their district) ([Trt530Access:37](../backend/src/main/java/ca/bc/gov/nrs/results/api/admin/treatmentregime/Trt530Access.java#L37); [S14](migration-plan.md#L212)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Cancel` | Cancel the edit | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Delete` | Delete the record |  | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Go` | Load the record / refresh the screen |  | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `searchBgc` | Lookup popup: BGC zone | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Update` | Edit the row |  | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `RESULTS_530_TREATMENT_REGIME.GET` | Database package call `GET` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_530_TREATMENT_REGIME.REMOVE` | Database package call `REMOVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_530_TREATMENT_REGIME.SAVE` | Database package call `SAVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /treatment-regimes` | `can(RESULTS530TREATMENTREGIMEACTION) AND can(RESULTS_530_TREATMENT_REGIME.GET)` | [TreatmentRegimeController:59](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L59) |
| `POST /treatment-regimes` | `can(RESULTS530TREATMENTREGIMEACTION/Save) AND can(RESULTS_530_TREATMENT_REGIME.SAVE)` | [TreatmentRegimeController:67](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L67) |
| `POST /treatment-regimes/{regimeId}/delete` | `can(RESULTS530TREATMENTREGIMEACTION/Delete) AND can(RESULTS_530_TREATMENT_REGIME.REMOVE)` | [TreatmentRegimeController:75](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L75) |

#### RESULTS531 Treatment Regime Details

Legacy: [screens.md AD531](legacy/screens.md#ad531-treatment-regime-details-results531). Modernized: `/admin/treatment-regimes/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Cancel` | Cancel the edit | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Copy` | Copy the regime into an opening (RESULTS315 copy mode) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Date` | Change the regime dates |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Delete` | Delete the record |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Remove` | Remove the item |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Save` | Save |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API, UI |
| `Update` | Edit the row |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `RESULTS_531_TRMT_REG_ACT.COPY` | Database package call `COPY` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_531_TRMT_REG_ACT.GET` | Database package call `GET` (legacy PL/SQL grant) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM` | Database package call `REMOVE_ITEM` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |
| `RESULTS_531_TRMT_REG_ACT.SAVE` | Database package call `SAVE` (legacy PL/SQL grant) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | API |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /treatment-regimes/{regimeId}` | `can(RESULTS531TREATMENTREGIMEDETAILSACTION) AND can(RESULTS_531_TRMT_REG_ACT.GET)` | [TreatmentRegimeController:85](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L85) |
| `POST /treatment-regimes/{regimeId}/recalculate` | `can(RESULTS531TREATMENTREGIMEDETAILSACTION/Date) AND can(RESULTS_531_TRMT_REG_ACT.GET)` | [TreatmentRegimeController:94](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L94) |
| `POST /treatment-regimes/{regimeId}/details-delete` | `can(RESULTS531TREATMENTREGIMEDETAILSACTION/Delete) AND can(RESULTS_530_TREATMENT_REGIME.REMOVE)` | [TreatmentRegimeController:102](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L102) |
| `POST /treatment-regimes/{regimeId}/activities` | `can(RESULTS531TREATMENTREGIMEDETAILSACTION/Save) AND can(RESULTS_531_TRMT_REG_ACT.SAVE)` | [TreatmentRegimeController:113](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L113) |
| `POST /treatment-regimes/{regimeId}/activities/{activityId}/delete` | `can(RESULTS531TREATMENTREGIMEDETAILSACTION/Remove) AND can(RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM)` | [TreatmentRegimeController:122](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L122) |
| `POST /openings/{openingId}/treatment-regime-copy` | `can(RESULTS531TREATMENTREGIMEDETAILSACTION/Copy) AND can(RESULTS_531_TRMT_REG_ACT.COPY)` | [TreatmentRegimeController:131](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/TreatmentRegimeController.java#L131) |

### Event Tracking


#### RESULTS610 Event Tracking History

Legacy: [screens.md E610](legacy/screens.md#e610-event-tracking-history-results610). Modernized: `/event-tracking/...` (opening search entry `/event-tracking/openings` hosts the SIL56 `History` row action; [R87](migration-plan.md#L196)).

- Opening history runs the opening VIEW check; a detail event must belong to the opening or regime ([S18](migration-plan.md#L216)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |
| `Details314` | Open the history detail (RESULTS314) | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /event-tracking/openings/{openingId}/events` | `can(RESULTS610EVENTTRACKHISTACTION)` | [EventTrackingController:40](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/EventTrackingController.java#L40) |
| `GET /event-tracking/standards/{standardsId}/events` | `can(RESULTS610EVENTTRACKHISTACTION)` | [EventTrackingController:63](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/EventTrackingController.java#L63) |

#### RESULTS610 Event Tracking History (description view)

Legacy: [screens.md E610](legacy/screens.md#e610-event-tracking-history-results610). Modernized: `/event-tracking/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /event-tracking/openings/{openingId}/events/description` | `can(RESULTS610EVENTTRACKHISTDESCRACTION)` | [EventTrackingController:47](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/EventTrackingController.java#L47) |
| `GET /event-tracking/standards/{standardsId}/events/description` | `can(RESULTS610EVENTTRACKHISTDESCRACTION)` | [EventTrackingController:70](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/EventTrackingController.java#L70) |

#### RESULTS610 unused alias (RESULTS610EVENTTRACKINGHIST)

Legacy: [screens.md E610](legacy/screens.md#e610-event-tracking-history-results610). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### RESULTS610 unused alias (RESULTS610EVENTTRACKINGHISTACTION)

Legacy: [screens.md E610](legacy/screens.md#e610-event-tracking-history-results610). Modernized: none.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

#### RESULTS615 Event Tracking Details

Legacy: [screens.md E615](legacy/screens.md#e615-event-tracking-details-results615). Modernized: `/event-tracking/history/details/...`.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | API, rule, UI |
| `Back` | Back to the previous screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | client-side |
| `Details` | Open the selected row | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

API endpoints:

| Endpoint | Gate | Code |
|---|---|---|
| `GET /event-tracking/openings/{openingId}/events/{eventId}` | `can(RESULTS615EVENTTRACKDETACTION)` | [EventTrackingController:56](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/EventTrackingController.java#L56) |
| `GET /event-tracking/standards/{standardsId}/events/{eventId}` | `can(RESULTS615EVENTTRACKDETACTION)` | [EventTrackingController:77](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/EventTrackingController.java#L77) |

### Reports


#### RESULTS701 Reports

Legacy: [screens.md R](legacy/screens.md#r-reports-and-printables). Modernized: `/reports`.

- Legacy never mapped this action (reports were external JCRS). Modernized reports are gated by role instead: any main role **and** an IDIR sign-in (`MINISTRY_REPORTS`, [ResultsAuthorities:26](../backend/src/main/java/ca/bc/gov/nrs/results/api/security/ResultsAuthorities.java#L26); [reports.md](reports.md)). The report receives the caller's clients and ministry flag ([ReportCaller:21](../backend/src/main/java/ca/bc/gov/nrs/results/api/report/ReportCaller.java#L21)).

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `(entry)` | Enter the screen | ✓ | ✓ | ✓ | ✓ |  | ✓ | ✓ |  |  | — |

### Shared data lookups


#### Shared lookups (database function grants)

Legacy: [screens.md Appendix C](legacy/screens.md#appendix-c-webade-role-x-action-matrix). Modernized: n/a.

- Grants on legacy database functions and packages. Modernized code does not check these by name; the same rules are enforced in the Java services listed on each screen.

| Action | What it does | VO | RP | UP | DE | PR | AP | SA | PV | PU | Modernized |
|---|---|---|---|---|---|---|---|---|---|---|---|
| `RESULTS_FSP_AMD_NUM` | Database function grant (legacy PL/SQL) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | rule |
| `results_get_fsp_with_amd_list` | Database function grant (legacy PL/SQL) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_GET_LATEST_IMAGE_ID` | Database function grant (legacy PL/SQL) | ✓ |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_IS_CATEGORY_VIEWABLE` | Database function grant (legacy PL/SQL) |  |  | ✓ | ✓ |  | ✓ | ✓ |  |  | — |
| `RESULTS_IS_DEFAULT_STANDARDS` | Database function grant (legacy PL/SQL) |  |  |  | ✓ |  | ✓ | ✓ |  | ✓ | — |
| `RESULTS_STANDARDS_LINKED_FSP` | Database function grant (legacy PL/SQL) |  |  |  | ✓ |  | ✓ | ✓ | ✓ | ✓ | — |

## 10. API endpoints without an action gate

These endpoints use a role-rank gate, or no gate beyond signing in (code lists, the user's own profile).

| Endpoint | Gate | Code |
|---|---|---|
| `GET /clients/{clientNumber}/name` | `signed in` | [ClientController:26](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ClientController.java#L26) |
| `GET /client-search/suggest` | `anyRole(VIEW_ONLY,PROJECT_VIEW,PROJECT_UPDATE)` | [ClientSearchController:44](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ClientSearchController.java#L44) |
| `GET /code-lists` | `signed in` | [CodeListController:32](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/CodeListController.java#L32) |
| `GET /code-lists/{lookupCode:.+}` | `signed in` | [CodeListController:38](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/CodeListController.java#L38) |
| `GET /me` | `signed in` | [MeController:32](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/MeController.java#L32) |
| `GET /reports` | `role(VIEW_ONLY) AND IDIR` | [ReportController:61](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ReportController.java#L61) |
| `GET /reports/{reportId}/prompts/{promptName}/options` | `role(VIEW_ONLY) AND IDIR` | [ReportController:68](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ReportController.java#L68) |
| `POST /reports/{reportId}` | `role(VIEW_ONLY) AND IDIR` | [ReportController:75](../backend/src/main/java/ca/bc/gov/nrs/results/api/controller/v1/ReportController.java#L75) |

## 11. Follow-ups

- **Drift test.** Add a unit test that reads this file's action tables and fails CI when they differ from
  [webade-action-grants.csv](../backend/src/main/resources/security/webade-action-grants.csv). Planned with the
  `_CLIENT`/`_HQ` mapping change ([results-roles.md](results-roles.md#5-open-points)). Extend it to the task tables
  in [rbac-guide.md](rbac-guide.md) (between the `tasks:start` and `tasks:end` markers); each task needs a list of
  the actions it stands for.
- **Map the 6 FAM variants** to their base roles, then update the "Today" column in
  [section 2.2](#22-modernized-roles-fam).
- **Gap G1**: decide how unscoped users pass the write fence ([section 8](#8-quirks-and-gaps)).
- **Compare with production `ACTION_LNK`** before cutover ([S7](migration-plan.md#L218)). Any change there changes this file.

## 12. Sources

- Grants: [webade-action-grants.csv](../backend/src/main/resources/security/webade-action-grants.csv)
  (3692 grants, 756 actions), from legacy
  [Appendix C](legacy/screens.md#appendix-c-webade-role-x-action-matrix).
- Endpoint gates: `@PreAuthorize` on the 219 controller endpoints under
  `backend/src/main/java/ca/bc/gov/nrs/results/api/controller/`.
- Frontend gates: [routePaths.ts](../frontend/src/routes/routePaths.ts#L57),
  [access.ts](../frontend/src/routes/access.ts#L58),
  [openingTabs.ts](../frontend/src/routes/openingTabs.ts#L21), and `can(...)` in the screens.
- Legacy behaviour: [legacy/screens.md](legacy/screens.md) sections
  [1.2](legacy/screens.md#12-screen-hierarchy) and [1.3](legacy/screens.md#13-entry-points-per-role), and each
  screen's section.
- Security decisions: [business-decisions.md](business-decisions.md#security), [migration-plan.md](migration-plan.md)
  S1–S19.
