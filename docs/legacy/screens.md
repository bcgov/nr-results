# RESULTS legacy web application - screen inventory

Source analysed: `nr-results` (Struts 1.x / JSP / WebADE J2EE app, `source/ear/src/main`), Oracle packages in `nr-results/database/ddl`, WebADE role data in `nr-results/database/dml/webade`, and the tech specs / WebHelp under `nr-results/documentation` (latest Tech Specs v4.35). Code is treated as the source of truth; disagreements with the specs are called out inline.

How to read this document:
- Screen IDs follow the legacy numbering (RESULTS301 -> "O301", SIL21 -> "SIL21", etc.). Each screen lists its JSP(s), Struts path, Action, ActionForm, fields, buttons, JS and server validation (message key and text), role gating and DB calls.
- **Roles abbreviations** (used in the screen sections and in Appendix C): VIEW = `RESULTS_VIEW_ONLY`, RPT = `RESULTS_REPORTING`, UPD = `RESULTS_UPDATE`, DECL = `RESULTS_DECLARATION`, PREV = `RESULTS_PREVIEW`, APPR = `RESULTS_APPROVAL`, ADMIN = `RESULTS_SYSTEM_ADMIN`, PVIEW = `RESULTS_PROJECT_VIEW`, PUPD = `RESULTS_PROJECT_UPDATE`. "VIEW..ADMIN" = VIEW, RPT, UPD, DECL, APPR, ADMIN.
- Common behaviour (frames, request lifecycle, authorization, tombstone header, opening tabs, sub-search round trip, dirty-form checks, double-submit protection, "opening security") is described once in section C0-C3 and referenced from the screens.
- Section order: Navigation map and roles; Application shell and opening core; Search and lookup screens; Inbox, approval workflow and data submission; Stocking standards and standards administration; Activities, disturbances, forest cover and milestones; Projects, administration and reports; Appendices (validator catalogue, code lists, full WebADE role x action matrix).

## 1. Navigation map

### 1.1 Top-level menu (`javascript/menuLinks.js`, rendered in frame `MenuFrame`, targets frame `Content`)
Every menu link adds `?isMenuPick=true` (resets the screen's session form / search state).

| Menu | Item | Target (screen) |
|---|---|---|
| **Search** | Opening Tenure Search | `results56OpenTenSrchAction.do` (SIL56 Opening/Tenure Search) |
| | Activity Search | `results105ActivitySearchAction.do` (RESULTS105) |
| | Standards Unit Search | `results110StdUnitSrchAction.do` (RESULTS110) |
| | Code Table Search > Client Search | `sil21ClientSearch.do` (SIL21) |
| | Code Table Search > BGC Zone/Sub Zone Search | `sil52BgcSearchAction.do` (SIL52) |
| | Code Table Search > Activity Code Search | `sil67ActivityCodeSearchAction.do` (SIL67) |
| | Code Table Search > Silvicultural System Search | `sil35SilvSysSrchAction.do` (SIL35) |
| | Code Table Search > Objective Search | `results120ObjectiveSearchAction.do` (RESULTS120) |
| | Code Table Search > Standards Search | `results501StdsSrchAction.do` (RESULTS501) |
| | Code Table Search > Damage Agent Search | `results125DamageAgentSrchAction.do` (RESULTS125) |
| | Links > FTA | `ftaLnkAction.do` (redirect to Forest Tenures Administration, `fta-url`) in new window |
| | Links > FTA Associated Clients | `ftaLnkAction.do?submitAction=920` (FTA screen 920 `fta920AssoClientsAction.do`) in new window |
| | Links > SPAR | `spar-url` (Seed Planning and Registry) new window |
| | Links > MapView | `mapview-url` new window |
| | Links > FSP TS | `fspts-url` (FSP Tracking System) new window |
| **Inbox** | InBox Search | `results201InboxSrchAction.do` (RESULTS201) |
| **Openings** | Opening Inquiry | `results301OpeningInquiryAction.do` (RESULTS301, tab 1) |
| | Multi-Tenure | `results305MultiTenureAction.do` (tab 2) |
| | Stocking Standards | `results310StockingStdsAction.do` (tab 3) |
| | Activities | `results315ActivitiesAction.do` (tab 4) |
| | Projects | `results521OpeningProjectsAction.do` (tab 5) |
| | Forest Cover | `results320ForestCovSummAction.do` (tab 6) |
| | Milestones | `results325MilestonesAction.do` (tab 7) |
| | Land Status | `results330LandStatusAction.do` (tab 8) |
| | Attachments | `results401AttachmentsAction.do` (tab 9) |
| **Projects** | Projects Search | `results520ProjectsSearchAction.do` (RESULTS520) |
| | Maintain Project | `results525MaintainProjectAction.do` (RESULTS525) |
| **Data Submission** | XML Submission | `xml-url` (= `esf-url`, Electronic Submission Framework) new window |
| | Annual Silviculture Accomplishments | `results341AnnualSilvAccompAction.do` (RESULTS341) |
| | Opening Amalgamation | `results345OpenAmalgAction.do` (RESULTS345) |
| | FRPA 108 Application | `results108FRPAAppAction.do` (RESULTS108) |
| **Admin** | Standards Admin | `results501StdsSrchAction.do` (RESULTS501) |
| | Activity Codes | `results510ActivityMaintAction.do` (RESULTS510) |
| | Treatment Regimes | `results530TreatmentRegimeAction.do` (RESULTS530) |
| | District Options | `results515DistrictOptionsAction.do` (RESULTS515) |
| | (User Organizations - `sil99UserOrgDefaultAction.do`, commented out) | |
| **Event Tracking** | Opening Tenure Search | `results56OpenTenSrchAction.do` (select -> RESULTS610 history) |
| | Standards Search | `results501StdsSrchAction.do` (select -> RESULTS610 history type S) |
| **Reports** | JCRS Reports | `jcrs-report-url&folderUri=/JCRS/RESULTS/Reports` new window |

All menu items are always shown; access is enforced when the screen is requested (unauthorised users get the security error / "User xxxxx is not authorized to view xxxxx").

### 1.2 Screen hierarchy

```
indexAction (frameset: banner / menu / content)
 └─ RESULTS000 Welcome (home, session-expired notice)

Search
 ├─ SIL56 Opening/Tenure Search ──row──> RESULTS301 Opening Inquiry (or caller, when used as sub-search)
 │                                  └──(Event Tracking menu)──> RESULTS610 Event Tracking History ─> RESULTS615 Details / RESULTS314
 ├─ RESULTS105 Activity Search ──row──> RESULTS317 Maintain Activity / RESULTS316 Disturbance (opening tabs)
 ├─ RESULTS110 Standards Unit Search ──row──> RESULTS310/311 Stocking Standards
 └─ Code tables: SIL21 Client, SIL52 BGC, SIL67 Activity Code, SIL35 Silviculture System,
                 RESULTS120 Objective, RESULTS125 Damage Agent, RESULTS501 Standards  (also used as lookup popups)

Opening (tombstone header + 9 tabs; selected opening kept in session ResultsBucket)
 ├─ 1 RESULTS301 Opening Inquiry
 │    ├─ Add ──> RESULTS302 Add New Opening (popup confirm302SaveApprovedRecord)
 │    ├─ Opening Comments ──> RESULTS130 Comment Summary ─> RESULTS131 Comment List ─> RESULTS132 Comment Editor
 │    ├─ Summary Report ──> JCRS Opening Details report (new window)
 │    └─ map list ──> RESULTS342 Site Plan / Forest Cover Overlay
 ├─ 2 RESULTS305 Multi-Tenure (lookup: SIL003 Cut Block search)
 ├─ 3 RESULTS310 Stocking Standards
 │    ├─ RESULTS311 Approved Variation / SU detail (layers, preferred & acceptable species)
 │    ├─ RESULTS312 Stocking Standard Amendment Request (confirm310*.htm popups)
 │    ├─ RESULTS313 Standards History ─> RESULTS314 History Detail
 │    └─ RESULTS506 Additional Standards
 ├─ 4 RESULTS315 Activities
 │    ├─ RESULTS316 Disturbance Results (DN base)
 │    ├─ RESULTS317 Maintain Activity Detail (base variants BASE/DS/JS/PL/PR/SP/SU)
 │    ├─ Copy Regime ─> RESULTS530 Treatment Regime List ─> RESULTS531 Details (copy mode)
 │    └─ map ─> RESULTS337 Activity Map
 ├─ 5 RESULTS521 Opening Projects ─> RESULTS525 Maintain Project
 ├─ 6 RESULTS320 Forest Cover Summary
 │    ├─ Details ─> RESULTS321 Forest Cover Detail ─ Edit ─> RESULTS328 Forest Cover Edit
 │    ├─ New Forest Cover ─> RESULTS328 Forest Cover Edit
 │    ├─ Forest Cover History ─> RESULTS329 ─> RESULTS321 (read-only) / RESULTS336 map
 │    └─ Forest Cover Map ─> RESULTS336
 ├─ 7 RESULTS325 Milestones (popups: RESULTS326 Authorization Confirmation, Undeclare Reason, Milestone Comment Editor)
 ├─ 8 RESULTS330 Land Status ─ Forest Cover Details ─> RESULTS321
 └─ 9 RESULTS401 Attachments (upload / view / delete)
 Tombstone buttons on every tab: Go, Clear, SP Map (RESULTS335), Map View (MapView), History (RESULTS610), FTA (new window)

Inbox
 └─ RESULTS201 InBox Search
      ├─ opening / amendment rows ─> RESULTS301 / RESULTS312 ; popups getRejectReason, confirmAccept, confirmAmendmentApprove, confirmPreApprove, RESULTS202 Preview Comment
      ├─ standards rows ─> RESULTS205 Standards Proposal (approval view) ─> RESULTS206 Standards popup
      ├─ amalgamation rows ─> RESULTS210 Opening Amalgamation Approval
      └─ s.108 rows ─> RESULTS108 FRPA Application

Data Submission: RESULTS341 Annual Silviculture Accomplishments, RESULTS345 Opening Amalgamation, RESULTS108 FRPA s.108 Application, XML Submission (external ESF)
Projects: RESULTS520 Projects Search ─> RESULTS525 Maintain Project ─> RESULTS317 / RESULTS105 (Add Activity) / RESULTS131 (comments)
Admin: RESULTS501 Standards Search ─> RESULTS505 Standards Proposal (+ RESULTS506, attachments) ; RESULTS510 Activity Codes ; RESULTS530/531 Treatment Regimes ; RESULTS515 District Options
Event Tracking: RESULTS610 Event Tracking History ─> RESULTS615 Event Tracking Details / RESULTS314
Generic: errors.jsp, securityError.htm, unavailable.htm, /backAction (Back), /pagerAction (paging), multiClientSelection.jsp (BCeID client context switch)
```

### 1.3 Entry points per role

| Role | Typical user | Menus/screens usable (WebADE) | Can change |
|---|---|---|---|
| `RESULTS_VIEW_ONLY` | any ministry/licensee viewer | Search, Inbox (view), Openings tabs, Data Submission screens (view), Admin standards search (view), Event Tracking, Reports | nothing (view only; may open amendment request screens read-only) |
| `RESULTS_REPORTING` | reporting staff | same as VIEW (+ a few searchClient/treatment-regime Go actions) | nothing |
| `RESULTS_UPDATE` | licensee / district data entry | all of the above | openings (301 Save/Add, 302), multi-tenure, stocking standards (311/312 save, submit amendments), activities (315/316/317), forest cover (320 New, 321 edit), comments, attachments, annual silviculture (341), amalgamation submission (345), s.108 application (108: save/submit), inbox Accept/Submit/Delete, standards proposals (505 save/submit/copy), treatment regimes (530/531), Data Submission |
| `RESULTS_DECLARATION` | forest professional for a licensee | UPDATE + | milestone declaration/undeclaration (325, 326 authorization), s.108 attachments |
| `RESULTS_PREVIEW` | district pre-approver (must also hold another role to reach the screens) | only: Pre-Approve / Not Approve on 108, 201, 205, 210; RESULTS202 preview comment; 505 Save | pre-approval |
| `RESULTS_APPROVAL` | district manager / approver | DECLARATION + | Approve / Not Approve / Approve Selected / Reject reason in inbox, 205, 210, 108; 301 Delete / Retire; opening status and category changes; RESULTS515 District Options; standards approve/reject (`RESULTS_505_STDS_PROPOSAL.APPROVE|REJECT`) |
| `RESULTS_SYSTEM_ADMIN` | HQ administrators | everything incl. Projects (520/521/525), Activity Codes (510), batch (`RESULTSBATCHACTION`, privileged), forest cover delete, SP Exempt field, project id on activities | everything |
| `RESULTS_PROJECT_VIEW` | silviculture project viewer | Projects Search (520), Opening Projects (521), Maintain Project (525) view-only (Add New is disabled for project-view users) | nothing |
| `RESULTS_PROJECT_UPDATE` | silviculture project manager | 520, 521, 525 full maintenance; Project Id lookup on 317 | projects, project units, unit bid prices |

Notes:
- The main roles form a hierarchy in code (`ResultsUser.rolesHierarchy`: SYSTEM_ADMIN > APPROVAL > PREVIEW > DECLARATION > UPDATE > REPORTING > VIEW_ONLY; `hasAuthority(role)` is true for that role or any higher). The WebADE grants in `RESULTS_action_lnk.sql` are explicit per role (they mostly but not exactly follow the hierarchy - see Appendix C).
- **Projects screens are not granted to VIEW/RPT/UPD/DECL/APPR** - only to PVIEW, PUPD and ADMIN.
- Data scope (which openings) is enforced separately from roles: ministry vs BCeID client restrictions (C0 "Opening security", `RESULTS_TOMBSTONE.GET`), district jurisdiction for district-level users, Approval actions limited to the user's own org unit.
- `ResultsUser` flags: `isMinistryUser` = user has an org unit or has neither org unit nor client; users other than VIEW_ONLY must have an org unit or client (`ca.bc.gov.mof.sil.webade.user.noClientOrg`); a user with no RESULTS role gets `ca.bc.gov.mof.sil.webade.user.noRoles`. Org level codes used: `H` (HQ), `R` (region), `D` (district), `T` (BCTS timber sales office).

## 2. WebADE roles, actions and permissions

### 2.1 Mechanism
- WebADE tables `ACTION` (756 RESULTS action names, `PRIVILEGED_IND` = 'N' except `RESULTSBATCHACTION`) and `ACTION_LNK` (3,692 role-action grants) - `database/dml/webade/RESULTS_action.sql`, `RESULTS_action_lnk.sql`.
- Action name forms:
  1. `<STRUTSPATH>` (upper case, no slash) - entering the screen with no button (tab/menu/link), e.g. `RESULTS325MILESTONESACTION`.
  2. `<STRUTSPATH>/<button value>` - pressing a button / JS action whose `userAction` (`submitAction`) value is that label, e.g. `RESULTS301OPENINGINQUIRYACTION/Retire`, `RESULTS305MULTITENUREACTION/>|`.
  3. `<PACKAGE>.<PROCEDURE>` or function name (e.g. `RESULTS_505_STDS_PROPOSAL.SUBMIT`, `RESULTS_317_MNT_ACT_RSLTS.SAVE`, `RESULTS_IS_DEFAULT_STANDARDS`) - checked by the DB-access layer (`BasicStore`/`FunctionStore` with the action name) for newer screens.
  4. `POPULATE_FORM` - required to initialise a session and load code lists (VIEW, RPT, UPD, DECL, APPR, ADMIN).
- Enforcement points: (a) `SilRequestProcessor.authorizeUserAction` on every request (forms 1 and 2); (b) button enable/disable logic calling `user.canPerformAction(...)` (`ResultsForm.getSaveEnabled`, `BaseButtonManager`, `ResultsAbstractButtonManager.getIsAuthorized`), combined with data-state and data-ownership rules; (c) PL/SQL checks.
- Role counts in `ACTION_LNK`: SYSTEM_ADMIN 740, APPROVAL 677, DECLARATION 659, UPDATE 641, VIEW_ONLY 444, REPORTING 441, PROJECT_UPDATE 46, PROJECT_VIEW 33, PREVIEW 11.

### 2.2 What each role adds (derived from ACTION_LNK)

| Role | Grants beyond the next-lower role | Notes |
|---|---|---|
| `RESULTS_VIEW_ONLY` | All screen-entry and navigation actions (Go, Clear, Back, History, paging, sub-searches, Details) for search, opening, inbox, data-submission, standards, event-tracking screens; read DB actions (`RESULTS_108_FRPA_APP.GET_SILV_APP`, `RESULTS_GET_LATEST_IMAGE_ID`); oddly also `RESULTS310STOCKINGSTDSACTION/Amendment Request`, `RESULTS312SSAMENDRQSTACTION`, `RESULTS210AMGAPPACTION`, `RESULTS321OPENFORESTCOVEDITACTION/Add NMA`, `RESULTS531TREATMENTREGIMEDETAILSACTION/Cancel` | view only |
| `RESULTS_REPORTING` | = VIEW_ONLY minus the 7 odd grants above, plus `RESULTS315/317 .../searchClient`, `RESULTS530TREATMENTREGIMEACTION/Go|Update|Delete` | |
| `RESULTS_UPDATE` | ~230 update actions: 108 Add New/Save/Submit/Delete & activities; 131/132 comment edits; 201 Accept/Submit/Delete; 205 Add New/Copy; 210 entry; 301 Add/Save; 302; 305 Save/Delete/Update/Cancel; 310 amendment types (Amendment Request, Approved Variation, Correction, Major/Minor/Site Plan Amendment, Submit Amendment); 311 saves; full 312; 315 Add Activity/Disturbance/Copy Regime/Delete; 316 Save/Delete; 317 Save/Delete/items; 321 edit actions (Add/Delete Polygon, Layer, Species, Damage, NMA, New, Save, gomulti/gosingle/golayer); 341 Save/Update/Delete; 345 full; 401 Save/Delete; 501 Add New; 505 full maintenance (Save, Submit, Copy, BGC, layers, species, attachments); 530 Save; 531 full; DB actions `RESULTS_317_MNT_ACT_RSLTS.SAVE|REMOVE`, `RESULTS_320_FOREST_COV_SUMM.REMOVE_*`, `RESULTS_505_STDS_PROPOSAL.COPY|REMOVE|SAVE|SUBMIT|*_ATTACHMENT|*_BGC_ITEM`, `RESULTS_530_TREATMENT_REGIME.SAVE|REMOVE`, `RESULTS_531_TRMT_REG_ACT.COPY|SAVE|REMOVE_ITEM`, `RESULTS_FSP_AMD_NUM`, `RESULTS_IS_CATEGORY_VIEWABLE`, `SIL99USERORGDEFAULTACTION` | data entry |
| `RESULTS_DECLARATION` | `RESULTS325MILESTONESACTION/Save|Update|Undeclare|Cancel|Authorized`, `RESULTS326AUTHORIZATIONCONFIRMACTION(/Init|/Authorized)`, `RESULTS210AMGAPPACTION/Details|spMap`, `RESULTS_108_FRPA_APP.*_ATTACHMENT*`, `RESULTS_IS_DEFAULT_STANDARDS`, `RESULTS_STANDARDS_LINKED_FSP`, `SIL99USERORGDEFAULTACTION/Go` | milestone declarations |
| `RESULTS_PREVIEW` | only 11: `RESULTS108FRPAAPPACTION/Pre-Approve|Not Approve`, `RESULTS201INBOXSRCHACTION/Pre-Approve|Not Approve`, `RESULTS205STDSPROPOSALACTION/Pre-Approve|Not Approve`, `RESULTS210AMGAPPACTION/Pre-Approve|Not Approve`, `RESULTS202PREVIEWCOMMENTACTION`, `RESULTS505STDSPROPOSALACTION/Save`, `RESULTS_317_MNT_ACT_RSLTS.GET` | cannot even open the inbox alone |
| `RESULTS_APPROVAL` | DECLARATION + `RESULTS108FRPAAPPACTION/Approve|Not Approve`, `RESULTS201INBOXSRCHACTION/Approve|Approve Selected|Cancel|Not Approve|RejectReason`, `RESULTS205STDSPROPOSALACTION/Approve|Not Approve|Save`, `RESULTS210AMGAPPACTION/Approve|Not Approve`, `RESULTS301OPENINGINQUIRYACTION/Delete|Retire`, `RESULTS515DISTRICTOPTIONSACTION(/Go|/Save)`, `RESULTS_505_STDS_PROPOSAL.APPROVE|REJECT` | approvals |
| `RESULTS_SYSTEM_ADMIN` | APPROVAL + `RESULTS510ACTIVITYMAINTACTION/*`, all project screens (520/521/525 + `RESULTS_520/521/525_*` DB actions), `RESULTS205STDSPROPOSALACTION/Edit`, `RESULTS317MNTACTRSLTSACTION/searchProjectId`, `FORESTCOVERTESTACTION/*` (no code), `RESULTSBATCHACTION` (privileged) | plus code-level: SP Exempt, forest cover delete, delete any opening (no org restriction), skip opening-security checks |
| `RESULTS_PROJECT_VIEW` | 520/521/525 view actions + 525 Add New (disabled in code), `RESULTS_520/521/525 ... GET`, `RESULTS_108_FRPA_APP.GET_SILV_APP|*_ATTACHMENT*`, `RESULTS_317_MNT_ACT_RSLTS.GET`, `RESULTS_STANDARDS_LINKED_FSP` | |
| `RESULTS_PROJECT_UPDATE` | PROJECT_VIEW + 525 Save/Delete/Add Activity/Update/Remove/Save Update/Cancel, `RESULTS_525_MAINTAIN_PROJECTS.SAVE|SAVE_ITEM|REMOVE|REMOVE_ITEM`, `RESULTS317MNTACTRSLTSACTION/searchProjectId`, `RESULTS_IS_DEFAULT_STANDARDS` | code: Project Id editable on 317 |

`RESULTS_BUTTON_SECURITY.MAINLINE` (DB) also returns save/submit/delete flags per screen (301: save, delete unless status DFT; 305/316/317/401: save+delete; 310/315/320/321/325/205: save); in the current code most screens compute enablement in Java instead.

The full role x action matrix (every one of the 756 actions) is Appendix C.

## Application shell, common behaviour and opening core screens

### C0 Common framework behaviour (applies to every screen)

These behaviours are implemented once in the framework and must be reproduced globally in the React app.

#### Frames, layout and entry
- `/indexAction` (`IndexAction`, `IndexForm`, session scope) is the welcome file (`web.xml` `welcome-file` = `indexAction.do`). It renders `index.jsp`, a **frameset** `rows="48,24,*"`: `Header` = `banner.jsp` (WebADE `webadeutil:Header` banner, includes `banner.js`), `MenuFrame` = `menu.jsp` (DHTML drop-down menu, `menu9_com.js` + `menuLinks.js`), `Content` = the screen.
- Content frame target (`IndexForm.navScreen`): request parameter `screen` if given; `errors.jsp` if the session error handler has errors; otherwise `results000WelcomeAction.do`. If `tabscreen` = `ResultsConstants.RESULTS_FRAME_KEY`, the content frame becomes `resultsOpeningsIndexAction.do` (frameset `rows="60,*"`: `topFrame` = `resultsOpeningsTopAction.do` showing only the opening tab bar, `mainFrame` = the screen held in session key `RESULTS_FRAME_KEY`, default `results100TenureAction.do`) and the ResultsBucket is cleared. (The `resultsOpeningsIndex`/`resultsOpeningsTop` actions are not mapped in struts-config, only registered as WebADE actions; this deep-link variant is effectively legacy.)
- **Deep-link parameters** (used by FTA and other systems linking into RESULTS): every request parameter of `indexAction.do` is copied into the `ResultsBucket` (the session-scoped "current opening" holder) by name pattern: `*forest*file*` -> licence no (upper-cased), `p_opening_id` -> opening id, `*cutting*permit*` -> CP, `*cut*block*` -> cut block, `*admin_org*` -> org unit, `*licensee*` -> licensee opening id, `*timber*mark*` -> timber mark. The first opening screen shown then auto-runs `Go` (see auto-fill below).
- If the application is flagged disabled (`getApplication().isDisabled()`), `IndexAction` forwards to `unavailable` (`/unavailable.htm`, static "application unavailable" page).
- `banner.jsp` / `footer.jsp`: WebADE GUI-tag header (application home icon, help icon wired to `parent.helpfile`) and footer (`feedback-email` context param).
- Every screen JSP includes `header.jsp`, which sets no-cache headers, includes JS `banner.js`, `submit.js`, `confirmDelete.js`, `textFieldPopup.js`, `tcalcdate.js`, `errors.js`, `dropdowns.js`, the stylesheet `css/MofStylesheet.css`, declares page constants (`maxRecords = 50`, pager labels `[Next]`, `[Prev]`, `Result Pages:`) and includes `checkCriticalError.jsp`.
- Each screen sets its context help: `<webadeutil:Help file=help-path + "RESULTS/Online_Tech_Specs/Tech_Specs/<area>/<page>.htm">` and `parent.helpfile=helpfile` so the banner Help icon opens the screen's tech-spec page.

#### Request lifecycle (`ResultsRequestProcessor` extends `SilRequestProcessor`)
1. Session setup: on first request the WebADE user is loaded (`user.canPerformAction("POPULATE_FORM")` is required to initialise; missing user -> `sil.web.error.webade-user-missing`). A `ResultsUser` is built (see role section). User construction errors are shown on the error page: `ca.bc.gov.mof.sil.webade.user.noRoles` "An Error has occurred. Please contact system support, there are no RESULTS roles associated with user: {0}", `ca.bc.gov.mof.sil.webade.user.noClientOrg` "An Error has occurred. Please contact system support, there is no client or org unit associated with this user: {0}", `ca.bc.gov.mof.results.multiple.nonminstry.roles`.
2. BCeID users with several client/locations: WebADE context switch is enabled (`webade.user.context.switch.enabled=true`, page `/multiClientSelection.jsp`), i.e. user picks the client he acts for at login. (`enable-default-client-location=false`, so `/sil98DefaultClientLocationAction` is not forced.)
3. Form population; for `WebADEForm` subclasses the `Application` and `ResultsUser` are injected into the form.
4. **Authorization** (`authorizeUserAction`): WebADE action name = struts path without leading `/`, upper-cased, plus `/` + value of request parameter `userAction` when present (`sysconfig actionAccessControl = "button"`). E.g. pressing "Save" on 301 checks `RESULTS301OPENINGINQUIRYACTION/Save`; a plain tab link (`userAction=` empty) checks `RESULTS301OPENINGINQUIRYACTION`. Failure adds `sil.web.error.usr.not-authorized` (args user, action) and `checkCriticalError.jsp` forwards to `securityError.htm` (static page) - or, if the navigation stack can be used, back to the previous screen with the error shown as a red message. The tech spec says: "Screens not accessible to the user will still appear in the drop downs but when selected will only display a blank screen under the menu with the following message: 'User xxxxx is not authorized to view xxxxx'".
5. Form `validate()`: forms extend `ValidatingForm`/`ResultsForm`; validators are registered per `userAction` value with `addValidator("<userAction>", validator)` and run only for that button. First failing message(s) are returned as ActionErrors and the input JSP is redisplayed.
6. The Action `execute()` dispatches on `form.getUserAction()` (case-insensitive string compare of the button label). Hidden field `submitAction` mirrors the pressed button because buttons are disabled on click (see JS below).
7. DB access: actions call `BasicStore("ca.bc.gov.mof", userid, <webade action name>)`.`get(bean)` / `.put(bean)` + `commit()`/`rollback()`; the bean's `PackageMapping` (from `WEB-INF/packagemap.xml`) names the Oracle package/procedure; almost every screen uses `RESULTS_<nnn>_<name>.MAINLINE` with `P_ACTION` ('GET', 'SAVE', 'REMOVE', 'CHANGE_STATUS', ...). Errors come back in `P_ERROR_MESSAGE` as `key[:arg1,arg2,...][,~W]` separated by `;` (`PackageErrorMessageParser`); a `~` prefixed argument sets the message type (warning vs error). `parseToErrors` converts them to Struts messages, resolved from `ApplicationResources.properties`.
8. Message display: `checkError.jsp` renders `<resultsTags:errordisplay>` (red errors) and `<resultsTags:warningsdisplay>` (warnings/confirmations, e.g. `results.web.warning.save.success` "Save successful.", `results.web.warning.delete.success` "Delete successful.", `results.web.error.usr.noRecord` "No records found."). Authorization messages found among warnings are promoted to errors.
9. Critical errors (`ErrorEvaluator.hasCriticalErrors`) -> `errors.jsp` ("An error has occurred", list of messages each with "(more info)" toggle that shows `<key>.moreinfo` text when present, and for runtime exceptions the message/type/stack trace, plus "Please click here to go to the welcome screen" / "to close this window" when in a popup). Session-expired errors -> `/results000WelcomeAction.do?sessionExpired=true`.
10. Unhandled `java.lang.Exception` -> `errors.jsp` (web.xml error-page). Generic exception message: `sil.web.exception.trace` "System Exception\n{0} {1}."

Global forwards (struts-config): `searchEventTrackHist` -> `/results610EventTrackHistAction.do`; `/results301OpeningInquiryAction`; `errorPage` -> `/errors.jsp`; `unavailable` -> `/unavailable.htm`; `sessionExpiredPage` -> `/results000WelcomeAction.do?sessionExpired=true`; `homePage` -> `/results000WelcomeAction.do`; `backAction` -> `/backAction.do`; `backActionReload` -> `/backAction.do?reload=true`; `securityError` -> `securityError.htm`; `defaultClientLocation` -> `/sil98DefaultClientLocationAction.do?userAction=&p_forward=Y`.

Container settings: session timeout **60 minutes**; Struts controller `nocache=true`, multipart handler `ca.bc.gov.mof.results.upload.CommonsMultipartRequestHandler`, **maxFileSize 250M**; navigation (Back) stack limit **6** (`navigation-stack-limit`); temp upload files deleted after **4 h** (`tempFileLife`); invalid attachment file-name characters `& " ' < > \ #` (`invalidAttachmentCharacters`).

#### Common client-side JavaScript (`webapp/javascript`)
- `submit.js`
  - `setSubmit(action)` / `setSubmitFormNum(action, formNum)`: put `action` into hidden `submitAction` (and/or `userAction`) and submit form 0 / form N.
  - `setSubmitTarget(action, targetFrame)`: same but submits into a target frame/window (e.g. `'Content'`, `'_new'` for reports).
  - `setSubmitTargetRow`, `setListSearchSubmit(action, index)` (sets `selectedIndex` hidden then submits - used for row-level buttons/links), `setSubmitIf(action, condition)`, `setSubmitValues(action, keyValuePairs)`, `setSubmitValuesIf(...)`, `setSubmitUrl(url, formNum)` / `setSubmitAction(url, formNum)` (change form action then submit - used e.g. by tombstone "SP Map" -> `results335SpmapAction.do`).
  - `setAutoScrollSubmit(action, form, formNumberToFocusOn, elementNameToFocusOn, checkDirty)` + `focusField(...)`: after round-trip the page scrolls/focuses the given element (`formNumberToFocusOn`/`elementNameToFocusOn` stored in session by `ResultsAction.initalizeAutoFocus`).
  - `openMapView(url)` / `openMapPrinterFriendly(url)`: open MapView / printable map in a new window. `actionWindowPopup(url)`: open URL in a new window.
  - **Dirty tracking**: every `resultsTags:text/select/textarea/checkbox` gets `onchange="setDirtyFlg(this); ..."` (`OnChangeWrapper`), which sets hidden `dirtyFlg=Y` in that form.
  - **Multi-form save check** (`multiformSaveCheck`): every button whose type is SAVE is wrapped by `ButtonTag` as `if (multiformSaveCheck(this)) {...} else return false;`. If more than one form on the page is dirty: confirm "You have made changes to other sections on this screen that you will lose by continuing this action.\n\nAre you sure that you would like to continue?"; if exactly one other form (not the one submitted) is dirty: confirm "Changes have been made to another section on this screen that you will lose by continuing this action.\n\nAre you sure that you would like to continue?".
  - **Double-submit prevention** (`onClickDisableAllButtons(theButton, skipSubmit)`): default `onclick` of every `resultsTags:button`/`submit`; copies the button value into hidden `submitAction`, disables all `userAction`, `Back` and `VCR` buttons, then submits.
- `confirmDelete.js`: `confirmDelete()` -> `confirm("Are you sure you want to delete?")`. `confirmAcceptPrompt(template,w,h)` / `getAcceptPopup(index, template, w, h)`: open a centered modal-like popup window (`confirm*.htm`) and on positive result `setAcceptPopup(true)` sets `submitAction='Approve'`, `selectedIndex=index` and submits.
- `tcalcdate.js` / `calendar.js`: date picker popup used by `resultsTags:calendar` (date format `yyyy-mm-dd` unless stated). `textFieldPopup.js`: opens a larger text-editing popup for long text fields. `errors.js`: error helpers. `dropdowns.js`: generic dependent drop-down helpers. `silvBaseTechMethFundFilter.js`, `silvSystemVariantPhaseFilter.js`, `stockingStatusTypeFilter.js`: dependent code-list filtering (documented with the screens that use them).
- Menu: `menu9_com.js` (Ger Versluis HV menu v9.10), configured in `menuLinks.js` (see Navigation map). While a menu is open all `<select>` elements are hidden (IE z-order workaround) - not needed in React.

#### Common custom tags
- `resultsTags:form` (`ResultsFormTag`), `resultsTags:text|select|textarea|checkbox|radio|calendar` (Struts html tags + dirty flag), `resultsTags:button|submit` (`ButtonTag`/`SubmitTag`; adds double-submit protection and multiform save check; *no* role check inside the tag - disabling is done explicitly through `disabled="<%= ... %>"` expressions), `resultsTags:backButton` (`BackButton`: "Back" button popping the navigation stack via `/backAction.do`), `resultsTags:resultsTabs` (opening tab bar), `resultsTags:row` / `BodyTag:row` (alternating row shading), `pg:pager` / `pg:item` / `pg:index` (pager taglib; result pages navigated with `/pagerAction`), `VCRControl` (first/prev/next/last record navigator `|<`, `<`, `>`, `>|` used on multi-record detail screens), `resultsTags:errordisplay`, `resultsTags:warningsdisplay`, filter tags `SilvBaseTechMethFundFilterTag`, `SilvSystemVariantPhaseFilterTag`, `StockingStatusTypeFilterTag`, BEC control (`ResultsBECControlTag`).

#### "Opening security" (data ownership) used for Save/Add/update buttons on opening screens
`ResultsForm.getSaveEnabled(bean, user, licenceNo, actionName)` and `BaseButtonManager.getSaveEnabled(user, actionName)`:
1. If the user cannot perform the WebADE action `<SCREENACTION>/<button>` -> disabled.
2. Else if user is `RESULTS_SYSTEM_ADMIN` -> enabled.
3. Else `BaseButtonManager.getOpeningSecurity(user, openingId, openingClientNumber, openingOrgUnitNo, licenceNo)`:
   - `asBctsClientUser` = ministry user with a client number; `asBctsTSOUser` = ministry user whose org level is `T` (Timber Sales Office).
   - Opening has no client and user is ministry (not BCTS client) -> enabled.
   - User's client = opening client -> enabled.
   - Ministry (non-BCTS-client) user: if user org unit != opening org unit and user org level != `H` (headquarters): if org level `R` (region) compare with `PKG_SIL_COMMON_FUNCTIONS.SIL_GET_USER_ORG_ROLLUP(opening org)` (disabled if different), otherwise disabled. BCTS TSO users: enabled only if user org unit = `RESULTS_COMMON_FUNCTIONS.RESULTS_GET_BCTS_ORG_UNIT_NO(opening_id)`.
   - If still disabled and the opening exists: enabled when the opening has no licence number; otherwise enabled only if `RESULTS_COMMON_FUNCTIONS.RESULTS_GET_OPEN_CATEGORY(opening_id)` is one of `BLFS, BLML, CONT, EXCLU, FG, NDFS, NDVML, NREQ, SMPEX, SMPFS, SMPML, SPEX, P87` (categories any BCeID user may update).
- View access (enforced in PL/SQL `RESULTS_TOMBSTONE.GET`, raises `results.error.opening.licensee` "You do not have the authority to view the selected opening.  It belongs to another licensee."): ministry users see all openings; licensee (BCeID) users only openings where their client is the obligation holder (`FOR_CLIENT_LINK.FILE_CLIENT_TYPE='O'`) or, without obligation, the tenure licensee (`'A'`), checked through `OPEN_VIEWABLE_CATEGORY` by opening category; BCTS users see Small-Business-funded openings; category `P87` viewable/updatable by all (tech spec "Results Access Control").

#### Sub-search (lookup popup) round trip
Magnifier icons (`search.gif`) call `setSubmitTarget('searchClient'|'searchTenure'|..., 'Content')`. The action calls `requestSearch(<name>, clonedBean, session, <return path>, mapping)`, which stores a `SearchRequest` in session and forwards to the search screen (`/sil21ClientSearch.do`, `/results56OpenTenSrchAction.do`, ...). When the user selects a row the search screen stores a `SearchResponse` (`ok`, `searcher` = search path, `results` bean) and returns to the caller, whose `execute()` first checks `SearchResponse` and copies the selected values (e.g. client number/location/name, opening id). Licensee (non-ministry) users may only accept a client equal to their own client number (`processClientSearchResults`). After a tenure search the bucket flag `autoSearch` makes the caller auto-run `Go`.

#### Back navigation
`/backAction` (`BackAction`, `BackForm`): pops the navigation stack (max 6 entries) and re-displays the previous screen; `?reload=true` re-executes it. Rendered by `resultsTags:backButton` ("Back") at the top of most screens.

### C1 Welcome screen (RESULTS000)
- JSP `results000Welcome.jsp`; path `/results000WelcomeAction`, `Results000WelcomeAction`, `Results000WelcomeForm` (request scope). Default content of the `Content` frame and the `homePage` global forward.
- Shows: if request param `sessionExpired=true`: "Your RESULTS session has expired. When you have been inactive on RESULTS for more than {session.getMaxInactiveInterval()/60} minutes, the server discards your unsaved data and logs you out of RESULTS."; "UserName:" (`user.name`), "Environment:" (`applicationEnvironment`), "Version:" (`webapp-version` context param), Ministry logo and "Welcome to RESULTS" image, date "2014-03-28", included HTML `include/resultsWelcomeScreen.htm` (description: "RESULTS (Reporting Silviculture Updates and Landstatus Tracking System) is a web-based application that provides clients and government staff direct on-line access to Provincial spatially enabled silviculture information. RESULTS will track and report silviculture accomplishments, administer approved stocking standards and evaluate free-growing progress on obligations." plus what's-new text), "Link to: Application Website" (`application-url`). No buttons, no validation. WebADE action `RESULTS000WELCOMEACTION` (all main roles).
- `sessionExpired.jsp` (static variant): "Your RESULTS session has expired. ... Please click here or click the Application Home icon above to return to the welcome screen."
- `resultsDashboardAction` / `resultsDisplayImageAction` are mapped to `resultsDashboard.jsp`, **which does not exist** in the source (dead mapping).

### C2 Opening tombstone (header block on every opening screen)
- JSP fragment `tombstone.jsp` (included by 301, 305, 310, 315, 316, 317, 320, 321, 325, 329, 330, 401, 521, ...; it includes `mapviewurl.jsp`). The including form exposes it as `tombForm`; each opening action extends `TombstoneAction`/`ResultsAction`.
- DB: each screen's own `RESULTS_<nnn>.MAINLINE('GET')` calls the common `RESULTS_TOMBSTONE` logic (`RESULTS_TOMBSTONE.MAINLINE`/`GET`, plus functions `GET_DISTURBANCE_AREA`, `GET_FOREST_COVER_AREA`, `GET_NRF_REASON`). Input "new" key fields `P_NEW_*`; output current keys `P_*`; user context `P_USER_IS_MINISTRY_IND`, `P_USERID`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE`, `P_USER_ORG_UNIT_NO` (set by `initTombstoneFromUser`).

| Label | Property | Control | Max len | Read-only / notes |
|---|---|---|---|---|
| Org Unit: | `dataBean.p_new_org_unit_no` | select (blank + `orgUnitCodes`, label = `extDescription`) | - | Source `sil.lookup.orgunit` = `PKG_SIL_CODE_LISTS.GET_ORG_UNIT` |
| Status: | `p_opening_status_code` - `p_opening_status_desc` | text | - | read-only, shown when status present |
| Client: | `clientDisplayField.id` | text size 8 | 8 | **disabled for non-ministry (BCeID) users** (they are fixed to their own client) |
| (location) | `clientDisplayField.locationCode` | text size 2 | 2 | + magnifier -> `searchClient` (SIL21 Client Search) |
| Name: | `p_client_name` | text | - | read-only (client name) |
| Opening: | `p_new_opening_number_1..4` | 4 texts sizes 4/3/3/4 | 4,3,3,4 | Mapsheet opening number (grid+letter, square, quad/decimal/subquad, opening no.) |
| Opening Id: | `p_new_opening_id` | text size 10 | 10 | + magnifier -> `searchTenure` (Opening Tenure Search) |
| Licensee Opening Id: | `p_new_licensee_opening_id` | text 30 | 30 | |
| Licence No: | `p_new_forest_file_id` | text 10 | 10 | |
| CP: | `p_new_cutting_permit_id` | text size 5 | 3 | |
| Cut Block: | `p_new_cut_block_id` | text 10 | 10 | |
| Timber Mark: | `p_new_timber_mark` | text size 8 | 6 | |
| Exhibit A Area (ha): | `p_exhibit_a_area` | text | - | read-only |
| Disturbance Area (ha): | `p_disturbance_gross_area` | text | - | read-only |
| NAR (ha): | `p_nar_area` | text | - | read-only |
| Forest Cover Area (ha): | `p_forest_cover_area` | text | - | read-only |
| Opening Gross Area (ha): | `p_opening_gross_area` | text | - | read-only |

Buttons: `Go` (submit; retrieve), `Clear` (clear form + clear ResultsBucket tombstone, `setDefaultValues()`), `SP Map` (`setSubmitAction('results335SpmapAction.do','0')`; disabled when no opening selected), `Map View` (`openMapView(fullMapViewUrl)` - MapView web map zoomed to the opening; URL built in `mapviewurl.jsp` from context param `mapview-url`), `History` (submit; disabled when no opening; `TombstoneAction.performHistory` puts opening id and event tracking type `O` in the bucket and forwards to `searchEventTrackHist` = RESULTS610), `FTA` (`actionWindowPopup('ftaLnkAction.do?noStack=true')`: opens Forest Tenures Administration in a new window for the current tenure).

Rules:
- **Minimum search criteria** (`TombstoneValidatorSet` on Go and PL/SQL): one of Opening (4 parts) / Opening Id / Timber Mark + Cut Block / Licensee Opening ID + Client Number + Location / Licence No + Cut Block (CP optional). Message `results.web.tombstone.minimum.criteria` "Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria." Priority order in PL/SQL: opening id, opening number, licensee opening id(+client), timber mark+block, licence+CP+block.
- Not found: `results.web.usr.database.no.records.found` "{0} not found in RESULTS." where {0} lists the criteria that did not match (built by `GET_NRF_REASON`). More than one match: `results.web.tombstone.toomany` "Multiple records found. Please refine your search criteria." Not viewable: `results.error.opening.licensee` (see above).
- Client (Go validator `Sil30ValidatingClientDisplayField`): `sil.web.error.field.client.invalid2` "Client Number not found for {0}.", `sil.web.error.client_number_mandatory_when_location` "Client is mandatory for {0} when location is provided.", `sil.web.error.field.code.invalid` "{0} not found for {1}."
- **Key changed test** (`performKeyChangedTest`, before Save/Delete on all opening screens): if the tombstone key fields differ from those last retrieved (stored in the ResultsBucket) -> `results.web.error.user.keychanged` "Opening criteria has changed. Please reselect data." (some screens use `results.web.error.user.keychanged.generic` "Key fields have changed. Please reselect data.").
- **Auto-fill across tabs** (`ResultsAction.performAutoFill`): when a screen is opened with an empty `userAction` (tab click, menu pick) and the ResultsBucket holds an opening id, the screen sets `p_new_opening_id` and executes `Go`; if no opening id but licence/CP/block/timber mark are in the bucket, those are copied and `Go` executed. After a successful Go `setOpeningSelected` stores all key fields in the bucket so the next tab opens the same opening.
- Opening number validator (`OpeningValidator`, used wherever an opening number is entered): left-to-right entry ("The Opening must be entered in a left to right fashion." `sil.error.usr.opening.partial.entry`), optional partial-entry prohibition (`sil.web.error.usr.opening.partial.notAllowed` "Partial entry of the opening fields is not allowed."), mapsheet grid must be one of 82, 83, 92, 93, 94, 102, 103, 104, 105, 114 (leading zero/space tolerated), mapsheet letter A-P or W, BCGS/NTG numeric checks; failures `sil.error.usr.invalid.value` "Invalid {0}." with {0} = Mapsheet Grid / Mapsheet Letter / NTG Code / BCGS Number / Mapsheet Quadrant / Mapsheet Subquadrant / Opening Number, or `sil.error.usr.invalid.bcgs.format` "Invalid BCGS format.", or `sil.error.usr.required` "{0} is mandatory.".

### C3 Opening tab bar
`<resultsTags:resultsTabs tabSet="openings">` (`ResultsTabs`) renders 9 tabs, each a link `<screen>Action.do?userAction=&` (so the plain WebADE screen action is checked and auto-fill/Go runs):

| # | Tab label | Target |
|---|---|---|
| 1 | Opening Inquiry | `results301OpeningInquiryAction.do` |
| 2 | Multi-Tenure | `results305MultiTenureAction.do` |
| 3 | Stocking Standards | `results310StockingStdsAction.do` |
| 4 | Activities | `results315ActivitiesAction.do` (also highlighted for 316 Disturbance Results and 317 Maintain Activity Results) |
| 5 | Projects | `results521OpeningProjectsAction.do` |
| 6 | Forest Cover | `results320ForestCovSummAction.do` (also highlighted for 321 Forest Cover Details) |
| 7 | Milestones | `results325MilestonesAction.do` |
| 8 | Land Status | `results330LandStatusAction.do` |
| 9 | Attachments | `results401AttachmentsAction.do` |

The active tab is the `action` attribute or, if absent, the last tab stored in session key `RESULTS_FRAME_KEY`.

### O301 Opening Inquiry (RESULTS301)
- JSP `results301OpeningInquiry.jsp` (+ `tombstone.jsp`, tab bar). Path `/results301OpeningInquiryAction`, `Results301OpeningInquiryAction` (extends `TombstoneAction`), `Results301OpeningInquiryForm` (session). Forwards: `130Comments` -> `/results130CommentSummaryAction.do`, `addNewOpening` -> `/results302AddOpeningAction.do`, plus searchClient/searchTenure sub-searches (`/sil21ClientSearch.do`, `/results56OpenTenSrchAction.do`), `/results201InboxSrchAction.do`.
- Entry: menu Openings > Opening Inquiry (`?isMenuPick=true`), tab 1, row links from Opening Tenure Search / Inbox / other screens, global forward `/results301OpeningInquiryAction`.
- Purpose (tech spec): displays administrative information about an opening in relation to its opening category; find, update, create (via Add), delete (Remove), retire openings; link to Opening Summary report and site-plan/forest-cover maps.
- DB: `RESULTS_301_OPENING_INQUIRY.MAINLINE` with `P_ACTION` = `GET` (retrieve, includes tombstone), `SAVE`, `REMOVE` (delete; `P_USER_IS_SYS_ADMIN`='Y' when sys admin), `CHANGE_STATUS` (retire; `P_OPENING_STATUS_CODE='RET'`). Map list cursor rows: `opening_map_date`, `ovl_ind`, `opening_map_image_id`. Packages used inside: `RESULTS_OPENING` (`parse_opening_mapsheet`, `get_opening_id_from_mapsheet`, `is_gross_area_in_tolerance`), `RESULTS_TOMBSTONE`, event logging (`RESULTS_AUDIT`), VRIMS notification on delete.

#### Fields
| Label | Property (`saveBean.*` unless noted) | Control | Req | Max | Source | Read-only / visibility |
|---|---|---|---|---|---|---|
| Opening Summary Report (link) | - | link `setSubmitTarget('Summary Report','_new')` | | | | shown when an opening is loaded |
| FRPA 108 Application (label) | `dataBean.p_frpa_app_ind` | text | | | | shown when `p_frpa_app_ind = Y` |
| Opening: | `p_o_opening_number_1..4` | 4 texts | | 4/3/3/4 | | editable mapsheet opening number |
| Licensee Opening Id: | `p_o_licensee_opening_id` | text | | 30 | | |
| SP Exempt: | `p_sp_exempt_ind` | select ''/Y/N | Y if opening has cut block | | | **disabled unless user has authority `RESULTS_SYSTEM_ADMIN`** (`getSpExemptEnabled`) |
| Opening Status: | `p_opening_status_code` | select FG / APP | | | | Select shown only when `openingStatusEnabled`: NAR area = 0 and user has Approval/System Admin authority and current status is APP or FG; otherwise displayed as text |
| Opening Category: | `p_open_category_code` | select (blank + list, label `extCodeDescription`) | Y | | `results.lookup.categoryCodes` = `RESULTS_CODE_LISTS.GET_OPEN_CATEGORY_CODE` | |
| Dist Admin Zone: | `p_dist_admin_zone` | select | | | `results.lookup.adminZoneCodes` = `RESULTS_CODE_LISTS.GET_ADMIN_ZONE_ORG(org unit)` (refiltered after Go for the opening org unit) | |
| Tenure Type: | `p_tenure_type_code` - `p_tenure_type_desc` | text | | | | read-only |
| Block Status: | `p_block_status_st` - `p_block_status_desc` | text | | | | read-only |
| Admin Forest Org: | `p_admin_district_desc` | text | | | | read-only |
| TSB: | `p_tsb_number` | select | | | `results.lookup.tsbNumberCodes` = `RESULTS_CODE_LISTS.GET_TSB_NUMBER_CD` | editable only when `displayOnly = N` (`P_TSB_DISPLAY_ONLY` from DB); otherwise text `p_tsb_description_display` |
| Management Unit Type: | `p_mgmt_unit_type_code` - `_desc` | text | | | | read-only |
| Management Unit ID: | `p_mgmt_unit_id` `p_mgmt_unit_id_desc` | text | | | | read-only |
| Tenure Admin Org: | `p_tenure_admin_org_desc` | text | | | | read-only |
| Opening Location: | `p_opening_locn_name` | text | | | | read-only |
| Timber Sales Office: | `p_is_bc_timber_sales` | text | | | | read-only |
| Original Approval: | `p_original_approval` | text | | | | read-only |
| Current Amendment: | `p_current_amendment` | text | | | | read-only |
| Actual Disturbance Start: | `p_act_harv_start_dt` | text | | | | read-only |
| Post Harvest Declared Date: | `p_ph_declared_date` | text | | | | read-only; shown only if length > 2 |
| Regeneration Declared Date / Offset / Due Date / Overdue | `p_rg_declared_date`, `p_rg_offset_yrs`, `p_rg_due_date`, `p_regen_overdue_ind` (Yes/No) | text | | | | read-only |
| Free Grow Declared Date / Offset / Due Date / Free Growing Overdue | `p_fg_declared_date`, `p_fg_offset_yrs`, `p_fg_due_date`, `p_free_grow_overdue_ind` | text | | | | read-only |
| Declared to the Extent Practicable: | `p_extent_feasible_declared_ind` (Y/N) | text | | | | read-only |
| *Pre-Harvest Stand Label* - Previous Stand Type: | `p_prev_stand_type_code` | select | | | `results.lookup.stockingStatusCodes` = `RESULTS_CODE_LISTS.GET_STOCKING_STATUS_CD` | |
| Previous Timber Type - Species 1: / Species 2: | `p_prev_tree_spp1_code`, `p_prev_tree_spp2_code` | select | | | `results.lookup.treeSpeciesCodes` = `GET_TREE_SPECIES_CD` | |
| Age Class: | `p_age_class_code` | select | | | `GET_AGE_CLASS_CODE` | |
| Height Class: | `p_prev_height_class_code` | select | | | `GET_HEIGHT_CLASS_CODE` | |
| Stocking Class: | `p_prev_stocking_class_code` | select | | | `GET_STOCKING_CLASS_CD` | |
| Site Index: | `p_prev_site_index` | text size 6 | | 5 | integer | |
| Site Index Source: | `p_prev_site_index_source_code` | select | | | `GET_SITE_INDX_SRC_CD` | |
| Maximum Allowable Permanent Access: (%) | `p_max_allow_permnt_access_pct` | text size 5 | | 4 | 0.0-99.9 | |
| Opening Gross Area (ha): | `p_opening_gross_area` | text 12 | Y | 12 | 0.0-9999999.9999, max 4 decimals | |
| Last Updated: | `p_update_userid` `p_update_timestamp` | text | | | | read-only |
| Opening Comments: | `p_comment_ind` | link `setSubmitTarget('130Comments','Content')` | | | | opens RESULTS130 Comment Summary |
| Spatial data exists: | `p_spatial_ind` | text | | | | read-only |
| Include Exhibit A Spatial | `p_include_exhibit_a_ind` | checkbox | | | | shown only when opening category ends with `WL` (woodlot) |
| Grid "Site Plan/Forest Cover Map Date", "Map" | rows of `bean.items`: `opening_map_date`, `ovl_ind` | pager list | | | | when `ovl_ind = Y` the "Y" is a link to `results342SpFcOverlayMapAction.do?dataBean.p_opening_map_image_id=<id>` (RESULTS342) |

#### Buttons
| Label / userAction | Behaviour | Enabled when | WebADE roles |
|---|---|---|---|
| Go / Clear / History / SP Map / Map View / FTA | tombstone (C2) | | Go/Clear/History: VIEW, RPT, UPD, DECL, APPR, ADMIN |
| Summary Report | builds URL `results.opening.summary.report.url` (deploy-time token `#{results-opening-summary-report-url}`) + `&p_opening_id=<id>&p_dist_num=<admin district>` and redirects (new window) - JCRS "Opening Summary" report | opening loaded | VIEW, RPT, UPD, DECL, APPR, ADMIN |
| 130Comments | forward to RESULTS130 Comment Summary (auto-fill skipped so security context is preserved) | | same |
| Save | key-changed test, `MAINLINE('SAVE')`, commit, re-GET, "Save successful."; additionally "No map rendered until standard unit map has been generated." (`results.web.warning.save.success.no.exhibit.included`) when Include Exhibit A Spatial = Y on a WL opening | disabled when no opening, status `RET` or `AMG`, or `getSaveEnabled(..., "RESULTS301OPENINGINQUIRYACTION/Save")` false (opening security) | UPD, DECL, APPR, ADMIN |
| Delete | JS `confirmDelete()` ("Are you sure you want to delete?"); key-changed test; `MAINLINE('REMOVE')`; "Delete successful."; form cleared | opening loaded, status not RET/AMG, user is System Admin or Approval, and Approval users only for openings in their own org unit | APPR, ADMIN |
| Add | stores `p_processRequest` and forwards to RESULTS302 Add Opening | `getSaveEnabled(..., "RESULTS301OPENINGINQUIRYACTION/Add")` | UPD, DECL, APPR, ADMIN |
| Retire | JS confirm "This will set the status of the opening to Retired.  Are you sure you want to retire the opening?"; `MAINLINE('CHANGE_STATUS')` with status `RET`; success message; e-mails `hqOpeningRemovalEmail.txt` to HQ and `licenseeOpeningRemovalEmail.txt` to the user (placeholders `${OPENING_ID}`, `${SUBMITTER}`, `${DATE}`, `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`) | opening loaded; status not RMD/RET/SUB/AMG; user System Admin or Approval; Approval only for own org unit | APPR, ADMIN |
| searchClient / searchTenure | sub-searches | | all viewing roles |

(`RESULTS_BUTTON_SECURITY.MAINLINE` contains a legacy rule for 301 - Save always, Delete when status <> 'DFT' - but the current JSP uses the form methods above.) A JS helper `confirmDeleteOpening(msg)` (prompt "enter comment please", stores the comment in hidden `esfMessage`) exists but is not wired to a button.

#### Server-side validation
Form validators (`Results301OpeningInquiryForm`): on **Go**: client field (C2). On **Save**:
- `OpeningValidator` on `p_o_opening_number_1..4` (partial allowed, not required).
- Required: Opening Category (`sil.error.usr.required` "{0} is mandatory."), Gross Area.
- Site Index integer (`sil.error.usr.numeric.int.type` "{0} must be an integer.").
- Maximum Allowable Permanent Access numeric and range 0.0-99.9 (`sil.error.usr.numeric.float.type` "{0} must be numeric.", `sil.error.usr.field.range` "{0} field must be in the range [{1},{2}].").
- Gross Area numeric, range 0.0-9999999.9999, max 4 decimals (`results.web.error.maxDecimalsExceeded` "{0} cannot contain more than {1} decimal places.").
- SP Exempt: required when the opening has a cut block; must be blank when it has none (`results.web.usr.database.record.noSpExempt` "SP Exempt must be blank if the opening does not have a cut block.").
- Expired codes (`CodeExpiryValidator`, `sil.web.error.usr.code-expired` "{0} is an expired code, please pick a non-expired code.") for Prev Stand Type, Opening Category, SP1, SP2, Age Class, Height Class, Stocking Class, Site Index Source, TSB.
- (Commented out, i.e. NOT active per RESULTS-424: "can not be updated to blank" checks on pre-harvest label fields and negative Site Index.)

PL/SQL (`RESULTS_301_OPENING_INQUIRY`):
- SAVE: category in `OPEN_CATEGORY_SITE_PLAN_CODE` while tenure exists in `CUT_BLOCK_OPEN_ADMIN` -> `results.web.usr.database.open.category.code` "Tenure information must be associated to the opening to change the Opening Category to the value identified." (sic, per code); gross area < sum of standards-unit net areas -> `results.web.usr.database.gross.area.lessthan` "Total of all Net Areas must not be greater than the Opening Gross Area."; `RESULTS_OPENING.is_gross_area_in_tolerance(gross, exhibit A)` false -> `results.web.usr.database.gross.area.tolerance` "Opening Gross Area is not within the allowed range."; mapsheet number belonging to another opening -> `results.web.usr.database.record.DupOpening` "The Opening entered already exists in RESULTS."; optimistic lock -> `results.web.usr.database.record.modified` "Another user has modified this data, please reload data before making changes. (Table {2} Package/procedure {0},{1})".
- REMOVE (`verify_delete`): any cut block status not in (DD, EE) -> `results.web.error.opening.delete.cut.block` "Opening cannot be deleted because the cut block status does not equal 'DD' or 'EE'."; forest cover exists -> `results.web.error.opening.delete` "Opening cannot be deleted because there are active {0}." with {0} = "Forest Covers"; activities with `results_ind='Y'` -> {0} = "Activities"; declared milestones -> {0} = "Milestones". (Tech spec: System Admin may delete when no activity with result indicator Y; Approval only under the listed conditions; deletion logged in event tracking and VRIMS notified.)
- Unknown action -> `results.web.usr.database.invalid.function` "Unknown database action - {0}".
- Tech-spec business rules also state: Opening Category can only be updated by System Admin/Approval; category change allowed regardless of declared milestones; opening boundary must be contained in the district.

### O302 Add New Opening (RESULTS302)
- JSP `results302AddOpening.jsp` (no tombstone, no tab bar); popup `confirm302SaveApprovedRecord.jsp`. Path `/results302AddOpeningAction`, `Results302AddOpeningAction`, `Results302AddOpeningForm` (session). Forwards: `opening-inquiry` -> `/results301OpeningInquiryAction.do` (after save), `backAction`.
- Entry: "Add" button on RESULTS301 only. WebADE: `RESULTS302ADDOPENINGACTION`, `/Save`, `/Cancel` -> UPD, DECL, APPR, ADMIN.
- Default: Org Unit = user's org unit unless user org level is `H` (HQ).
- DB: `RESULTS_302_ADD_OPENING.MAINLINE('SAVE')` -> `SAVE`: generates `o_seq.NEXTVAL`, inserts `OPENING`, assigns tenure via `RESULTS_CUT_BLOCK_OPEN_ADMIN.assign_tenure`, creates woodlot geometry (`RESULTS_WOODLOT_EXHIBIT_A.create_opening_geometry`) when Include Exhibit A Spatial, then re-reads via tombstone (error -> `results.web.usr.database.invalid.client`, no text in bundle). `p_max_allow_permnt_access_pct` defaulted by constant when blank.

| Label | Property (`dataBean.*`) | Control | Req | Max / size | Source / notes |
|---|---|---|---|---|---|
| Org Unit: | `p_admin_district_no` | select (blank + `orgUnitCodes`, `extDescription`) | Y | | `sil.lookup.orgunit` (`PKG_SIL_CODE_LISTS.GET_ORG_UNIT`) |
| Opening Category: | `p_open_category_code` | select, `onchange="displayExhibitASpatial()"` | Y | | `GET_OPEN_CATEGORY_CODE` |
| Opening: | `p_opening_number_1..4` | 4 texts | Y (required, no partial) | 4/3/3/4 | `OpeningValidator(required=true, partial=false)` |
| Opening Location: | `p_opening_locn_name` | text | | 30 | |
| Licence No: | `p_forest_file_id` | text | cond. | 10 | tenure (see PL/SQL rules) |
| Cutting Permit: | `p_cutting_permit_id` | text size 5 | | 3 | |
| Cut Block: | `p_cut_block_id` | text | | 10 | |
| Max Allowable Permanent Access: | `p_max_allow_permnt_access_pct` | text | | 3 | 0.0-99.9 |
| Opening Gross Area: | `p_opening_gross_area` | text size 8 | | 6 | numeric (FloatFieldValidator with required flag), 0.0-9999999.9999 |
| Approval Date (YYYY-MM-DD): | `p_approve_date` | `BodyTag:popCal` date + calendar | Y | | `ResultsApprovalDateValidator(yyyy-MM-dd, required)` |
| Pre-Harvest Stand Label: Previous Stand Type, Species 1, Species 2, Age Class, Height Class, Stocking Class, Site Index (max 5), Site Index Source | `p_prev_stand_type_code`, `p_prev_tree_spp1_code`, `p_prev_tree_spp2_code`, `p_age_class_code`, `p_prev_height_class_code`, `p_prev_stocking_class_code`, `p_prev_site_index`, `p_prev_site_index_source_code` | selects / text | no (conditional-required validators exist but are not registered) | | same lookups as 301 |
| Include Exhibit A Spatial | `p_include_exhibit_a_ind` | checkbox | | | visible only when the selected category ends with `WL`; JS unchecks and hides it otherwise |

Buttons: **Save** (plain `<input type=submit>`; `onclick="return confirmSaveOpening('Save', ...)"`: when the Exhibit A checkbox is checked it calls `confirmAccept('confirm302SaveApprovedRecord.jsp',230,450)` - a modal "Confirm Exhibit A Spatial Save" with text "Spatial has been saved, however, will not appear until after Standard Units have been entered." and Yes/No; note `confirmAccept` is commented out in `confirmDelete.js`, so in the current code this call throws a JS error - **unclear/legacy defect**). Server: `MAINLINE('SAVE')`, commit, "Save successful." (+ "No map rendered until standard unit map has been generated." when Exhibit A included), store new opening id in bucket and forward to RESULTS301 which auto-loads it. **Cancel**: back. Save disabled when user lacks `RESULTS302ADDOPENINGACTION/Save`.

Server validation (Save): Opening (`sil.error.usr.required` "{0} is mandatory.", `sil.error.usr.opening.partial.entry`, invalid-part messages), Org Unit required, Opening Category required, Approval Date (`sil.error.usr.required`; wrong format -> generic date error; `sil.error.usr.date.invalid.year|month|day` "{0} has an invalid year/month/day."; future -> `results.error.usr.approval.date.late` "{0} can not be set in the future."; before 1900-01-01 -> `results.error.usr.approval.date.early` "{0} must be later than '1900-01-01'."), Max Allowable Permanent Access numeric/range 0.0-99.9, Site Index integer, expired-code checks on Prev Stand Type, SP1, SP2, Age Class, Height Class, Stocking Class (`sil.web.error.usr.code-expired`).
PL/SQL: `RESULTS_TENURE_VALIDATION` (standalone procedure): tenure required for category -> `results.web.usr.database.tenure.mandatory` "Tenure information is mandatory for the Opening Category specified."; `results.web.usr.database.record.LicenceNotFound` "The licence number provided does not exist in RESULTS."; `results.web.usr.database.record.LicenceCPNotFound` "The licence number and cutting permit does not exist in RESULTS."; `results.web.usr.database.record.CPNoMark` "The licence number and cutting permit must be associated with a timber mark."; `results.web.usr.database.record.invalid.cutblock2` "Cut Block is not valid for the Licence and Cutting Permit specified."; `results.web.usr.database.record.MarkDistrict` "The timber mark is not valid for the Opening district."; then tenure already linked -> `results.web.usr.database.record.tenureOpening` "Tenure is already associated with another Opening ID."; duplicate mapsheet opening -> `results.web.usr.database.record.DupOpening` "The Opening entered already exists in RESULTS."; gross area tolerance -> `results.web.usr.database.gross.area.tolerance` "Opening Gross Area is not within the allowed range."; cut block in planning status (PD, PL, PE, PP) -> `results.web.usr.database.record.PlanningStatus` "Can not create opening, the cut block status is still 'Pending'."

### O305 Multi-Tenure (RESULTS305)
- JSP `results305MultiTenure.jsp` (tombstone + tabs). Path `/results305MultiTenureAction`, `Results305MultiTenureAction`, `Results305MultiTenureForm` (session). Sub-searches: client (`/sil21ClientSearch.do`), opening tenure (`/results56OpenTenSrchAction.do`), `searchTimber` -> Cut Block search `/sil003CtBlkShAction.do` (returns licence/CP/block/timber mark).
- Purpose: maintain the list of tenures (licence / cutting permit / cut block / timber mark) linked to an opening (`CUT_BLOCK_OPEN_ADMIN`), including which is the primary licence.
- DB: `RESULTS_305_MULTI_TENURE.MAINLINE` with `GET`, `SAVE` (internally `ADD` or `CHANGE` + `update_primary`), `REMOVE`.
- Layout: record count "N rows returned", VCR navigator, edit area (single-row form) and a list of tenures (each row its own form).

Edit area fields (`saveBean.*`):
| Label | Property | Control | Max | Read-only |
|---|---|---|---|---|
| Licence Number | `p_forest_file_id_c` | text size 6 | 6 | disabled when editing an existing row (`enableTenureFields()` = revision count blank) |
| Cutting Permit | `p_cutting_permit_id_c` | text | 3 | same |
| Cut Block | `p_cut_block_id_c` | text | 10 | same |
| Timber Mark | `p_timber_mark_c` | text + magnifier (`searchTimber`) | 6 | disabled for existing rows |
| Primary Licence | `p_opening_prime_licence_ind` | radio Yes / No | | |
Hidden: `p_cut_block_open_admin_id`, `p_revision_count`, `p_new_opening_id`.

List columns: Licence Number (`forest_file_id`), Cutting Permit (`cutting_permit_id`), Cut Block (`cut_block_id`), Timber Mark (`timber_mark`), Planned Gross Area (ha) (`planned_gross_block_area`), Planned Net Area (ha) (`planned_net_block_area`), Primary Licence (`opening_prime_licence_ind`), Stat (`block_status_st`), Managed By Licence (`blk_forest_file_id`), Managed By Cutting Permit (`blk_cut_permit_id`); row buttons **Update** (loads the row into the edit area - the action has no branch for it, the posted hidden row values populate `saveBean`) and **Delete** (`confirmDelete()`), shown when the edit area is empty.

Buttons: tombstone buttons; **Save** (key-changed test, `MAINLINE('SAVE')`, "Save successful."), **Cancel** (clear edit area), row Update/Delete (`MAINLINE('REMOVE')`, "Delete successful."). All enabled only when `getSaveEnabled()`: opening status not RET/AMG and opening security for `RESULTS305MULTITENUREACTION/Save`. WebADE: Save/Delete/Cancel/Update -> UPD, DECL, APPR, ADMIN; view/navigation (`<`, `>`, `>|`, `first`, Go, Clear, Back) -> VIEW, RPT, UPD, DECL, APPR, ADMIN. (`RESULTS_BUTTON_SECURITY`: save+delete true.)
Validation: Save - `License Number` required (`sil.error.usr.required`). Go - client field. PL/SQL: `results.web.usr.database.record.invalid.cutblock` "Cut block is not valid."; `results.web.usr.database.record.tenureOpening` "Tenure is already associated with another Opening ID."; `results.web.usr.database.record.tenureExists` "Tenure already exists."; `results.web.usr.database.record.invalidTenure` "Tenure is not valid."; `results.web.usr.database.record.onePrime` "One tenure must be specified as the Prime Licensee (Primary Licence=Yes)."; `results.web.usr.database.record.noChangePrimary` "Cannot set Primary Licence to N when there are two or more tenures. Please change another tenure to be the Primary Licence."; delete: `results.web.usr.database.record.disturbanceExists` "Record cannot be deleted.  There are Disturbance Results for that Opening ID.", `results.web.usr.database.record.deletePrimary` "Cannot delete Primary Licence.", `results.web.usr.database.record.noDelete` "Cannot delete, record is mandatory."; plus generic `record.modified`, `record.duplicate` ("A duplicate key has been detected on table {2} in package/procedure {0}, {1}"), `record.toomany`, `record.invalid` ("No Records Found on table {2} in package/procedure {0}, {1}").

### O330 Land Status (RESULTS330)
- JSP `results330LandStatus.jsp` (tombstone + tabs). Path `/results330LandStatusAction`, `Results330LandStatusAction` (extends `TombstoneAction`), `Results330LandStatusForm`. Forward `openingForestCover` -> RESULTS321 Forest Cover Details.
- Purpose: read-only history of the opening's land-status summary (areas by stocking category) per status date.
- DB: `RESULTS_330_LAND_STATUS.MAINLINE('GET')` (tombstone inputs + `P_POST_HARVEST_IND`, `P_REGEN_IND`, `P_FREE_GROW_IND`, cursor `P_RESULTS`). Underlying package `RESULTS_LAND_STATUS`.
- Header (read-only): "All post-harvest obligations declared met on the opening?:" (`p_post_harvest_ind`), "All regeneration obligations declared met on the opening?:" (`p_regen_ind`), "All free-growing obligations declared met on the opening?:" (`p_free_grow_ind`).
- Pager with **1 record per page** (`pg:pager maxPageItems=1`): "Status Date:" (`opening_land_status_date`), "N rows returned"; area grid (all read-only, ha): **NP** - UNN (`np_unn_area`), NAT (`np_nat_area`), FOR (`np_for_area`), total `total_np`; **NSR** - NPL (`nsr_npl_area`), PL (`nsr_pl_area`), NAT (`nsr_nat_area`), total `total_nsr`; **IMM** - ART (`sr_art_area`), NAT (`sr_nat_area`), total `total_imm`; **Other** - MAT (`mat_area`), NC BR (`nc_br_area`), total `total_other`; `= grand_total`; FG (ha) (`fg_norm_area`). Page index "[Prev] 1 2 ... [Next]".
- Buttons: tombstone buttons; per record **Forest Cover Details** (`setIndex(i); setSubmit('FCDetail')`): puts the record's status date into session `fc_date` (except first record) and forwards to RESULTS321 positioned on that forest-cover date.
- Messages: `results.web.error.usr.noRecord` "No records found." when empty. WebADE: `RESULTS330LANDSTATUSACTION`, `/Back`, `/Clear`, `/FCDetail`, `/Go`, `/History`, `/searchClient`, `/searchTenure` -> VIEW, RPT, UPD, DECL, APPR, ADMIN.

### O401 Attachments (RESULTS401)
- JSP `results401Attachments.jsp` (tombstone + tabs). Path `/results401AttachmentsAction`, `Results401AttachmentsAction`, `Results401AttachmentsForm` (multipart upload, file property `p_file`).
- Purpose: upload, describe, view and delete documents attached to an opening. File content is stored in **S3-compatible object storage** (`fileHandler.ObjectStorageHandler`, MinIO client, bucket from init-param `object-storage-bucket`, credentials from `VAULT_S3_*` system properties); the DB (`OPENING_ATTACHMENT`) keeps metadata and a GUID (`p_opening_attachment_guid`); BLOB column no longer written.
- DB: `RESULTS_401_ATTACHMENTS.MAINLINE` `GET` (list), `SAVE` (insert/update metadata), `REMOVE`; also `GET_BLOB`, `GET_BLOB_FOR_UPDATE` (legacy BLOB access).

| Label | Property | Control | Req | Max | Read-only |
|---|---|---|---|---|---|
| Description | `saveBean.p_attachment_description` | text size 30 | Y (Save) | 120 | disabled when opening status RET |
| File Name | `p_file` | file input | Y for new | | disabled when status RET or AMG |
| (list) Description / File Name / File Size (KB) | `attachment_description`, `attachment_name`, `file_size` | read-only | | | |
Row buttons: **Update** (loads description into edit area; enabled = `isSaveEnabled`), **Delete** (`confirmDelete()`; enabled = `isDeleteEnabled`: status not RET, opening loaded, opening security for `RESULTS401ATTACHMENTSACTION/Delete`), **View** (submits to `_new` window; streams the S3 object with `Content-Disposition: inline; filename=<name>`; 404.jsp if error; enabled = opening loaded and security for `/View`).
Edit-area buttons: **Save** / **Cancel** enabled = `isSaveEnabled()`: status not RET/AMG, opening loaded, opening security for `RESULTS401ATTACHMENTSACTION/Save`. Pager with [Prev]/[Next] page index.
Save processing: virus check `FileUtils.isCleanFile` (copies the upload to `uploads-dir`; considered clean if the file can still be read back, i.e. not quarantined by the server AV) -> failure message key `results.error.badFile` (note: bundle defines `results.web.error.badFile` "Cannot upload attachment, file is corrupt or has a virus." - key mismatch, unclear what is displayed); file name truncated to 50 chars keeping the extension; MIME type code = file extension; GUID generated for new rows; DB save first, then S3 upload, then commit; "Save successful.".
Validation (Save): `sil.error.usr.isrequired` "{0} is required." for Description (and File Name validator exists but not registered); empty file for new attachment -> `results.web.error.emptyFile` "The uploaded file was empty."; size > 4 MB (`ResultsConstants.MAX_FILE_UPLOAD_SIZE` = 4*1024*1024) -> `results.web.error.fileSize` "Uploaded attachments cannot be larger than {0} MB." (4). Struts max multipart 250M. PL/SQL generic errors (`record.duplicate`, `record.invalid`, `record.toomany`, `unexpected`).
WebADE: `RESULTS401ATTACHMENTSACTION` view actions (Go, Clear, Back, History, View, searchClient, searchTenure) -> VIEW..ADMIN; Save/Delete/Update/Cancel -> UPD, DECL, APPR, ADMIN (see matrix).

### O130 Comment Summary (RESULTS130)
- JSP `results130CommentSummary.jsp`; path `/results130CommentSummaryAction`, `Results130CommentSummaryAction`, `Results130CommentSummaryForm`. Entry: "Opening Comments" link on 301 (`130Comments`), and comment links on 315/316/317/320/321/321Edit/325/310. Forward to RESULTS131 via `requestSearch("results131CommentListAction", ...)`.
- Header (read-only): Org Unit (`p_org_description`), Client Number (`p_client_number`), Locn (`p_client_locn`), Name (`p_client_name`), Opening ID (`p_opening_id`), Opening (`p_opening_no`), Licence No, Cutting Permit, Cut Block, Open Category (`p_open_category`), Status (`p_status`), Location (`p_opening_locn_name`). Back button.
- Body: two-column table "Comment Type" listing every comment type applicable to the opening, each a link (`setSubmitTargetRow('commentList','Content', index)`) with indicator (`comment_ind`, whether comments exist) and `description`. Built by `RESULTS_130_COMMENT_SUMMARY.MAINLINE('GET')` from `SILV_COMMENT_XREF` for source `OPEN` (types with comments first, then remaining types).
- Selecting a type opens RESULTS131 for that source/type. No edit, no validation. WebADE `RESULTS130COMMENTSUMMARYACTION` (+`/commentList`, `/Back`) for VIEW..ADMIN.

### O131 Comment List (RESULTS131)
- JSP `results131CommentList.jsp`; `/results131CommentListAction`, `Results131CommentListAction`, `Results131CommentListForm`. Entered from 130, from activity/forest-cover/milestone/standards screens (source = SU, ACTIVITY, etc.) and from RESULTS525 Maintain Project (project comments; header switches to project mode when `p_project_id` not blank).
- Header (read-only): opening mode - same fields as 130 plus "SU:" (`p_standards_unit_id`, shown when source = SU), "Activity:" (`p_activity_treatment_unit_id`); project mode - Project Id, Status, Contractor (client number), Name, Org Unit. "Source:" (`p_silv_comment_source`).
- Criteria: "Type:" select `p_silv_comment_type` (blank + `commentType` = `results.lookup.silvCommTypCodesFiltered` = `RESULTS_CODE_LISTS.GET_SILV_COMM_TYP_FILTER(source)`), `onchange="verifySelection(this)"`: type `STOCKING` disables "Add New"; other types re-enable it unless status is 'Retired'/'Amalgamate'.
- Buttons: **Go** (`MAINLINE('GET')` list), **Add New** (-> RESULTS132 blank editor; enabled by `getSaveAllowed()`: type not STOCKING, opening status not Retired/Amalgamate (descriptions from `results.lookup.openingStatCodes`), opening security for `RESULTS131COMMENTLISTACTION/Add New`), row **Details** (-> RESULTS132 with the selected comment).
- List: "N rows returned"; columns Type (`silv_comment_type`), Date (`comment_date`), Comment (`comment_text`); pager [Prev]/[Next].
- Validation: Go and Add New - source/type combination must exist (`RESULTS_COMMON_FUNCTIONS.RESULTS_GET_CMT_TYPE_SRC_XREF`) -> `results.web.error.invalid.value` "Invalid {0}." ({0} = "Comment Source and Type Combination"); Add New - type required `sil.error.usr.required` "{0} is mandatory." ({0} = "Comment Type").
- DB: `RESULTS_131_COMMENT_LIST.MAINLINE('GET')`.

### O132 Comment Editor (RESULTS132)
- JSP `results132CommentEditor.jsp`; `/results132CommentEditorAction`, `Results132CommentEditorAction`, `Results132CommentEditorForm`. Header as 131 plus Type (`p_silv_comment_type`), Comment Date (`p_comment_date`), Last Updated By (`p_comment_update_userid`).
- Field: comment text `p_comment_text` textarea rows 12 cols 133; required (`results.web.error.usr.cannot.be.blank` "{0} field cannot be blank." {0}="Comment"); max 2000 characters (`results.web.error.invalid.length` "{0} may not exceed {1} characters.").
- Buttons: **Save** (`MAINLINE('SAVE')` -> ADD or CHANGE; "Save successful."), **Add New** (clear for a new comment of same source/type), **Delete** (`confirmDelete()`; `MAINLINE('REMOVE')`; "Delete successful."; returns via `backAction`; disabled when comment id blank), **Cancel**. All disabled unless `getSaveAllowed()` (type not STOCKING, opening not Retired/Amalgamate, opening security for `RESULTS132COMMENTEDITORACTION/Save`).
- PL/SQL errors: `results.web.usr.database.missing` "A required value for the {2} table is missing.", `results.web.usr.database.record.modified` / `record.modified2` "Another user has modified this data, please reload data before making changes.", `record.duplicate`, `record.invalid`, `record.toomany`, `unexpected`.
- WebADE: `RESULTS132COMMENTEDITORACTION/Save|Delete|Add New|Cancel` -> UPD, DECL, APPR, ADMIN; view -> VIEW..ADMIN.

### O335 / O336 / O337 / O342 Map display screens
All four share the same pattern: no editable fields, a read-only header, a map **image** served by the same action with `?showBlob=Y` (`<IMG width=700 height=600 SRC="<action>.do?showBlob=Y">`), a static legend image, a "print this form" link that opens a printer-friendly variant (`openMapPrinterFriendly('<action>.do?mode=printer')`; `mode=printer` hides tabs/Back and shows "Click to Print This Page" -> `window.print()`), a "Map View" link (`openMapView(fullMapViewUrl)`), and Back. The map image is fetched from object storage by GUID (`p_opening_map_image_guid`, `ObjectStorageHandler.doesObjectExist/downloadFile`); if missing the browser is redirected to a static error image (`image.results3xx.error` / `.missing` keys -> e.g. `results335Error.jpg`, `results335Missing.jpg`; note 335 uses the 337 error image key). Header shows "XML Load Failed" when `p_xml_render_complete_ind <> 'Y'`. PL/SQL "no map" -> `results.web.usr.database.nomap` "Map image could not be found."; "No records found." (`record.noRecord`). WebADE actions (`RESULTS335SPMAPACTION`, `RESULTS336MAPACTION`, `RESULTS337ACTIVITYMAPACTION`, `RESULTS342SPFCOVERLAYMAPACTION` + `/Back` etc.) -> VIEW, RPT, UPD, DECL, APPR, ADMIN.

| Screen | JSP / path / classes | Entry | Header fields (read-only) | Data | DB |
|---|---|---|---|---|---|
| RESULTS335 Site Plan Map | `results335Spmap.jsp`, `/results335SpmapAction`, `Results335SpmapAction`, `Results335SpmapForm` | tombstone "SP Map" button (any opening screen) | District (`p_org_unit_name`), Licence, Opening Num (`p_opening_number`), Location, CP/Mark (`p_cp_tm`), Opening Id, Client (`p_client_name`), Block, Gross Area (`p_opening_gross_area`), Operation (`p_client_locn_code`), Date (`p_submission_timestamp`) | Standards-unit table: Standard Unit (`standards_unit_id`), Net Area (`net_area`), BGC Zone (`bgc_zone_code`), Total (`totalNar` = sum of net areas). If more than 6 SUs the table is vertical, otherwise transposed (units as columns). | `RESULTS_335_SPMAP.MAINLINE` (GET) |
| RESULTS336 Forest Cover Map | `results336Map.jsp`, `/results336MapAction`, `Results336MapAction`, `Results336MapForm` | Forest Cover Summary (320) map link; Back always returns to `/results320ForestCovSummAction` | same as 335 but Gross Area = `p_area` | Polygon table: SU (`stocking_standard_unit_id`), Poly # (`silv_polygon_no`), Poly Area (`silv_polygon_area`), Ref Yr. (`reference_year`), Site Indx (`site_index`), Stck. Stats (`stocking_status_code`), Stk. Type (`stocking_type_code`), Lyr (`forest_cover_layer_code`), Dens (`total_stems_per_ha`), TWS (`total_well_spaced_stems_per_ha`), WS (`well_spaced_stems_per_ha`), FG (`free_growing_stems_per_ha`), Spcs (`tree_species_code`), Avg Age (`avg_age`), Avg Ht (`avg_height`), Spc % (`tree_species_pct`) | `RESULTS_336_MAP.MAINLINE` (also `RESULTS_336_FC_HIST_MAP` package exists for history maps) |
| RESULTS337 Activity Map | `results337ActivityMap.jsp`, `/results337ActivityMapAction`, `Results337ActivityMapAction`, `Results337ActivityMapForm` | activity rows (315/317) map link; tab highlight = Activities; uses bucket `p_activity_treatment_unit_id` + `p_opening_id` (printer URL passes `results_bucket.p_activity_treatment_unit_id`, `results_bucket.p_opening_id`) | as 335 + Completion Date (`p_atu_completion_date`), Area Treated (`p_activity_area`) | image only | `RESULTS_337_ACTIVITY_MAP.MAINLINE` |
| RESULTS342 Site Plan And Forest Cover Overlay | `results342SpFcOverlayMap.jsp`, `/results342SpFcOverlayMapAction`, `Results342SpFcOverlayMapAction`, `Results342SpFcOverlayMapForm` | 301 map list link (`dataBean.p_opening_map_image_id=<id>`) | as 335 | image only | `RESULTS_342_SP_FC_OVERLAY_MAP.MAINLINE` |
`RESULTS_MAP_IMAGE` / `RESULTS_MAP_VIEW` packages generate the images and MapView links (tech spec "CommonProcesses - RESULTS_MAP_IMAGE").

### E610 Event Tracking History (RESULTS610)
- JSP `results610EventTrackHist.jsp`; popup `results610EventTrackHistDescr.jsp`. Paths `/results610EventTrackHistAction` (`Results610EventTrackHistAction`, `Results610EventTrackHistForm`) and `/results610EventTrackHistDescrAction` (`Results610EventTrackHistDescrAction`, same form). Forwards: `Details` -> `/results615EventTrackDetAction.do`, `stdsHistDetails` -> RESULTS314, back targets `/results108FRPAAppAction`, `/results501StdsSrchAction`, `/results56OpenTenSrchAction`, etc.
- Entry: tombstone **History** button on every opening screen (bucket type `O` = opening), menu Event Tracking > Opening Tenure Search / Standards Search (select row -> history), Standards (501/505) "History" (type `S` = standards regime), FRPA 108 "History".
- Header (read-only): type O: Opening ID, CP, Timber Mark, Cut Block, Licence No, Client Number, Locn, Name; type S: Standards ID (`p_standards_id`), Standards Name, Objective.
- List ("N rows returned", pager with page index top and bottom): Amend. (`opening_amendment_number`, type O only), Event Date/Time (`event_date_time`), User (`user_name`), Event (`event`, link: `Details314` -> RESULTS314 Stocking Standards History Detail when `stocking_event_history_id` present, else `Details` -> RESULTS615), Description (`description`; if longer than 50 chars shows first 50 + "..." and a "Comments" link opening popup RESULTS610 Event Description - a 50x24 read-only textarea with **Close**), Submission ID (`xml_file_name`), Email Sent Indicator (`email_sent_ind`), Sent To (`sent_to`).
- DB: `RESULTS_610_EVENT_TRACK_HIST.MAINLINE('GET')` with `p_type`, `p_opening_id`, `p_regime_id`/`p_standards_id`. "No records found." when empty. Back: returns to `p_processRequest` screen or back stack.
- WebADE: `RESULTS610EVENTTRACKHISTACTION` (+`/Details`, `/Back`...), `RESULTS610EVENTTRACKHISTDESCRACTION` -> VIEW..ADMIN (see matrix; also legacy names `RESULTS610EVENTTRACKINGHIST*`).

### E615 Event Tracking Details (RESULTS615)
- JSP `results615EventTrackDet.jsp`; `/results615EventTrackDetAction`, `Results615EventTrackDetAction`, `Results615EventTrackDetForm`. Entry: event link in 610.
- Header (read-only): type O: Opening ID, CP (`p_cp_id`), Timber Mark, Cut Block, Licence No, Client Number, Locn, Name, Amendment (`p_opening_amendment_number`); type S: Standards ID (`p_standards_regime_id`), Standards Name; Event Date (`p_action_date`), Event (`p_description`).
- List (audit trail): Table (`table_name`), Column (label from bundle key `results.column.<TABLE>.<COLUMN>` - 313 such keys - falling back to raw `column_name`), Identifier (`business_identifier`, type O only), Old (`old_value`), New (`new_value`), Date/Time (`entry_timestamp`), UserID (`entry_userid`); pager.
- DB: `RESULTS_615_EVENT_TRACK_DET.MAINLINE('GET')` (audit tables written by `RESULTS_AUDIT` / `RESULTS_AUDIT_GEOM`). Read-only.

## Search and lookup screens

This section covers the stand-alone search screens, the code-table lookup screens (most of them also open as "sub-search" popups from other screens), and the shared navigation pieces they use: the sub-search round trip, `isMenuPick`, paging (`/pagerAction`) and Back (`/backAction`). RESULTS501 Standards Search is documented elsewhere.

Paths in this section are relative to `source/ear/src/main/` (Java under `java/ca/bc/gov/mof/...`, JSPs under `webapp/`). PL/SQL is under `database/ddl/pkg/`.

---

### 0. Common mechanisms (read first)

#### 0.1 Sub-search round trip (`requestSearch` / `SearchRequest` / `SearchResponse`)

Classes: `sil/struts/DBAction.requestSearch(...)`, `sil/struts/SearchAction.createSearchResponse(...)`, `sil/webade/db/event/SearchRequest`, `sil/webade/db/event/SearchResponse`, `sil/struts/SearchForm` (property `searchRequest`, `selectedIndex`).

A "sub-search" is a normal full-page navigation in the same `Content` frame, not a browser popup window.

1. **Caller asks for a search.** The caller's action handles a `userAction` such as `searchClient`, `searchTenure`, `searchBlock`, `searchMethod`, `searchBgc`, `searchStandards`, `searchObjective1..3`, `searchProjectId`, `searchFile`, `searchTM`, `searchMgmt` or `searchCPFile`. Usually a magnifier icon link fires it with `javascript:setSubmit('searchClient')` or `setSubmitTarget('searchX','Content')`. The action then calls:
   ```java
   requestSearch(String searchForwardName, DataBean cloneOfCallerBean, [Object[] other,] HttpSession, String returnForwardName, ActionMapping)
   ```
   - This builds `new SearchRequest(this)` with `requestor = returnForwardName` and `searchState = {clone}`.
   - `other` is either `{null}` or the extra parameters. For example, RESULTS317 passes `{ActivityBean}` to RESULTS120.
   - The request is stored in the session under key `ca.bc.gov.mof.sil.webade.db.event.SearchRequest`. `SearchRequest.put` throws `SessionKeyInUseException` if one is already there.
   - The action returns the caller's forward named `searchForwardName`, which is a `redirect="true"` forward to the searcher's `.do`.
2. **Searcher receives the request.** At the start of `execute`, every searcher removes the `SearchRequest` (and any `SearchResponse`) from the session. If a request was present, it stores it in its own session-scoped form with `form.setSearchRequest(sr)`. Because the session slot is freed straight away, searches can nest: a search screen can itself request another search (for example SIL56 → SIL21, SIL003 → SIL002 → SIL001).
3. **"Select" visibility.** Search JSPs show a per-row **Select** button only inside `<logic:present name="xxxForm" property="searchRequest">`. When the screen is opened from the menu, the form is fresh (see 0.2), `searchRequest` is null, and only Details/History-type buttons appear.
4. **User selects a row.** Each row is its own `<form>` with hidden `selectedIndex=<absolute row index>`. Some FTA-style screens (SIL001/002/003) instead post hidden `updateBean.*` fields with the row values, and SIL004 posts `dataBean.*`. The action then calls `createSearchResponse(form, rowBean, mapping, session)`. This:
   - builds a `SearchResponse` with `ok=true`, `results=rowBean`, `searcher = mapping.getPath()` (for example `"/sil21ClientSearch"` or `"/results56OpenTenSrchAction"`) and `request = form.getSearchRequest()`;
   - calls `form.setSearchRequest(null)`, `form.clear()` and `form.clearResultList()`, so the search screen's criteria and results are reset;
   - stores the response in the session (key `...SearchResponse`; it throws if one already exists);
   - returns `mapping.findForward(request.getRequestor())`. The searcher's struts mapping must therefore declare a forward whose name equals the caller's `returnForwardName`. These are the long "Return to action for sub searches" forward lists in struts-config.
5. **Caller processes the response.** On the next request, the caller's action reads `SearchResponse.get/remove(session)`. If `getOk()` is true, it branches on `getSearcher()`, compared case-insensitively with the searcher's struts path, and copies fields from the returned bean into its own form. Examples: `processClientSearchResults`, `processBlockSearchResults`, `processMethodSearchResults`.
   - The caller does **not** restore its state from `searchState`. Its own session-scoped form still holds the data.
   - If the searcher path does not match any branch, the response is silently ignored.
6. **Cancel / Back from a searcher.**
   - The on-screen **Back** button is a plain `location='backAction.do'` (see 0.4). It produces no `SearchResponse`, so the caller re-displays unchanged.
   - Most searchers also have a `userAction=back` branch that calls `createSearchResponse(form, new EmptyBean(), ...)`. That returns an empty bean, which callers ignore because their `hasAValue(...)` checks fail. The UI never posts `userAction=back` to them, and SIL screens behind `SilAdapterAction` divert `back` to `/backAction.do` anyway (0.3).
7. **Quirks.**
   - The `searchRequest` stays in the searcher's session form until Select, `clear()` or a menu pick. Reaching the searcher again by another non-menu path (for example Back) can therefore still show Select buttons.
   - A row's `selectedIndex` is the absolute index in the full result list, because the JSP counter increments across all rows, not only the current page.
   - A request that only redirects to a searcher arrives with no `userAction`. Searchers treat `""` as "just display". The previous criteria and results held in the session form are re-shown, except on SIL35 (re-queries) and RESULTS120 when called from 317 with a base code (auto-search).

**Who calls whom.** Each entry lists `caller[forward name]`. Derived from struts-config.

| Searcher (struts path) | Requested by |
|---|---|
| `/sil21ClientSearch` (SIL21) | sil001, sil002, sil003, sil54, sil55, sil56/results56, results105, 108, 110, 201, 301, 305, 310, 313, 315, 316, 317, 320, 321, 321Edit, 325, 329, 330, 345, 401, 501, 505, 520, 521, 525 (`searchClient`) |
| `/sil56OpenTenSrchAction` (SIL56 via SIL adapter) | results105[`searchBlock`], results110[`searchBlock`], results201[`searchTenure`] |
| `/results56OpenTenSrchAction` (SIL56, RESULTS subclass) | results108, 301, 305, 310, 313, 315, 316, 317, 320, 321, 321Edit, 325, 329, 330, 345, 401, 521 (`searchTenure`). The SIL56 JSP always posts to this path, so Select responses always come back with `searcher="/results56OpenTenSrchAction"` (see 1). |
| `/sil35SilvSysSrchAction` | results316[`searchSystem`] |
| `/sil52BgcSearchAction` | results110, 311, 312, 501, 505, 530 (`searchBgc`) |
| `/sil67ActivityCodeSearchAction` | results105, 108, 317, 341 (`searchMethod`), results316[`searchActivityCode`] |
| `/results120ObjectiveSearchAction` | results317[`searchObjective1/2/3`] |
| `/results105ActivitySearchAction` | results525[`Add Activity`] ("Activity Search and Select" mode) |
| `/results125DamageAgentSrchAction` | none (menu only) |
| `/results110StdUnitSrchAction` | none found via `requestSearch` (menu only; its Select branch is effectively unreachable) |
| `/sil001TenureSearchAction` | sil002, sil003[`searchFile`], sil004, sil21, results341[`searchFile`] |
| `/sil002MarkSrchAction` | sil001, sil003[`searchTM`, `searchCPFile`], sil004, sil21 |
| `/sil003CtBlkShAction` | sil001, sil002, sil21, results305[`searchTimber`] |
| `/sil004MgmtSrchAction` | sil001, sil002 (`searchMgmt`) |

#### 0.2 `isMenuPick` parameter

Every menu item URL in `webapp/javascript/menuLinks.js` ends in `?isMenuPick=true`, for example `results56OpenTenSrchAction.do?isMenuPick=true`. `errors.jsp` also posts a hidden `isMenuPick=true`. Some e-mail and FTA deep links build URLs with `?isMenuPick=true&tabscreen=...&screen=...`.

When the parameter is present (any value):

1. `SilRequestProcessor.processPreprocess` → `clearWorkspace(request)`:
   - `SessionActionFormList.cleanFromSession` removes every session-scoped ActionForm that has been populated during this session, so every screen starts with a fresh form and fresh defaults.
   - `ResultsRequestProcessor.clearWorkspace` also removes session attribute `BECControlTagBean`.
   - This runs before Struts creates or populates the form.
2. `ResultsRequestProcessor.processActionPerform` → `ResultsBucket.clearBucket()`. The cross-screen "bucket" is cleared: opening id, SSU id, autoSearch, processRequest and so on.
3. `SilRequestProcessor.processActionPerform` → `NavigationStack.get(session).clear()`. The Back history is emptied, so the Back button is disabled on the landing screen.
4. `SilRequestProcessor.doRequest` also calls `clearWorkspace`. This is legacy and has the same effect.

`SearchRequest` and `SearchResponse` session keys are not explicitly cleared on a menu pick. In practice they are consumed immediately by the redirected-to screen.

#### 0.3 `SilAdapterAction` (SIL screens)

Struts paths `/sil21ClientSearch`, `/sil35SilvSysSrchAction`, `/sil52BgcSearchAction`, `/sil53ManagementUnitSearch`, `/sil54NurserySearch`, `/sil55RequestKeySearch`, `/sil56OpenTenSrchAction`, `/sil67ActivityCodeSearchAction` and `/sil99UserOrgDefaultAction` have `type="...SilAdapterAction"`. The real action class name is in a forward called `silPath`.

`SilAdapterAction.execute` works as follows:

- If `form.getUserAction()` equals (ignoring case) `back`, it returns `new ActionForward("/backAction.do")`. This is a server-side forward to BackAction.
- Otherwise it instantiates `Class.forName(silPath)`, sets the servlet, and delegates `execute(mapping, form, ...)` with the same mapping. `mapping.getPath()` therefore stays the adapter path (for example `/sil21ClientSearch`), and that is the value used as `SearchResponse.searcher`.
- Exceptions are reported as `sil.web.exception.trace` ("System Exception {0} {1}.") and the `failure` forward is used.

The SIL001–004 actions are mapped directly, without the adapter.

#### 0.4 Back navigation: `/backAction` (BackAction / BackForm) and the NavigationStack

**Back button.** `<resultsTags:backButton/>` (class `sil/taglib/BackButton`) renders:

```html
<input type="button" name="Back" value="Back" onclick="parent.parent.frames['Content'].location = 'backAction.do'" class="buttonstyle" [disabled]>
```

It is `disabled` when `NavigationStack.getSize() <= 1`. Several search JSPs render it two or three times: in the criteria area, above the results when a `searchRequest` is present, and below the results.

**Navigation stack.** Class `sil/common/web/frame/NavigationStack`, stored in the session under `ca.bc.gov.mof.results.web.frame.NavigationStack`.

- After every action (`SilRequestProcessor.processActionPerform`), a `NavigationStackNode(mapping, form, request)` is pushed, unless:
  - the request has a `noStack` parameter, or
  - the form is a `BackForm` or `PagerForm`.
- If the top node already points to the same `mapping.getPath()+".do"`, the top node is updated instead of a new one being pushed.
- A node keeps:
  - `forward` (the action `.do` path),
  - `formKey` and a reference to the live session form,
  - a clone of the form's DataBean (not used on restore),
  - the last `userAction`,
  - a clone of the session `Bucket`,
  - the pager offset (`form.getPagerOffset("pager")`),
  - focus info (`elementNameToFocusOn`, `valueOfElementToFocusOn`, `formNumberToFocusOn`).
- Stack depth is limited by the context param `navigation-stack-limit` = **6** (web.xml). The oldest entries are dropped.

**BackAction.execute:**

1. Unless `reload=true` (BackForm property; global forward `backActionReload` = `/backAction.do?reload=true`), it pops the top node. `pop()` also resets that node's form `userAction` to `""`.
2. It peeks the new top node. If there is one, it builds the forward from the backAction mapping forward whose name equals the node path minus `/` and `.do`. Those mappings are all `redirect="true"`, and the list covers every SIL/RESULTS screen. If no forward exists, it uses `new ActionForward(node.getForward())`. It then appends `?reloading=true&userAction=&submitAction=`.
3. `node.updateSession(request)`:
   - puts the node's form back into the session under its key;
   - restores pager offset and focus fields onto the form;
   - removes any session `SearchRequest`;
   - if the node holds a `searchRequest`, sets it back on the form. In current code the node's `searchRequest` is never set (that line is commented out), so this is a no-op.
   - The DataBean clone is **not** restored (commented out, per a 2008 note), so the form shows whatever it currently holds.
4. If the stack is empty after the pop, `af` is null and the response is empty.
5. Exceptions go to `sil.web.exception.trace`.

**Effect on search screens.** Back re-executes the previous screen's action with an empty `userAction`. The search screens display their session criteria and results again, on the same results page (pager offset restored).

**SilAdapter `back`.** A SIL screen that receives `userAction=Back` is diverted to `/backAction.do` (0.3).

**Security.** `BACKACTION` and `BACKACTION/Back` are granted to VIEW, RPT, UPD, DECL, APPR and ADMIN. PREV, PVIEW and PUPD are not granted.

#### 0.5 Paging: `/pagerAction` (PagerAction / PagerForm) and the pager tags

All search screens in this section use the same result paging.

**Page size.** `header.jsp` declares `<%! int maxRecords = 50; %>`, and every search JSP uses `<pg:pager maxPageItems="<%= maxRecords %>">`. The page size is therefore **50 rows**.

| Constant (`header.jsp`) | Value |
|---|---|
| `resultPageString` | `"Result Pages:"` |
| `prevString` | `"[Prev]"` |
| `nextString` | `"[Next]"` |

Other defaults (`SilPager` constructor): `maxIndexPages=10`, `isOffset=false`, `id="pager"`.

**Index rendering.** Each search JSP renders this block twice: once loose inside the `<table>`, which the browser hoists above or beside the table, and once in a final full-width row.

```
<div align=right>Result Pages: [Prev] 1 2 *3* 4 [Next]</div>
```

- `[Prev]` and `[Next]` only appear when there is a previous or next page.
- The current page number is bold and not a link.
- Up to 10 page numbers are shown.
- The block shows `Result Pages: 1` even when there is only one page.

**Links.** The `pg:pager` tag class is `sil/taglib/SilPager` (extends jsptags `PagerTag`). It forces the link URL to:

```
pagerAction.do?forward=<last path segment of the current request URI>&pager.offset=<n>
```

The request URI is the forwarded JSP, for example `/sil56OpenTenSrch.jsp`.

**`PagerAction.execute`.** It peeks the NavigationStack top node, sets `node.pagerOffset` and that node form's `setPagerOffset("pager", offset)`, and returns `new ActionForward(request.getParameter("forward"))`. This is a server-side forward straight to the JSP; the search action is not re-run. Because `PagerForm` is excluded from the stack, paging does not add Back entries.

**Offset source and reset.** `SilPager.doStartTag` reads the offset from the NavigationStack top node's form, not from the request. `SilRequestProcessor.processActionPerform` resets the pager offset to `0` whenever `userAction` is `SEARCH` or `GO` (case-insensitive), so a new search always starts on page 1.

**Row counter.** Each search JSP prints `<b>N</b> rows returned` (SIL002 adds plural handling: "row"/"rows") above the grid. N is the total size, not the page size.

**VCR control** (other screens, documented once here). Tag `pg:vcrNavigator` → `results/web/taglib/ResultsVCRNavigatorTag` renders four buttons named `VCR`:

| Button | Goes to |
|---|---|
| `\|<` | `...&userAction=first` |
| `<` | `...&userAction=prev` |
| `>` | `...&userAction=next` |
| `>\|` | `...&userAction=last` |

- `|<` and `<` are disabled when there is no previous page; `>` and `>|` when there is no next page.
- It is used with `maxPageItems="1"` or `"4"` to step through tombstone records on 305/310/311/312/314/325/321/510. It is not used on the search screens here.

**Security.** `PAGERACTION` plus `PAGERACTION/<,>,>|,|<,first,prev,next,last` are granted to VIEW, RPT, UPD, DECL, APPR and ADMIN only. Plain index links send no `userAction`, so only `PAGERACTION` is checked.

> Note: the `forward` parameter is taken verbatim from the request (an open server-side forward). A port should page client-side or server-side with an explicit page number.

#### 0.6 Common field widgets and validators used by the search screens

**Client field** (`Sil30ValidatingClientDisplayField`, properties `clientDisplayField.id` (maxlength 8) and `clientDisplayField.locationCode` (maxlength 2)). It is backed by the bean's client number and location. Validation runs on `Search`; labels are `"Client"` and `"Client Location"`.

| Condition | Key | Text |
|---|---|---|
| Both blank | | OK |
| Id = `-1` and no location | `sil.web.error.field.client.invalid2` | "Client Number not found for Client Location." |
| Location given, no client | `sil.web.error.client_number_mandatory_when_location` | "Client is mandatory for Client Location when location is provided." |
| Location given but `CodesManager.lookup("ca.bc.gov.mof.sil.lookup.clientlocation", {id, locn})` false (`SIL_30_CLIENT_V002.GET_LOCATION`) | `sil.web.error.field.code.invalid` | "Client not found for Client Location." |
| Exception | `sil.web.exception.trace` | |

**Opening number** (4 text boxes, maxlength 4/3/3/4).

`OpeningValidator(form, f1, f2, f3, f4, "Opening", partialInd=true, requiredInd=false)`:

- **Left-to-right entry.** Part 2 needs part 1; part 3 needs parts 1 and 2; part 4 needs parts 1, 2 and 3. Otherwise `sil.error.usr.opening.partial.entry` "The Opening must be entered in a left to right fashion."
- **Mapsheet grid.** Must be one of 82, 83, 92, 93, 94, 102, 103, 104, 105, 114 (with leading space or zero tolerated). Otherwise `sil.error.usr.invalid.value` "Invalid Mapsheet Grid."
- **Mapsheet letter.** Must be A–P or W. Otherwise "Invalid Mapsheet Letter."
- **Mapsheet square (part 2).**
  - If it starts with A–H or W (NTG), it must be 00–16. Otherwise "Invalid NTG Code."
  - Otherwise it must be numeric 0–101. Otherwise "Invalid BCGS Number." Non-numeric gives `sil.error.usr.invalid.bcgs.format` "Invalid BCGS format."
- **Part 3** (only when parts 3 and 4 are both entered). It must be `q.s`, where q is 0–4 and s is 0–4. Otherwise "Invalid Mapsheet Quadrant." or "Invalid Mapsheet Subquadrant."
- **Part 4.** Must be alphanumeric or blank. Otherwise "Invalid Opening Number."

`forceFormats` on Search uses `sil/common/business/Opening`:

| Part | Formatting |
|---|---|
| 1 | Upper-cased, left-padded with spaces to 4 |
| 2 | Upper-cased, left-padded with `0` to 3 |
| 3 | Defaults to `0.0` when blank and parts 1, 2 and 4 are filled |
| 4 | Trimmed; `0000` becomes blank; leading zeros and spaces replaced by spaces; left-padded with spaces to 4 |

**Dates.** `BodyTag:popCal` (`ResultsCalendarTag`) is a text box (size 10, maxlength 10) plus a calendar icon (format `yyyy-MM-dd`).

| Validator | Key | Text |
|---|---|---|
| `DateValidator` | `sil.error.usr.date.format.general` | "{0} must be a valid date in the format YYYY-MM-DD." |
| | `sil.error.usr.date.invalid.year` / `.month` / `.day` | "{0} has an invalid year/month/day." |
| `DateRangeCompareValidator` | `sil.error.usr.field.lessthanequal` | "{0} must be less than or equal to {1}." |
| | `sil.error.usr.date.compare.required` | "{0} must be entered if {1} is entered." (when only one side is given and the validator requires both) |
| Year range validators (`ResultsDateYearValidator` or inline) | `sil.error.usr.field.range` | "{0} field must be in the range [1900,2050]." |

**Validation framework.** `FormValidator` keys validators by `userAction`, lower-cased. All validators for the action run, and each validator or chain adds at most one error, so several errors can show together. `DBEntryForm.validate` calls `forceFormats()` first. Errors return the `input` JSP.

**Missing bundle keys.** These keys are referenced in code but have **no text** in `ApplicationResources.properties` or `errors.properties`: `sil.error.usr.required.field`, `results.web.error.usr.required.field`, `sil.web.error.usr.searchempty`, `spar.web.error.usr.searchempty`, `sil.web.error.criteria`. Struts will show a null or `???key???` message.

#### 0.7 Authorization notes common to all search screens

**WebADE action name.** It is `UPPER(struts path)` + `/` + request param `userAction`, when that param is present (`SilRequestProcessor.authorizeUserAction`).

- Header search forms contain `<input type=hidden name=submitAction>`. For those forms, `ButtonTag` adds `onclick="onClickDisableAllButtons(this)"`. That copies the button value into `submitAction`, disables all `userAction` and `Back` buttons, and calls `form.submit()`. The **`userAction` request parameter is therefore normally absent**, and only the base action name (for example `RESULTS56OPENTENSRCHACTION`) is checked.
- `SilForm.setSubmitAction` copies `submitAction` into `userAction` server-side.
- Forms without a `submitAction` field submit `userAction=<button value>` normally, and the button-level name is checked. Examples: SIL21 header and row forms, row forms on 105 (normal mode), 110, 120, 125, 35 and 67.
- Magnifier links use `setSubmit('searchX')`, which sends only `submitAction`, so only the base action is checked.

**On authorization failure.** `sil.web.error.usr.not-authorized` "User {0} not authorized for {1}." is added. `processActionPerform` then forwards to `/errors.jsp`, because authorization errors are critical.

**Role grants from the matrix.** For **every** search screen in this section (SIL56 via both paths, RESULTS105/110/120/125, SIL21/35/52/67, SIL001–004, PAGER, BACK), each base action and every listed button is granted to **VIEW, RPT, UPD, DECL, APPR and ADMIN**. None is granted to **PREV, PVIEW or PUPD**. Exceptions are listed per screen: SIL99 differs, and SIL98 is absent.

No search screen has in-code role checks beyond the "ministry vs licensee" client defaulting and locking described per screen.

#### 0.8 PL/SQL patterns shared by the opening-based searches (56/105/110)

- **Dynamic SQL.** Criteria are concatenated into a dynamic `SELECT DISTINCT`. Single quotes are doubled for most text criteria. A user-typed `%` or `_` acts as a LIKE wildcard where LIKE is used.
- **Prime licence.** The tenure columns shown come from the *prime* `cut_block_open_admin` row (`opening_prime_licence_ind='Y'`). Tenure criteria are matched against **any** `cut_block_open_admin` row of the opening (alias `cboa`).
- **Client filter.** It matches the client as licensee (`forest_file_client` type `A`), obligation holder (`cut_block_client` type `O`) or type `R` client, using `COALESCE(cbcr.client_number, cbco.client_number, ffca.client_number) = :client`, and the same for location when a location is given.
- **"Include Other Viewable Categories"** (`p_include_all_p87_ind='Y'`). It adds a `UNION` of the same query restricted to openings whose category/status is viewable in `OPEN_VIEWABLE_CATEGORY` (`viewable_ind='Y'` for the status, or for a null status).
  - The Open Category criterion is appended to the main WHERE **after** the union text is built, so the union part ignores the chosen category.
  - The client WHERE in 56/110 is appended **before** the union, so the union also ignores the client filter there. In 105 the client predicate is also added after the union is built, so the union ignores it as well.
  - Checkbox default is unchecked. `reset()` sets `N` when the parameter is absent.

---

### SIL56 Opening Tenure Search

**JSP:** `sil56OpenTenSrch.jsp` (includes `header.jsp`, `checkError.jsp`, `footer.jsp`). Title "SIL56 - Opening Tenure Search". Help link: `.../Search_Screens/Search_Screens_-_SIL56_-_Opening_Tenure_Search.htm`.

**Struts mappings.** Both use form `sil56OpenTenSrchForm` (`sil/common/web/form/Sil56OpenTenSrchForm`, extends `SilForm`), scope session, `validate=true`, input `/sil56OpenTenSrch.jsp`.

1. `/sil56OpenTenSrchAction`: `SilAdapterAction` → `silPath` = `sil/common/web/action/Sil56OpenTenSrchAction`. Forwards:
   - `success` / `failure` → JSP
   - `searchClient` → `/sil21ClientSearch.do`
   - return forwards `results105ActivitySearchAction`, `results110StdUnitSrchAction`, `inboxSearch`, `results301OpeningInquiry`
2. `/results56OpenTenSrchAction`: `results/web/action/Results56OpenTenSrchAction` (extends `Sil56OpenTenSrchAction`). Forwards:
   - `success` / `failure` → JSP
   - `searchClient`
   - return forwards for every caller: `inboxSearch`, `results105ActivitySearchAction`, `results108FRPAAppAction`, `results110StdUnitSrchAction`, `results201InboxSrchAction`, `results301OpeningInquiryAction`, `results305MultiTenureAction`, `results310StockingStdsAction`, `results313StdsHistoryAction`, `results315ActivitiesAction`, `results316DisturbRsltsAction`, `results317MntActRsltsAction`, `results320ForestCovSummAction`, `results321OpenForestCovAction`, `results321OpenForestCovEditAction`, `results325MilestonesAction`, `results329ForestCoverHistAction`, `results330LandStatusAction`, `results345OpenAmalgAction`, `results335SpmapAction`, `results401AttachmentsAction`, `results521OpeningProjectsAction`, `results610EventTrackHistAction`

**Entry points:**

- Menu **Search > Opening Tenure Search** and **Event Tracking > Opening Tenure Search** → `results56OpenTenSrchAction.do?isMenuPick=true`
- Sub-search `searchTenure` from many opening screens (via `/results56...`)
- Sub-search `searchBlock` from 105/110 and `searchTenure` from 201 (via `/sil56...`)

**Note:** the JSP's header form and row forms always post to `/results56OpenTenSrchAction`, whichever path displayed the page. `Sil56OpenTenSrchAction` (the SIL path) is therefore only used for the first, empty-action render. All Search/Select/Details/History/Clear processing runs through `Results56OpenTenSrchAction`, and Select responses carry `searcher="/results56OpenTenSrchAction"`.

**Popups opened:** SIL21 Client Search (`searchClient`).

**Returns to:** the requestor on Select. Details goes to RESULTS301; History goes to RESULTS610.

#### Fields (criteria)

| Label | Property | Control | Req | Size / max | Format | Source | Read-only / hidden | Notes |
|---|---|---|---|---|---|---|---|---|
| Org Unit: | `dataBean.p_org_unit_no` | select (blank first) | N | | | `orgUnitCodes` = `CodesManager.getExtCodes("sil.lookup.districtOrgUnitCode")` → `SIL_CODE_LISTS_V002.GET_DISTRICT_ORG_UNIT_CODE`; value `code`, label `extDescription` | | Default for ministry users (form's `getIsMinistryUser()`): `user.getUser_org_unit()`. For `ResultsUser` this is the WebADE selected organization code. |
| Client: (number) | `clientDisplayField.id` → `p_client_number` | text | N | 8/8 | | | `readonly` + `disabled` when JSP `user.isMinistryUser` is false. Disabled, so not posted; the session value stays. | Licensee default: `user.getUser_client()`. |
| Client: (location) | `clientDisplayField.locationCode` → `p_client_locn_code` | text | N | 2/2 | | | Always editable | |
| (magnifier) | `javascript:setSubmit('searchClient')` | link/img | | | | SIL21 | | |
| Name: | `dataBean.p_client_name` | display (`bean:write`) | | | | `SIL_GET_CLIENT_NAME` (defaults); the package returns it | | Cleared on Search if no client number. |
| Opening: | `dataBean.p_opening_number_1..4` | 4 text | N | 4/4, 3/3, 3/3, 4/4 | mapsheet | | | See 0.6. |
| Licence No: | `dataBean.p_forest_file_id` | text | N | 6/6 | upper-cased | | | LIKE `'X%'` (prefix). |
| Opening Id: | `dataBean.p_opening_id` | text | N | 10/10 | integer (long allowed) | | | If entered, all other criteria are ignored (see search specifics). |
| Licensee Opening Id: | `dataBean.p_licensee_opening_id` | text | N | 30/30 | | | | `UPPER(col) LIKE '%X%'` (contains). |
| CP: | `dataBean.p_cutting_permit_id` | text | N | size 5 / max 3 | upper | | | Exact. |
| Timber Mark: | `dataBean.p_timber_mark` | text | N | size 8 / max 6 | upper | | | Exact. |
| Block: | `dataBean.p_cut_block_id` | text | N | 10/10 | upper | | | LIKE `'%X%'` (contains). |
| Block Status: | `dataBean.p_block_status_st` | select | N | | | `sil.lookup.blockStatus` (`SIL_CODE_LISTS_V002.GET_BLOCK_STATUS`); value `extCode`, label `extCodeDescription` | | |
| Open Category: | `dataBean.p_open_category_code` | select | N | | | `sil.lookup.openCategory` (`GET_OPEN_CATEGORY`); `extCode` / `extCodeDescription` | | |
| Status: | `dataBean.p_opening_status_code` | select | N | | | `sil.lookup.openingStatus` (`GET_OPENING_STATUS`); `code` / `extCodeDescription` | | |
| Date Type: | `dataBean.p_date_type` | select | N | | | Fixed values: blank, `Disturbance`, `Regen Delay`, `Free Growing`, `Update` | | |
| From (YYYY-MM-DD): | form `date_from` | popCal | cond. | 10 | yyyy-MM-dd | | | `setDates()` copies it into the bean field for the date type (see below). |
| To: | form `date_to` | popCal | cond. | 10 | yyyy-MM-dd | | | |
| Sort By: | `dataBean.p_sort_by` | radio | | | | `O` "Opening", `L` "Licence Number" | | Default `O` (`setSorts()`). |
| Include Other Viewable Categories: | `dataBean.p_include_all_p87_ind` | checkbox, value `Y` | | | | | | Unchecked → `N`. |
| hidden | `submitAction` | hidden | | | | | | |

`setDates()` runs in `initFromRequest`. It maps `date_from` and `date_to` to one pair of bean fields and blanks the others:

| Date Type | Bean fields set |
|---|---|
| `Disturbance` | `p_dist_start_date` / `p_dist_end_date` |
| `Regen Delay` | `p_due_late_date_from` / `p_due_late_date_to` |
| `Free Growing` | `p_fg_due_early_date` / `p_fg_due_late_date` |
| `Update` | `p_update_date_from` / `p_update_date_to` |

#### Result grid (shown when `dataBean.itemsExist != N`)

`"<N> rows returned"`, then these columns:

| Column | Property |
|---|---|
| Licence Number | `forest_file_id` |
| CP | `cutting_permit_id` |
| Timber Mark | `timber_mark` |
| Cut Block | `cut_block_id` |
| Opening | `opening_number`. Formatted by the package as `LPAD(grid,3)||letter||' '||LPAD(square,3,'0')||' '||quad||'.'||subquad||' '||opening_number` (no `.` when quad is null) |
| Harvest Area(ha) | `disturbance_gross_area` (right-aligned) |
| Category | `open_category` |
| Open Status | `open_status` |
| Amend | `amendment_ind` |
| Opening ID | `opening_id` |
| Licensee Opening Ref ID | `licensee_opening_id` |

Then the row buttons: Details, Select (only when `searchRequest` is present) and History. Rows alternate CSS `lineone`/`linetwo`. Each row is a form posting to `results56OpenTenSrchAction` with hidden `selectedIndex` and `submitAction`.

#### Buttons / actions

| Label | userAction | What it does | Enabled / visible | Roles |
|---|---|---|---|---|
| Search | `Search` | Validators; `forceFormats` (clears items, formats the opening, upper-cases file/CP/TM/block); `Results56...` sets `resultsBucket.resultsScreen` (unused); `Sil56OpenTenSrchAction.handleGet` → `RESULTS_56_OPEN_TEN_SRCH_V002.MAINLINE` `P_ACTION='GET'`. If an opening id is entered, it adds the confirmation "Opening ID was entered, all other criteria have been ignored." (`sil.web.warning.search.criteria.ignored.opening`). With zero rows: `sil.web.error.usr.noRecord` "No records found." (confirmation). | Always | all six standard roles (0.7) |
| Clear | `Clear` | `forceFormats` blanks the dates; `formBean.clear()` → new bean, client field cleared, `setDefaults()` (sort O; ministry → default org unit; licensee → own client id + name; the location is **not** re-defaulted) | Always | same |
| (magnifier) Client | `searchClient` (via submitAction) | `requestSearch("searchClient", clone, session, "sil56OpenTenSrch", mapping)` → SIL21. Return-forward name `sil56OpenTenSrch` is declared on SIL21 and redirects to `/sil56OpenTenSrchAction.do`. | Always | base action |
| Details (row) | `Details` | Bucket: `p_processRequest="/results56OpenTenSrchAction"`, `p_opening_id=row.opening_id`, `autoSearch="autoSearch"` → forward `results301OpeningInquiryAction` (redirect). RESULTS301 auto-loads the opening. | Every row | same |
| Select (row) | `Select` | `createSearchResponse(form, row (Sil56OpenTenSrchBean), ...)` → returns to the requestor | Only when `searchRequest` is present | same |
| History (row) | `History` | Bucket: `p_processRequest`, `p_event_tracking_type="O"`, `p_opening_id` → `response.sendRedirect("results610EventTrackHistAction.do")` | Every row | same (`RESULTS56OPENTENSRCHACTION/History`; no SIL56 equivalent) |
| Back | (button) | `backAction.do` | Disabled if stack ≤ 1 | BACKACTION |
| Pager | | 0.5 | | PAGERACTION |
| `back` (`userAction=back`) | | `createSearchResponse` with an empty bean (unreachable from the UI) | | |

Returned client from SIL21 (`processClientSearchResults`):

- **Licensee.** Accepted only if the user has no client or the returned client number equals the user's client (numeric compare). It then sets name, id and location.
- **Ministry.** Always set.

#### Client-side validation

None beyond the `onClickDisableAllButtons` double-submit guard (0.7). No confirms.

#### Server-side validation (`userAction=Search`, in this order)

1. Client field (0.6).
2. `OpeningValidator` (0.6).
3. **searchCriteria.** At least one of: any opening part, opening id, licensee opening id, timber mark, licence no, or (date type set **and** from or to date). Otherwise `results.web.error.user.searchCriteriaRequired` with {0} = "Opening, Licence No, Timber Mark, Date Type & Date Range, Opening ID or Licensee Opening ID". Resulting text: "If one of Opening, Licence No, Timber Mark, Date Type & Date Range, Opening ID or Licensee Opening ID is not included, then a minimum of two criteria must be entered." Despite the wording, the code requires ≥1 of these criteria and does not count any others. **Port:** the message reads "At least one of {0} must be entered." (register M5) and the page guidance states the same rule, so users need not search to find out.
4. Opening Id integer (Long allowed): `sil.error.usr.numeric.int.type` "Opening Id must be an integer."
5. Year range 1900–2050 on To/From: `sil.error.usr.field.range` "Date To Year field must be in the range [1900,2050]." (and "Date From Year ...").
6. `DateValidator`s on the 8 date bean fields. Labels are "Date From"/"Date To", or "Update Date From"/"Update Date To".
7. `DateRangeCompareValidator` From ≤ To for each pair: "Date From must be less than or equal to Date To." (Update pair: "Update Date From must be ...").
8. **dateTypeValidator.** `sil.error.usr.mandatory` "{0} must be entered when {1} is {2}.":
   - no type + from → "Date Type must be entered when Date From is entered."
   - no type + to → "Date Type must be entered when Date To is entered."
   - type set and either date missing → "Date From / To must be entered when Date Type is entered."

PL/SQL: no validation errors. An unknown action gives `sil.web.usr.database.invalid.function:SIL_56_OPEN_TEN_SRCH.MAINLINE,<action>` ("Unknown database action - {0}.").

#### Security / role gating

- WebADE: see 0.7.
- **Ministry vs licensee.** The JSP uses `ResultsUser.isMinistryUser`: org units > 0 **or** no client locations. The form's `getIsMinistryUser()` uses a different rule: client locations > 0 ⇒ licensee (BCTS-style users treated as licensee), else org units > 0 ⇒ ministry. A user with both an org unit and a client is defaulted as a licensee (client filled, org unit not defaulted) but sees an **editable** client field.

#### Data access

- `BasicStore("ca.bc.gov.mof", userid, "results56OpenTenSrchAction").get(bean)` with packagemap `Sil56OpenTenSrchBean` → `pkgdefinitions/sil/Sil56OpenTenSrch`.
- Package `RESULTS_56_OPEN_TEN_SRCH_V002`, procedure `MAINLINE`. Source: `database/ddl/pkg/RESULTS_56_OPEN_TEN_SRCH_V200.PKS`, which creates `results_56_open_ten_srch_v002`. Identical logic is in `RESULTS_56_OPEN_TEN_SRCH.PKS`.
- Parameters (all IN OUT, positional from `getKeyValues()`): `P_ACTION`, `P_ORG_UNIT_NO`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE`, `P_CLIENT_NAME`, `P_OPENING_NUMBER_1..4`, `P_FOREST_FILE_ID`, `P_OPENING_ID`, `P_LICENSEE_OPENING_ID`, `P_CUTTING_PERMIT_ID`, `P_TIMBER_MARK`, `P_CUT_BLOCK_ID`, `P_BLOCK_STATUS_ST`, `P_OPEN_CATEGORY_CODE`, `P_OPENING_STATUS_CODE`, `P_DATE_TYPE`, `P_DIST_START_DATE`, `P_DIST_END_DATE`, `P_DUE_LATE_DATE_FROM`, `P_DUE_LATE_DATE_TO`, `P_FG_DUE_EARLY_DATE`, `P_FG_DUE_LATE_DATE`, `P_UPDATE_DATE_FROM`, `P_UPDATE_DATE_TO`, `P_INCLUDE_ALL_P87_IND`, `P_SORT_BY`, `P_ERROR_MESSAGE`, `P_RESULTS` (cursor).
- Cursor columns: `forest_file_id`, `cutting_permit_id`, `timber_mark`, `cut_block_id`, `opening` (formatted), `disturbance_gross_area`, `open_category_code`, `opening_status_code`, `amendment_ind`, `opening_id`, `licensee_opening_id`.
- Defaults also call `SilGetClientNameBean` → function `SIL_GET_CLIENT_NAME` (`BasicStore` action `POPULATE_FORM`).

#### Search specifics

**Opening ID path.** If Opening ID is entered, only `op.opening_id = :id` is applied, plus the client WHERE if `p_user_client_number` is set. A `UNION` adds a row for a **deleted** opening found in `RESULTS_AUDIT_EVENT` (`results_audit_action_code='DEL'` and `description LIKE 'Opening is deleted%'`). That row has only `opening_id` and area `0`; all other columns are null.

**Otherwise these filters apply:**

- `op.admin_district_no = org unit`
- block status: joins `cut_block` (only when no opening id)
- opening status
- opening parts: grid = first 3 chars of part 1, letter = last char; square; quad = first char of part 3, subquad = last char; number exact
- licence prefix LIKE
- CP exact
- timber mark exact
- block contains LIKE
- licensee opening id contains, case-insensitive
- date filters:
  - **Disturbance:** `cboa.disturbance_start_date BETWEEN from AND to`
  - **Regen Delay:** `stocking_milestone` type `RG`, `due_late_date BETWEEN` (non-null)
  - **Free Growing:** type `FG`, `due_early_date` **or** `due_late_date BETWEEN`
  - **Update:** `op.update_timestamp BETWEEN from 00:00:00 AND to 23:59:59`
- open category (main query only)
- "Include other viewable categories" union (0.8)

**Client restriction.** The client WHERE is applied when `p_user_client_number` is not null **or** no opening id is entered. The package also forces `p_client_number := p_user_client_number` when the latter is set.

> **Gap:** the Java never sets `p_user_client_number` on this screen (the code that did is commented out). A licensee who types an **Opening ID** therefore gets **no client restriction**, while every other search is restricted only through the locked client field.

**Sort.** `L` → `ORDER BY 1` (licence); otherwise `ORDER BY 5` (formatted opening string).

**Results handling.**

- Paging: 50 per page (0.5).
- No export or print.
- Rows link to Details (RESULTS301), History (RESULTS610) and Select (requestor).

#### Notes / unclear items

- The doc (tech spec v4.35) lists **Block** and "Disturbance Date" as qualifying minimum criteria. The code does not count Block, and accepts any date type with a date. The doc also names the package `SIL_56_Open_Ten_Srch`; the code calls `RESULTS_56_OPEN_TEN_SRCH_V002`.
- The commented-out code in `Results56OpenTenSrchAction` was meant to clear results when SIL56 is re-entered from itself. As a result, previous results remain visible when SIL56 is reached by Back or a sub-search redirect.
- Unclear: whether `ResultsUser.getUser_org_unit()` (WebADE `OrganizationCode`) equals the `code` values of `sil.lookup.districtOrgUnitCode`. If not, the org-unit default will not preselect.

---

### RESULTS105 Activity Search (and "Activity Search and Select")

**JSP:** `results105ActivitySearch.jsp`. Body `onload="selection()"`. Title is "RESULTS105 - Activity Search" when `p_silviculture_project_id` is blank, otherwise "RESULTS105 - Activity Search and Select".

**Struts:** `/results105ActivitySearchAction` → `results/web/action/Results105ActivitySearchAction` (extends `ResultsAction`). Form `results105ActivitySearchForm` (`Results105ActivitySearchForm` extends `ResultsForm`), session scope, `validate=true`, input JSP.

| Forward | Target |
|---|---|
| `success` / `failure` | JSP |
| `searchClient` | `/sil21ClientSearch.do` |
| `searchMethod` | `/sil67ActivityCodeSearchAction.do` |
| `searchBlock` | `/sil56OpenTenSrchAction.do` |
| `searchProjectId` | `/results520ProjectsSearchAction.do` |
| `Select` | `/results525MaintainProjectAction.do` |
| `results315ActivitiesAction` | `/results315ActivitiesAction.do` |
| `results317MntActRsltsAction` | `/results317MntActRsltsAction.do` |

All are redirects.

**FieldManager:** `biz/Results105FieldManager`.

- `getEnableOrgUnit()` is false when `p_silviculture_project_id` has a value.
- `getDefaultOrgUnit()` returns `user.getUser_org_unit()` only when `user.getUser_org_level()=="D"` (district, from function `SIL_GET_ORG_LEVEL`); otherwise blank.

**Entry points:**

- Menu **Search > Activity Search** (`?isMenuPick=true`)
- From RESULTS525 Maintain Project button **Add Activity**: `SearchRequest` with requestor `results525MaintainProjectAction` and `searchState[0]` = `ProjectBean`. This gives **Search and Select mode**.
- Back-link forward from 315

**Popups:** SIL21 (client), SIL67 (method), SIL56 (block), RESULTS520 (project id).

#### Modes

- **Normal** (`p_silviculture_project_id` blank): standard search. Details goes to RESULTS315 Activities.
- **Search and Select** (arrived from 525). On `userAction=""` with a `SearchRequest` from `results525MaintainProjectAction`, `processMaintainProjectRequest`:
  1. calls `clear()`;
  2. sets `p_silviculture_project_id = ProjectBean.silvProjectId`, `p_org_unit = ProjectBean.orgUnitNum`, `p_silv_base_code = ProjectBean.silvBaseCode`;
  3. calls `setDefaults()`. In this mode that sets Activity Status `U` and Results Ind `P`, and does not override the org unit.

  The Org Unit select is then **disabled**. The results grid gains a checkbox column and Select/Clear buttons.

#### Fields

| Label | Property | Control | Req | Size / max | Source | Read-only / hidden | Notes |
|---|---|---|---|---|---|---|---|
| Org Unit: | `dataBean.p_org_unit` | select, `onchange="setSubmit('Select ORG')"` | N (see criteria) | | `sil.lookup.districtOrgUnitCode`; value `extCode`, label `extDescription` | `disabled` when `!fieldManager.getEnableOrgUnit()` | Default `fieldManager.getDefaultOrgUnit()` (normal mode). |
| Admin Zone: | `dataBean.p_dist_admin_zone` | select | N | | `adminZoneDropDown` = admin zones of the selected org unit (`ResultsCodesManager.getAdminZones().adminZones`, a map of district → `ExtCodeBean` list); value `extCode`, label `extCodeDescription` | | Refiltered on `Select ORG`, after Search, and on `""`. Only applied in SQL when Org Unit is set. |
| Client: | `clientDisplayField.id` | text | N | size 10 / max 8 | | `disabled` when `!user.getIsMinistryUser()` | Default `user.getUser_client()` (also sets `p_user_client_number`). |
| (location) | `clientDisplayField.locationCode` | text | N | 2/2 | | | |
| (magnifier) | `setSubmit('searchClient')` | | | | SIL21 | | |
| Name: | `dataBean.p_client_name` | display | | | | | |
| Base: | `dataBean.p_silv_base_code` | select | N | | `results.lookup.baseCodes`; `code` / `extCodeDescription` | | Default blank (normal); the project's base (select mode). |
| Technique: | `dataBean.p_silv_technique_code` | select | N | | `results.lookup.techniqueCodes` | | |
| Method: | `dataBean.p_silv_method_code` | select + magnifier `setSubmit('searchMethod')` | N | | `results.lookup.methodCodes`; SIL67 | | SIL67 return sets technique, method and base (blank if absent). |
| Project ID: | `dataBean.p_project_id` | text + magnifier `setSubmitTarget('searchProjectId','Content')` | N | 13/13 | RESULTS520 | | Format `PL2006DAB0004`; upper-cased. 520 return sets `p_project_id = ProjectBean.searchProjectId`. |
| Activity Status: | `dataBean.p_activity_status_ind` | radio U "Unassigned" / A "Assigned" / B "Both" | | | | | Default `B` (normal), `U` (select mode). |
| Results Indicator: | `dataBean.p_results_ind` | radio R "Results" / P "Planned" / B "Both" | | | | | Default `R` (normal; `setSorts` also sets R), `P` (select mode). |
| Date Range: (YYYY-MM-DD) | `dataBean.p_plan_comp_date_from` / `_to` | 2 popCal | N | 10 | | | Applied to completion and/or planned date depending on Results Indicator. |
| Funding Source: | `dataBean.p_act_fund_srce_code` | select | N | | `results.lookup.silvFundSrceCodes` | | Matches `atu.silv_fund_srce_code` only. |
| Opening: | `dataBean.p_opening_part_1..4` | 4 text | N | 4/3/3/4 | | | 0.6 |
| Licence No: | `dataBean.p_licensee_no` | text | N | 6/6 | | | Upper; LIKE `'%X%'` (contains). |
| Opening ID: | `dataBean.p_opening_id` | text (right-aligned) | N | 10/10 | | | Integer. |
| Licensee Opening ID: | `dataBean.p_licensee_opening_id` | text | N | 30/30 | | | Upper-cased in Java; SQL `op.licensee_opening_id LIKE '%X%'` is **case-sensitive** against mixed-case data. |
| Cutting Permit: | `dataBean.p_cutting_permit` | text | N | 3/3 | | | Upper; exact. |
| Timber Mark: | `dataBean.p_timber_mark` | text | N | 6/6 | | | Upper; LIKE `'X%'` (prefix). |
| Block: | `dataBean.p_cut_block_id` | text + magnifier `setSubmit('searchBlock')` | N | 10/10 | SIL56 | | Upper; exact. See note on the block return. |
| Opening Category: | `dataBean.p_open_category_code` | select | N | | `results.lookup.categoryCodes` | | |
| Intra-agency No: | `dataBean.p_fia_project_id` | text | N | 10/10 | | | Integer ("Intra-agency No"). |
| Sort By: | `dataBean.p_sort` | radio O "Opening" / L "Licence Number" | | | | | Default `O`. |
| Include Other Viewable Categories: | `dataBean.p_include_all_p87_ind` | checkbox | | | | | 0.8 |
| hidden | `submitAction`, `saveSelection` | | | | | | `saveSelection` = comma list of checked ATU ids (select mode, preserved across Details). |

#### Result grid, normal mode

| Column | Property |
|---|---|
| Opening | `opening_disp` |
| Licence Number | `forest_file_id` |
| CP | `cutting_permit_id` |
| Timber Mark | `timber_mark` |
| Cut Block | `cut_block_id` |
| Activity ID | `activity_treatment_unit_id` |
| Activity Base | `silv_base_code` |
| Activity Tech | `silv_technique_code` (actual if `results_ind='Y'`, else planned) |
| Activity Method | `silv_method_code` (same rule) |
| Intra-agency No | `fia_project_id` |
| Opening Cat. | `open_category_code` |

Per-row button: **Details**.

#### Result grid, select mode

| Column | Property |
|---|---|
| (checkbox) | `selectActivity` |
| Opening | `opening_disp` |
| License Number | `forest_file_id` |
| CP | `cutting_permit_id` |
| Mark | `timber_mark` |
| Cut Block | `cut_block_id` |
| Activity Base / Tech / Method | as above |
| Project ID | `project_id` = `results_silviculture_project.build_project_id(base, fiscal_year, org_unit_code, sequence)` |
| Project Status | `silv_project_status_code` |
| Opening Cat. | `open_category_code` |
| Comp. Date | `completion_date` = `NVL(atu_completion_date, planned_date)` as text |
| Rslt | `results_ind` |
| Admin Zone | `dist_admin_zone` |
| Fund Src | `silv_fund_srce_code` = `NVL(actual, planned)` |

Each row also carries hidden `silviculture_project_id` and `activity_treatment_unit_id`, and a **Details** button. Below the grid, in its own form with hidden `selectList`: **Select** and **Clear** buttons, plus Back.

#### Buttons / actions

| Label | userAction | What it does | Enabled / visible | Roles |
|---|---|---|---|---|
| Search | `Search` | `clearSaveSelection()`; `handleGet` → `RESULTS_105_ACTIVITY_SEARCH.MAINLINE` `P_ACTION='GET'`. On success it refilters admin zones. With zero rows: `results.web.error.usr.noRecord` "No records found." (confirmation). | Always | standard six |
| Clear (header) | `Clear` | `clearSaveSelection()`. If a `searchRequest` is present: `clearSearch(searchState[0], requestor)` keeps the project id, org unit and base from the 525 `ProjectBean` and resets everything else to defaults. Otherwise `clear()` (new bean, admin zones emptied, client cleared, `setDefaults()`). | Always | same |
| Select ORG | `Select ORG` (onchange of Org Unit) | `setAdminZoneDropDown(filterAdminZones(p_org_unit))` | When the org unit is enabled | same |
| (magnifiers) | `searchClient` / `searchMethod` / `searchBlock` / `searchProjectId` | `requestSearch(action, clone, session, "results105ActivitySearchAction", mapping)`. `searchBlock` also sets `resultsBucket.resultsScreen`. | Always | base action |
| Details (normal row) | `Details` | `resultsBucket.p_processRequest="/results105ActivitySearchAction"`, `p_opening_id=row.opening_id` → forward `results315ActivitiesAction` | Every row | same |
| Details (select-mode row) | `Details` via JS `saveSelected(formNumber)` | JS collects checked ATU ids into `saveSelection`, then `setSubmitFormNum('Details', n)`. Server: because a `searchRequest` exists, `requestSearch("results317MntActRsltsAction", row.clone(), session, "results105ActivitySearchAction", mapping)` opens RESULTS317 with that activity. 317 reads `Results105ActivitySearchBean.opening_id` and `activity_treatment_unit_id`. | Every row | same |
| Select (select mode) | `Select` via JS `listSelected(formNumber)` | Server: `getActivitiesList()` (`p_activities_list = selectList`); `clearSaveSelection()`; `handleSelect` → `MAINLINE` `P_ACTION='ASSIGN_ACTIVITIES'` with `p_update_userid=user`; `resultsBucket.setProject(ProjectBean{silvProjectId})`; then **always** `return mapping.findForward("Select")` → RESULTS525 (errors are not shown, see notes) | Select mode, results exist | same |
| Clear (select mode, below grid) | `Clear` via JS `clearSelected(formNumber)` | JS unchecks every `selectActivity` checkbox. The `SAVE`-type button then also submits `Clear` (same server behaviour as header Clear). | Select mode | same |
| Back | | 0.4 | | |

#### Client-side validation (JS in the JSP)

- `selection()` (body onload) re-checks the boxes whose ATU id is in `saveSelection`.
- `saveSelected(n)` builds the comma list of checked ATU ids into `forms[n].saveSelection`, then calls `setSubmitFormNum('Details', n)`.
- `listSelected(n)`:
  - Builds the list of checked ATU ids.
  - If the list is empty, it shows `alert("At least one Activity must be selected in \norder to assign activities to a project")`.
  - Otherwise, for each selected ATU whose row `silviculture_project_id` is non-blank (already assigned to some project), it calls `confirmAssignActivity()`:
    `confirm("Some or all of the ATUs selected are assigned \nto another Project in Planned Status, do you wish to \nre-assign these ATUs to the current Project ?")`
    If confirmed, it submits `Select` with `selectList`. If cancelled, nothing is submitted.
  - If no selected row was pre-assigned, it submits `Select`.
  - Quirk: when the confirm is accepted, `setSubmitFormNum('Select')` is called twice (once inside the loop, once after), which can double-submit.
- `clearSelected(n)` unchecks all boxes.
- All the select-mode buttons are `buttonType=SAVE`, so `ButtonTag` wraps their onclick in `if (multiformSaveCheck(this)) {...} else { return false; }`.

#### Server-side validation (`Search`)

1. Client field (0.6).
2. **searchCriteria:**
   - Select mode: at least one of Org Unit, opening parts, Licence No, Timber Mark, Opening ID or Project ID. Otherwise `results.web.error.user.searchCriteriaRequired` with {0} = "Org Unit, Opening, Licence No, Timber Mark, Opening Id or Project ID".
   - Normal mode: one of opening parts, Licence No, Timber Mark, Opening ID or Project ID. Otherwise {0} = "Opening, Licence No, Timber Mark, Opening Id or Project ID".
   - Text: "If one of {0} is not included, then a minimum of two criteria must be entered." The port words it "At least one of {0} must be entered." because only one is enforced.
3. `DateRangeCompareValidator` (labels swapped in code: "Date To", "Date From"). Gives "Date To must be less than or equal to Date From." when from > to.
4. `DateValidator`: "Date To" / "Date From" format.
5. `ResultsDateYearValidator`: "Date To Year" / "Date From Year" in [1900,2050].
6. `OpeningValidator`.
7. Opening ID integer: "Opening ID must be an integer."
8. Intra-agency No integer: "Intra-agency No must be an integer."
9. `ProjectIdValidator("Project Id - Search Field")`. The key is split into base (2 chars) + year (4) + org (3) + sequence:
   - base shorter than 2, or year shorter than 4, or org shorter than 3: `results.web.error.usr.field.partialProjectId` "Only partial piece of the project id provided. Please provide completed sections of project id for a search."
   - base not alphabetic: `results.web.error.usr.char.type` "Project Id - Search Field (Base Code) must be alpha [A-Z, a-z]"
   - year not numeric: `sil.error.usr.numeric.type` "Project Id - Search Field (Year) must be numeric."
   - org not alphabetic: "... (Org Unit) must be alpha [A-Z, a-z]"
   - sequence not alphanumeric: `sil.error.usr.field.notAlphaNumeric` "Project Id - Search Field (Sequence) must be alpha numeric [A-Z, 0-9]"

PL/SQL validations:

- `ASSIGN_ACTIVITIES`: if updating `silviculture_project` with `revision_count = p_revision_count` hits no row, it returns `results.web.usr.database.record.modified2` "Another user has modified this data, please reload data before making changes."
- Unknown action: `results.web.usr.database.invalid.function` "Unknown database action - {0}".

#### Security / role gating

- WebADE: standard six for all buttons, including `Select ORG`, `searchBlock` and `searchProjectId`.
- The client field is disabled for non-ministry users (`ResultsUser.isMinistryUser`).
- SIL21 return for a non-ministry user only updates location and name when the returned client equals the current `p_client_number`.
- PL/SQL: if `p_user_client_number` is set, `p_client_number := NVL(p_client_number, p_user_client_number)`. The default sets `p_user_client_number` for every user from `getUser_client()`, which is blank for ministry users.

#### Data access

- `RESULTS_105_ACTIVITY_SEARCH.MAINLINE` (packagemap `Results105ActivitySearchBean` → `pkgdefinitions/Results105ActivitySearch`, name `Results_105_Activity_Search`).
- Parameters: `P_ACTION`, `P_ORG_UNIT`, `P_DIST_ADMIN_ZONE`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE`, `P_CLIENT_NAME`, `P_SILV_BASE_CODE`, `P_SILV_TECHNIQUE_CODE`, `P_SILV_METHOD_CODE`, `P_PROJECT_ID`, `P_PLAN_COMP_DATE_FROM`, `P_PLAN_COMP_DATE_TO`, `P_ACTIVITY_STATUS_IND`, `P_RESULTS_IND`, `P_OPENING_PART_1..4`, `P_LICENSEE_NO`, `P_OPENING_ID`, `P_LICENSEE_OPENING_ID`, `P_CUTTING_PERMIT`, `P_TIMBER_MARK`, `P_ACT_FUND_SRCE_CODE`, `P_CUT_BLOCK_ID`, `P_FIA_PROJECT_ID`, `P_OPEN_CATEGORY_CODE`, `P_INCLUDE_ALL_P87_IND`, `P_SORT`, `P_SILVICULTURE_PROJECT_ID`, `P_ACTIVITIES_LIST`, `P_UPDATE_USERID`, `P_REVISION_COUNT`, `P_ERROR_MESSAGE`, `P_RESULTS`.
- `MAINLINE` calls `results_globals.reset_all` and `set_auditing_enabled_ind('N')` before and after.
- **GET cursor columns:** `opening_disp`, `forest_file_id`, `cutting_permit_id`, `timber_mark`, `cut_block_id`, `activity_treatment_unit_id`, `silv_base_code`, `silv_technique_code`, `silv_method_code`, `fia_project_id`, `open_category_code`, `opening_id`, `silviculture_project_id`, `revision_count`, `project_id`, `silv_project_status_code`, `completion_date`, `results_ind`, `dist_admin_zone`, `silv_fund_srce_code`.
- **ASSIGN_ACTIVITIES** (dynamic SQL):
  - `UPDATE activity_treatment_unit SET silviculture_project_id=:proj, project_unit_id = ROWNUM + MAX(project_unit_id of that project), update_userid, update_timestamp=SYSDATE, revision_count+1 WHERE activity_treatment_unit_id IN (<p_activities_list>)`
  - Then `UPDATE silviculture_project SET update_userid, update_timestamp, revision_count+1 WHERE id=:proj AND revision_count=:p_revision_count`
- Also used: `SIL_GET_CLIENT_NAME`; `ResultsCodesManager.getAdminZones()`.

#### Search specifics

**Filters:**

- Org Unit: `op.admin_district_no = :org AND atu.org_unit_no = :org`; Admin Zone only with Org Unit.
- Base exact.
- Technique and Method match actual codes when `results_ind='Y'`, else the planned codes.
- Date range:
  - Results Ind R → `atu_completion_date BETWEEN`
  - P → `planned_date BETWEEN`
  - B → either
  - A missing from date defaults to 1900-01-01; a missing to date defaults to 9999-12-31.
- Results Ind R → `results_ind='Y'`; P → `'N'`; B → no filter.
- Activity Status U → `atu.silviculture_project_id IS NULL`; A → `NOT NULL`; B → no filter.
- Opening parts: exact; part 4 trimmed.
- Opening ID exact.
- Licensee opening id contains; licence contains; CP exact; timber mark prefix; block exact.
- Fund source on actual code.
- FIA project exact.
- Project ID decomposed: `SUBSTR(1,2)` base, `(3,4)` fiscal year, `(7,3)` org code, `(10)` sequence.
- Select mode excludes ATUs already in this project and ATUs whose project status is `ACT` or `COM`.
- Viewable-category union (0.8); client filter (0.8).

**Sort.** `O` → `ORDER BY 1` (opening_disp); otherwise `ORDER BY 2` (licence).

**Results handling.** Paging 50 (0.5). No export.

#### Notes / unclear items

- **Block return path.** `searchBlock` goes to `/sil56OpenTenSrchAction.do`, but the SIL56 JSP posts Select to `/results56OpenTenSrchAction`. The response therefore carries `searcher="/results56OpenTenSrchAction"`, which matches `processBlockSearchResults` (it copies CP, timber mark and cut block). It works; a port only needs to know that both entry paths return the same searcher id.
- **`p_revision_count` is never set by Java** for `ASSIGN_ACTIVITIES` (it stays `""`/NULL). The project-row update `WHERE revision_count = NULL` therefore never matches, and `results.web.usr.database.record.modified2` is always returned. The action ignores the errors and forwards to 525 regardless.
  - Unclear whether the ATU update is committed. `BasicStore.get` does not set autocommit=false and does not commit or rollback. With the pool default autocommit it would be committed.
  - A port should verify the intended behaviour: assign the ATUs and touch the project.
- `formBean.setBean(dataBean)` after `ASSIGN_ACTIVITIES`: no cursor is opened for this action. Unclear whether the adaptor tolerates that.
- Docs vs code on minimum criteria were not exhaustively compared (spec `Search_Screens_-_RESULTS105_-_Activity_Search.txt`); code is authoritative.

---

### RESULTS110 Standards Unit Search

**JSP:** `results110StdUnitSrch.jsp`. Title "RESULTS110 - Standards Unit Search".

**Struts:** `/results110StdUnitSrchAction` → `Results110StdUnitSrchAction` (extends `ResultsAction`). Form `results110StdUnitSrchForm` (`Results110StdUnitSrchForm`, implements `BECContainerForm`), session, validate.

| Forward | Target |
|---|---|
| `success` / `failure` | JSP |
| `searchClient` | SIL21 |
| `searchBlock` | `/sil56OpenTenSrchAction.do` |
| `searchStandards` | `/results501StdsSrchAction.do` |
| `searchBgc` | `/sil52BgcSearchAction.do` |
| `Details` | `/results310StockingStdsAction.do` |

**Entry points:** menu **Search > Standards Unit Search**. Also reachable via back-link forwards from 310, 501 and 52. No screen requests it as a sub-search.

#### Fields

| Label | Property | Control | Req | Size / max | Source | RO | Notes |
|---|---|---|---|---|---|---|---|
| Org Unit: | `dataBean.p_org_unit` | select | N | | `sil.lookup.districtOrgUnitCode`; `code` / `extDescription` | | Default `user.getUser_org_unit()` for all users. |
| Client: | `clientDisplayField.id` | text | N | 10/8 | | disabled if not ministry | Default `user.getUser_client()`. Defaults also set `p_user_client_number` and `p_user_client_locn_code` (`getUser_client_locn()` → `SIL_98_DFLT_CLIENT_LOCN_V001.GET_DEFAULT`) and the client name. |
| (location) | `clientDisplayField.locationCode` | text | N | 2/2 | | | Blanked on Clear. |
| magnifier | `setSubmit('searchClient')` | | | | SIL21 | | |
| Name: | `dataBean.p_client_name` | display | | | | | |
| Opening: | `p_opening_part_1..4` | 4 text | N | 4/3/3/4 | | | |
| License No: | `p_licence_number` | text | N | 6/6 | | | Upper; LIKE `'X%'`. |
| Opening ID: | `p_opening_id` | text | N | 10/10 | | | Integer. |
| Licensee Opening ID: | `p_licencee_opening_id` | text | N | 30/30 | | | **Not** upper-cased; LIKE `'X%'` (prefix, case-sensitive). |
| Cutting Permit: | `p_cutting_permit` | text | N | 3/3 | | | Upper; exact. |
| Timber Mark: | `p_timber_mark` | text | N | 6/6 | | | Upper; exact. |
| Block: | `p_block` | text + magnifier `setSubmit('searchBlock')` | N | 10/10 | SIL56 | | Upper; exact. SIL56 return sets CP, timber mark and block. |
| Opening Category: | `p_open_category` | select | N | | `results.lookup.categoryCodes`; `code` / label `code` | | |
| Standards ID: | `p_standards_id` | text + magnifier `setSubmit('searchStandards')` | N | 10/10 | RESULTS501 | | Integer. If entered, all other criteria are ignored. 501 return sets `standards_regime_id`. |
| Date Type: | `p_data_type` | select | N | | blank / `D` Disturbance / `RD` Regen Delay / `FG` Free Growing | | |
| From / To (YYYY-MM-DD): | `p_from` / `p_to` | popCal | cond. | 10 | | | |
| BGC Zone / BGC Subzone / Variant / Phase / Site Series / Site Phase / Seral | `bgcZoneCode` (4) / `bgcSubzoneCode` (3) / `bgcVariant` (1) / `bgcPhase` (1) / `becSiteSeriesCd` (4) / `becSiteSeriesPhaseCd` (3) / `becSeral` (4) | 7 text via `<resultsTags:becFieldsContainer>` (`sil/taglib/BECControlTag`) plus a magnifier `setSubmitTarget('searchBgc','Content')` ("Search Series") | N | | SIL52 | | Zone upper-cased, subzone lower-cased. Before going to SIL52, `loadBECInterfaceBean` stores the current values in session `BECControlTagBean` so SIL52 pre-fills them. The SIL52 return clears all 7 fields, then copies the 7 returned fields if a zone is returned. |
| Sort By: | `p_sort` | radio O "Opening" / L "Licence Number" | | | | | Default `O`. |
| Include Other Viewable Categories: | `p_include_all_p87_ind` | checkbox | | | | | |

#### Result grid

| Column | Property |
|---|---|
| License | `forest_file_id` |
| CP | `cutting_permit_id` |
| Timber Mark | `timber_mk` |
| Cut Block | `cut_block_id` |
| Opening | `opening_disp` |
| Standards ID | `standards_regime_id` |
| SU | `standards_unit_id` |
| HAR (ha) | `net_area` |
| Regen Delay | `regen_delay_offset_yrs` |
| Free Growing Early | `free_growing_early_offset_yrs` |
| Free Growing Late | `late_offset_years` |
| Layer | `stocking_layer_cd` |
| Well Spaced Species(ha) Target | `target_stocking` |
| Well Spaced Species(ha) Min | `min_stocking_standard` |
| Species Preferred | `silv_tree_species_cd` = `Results_Preferred_Species_Pair(stocking_layer_id)` |

Then **Select** (when `searchRequest` is present) or **Details** (otherwise). One row is produced per stocking layer (outer join), so an SU with several layers appears on several rows.

#### Buttons / actions

| Label | userAction | Behaviour | Visible | Roles |
|---|---|---|---|---|
| Search | `Search` | Validators; `handleGet` → `RESULTS_110_STD_UNIT_SRCH.MAINLINE` `GET`. If Standards ID is entered: confirmation `sil.web.warning.search.criteria.ignored.standards_id` "Standards ID was entered, all other criteria have been ignored." With zero rows: "No records found." | Always | standard six |
| Clear | `Clear` | `forceFormats`: `clear()` (new bean, client cleared), items cleared, `setDefaults()`, location blanked. The action has no Clear branch. | Always | same |
| magnifiers | `searchClient` / `searchBgc` / `searchBlock` / `searchStandards` | `requestSearch(..., "results110StdUnitSrchAction")` | | base |
| Details (row) | `Details` | Bucket: `p_processRequest="/results110StdUnitSrchAction"`, `p_opening_id`, `p_stocking_standard_unit_id=row.standards_unit_id`, `autoSearch="autoSearch"` → forward `Details` (RESULTS310 Stocking Standards) | No `searchRequest` | same |
| Select (row) | `Select` | `createSearchResponse(row)` | `searchRequest` present (no known caller) | same |
| Back | | | | |

#### Client-side validation

None.

#### Server-side validation (`Search`)

1. Client field.
2. **searchCriteria:** at least one of licence, timber mark, opening parts, licensee opening id, opening id, standards id. Otherwise `results.web.error.user.searchCriteriaRequired` {0} = "Opening, Licence No, Opening ID, Standards ID, Timber Mark or Licensee Opening ID".
3. `OpeningValidator`.
4. Date From ≤ To: "Date From must be less than or equal to Date To."
5. Date format "Date To" / "Date From".
6. Year range "Date To Year" / "Date From Year" [1900,2050].
7. `MandatoryTextFieldValidator`: Date Type is required if Date To is entered, and if Date From is entered. `sil.error.usr.date.compare.required` "Date Type must be entered if Date To is entered." (and "... Date From ..."). There is **no** check that dates are present when only a type is chosen. The SQL then uses `BETWEEN convert_to_date('')`, which matches nothing.
8. Opening ID integer: "Opening ID must be an integer."
9. Standards ID integer: "Standards ID must be an integer."
10. `BecValidatorSet(..., "Search")`:
    - chain of `AlphaNumericValidator`s on BGC Zone, BGC SubZone, BGC Variant, BGC Phase, Site Series, Site Series Phase, Seral: `sil.error.usr.field.notAlphaNumeric` "{0} must be alpha numeric [A-Z, 0-9]";
    - `bgcFieldFill`: subzone without zone, or variant/phase without zone+subzone → `results.error.usr.bgc.partial.entry` "The BGC data must be entered in a left to right fashion." (label "BGC Fields").
    - For Search there is no combination validity check.

#### Security

- Standard six.
- Client field disabled for non-ministry users.
- PL/SQL applies the client WHERE when `p_user_client_number` is set (always, for licensees) or no Standards ID is entered.

#### Data access

`RESULTS_110_STD_UNIT_SRCH.MAINLINE` (`pkgdefinitions/Results110StdUnitSrch`, name `Results_110_Std_Unit_Srch`).

Parameters, in bean key order: `P_ACTION`, `P_ORG_UNIT`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE`, `P_CLIENT_NAME`, `P_OPENING_PART_1..4`, `P_LICENCE_NUMBER`, `P_OPENING_ID`, `P_LICENCEE_OPENING_ID`, `P_CUTTING_PERMIT`, `P_TIMBER_MARK`, `P_BLOCK`, `P_OPEN_CATEGORY`, `P_STANDARDS_ID`, `P_BGC_ZONE_CODE`, `P_BGC_SUBZONE_CODE`, `P_BGC_VARIANT`, `P_BGC_PHASE`, `P_BEC_SITE_SERIES_CD`, `P_BEC_SITE_SERIES_PHASE_CD`, `P_BEC_SERAL`, `P_DATA_TYPE`, `P_FROM`, `P_TO`, `P_INCLUDE_ALL_P87_IND`, `P_SORT`, `P_ERROR_MESSAGE`, `P_RESULTS`.

The pkgdefinition lists the four client parameter *names* in a different order than PL/SQL. Values are bound positionally from `getKeyValues()`, which matches PL/SQL, so this is harmless.

Cursor columns: `forest_file_id`, `cutting_permit_id`, `timber_mk`, `cut_block_id`, `opening_disp`, `opening_number`, `standards_regime_id`, `standards_unit_id`, `stocking_layer_cd`, `net_area`, `regen_delay_offset_yrs`, `free_growing_early_offset_yrs`, `late_offset_years`, `target_stocking`, `min_stocking_standard`, `silv_tree_species_cd`, `open_category_cd`, `opening_id`.

Tables: `opening`, `cut_block_open_admin` (prime + cboa), `stocking_standard_unit`, `stocking_layer` (outer), `stocking_milestone` FG/RG (outer), plus `stocking_ecology` (BEC) and `stocking_milestone sm` (RD/FG dates) when needed.

#### Search specifics

- **Standards ID entered:** only `su.standards_regime_id = :id`, plus the client filter for licensees.
- **Otherwise:**
  - org (`op.admin_district_no`)
  - opening parts
  - licence prefix
  - opening id
  - licensee opening id prefix
  - CP / timber mark / block exact
  - BEC fields exact on `stocking_ecology` (`bgc_zone_code`, `bgc_subzone_code`, `bgc_variant`, `bgc_phase`, `bec_site_series`, `bec_site_type`, `bec_seral`)
  - Dates:
    - `D` → `cboa.disturbance_start_date BETWEEN`
    - `RD` → milestone `RG` `due_late_date BETWEEN`
    - `FG` → milestone `FG` early **or** late due date BETWEEN
    - Dates are converted with `Sil_Date_Conversion.convert_to_date(x,'Y')`.
  - viewable union (0.8)
  - open category
- **Sort:** `O` → `ORDER BY 5` (opening_disp); `L` → `ORDER BY 1`.
- Paging 50. No export.

#### Notes

- The SIL52 return is matched on `searcher "/sil52BgcSearchAction"`, which is correct because SIL52's JSP posts to its own path.

---

### RESULTS120 Objective Search

**JSP:** `results120ObjectiveSearch.jsp`. Title "RESULTS120 - Objective Search".

**Struts:** `/results120ObjectiveSearchAction` → `Results120ObjectiveSearchAction`. Form `results120ObjectiveSearchForm` (session). Forwards `success`/`failure` → JSP, and `results317MntActRsltsAction` (return).

**FieldManager:** `biz/Results120FieldManager`. `from317` makes `getBaseCodesEnabled()` false.

**Entry:**

- Menu **Search > Code Table Search > Objective Search**.
- Sub-search from RESULTS317 `searchObjective1/2/3`. The request carries `other[0]=ActivityBean`.

#### Fields

| Label | Property | Control | Req | Source | RO | Notes |
|---|---|---|---|---|---|---|
| Base: | `dataBean.p_silv_base_code` | select (blank first) | N | `results.lookup.baseCodes`; `code` / `extCodeDescription` | `disabled` when `!fieldManager.getBaseCodesEnabled()` | |

Results:

| Column | Property |
|---|---|
| Base | `silv_base_code` |
| Objective | `silv_objective_code` |
| Description | `description` = `silv_base_code.description || ' / ' || silv_objective_code.description` |

Per row: Select (only when `searchRequest` is present). Each row form also posts hidden `dataBean.p_silv_base_code=<row base>`.

#### Buttons

| Label | userAction | Behaviour | Visible / enabled | Roles |
|---|---|---|---|---|
| Search | `Search` | `handleGet` → `RESULTS_120_OBJECTIVE_SEARCH.MAINLINE` `GET`; zero rows → "No records found." | **Disabled** when called from 317 with a base | standard six |
| Select | `Select` | `createSearchResponse(row)` → 317 | `searchRequest` present | same |
| (empty action) | `""` | Each request first sets `from317=false`. If `requestor` is `results317MntActRsltsAction` and `ActivityBean.silvBaseCode` has a value: `from317=true`, base = activity base, and an **auto-search** runs. | | |
| Back | | | | |

#### Validation

None (no validators; `forceFormats` only clears items on `go`).

PL/SQL exception keys, all appended to `P_ERROR_MESSAGE`:

- `results.web.usr.database.record.toomany` / `.duplicate` / `.invalid`
- `results.web.usr.database.unexpected:RESULTS_120_OBJECTIVE_SEARCH,GET,<code>,<msg>` → "An unexpected error has occurred in package/procedure {0}, {1} - {2}, {3}."

#### Data access / search specifics

`RESULTS_120_OBJECTIVE_SEARCH.MAINLINE(P_ACTION, P_SILV_BASE_CODE, P_ERROR_MESSAGE, P_RESULTS)`:

```sql
SELECT sbo.silv_base_code, sbo.silv_objective_code,
       sbc.description||' / '||soc.description
FROM silv_base_objective_xref sbo, silv_base_code sbc, silv_objective_code soc
WHERE UPPER(sbo.silv_base_code) LIKE NVL(UPPER(:base), '%') AND <joins>
```

- A blank base returns everything.
- **No ORDER BY** (database order).
- No expiry filtering.
- Paging 50.

#### Notes

- Because `from317` is reset on every request, the base select and Search become enabled again after any further action on the screen. Paging does not count, because it bypasses the action.

---

### RESULTS125 Damage Agent Search

**JSP:** `results125DamageAgentSrch.jsp`. Title "RESULTS125 - Damage Agent Search".

**Struts:** `/results125DamageAgentSrchAction` → `Results125DamageAgentSrchAction`. Form `results125DamageAgentSrchForm` (session). Forwards `success`/`failure` only, so there are no return forwards and no callers.

**Entry:** menu **Search > Code Table Search > Damage Agent Search** only.

#### Fields

| Label | Property | Control | Size / max | Notes |
|---|---|---|---|---|
| Damage Agent Code: | `dataBean.p_damage_agent_code` | text | 4/3 | Upper; prefix match `LIKE UPPER(x)||'%'`. |
| Damage Agent Name: | `dataBean.p_description` | text | 60/120 | Upper; contains match `UPPER(description) LIKE '%'||x||'%'`. |

Results: a single column **Description** = `SILV_DAMAGE_AGENT_CODE || ' - ' || DESCRIPTION`. Select appears only when `searchRequest` is present, which never happens.

#### Buttons

| Label | userAction | Behaviour | Roles |
|---|---|---|---|
| Search | `Search` | `RESULTS_125_DAMAGE_AGENT_SRCH.MAINLINE` `GET`; zero rows → "No records found." | standard six |
| Back | | | |
| Select | `Select` | `createSearchResponse` (unreachable) | |

#### Validation

None. Both criteria are optional; blank returns all rows. PL/SQL exception keys follow the 120 pattern (`RESULTS_125_DAMAGE_AGENT_SRCH`).

#### Data access / specifics

`RESULTS_125_DAMAGE_AGENT_SRCH.MAINLINE(P_ACTION, P_DAMAGE_AGENT_CODE, P_DESCRIPTION, P_ERROR_MESSAGE, P_RESULTS)` on table `SILV_DAMAGE_AGENT_CODE`.

- Cursor columns `SILV_DAMAGE_AGENT_CD`, `DESCRIPTION`.
- **No ORDER BY.**
- No expiry filter.
- Paging 50.

---

### SIL21 Client Search

**JSP:** `sil21ClientSearch.jsp`. Title "SIL21 - Client Search".

**Struts:** `/sil21ClientSearch` → `SilAdapterAction` → `silPath` `sil/common/web/action/Sil21ClientSearchAction` (extends `SilAction`). Form `sil21ClientSearchForm` (`Sil21ClientSearchForm` extends `SearchForm`; data property `formBean`), session, validate.

Return forwards (all redirect): `silSampleSubSearch` (no such mapping), `nursery`, `searchRequestKey`, `standardsSearch`, `results105ActivitySearchAction`, `results108FRPAApp`, `results110StdUnitSrchAction`, `results301OpeningInquiry`, `results305MultiTenure`, `results310StockingStds`, `results311AppVar`, `results312SsAmendRqst`, `results313StdsHistory`, `results315Activities`, `results316DisturbRslts`, `results317MntActRsltsAction`, `results320ForestCovSumm`, `results321OpenForestCov`, `results321OpenForestCovEdit`, `results325Milestones`, `results329ForestCoverHist`, `results330LandStatus`, `results345OpenAmalg`, `results401Attachments`, `results505StandardsProposal`, `results520ProjectsSearchAction`, `results521OpeningProjectsAction`, `results525MaintainProjectAction`, `forestCovSumm`, `inboxSearch`, `sil56OpenTenSrch`, `sil001TenureSearchAction`, `sil002MarkSrch`, `sil003CtBlkShAction`.

**Entry:** menu **Search > Code Table Search > Client Search** (`sil21ClientSearch.do?isMenuPick=true`), and the `searchClient` sub-search from about 30 screens (0.1).

#### Fields

| Label | Property | Control | Size / max | Notes |
|---|---|---|---|---|
| Client Acronym: | `formBean.p_client_acronym` | text | 8/8 | `client_acronym LIKE UPPER(x||'%')` (prefix). |
| Client Number: | `formBean.p_client_number` | text | 8/8 | Integer; left-padded with `0` to 8 (`forceFormats`); exact. |
| Last Name: | `formBean.p_client_name` | text | 35/30 | `UPPER(client_name) LIKE UPPER(x||'%')`. |
| First Name: | `formBean.p_legal_first_name` | text | 35/30 | Prefix, case-insensitive. |
| Middle Name: | `formBean.p_legal_middle_name` | text | 35/30 | Prefix, case-insensitive. |

The header form has **no** `submitAction` hidden field, so `userAction` is posted.

Results (`<numberOfResults> rows returned` when not -1):

| Column | Property |
|---|---|
| Client Acronym | `client_acronym` |
| Client Number | `client_number` |
| Location Code | `client_locn_code` |
| Client Name | `display_name` = `client_name`, or `client_name + ", " + legal_first_name + " " + legal_middle_name` when a first name exists |
| Location | `client_locn_name` |
| City | `city` |
| Status | `client_status_code` |

Then **Select** with hidden `selectedIndex`, shown only when `searchRequest` is present and the row's `display_client_number` is present (effectively always). There is one row per client **location**.

#### Buttons

| Label | userAction | Behaviour | Roles |
|---|---|---|---|
| Search | `Search` | Validators; `RESULTS_21_CLIENT_SEARCH.GET_CLIENT_SEARCH`. The criteria are copied back into the result bean. With zero rows, an **error** (not a confirmation) `sil.web.error.usr.noRecord` "No records found." is added. | standard six |
| Clear | `Clear` | `formBean.clear()`, which gives a new empty bean | same |
| Select | `Select` | `createSearchResponse(row Sil21ClientSearchBean)`. Callers use `getClient_number()`, `getClient_locn_code()` and `getDisplay_name()`. | same |
| Back | | via `backAction.do`. A posted `back` is diverted by the adapter. | |

#### Validation (`Search`)

1. Client Number integer: "Client Number must be an integer."
2. `NumberOfEntriesValidator` over {number, acronym, name, first, middle}, requiring 1: `sil.web.error.usr.field.numberOfEntries` "At least 1 of Client Acronym, Client Number, Last Name, First Name or Middle Name must be entered."

#### Security

Standard six. There are **no** licensee restrictions in the search itself: any client is listed. The restriction happens in callers. For example, SIL56 ignores a returned client that is not the licensee's own, and 105/110 only update the location for the same client.

#### Data access

`RESULTS_21_CLIENT_SEARCH.GET_CLIENT_SEARCH(p_client_number, p_client_acronym, p_client_name, p_legal_first_name, p_legal_middle_name, p_client_search_results)` (`pkgdefinitions/sil/PkgSil21ClientSearch`).

- Tables: `client_acronym` (outer), `forest_client`, `client_location`.
- Columns: `client_number`, `client_acronym`, `display_client_number` (`NVL(acronym, number)`), `client_name`, `legal_first_name`, `legal_middle_name`, `client_locn_code`, `client_locn_name`, `city`, `client_status_code`.
- **Sort:** `client_name, legal_first_name, legal_middle_name, client_locn_code` (fixed).
- Paging 50.
- No status or expiry filter (deactivated clients appear).

---

### SIL35 Silviculture System Search

**JSP:** `sil35SilvSysSrch.jsp`. Title "SIL35A - Silviculture System Search".

**Struts:** `/sil35SilvSysSrchAction` → `SilAdapterAction` → `Sil35SilvSysSrchAction`. Form `sil35SilvSysSrchForm` (no validators). Return forward `results316DisturbRslts`.

**Entry:** menu **Search > Code Table Search > Silvicultural System Search**; sub-search `searchSystem` from RESULTS316.

**Fields:** no criteria. The list loads automatically.

Results:

| Column | Property |
|---|---|
| System | `silv_system_code` |
| System Variant | `silv_system_variant_code` |
| Cut Phase | `silv_cut_phase_code` |
| Description | `description` |

Per row: Select (only with `searchRequest`). Each row form posts hidden `dataBean.p_silv_system_code` and `selectedIndex`.

#### Buttons / behaviour

| Action | userAction | Behaviour | Roles |
|---|---|---|---|
| (load) | `""` | Clears items; `handleGet` → `SIL_35_SILV_SYS_SRCH_V002.MAINLINE(P_ACTION='GET', P_ERROR_MESSAGE, P_RESULTS)`; zero rows → confirmation "No records found." Runs on every non-pager display, including Back. | standard six (`SIL35SILVSYSSRCHACTION`) |
| Select | `Select` | `createSearchResponse(row Sil35SilvSysSrchBean)` → 316 | `.../Select` |
| Back | | | `.../Back` |

**Correction (Phase 2 port):** the package body is in nr-mof-db, `PACKAGE_BODIES/V9.01057__SIL_35_SILV_SYS_SRCH_V002.sql`; the port (`search/silvsystem`) follows it. The docs spec is `Search_Screens_-_SIL35_...`.

---

### SIL52 BGC Zone Search

**JSP:** `sil52BgcSearch.jsp`. Title "SIL52A - BGC Zone Search".

**Struts:** `/sil52BgcSearchAction` → `SilAdapterAction` → `Sil52BgcSearchAction`. Form `sil52BgcSearchForm` (`BECContainerForm`). Return forwards: `standardsSearch`, `results110StdUnitSrchAction`, `results505StandardsProposal`, `results310StockingStds`, `results311AppVar`, `results312SsAmendRqst`, `results530TreatmentRegimeAction`.

**Entry:** menu **Search > Code Table Search > BGC Zone/Sub Zone Search**; sub-search `searchBgc` from 110/311/312/501/505/530.

#### Fields

The same 7 BEC fields as 110, via `<resultsTags:becFieldsContainer property="BECInterfaceBean" beanName="formBean" colspanValue="7"/>` without a search icon:

| Field | Max length |
|---|---|
| BGC Zone | 4 |
| BGC Subzone | 3 |
| Variant | 1 |
| Phase | 1 |
| Site Series | 4 |
| Site Phase | 3 |
| Seral | 4 |

- On entry (`""`), if session `BECControlTagBean` exists (set by the caller), the form's dataBean is replaced by it. The criteria are pre-filled; the attribute is not removed.
- `forceFormats` upper-cases the zone and lower-cases the subzone.

Results (only when `size > 0`):

| Column | Property |
|---|---|
| BGC Zone | `bgcZoneCode` |
| BGC Subzone | `bgcSubzoneCode` |
| BGC Variant | `bgcVariant` |
| BGC Phase | `bgcPhase` |
| BEC Site Series | `becSiteSeriesCd` |
| BEC Site Series Phase | `becSiteSeriesPhaseCd` |
| BEC Seral | `becSeral` |
| Notes | `siteSeriesDesc` |

Then **Select** (with `searchRequest`). The row also posts all 7 values as hidden `dataBean.*`, plus `selectedIndex` and `submitAction`.

#### Buttons

| Label | userAction | Behaviour | Roles |
|---|---|---|---|
| Search | `Search` | `BecValidatorSet` "Search" rules (alphanumeric + left-to-right, as 110); `RESULTS_52_BGC_SEARCH.MAINLINE` `GET`; zero rows → "No records found." | standard six |
| Select | `Select` | If `selectedIndex == "-1"`: error `sil.web.error.usr.searchempty` (no text defined). Else `createSearchResponse(row Sil52BgcSearchBean)`. | same |
| Back | | | |

There is no Clear button.

#### Data access / specifics

packagemap `Sil52BgcSearchBean` is declared twice. The later entry (`pkgdefinitions/sil/Sil52BgcSearch` → `RESULTS_52_BGC_SEARCH.MAINLINE`) is assumed to win, because `PackageMap` uses a Hashtable put. The earlier one is `PkgSil52BgcSearch` → `SIL_52_BGC_SEARCH_V002.GET_BGC_SEARCH`.

- Parameters: `P_ACTION`, `P_BGC_ZONE_CODE`, `P_BGC_SUBZONE_CODE`, `P_BGC_VARIANT`, `P_BGC_PHASE`, `P_BEC_SITE_SERIES_CD`, `P_BEC_SITE_SERIES_PHASE_CD`, `P_BEC_SERAL`, `P_ERROR_MESSAGE`, `P_RESULTS`.
- SQL: `bec_code_table bct` outer-joined to `bec_site_series bss` on zone/subzone/NVL(phase)/NVL(variant).
  - `bct.expiry_date > SYSDATE AND bss.expiry_date > SYSDATE`. The second predicate has no `(+)`, which turns the outer join into an inner join, so zones without a current site series are excluded.
  - Every criterion is `UPPER(col) LIKE '%x%'` (**contains**), after `sil_sql.strip_like_predicate`, with an escape clause.
- **Sort:** zone, subzone, variant, phase, site series, site phase, seral.
- Paging 50.
- Unknown action: `results.web.usr.database.invalid.function:SIL_52_BGC_SEARCH_V003,MAINLINE,<action>`.

---

### SIL67 Activity Code Search

**JSP:** `sil67ActivityCodeSearch.jsp`. Title "SIL67 - Activity Search". Menu label "Activity Code Search".

**Struts:** `/sil67ActivityCodeSearchAction` → `SilAdapterAction` → `Sil67ActivityCodeSearchAction`. Form `sil67ActivityCodeSearchForm` (extends `SilForm`). Return forwards: `results108FRPAAppAction`, `results105ActivitySearchAction`, `results317MntActRsltsAction`, `results316DisturbRslts`, `results341AnnualSilvAccompAction`.

**Entry:** menu **Search > Code Table Search > Activity Code Search**; sub-search `searchMethod` (105/108/317/341) and `searchActivityCode` (316).

#### Fields

| Label | Property | Control | Required | Source |
|---|---|---|---|---|
| Base: | `dataBean.p_silv_base_code` | select | **Y** on Search | `sil.lookup.baseCodes` (`SIL_CODE_LISTS_V002`); `code` / `extCodeDescription` |

Results:

| Column | Property |
|---|---|
| Base | `silv_base_code` |
| Technique | `silv_technique_code` |
| Method | `silv_method_code` |
| Unit | `silv_activity_measurement_code` |
| Description | `description` |

Then Select (with `searchRequest`). Rows also post hidden `dataBean.p_description`.

#### Buttons

| Label | userAction | Behaviour | Roles |
|---|---|---|---|
| Search | `Search` (case-sensitive `equals`) | Validator: `RequiredFieldValidator` → `sil.error.usr.required` "Base is mandatory."; then `SIL_67_ACTVTY_CODE_SEARCH_V002.MAINLINE(P_ACTION='GET', P_SILV_BASE_CODE, P_ERROR_MESSAGE, P_RESULTS)`; zero rows → "No records found." | standard six |
| Select | `Select` | `createSearchResponse(row Sil67ActivityCodeSearchBean)`. 105 copies technique, method and base. | same |
| Back | | | |

**Correction (Phase 2 port):** the package body is in nr-mof-db, `PACKAGE_BODIES/V9.01065`; it sorts by `NVL(base,'1'), NVL(technique,'1'), NVL(method,'1')` (port: `search/activitycode`).

---

### SIL001 Tenure Search

**JSP:** `sil001TenureSearch.jsp`. Title "SIL001 - Tenure Search". The help link is just `help-path`, with no page.

**Struts:** `/sil001TenureSearchAction` → `sil/common/web/action/Sil001TenureSearchAction` (direct, not via the adapter). Form `sil001TenureSearchForm` (session, validate).

| Forward | Target |
|---|---|
| `searchClient` | SIL21 |
| `searchMgmt` | `/sil004MgmtSrchAction.do` |
| return `sil002MarkSrch` | SIL002 |
| return `sil003CtBlkShAction` | SIL003 |
| return `results341AnnualSilvAccompAction` | RESULTS341 |

**Entry:** no menu item. Sub-search `searchFile` from RESULTS341 and SIL003; from SIL002/SIL004/SIL21 via return forwards. This is an FTA-derived screen.

#### Fields

| Label | Property | Control | Req | Size / max | Source / notes |
|---|---|---|---|---|---|
| Admin Org Unit: | `dataBean.p_admin_org_unit_no` | select + mandatory icon | **Y** | | `sil.lookup.orgunit` (`SIL_CODE_LISTS_V002.GET_ORG_UNIT`); `code` / `extDescription`. Default `user.getUser_org_unit()` when blank. |
| Mgmt Unit: | `p_mgmt_unit_type` (1) + `p_mgmt_unit_id` (4) | 2 text + magnifier `setSubmit('searchMgmt')` | N | 2/1, 4/4 | Upper. SIL004 return sets type + id. |
| File ID: | `p_forest_file_id` | text | N | 10/10 | Upper; `%` allowed. |
| Tenure Type: | `p_tenure_type` | select, `onchange="setSubmitFormNum('Refresh',0)"` | N | | Fixed values: T "T - Timber Tenures", R "R - Range Tenures". The change refreshes the filtered File Type / File Status lists. |
| File Type: | `p_file_type_code` | select | N | | `sil.lookup.filteredFileTypeCodes` filtered by tenure type |
| File Status: | `p_file_status_st` | select | N | | `sil.lookup.fileStatusFiltered` filtered by tenure type |
| Client Number: | `clientDisplayField.id` / `.locationCode` | text 8 + 2, magnifier `setSubmit('searchClient')` | N | | SIL21 return sets number + location. |
| Client Name: | `p_client_name` | text | N | 40/60 | Upper. |
| Assc. File & ID: | `p_file_source` (select `sil.lookup.fileSourceCodes`) + `p_assoc_file_id` (text 10/10) | | N | | Both or neither. |
| Client Type: | `p_file_client_type` | select | N | | Fixed: A "A - Licensee", B "B - Secondary Licensee" |
| Issue Date From / To | `p_issue_date_from` / `_to` | popCal | N | 10 | |
| Expiry Date From / To | `p_expiry_date_from` / `_to` | popCal | N | 10 | |
| Sort By: | form `sortBy` | radio `adminOrg` "Admin Org" / `clientName` "Client Name" / `fileType` "File Type" | | | Default `adminOrg`. Sets `p_sort_by_org_ind` / `p_sort_by_client_ind` / `p_sort_by_filetype_ind` = Y/N. |

Results:

| Column | Property |
|---|---|
| Admin Org Unit | `org_unit_code` |
| Client Name | `client_name` |
| Client Type | `file_client_type_desc` |
| File Type | `file_type_code` |
| File ID | `forest_file_id` |
| File Status | `file_status_desc` |
| File Issue Date | `file_issue_date` |
| File Expiry Date | `file_expiry_date` |

Then **Select** (with `searchRequest`; the row posts hidden `updateBean.file_type_code` and `updateBean.forest_file_id`) or **Details** (otherwise).

#### Buttons

| Label | userAction | Behaviour | Roles |
|---|---|---|---|
| Search | `Search` | `SIL_001_TENR_SRCH_V002.MAINLINE` `GET`; then `refreshFilteredCodes()`; zero rows → "No records found." | standard six |
| Clear | `Clear` | `clearDataBean()`: new bean, client cleared, defaults, refresh lists | same |
| Refresh | `Refresh` | No action branch. Lists are refreshed in `initFromRequest` on every request. | same |
| magnifiers | `searchClient` / `searchMgmt` | `requestSearch(..., "sil001TenureSearchAction")` | |
| Select | `Select` | `createSearchResponse(updateBean.clone())`. Callers use `forest_file_id`. | same |
| Details | `Details` | **No action branch**, so the screen just re-displays | |
| Back | | | |

#### Validation (`Search`)

1. **searchCriteria.** Counts the other criteria. If Admin Org Unit is entered and fewer than 2 others are given: `sil.web.error.criteria_plus` "In addition to Admin Org Unit, at least two other criteria must be entered."
2. Client field.
3. Admin Org Unit required: "Admin Org Unit is mandatory."
4. File source and ID both or neither: `sil.error.usr.field.and` "If either Associated File Source or Associated File Source ID are entered they both must contain values."
5. Issue / expiry From ≤ To.
6. Date formats. The labels in code are "Issue Date To", "Issue Date To", "Expiry Date To", "Expiry Date To" (copy/paste labels).
7. `EnsureBlankValidator`: Mgmt Unit ID must be blank when Mgmt Unit Type is blank: `sil.error.usr.mandatory.blank` "If Mgmt Unit ID is blank, Mgmt Unit Type must be blank." (literal parameter substitution).
8. Mgmt type/id exists (function `SIL_EDIT_MGMT_UNIT` ≠ Y): "Invalid Management Unit type/id combination."
9. `AlphaNumericValidator` on Mgmt Unit Type, File ID (`%` allowed), Assc. File ID, Client ID and Client Location: "{0} must be alpha numeric [A-Z, 0-9]".

#### Data access

`SIL_001_TENR_SRCH_V002.MAINLINE` (`pkgdefinitions/sil/Sil001TenrSrch`). Parameters:

`P_ACTION`, `P_FOREST_FILE_ID`, `P_FILE_TYPE_CODE`, `P_ADMIN_ORG_UNIT_NO`, `P_CLIENT_NAME`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_FILE_CLIENT_TYPE`, `P_FILE_STATUS_ST`, `P_MGMT_UNIT_TYPE`, `P_MGMT_UNIT_ID`, `P_ISSUE_DATE_FROM`, `P_ISSUE_DATE_TO`, `P_EXPIRY_DATE_FROM`, `P_EXPIRY_DATE_TO`, `P_ASSOC_FILE_ID`, `P_FILE_SOURCE`, `P_TENURE_TYPE`, `P_FILE_NAME`, `P_SORT_BY_ORG_IND`, `P_SORT_BY_CLIENT_IND`, `P_SORT_BY_FILETYPE_IND`, `P_SALVAGE_IND`, `P_CASH_SALE_IND`, `P_TRACE_IND`, `P_ERROR_MESSAGE`, `P_SEARCH_RESULTS`.

The package body is **not in this repo** (external FTA/SIL schema). Matching rules are therefore unknown, apart from File ID accepting `%`. (Check nr-mof-db `PACKAGE_BODIES` by name before porting: SIL35 and SIL67 turned out to be there.)

---

### SIL002 Timber Mark Search

**JSP:** `sil002MarkSrch.jsp`. Title "SIL002 - Timber Mark Search".

**Struts:** `/sil002MarkSrchAction` → `Sil002MarkSrchAction` (direct). Form `sil002MarkSrchForm`.

| Forward | Target |
|---|---|
| `searchClient` | SIL21 |
| `searchFile` | SIL001 |
| `searchMgmt` | SIL004 |
| return `sil003CtBlkShAction` | SIL003 |

**Entry:** sub-search from SIL003 (`searchTM`, `searchCPFile`), which is itself reached from RESULTS305 `searchTimber`. Also from SIL001/004/21 via return forwards. No menu item.

#### Fields

| Label | Property | Control | Size / max | Notes |
|---|---|---|---|---|
| District: | `p_admin_org_unit_no` | select + mandatory icon (**not** actually validated as required) | | `sil.lookup.districtOrgUnitCode`. Default user org unit, if blank and no updateBean file. |
| Mgmt Unit: | `p_mgmt_unit_type` (1/1) + `p_mgmt_unit_id` (2/2) | text + magnifier `setSubmitTarget('searchMgmt','Content')` | | |
| File ID: | `p_forest_file_id` | text + magnifier `searchFile` | 10/10 | Upper. |
| CP: | `p_cutting_permit_id` | text | 3/3 | Upper. |
| Timber Mark: | `p_timber_mark` | text | 6/6 | Upper. |
| File Type: | `p_file_type_code` | select | | `sil.lookup.filteredFileTypeCodes` (filter `P` when private-mark-only = Y) |
| Mark Status: | `p_mark_status_st` | select | | `sil.lookup.markStatusCode` |
| Client Number: | `clientDisplayFieldSearch.id` (10/8) / `.locationCode` (2/2) + magnifier `searchClient` | | | |
| Client Name: | `p_client_name` | text | 35/60 | Upper. |
| Issue / Expiry Date From–To | 4 popCal | | | |
| Sort By: | form `sortBy` (int) | radio 1 District / 2 Client Name / 3 File Type | | Default 1. Maps to `p_sort_by_org_ind` / `client` / `filetype` = Y. |

If session attribute `PRIVATE_MARK` = `"true"`, `private_mark_only_ind` defaults to Y (then the attribute is removed).

Results (shown only when `rowsExist != N`, "row(s) returned"):

| Column | Property |
|---|---|
| District | `org_unit_code` |
| Client Name | `client_name` |
| Client Number | `client_number` + `client_locn_code` |
| File Type | `file_type_code` |
| File ID | `forest_file_id` |
| CP | `cutting_permit_id` |
| Timber Mark | `timber_mark` |
| Mark Certificate | `certificate` (the certificate link is commented out) |
| Mark Status | `mark_status_st` |
| Mark Issue Date | `mark_issue_date` |
| Mark Expiry Date | `mark_expiry_date` |

Then Select (with `searchRequest`; posts hidden `updateBean.*` row values) or Details (no branch, so no-op).

#### Buttons

| Label | userAction | Behaviour |
|---|---|---|
| Search | `Search` | Sets sort indicators; `SIL_002_MARK_SRCH_V002.MAINLINE` `GET`; refresh lists. Zero rows → "No records found." Otherwise `rowsExist=Y`. If the timber mark is valid (function `SilEditTimberMarkBean` = Y), adds the confirmation `sil.web.warning.mark.search` "Valid timber mark provided. All other search criteria ignored." |
| Clear | `Clear` | `clear(request)`: new bean, client cleared, `setDefaults` |
| Select | `Select` | `createSearchResponse(updateBean.clone())`. SIL003 uses `timber_mark`, or `p_forest_file_id` + `p_cutting_permit_id` when it was a `searchCPFile`. |
| magnifiers | `searchClient` / `searchFile` / `searchMgmt` | return path `sil002MarkSrch` |

Roles: standard six.

#### Validation (`Search`)

1. Client field.
2. **searchCriteria** (skipped when the timber mark is valid): at least 1 criterion. Otherwise `sil.web.error.criteria` (**no text in the bundle**).
3. Date From ≤ To and date formats.
4. `fileIdCPValidator`:
   - 10-char file id without CP → `SIL_EDIT_FILE_ID` ≠ Y → "Invalid File ID."
   - file + CP → `SIL_EDIT_MANAGED_BY_FILE_CP` ≠ Y → "Invalid File CP combination."
5. Mgmt type/id exists → "Invalid Management Unit type/id combination."
6. CP requires File ID: "If File ID is blank, CP must be blank."
7. Mgmt Unit ID requires Type: `sil.error.usr.mandatory.anyValue` "Mgmt Unit (Type) must be entered when Mgmt Unit (ID) is."
8. Primary ID / Primary Detail require Land District: "Land District must be entered when Primary ID is." (those fields are not on the JSP).

#### Data access

`SIL_002_MARK_SRCH_V002.MAINLINE`. Parameters:

`P_ACTION`, `P_FOREST_FILE_ID`, `P_CUTTING_PERMIT_ID`, `P_TIMBER_MARK`, `P_FILE_TYPE_CODE`, `P_ADMIN_ORG_UNIT_NO`, `P_DISTRICT_ADMIN_ZONE`, `P_CLIENT_NAME`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_FILE_CLIENT_TYPE`, `P_MARK_STATUS_ST`, `P_MGMT_UNIT_TYPE`, `P_MGMT_UNIT_ID`, `P_ISSUE_DATE_FROM`, `P_ISSUE_DATE_TO`, `P_EXPIRY_DATE_FROM`, `P_EXPIRY_DATE_TO`, `P_SALVAGE_IND`, `P_CERTIFICATE`, `P_LAND_DISTRICT`, `P_PRIMARY_ID`, `P_PRIMARY_DETAIL`, `P_PRIVATE_MARK_ONLY_IND`, `P_SORT_BY_ORG_IND`, `P_SORT_BY_CLIENT_IND`, `P_SORT_BY_FILETYPE_IND`, `P_TRACE_IND`, `P_ERROR_MESSAGE`, `P_SEARCH_RESULTS`.

The body is not in this repo.

---

### SIL003 Cut Block Search

**JSP:** `sil003CtBlkSh.jsp`. Title "SIL003 - Cut Block Search".

**Struts:** `/sil003CtBlkShAction` → `Sil003CtBlkShAction` (direct). Form `sil003CtBlkShForm`.

| Forward | Target |
|---|---|
| `searchClient` | SIL21 |
| `searchFile` | SIL001 |
| `searchTM` | SIL002 |
| return `results305MultiTenureAction` | RESULTS305 |

**Entry:** RESULTS305 Multi-Tenure `searchTimber`; SIL001/002/21 return forwards.

#### Fields

| Label | Property | Size / max | Notes |
|---|---|---|---|
| District: | `p_org_unit` (select, `sil.lookup.districtOrgUnitCode`) | | Default user org unit (`setDefaults`). |
| File ID: | `p_forest_file_id` + magnifier `searchFile` | 10/10 | Upper. |
| CP: | `p_cutting_permit_id` | 3/3 | Upper. |
| Timber Mark: | `p_timber_mark` + magnifier `searchTM` | 6/6 | Upper. |
| Cut Block: | `p_cut_block_id` | 10/10 | Upper. |
| Client Number: | `clientDisplayFieldSearch.id` (8/8) / `.locationCode` (2/2) + magnifier `searchClient` | | |
| Client Name: | `p_client_name` | 35/60 | Upper. |
| Block Status: | `p_block_status_st` (select, `sil.lookup.blockStatus`) | | |
| Managed by File/CP: | `p_managed_by_file` (8/8) + `p_managed_by_cp` (3/3) + magnifier `searchCPFile` | | Upper. `searchCPFile` opens SIL002 and its return fills these two fields. |
| Harvest Date From / to | `p_harvest_start_date_from` / `_to` (popCal) | | |
| Sort By: | `sortBy` radio 1 District / 2 Client Name / 3 File ID | | Default 1 → `p_r_district` / `p_r_client_name` / `p_r_file_id` = Y. |

Results ("N rows returned" when `rowsExist`):

| Column | Property |
|---|---|
| District | `org_unit_code` |
| Client Name | `client_name` |
| Client Number | `client_number` |
| File ID | `forest_file_id` |
| CP | `cutting_permit_id` |
| Timber Mark | `timber_mark` |
| Cut Block | `cut_block_id` |
| Block Status | `block_status_st` |
| Harvest Start Date | `disturbance_start_date` |
| Harvest End Date | `disturbance_end_date` |

Then Select (with `searchRequest`; posts hidden `updateBean.*` values) or Details (no branch).

#### Buttons

| Label | userAction | Behaviour |
|---|---|---|
| Search | `Search` | `SIL_003_CUTBLK_SRCH_V002.MAINLINE` `GET`; zero rows → "No records found." |
| Clear | `Clear` | `clearDataBean()` |
| Select | `Select` | `createSearchResponse(updateBean.clone())` |
| magnifiers | `searchClient`, `searchFile`, `searchTM`, `searchCPFile` | |

Roles: standard six, including `SIL003CTBLKSHACTION/searchCPFile`.

#### Validation (`Search`)

1. Client field.
2. **searchCriteria.** File ID and Timber Mark count as 2 each; every other criterion counts as 1. If District is set and the count is below 2: `sil.web.error.cutblock.search.required` "If the Timber Mark or File ID are not provided then District and at least two other search criteria are required."
3. District is required unless File ID or Timber Mark is given (same message).
4. File ID / File+CP existence: "Invalid File ID." / "Invalid File CP combination."
5. Timber Mark existence: "Invalid Timber Mark."
6. CP requires File ID: "If File ID is blank, CP must be blank."
7. Chain:
   - Managed-by CP requires Managed-by File: `sil.web.error.blankWhenBlank` "If Managed By File is provided, Managed By - CP  must be provided." (parameters as coded)
   - then Managed-by file / file+CP existence: "Invalid Managed by File." / "Invalid Managed By File/CP combination."
8. Harvest date formats and From ≤ To.

#### Data access

`SIL_003_CUTBLK_SRCH_V002.MAINLINE`. Parameters:

`P_ACTION`, `P_ORG_UNIT`, `P_CLIENT_NAME`, `P_LEGAL_FIRST_NAME`, `P_LEGAL_MIDDLE_NAME`, `P_DESCRIPTION`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_FILE_CLIENT_TYPE`, `P_FOREST_FILE_ID`, `P_CUTTING_PERMIT_ID`, `P_TIMBER_MARK`, `P_MANAGED_BY_FILE`, `P_MANAGED_BY_CP`, `P_CUT_BLOCK_ID`, `P_BLOCK_STATUS_ST`, `P_HARVEST_START_DATE_FROM`, `P_HARVEST_START_DATE_TO`, `P_DISTRICT_ADMIN_ZONE`, `P_R_DISTRICT`, `P_R_CLIENT_NAME`, `P_R_FILE_ID`, `P_ERROR_MESSAGE`, `P_CUT_BLOCK_RESULTS_RESULTS`.

The body is not in this repo.

#### Notes

- `isFileCPSearch` is an **instance field on the (singleton) Action**. It is shared across users and requests, so it is not thread-safe.

---

### SIL004 Management Unit Search

**JSP:** `sil004MgmtSrch.jsp`.

**Struts:** `/sil004MgmtSrchAction` → `Sil004MgmtSrchAction`. Form `sil004MgmtSrchForm`. Return forwards `sil002MarkSrch` and `sil001TenureSearchAction`.

**Entry:** `searchMgmt` from SIL001 and SIL002.

#### Fields

| Label | Property | Control | Source |
|---|---|---|---|
| Management Unit Type: | `dataBean.p_mgmt_skey` | select | `sil.lookup.mgmtUnitTypeCode`; label `description` |

There are no validators.

Results:

| Column | Property |
|---|---|
| Management Unit Type | `mgmt_unit_type_desc` |
| Management Unit ID | `mgmt_unit_id` |
| Management Unit Name | `description` |

Then Select (with `searchRequest`). Rows post hidden `dataBean.mgmt_unit_type_code` and `dataBean.mgmt_unit_id`. Select returns a clone of the whole **dataBean**, with those two posted values; callers read `mgmt_unit_type_code` and `mgmt_unit_id`.

#### Buttons

| Label | userAction | Behaviour |
|---|---|---|
| Search | `Search` | `SIL_004_MGMT_SRCH_V002.MAINLINE(P_ACTION='GET', P_MGMT_SKEY, P_ERROR_MESSAGE, P_SEARCH_RESULTS)`; zero rows → "No records found." |
| Select | `Select` | Return to the requestor |
| Back | | |

Roles: standard six.

#### Notes

- **Likely broken:** each result row contains `<html:hidden name="fta001TenureSearchForm" property="selectedIndex" .../>`, a bean that does not exist in RESULTS. Struts throws "Cannot find bean ... in any scope" when results render. This is unverified at runtime.

---

### SIL53 Management Unit Search / SIL54 Nursery Search / SIL55 Request Key Search / SilSampleSubSearch (status)

| Item | struts-config | Action / Form classes | JSP | Reachable? |
|---|---|---|---|---|
| SIL53 | `/sil53ManagementUnitSearch` (adapter → `Sil53ManagementUnitSearchAction`, form `Sil53ManagementUnitSearchForm`) | exist; packagemap `Sil53OrgMgmtUnitSearchBean` → `SIL_53_MGMT_UNIT_SEARCH_V002.GET_ORG_MGMT_UNIT_SEARCH` | **`sil53ManagementUnitSearch.jsp` missing** | No caller and no menu item. Not in the role matrix. Dead. |
| SIL54 | `/sil54NurserySearch` (adapter → `Sil54NurserySearchAction`; forwards `searchClient`, `searchRequestKey`) | exist; `pkg_sil54_nursery_search.GET_NURSERY_SEARCH` | **missing** | Only from SIL21/SIL55 return forwards. Dead (SPAR leftovers). |
| SIL55 | `/sil55RequestKeySearch` (adapter → `Sil55RequestKeySearchAction`; forwards `searchClient`, `searchOpeningTenure` → `/sil56OpeningTenureSearch.do` (no such mapping), `searchNursery`) | exist; `pkg_sil55_request_key_search.GET_REQUEST_KEY_SEARCH` | **missing** | Dead. |
| SilSampleSubSearch | No action mapping. SIL21 only has a forward `silSampleSubSearch` → `/silSampleSubSearch.do`. | `SilSampleSubSearchAction` / `Form` exist | none | Dead. |
| Sil56OpeningTenureSearch | No mapping | `Sil56OpeningTenureSearchAction` / `Form` and packagemap `Sil56OpeningTenureSearchBean` → `pkg_sil56_openingtenure_search` exist | none | Dead (superseded by SIL56 above). |

These should **not** be ported.

---

### SIL99 User Organization Default (status)

- **Menu.** `Menu6_3` "User Organizations" → `sil99UserOrgDefaultAction.do?isMenuPick=true` is commented out in `menuLinks.js`; that slot now holds "Treatment Regimes".
- **struts-config.** It declares form bean `sil99UserOrgDefaultForm` (`sil/common/web/form/Sil99UserOrgDefaultForm`) and action `/sil99UserOrgDefaultAction` (adapter → `silPath` `sil/common/web/action/Sil99UserOrgDefaultAction`, input/success/failure `/sil99UserOrgDefault.jsp`). The backAction mapping also has a forward to it.
- **Missing pieces.** **The Java classes `Sil99UserOrgDefaultForm`, `Sil99UserOrgDefaultAction` and `Sil99UserOrgDefaultBean` do not exist in the source tree, and `sil99UserOrgDefault.jsp` does not exist.** packagemap still maps `Sil99UserOrgDefaultBean` → `SIL_99_USER_ORG_DEFAULT_V002.MAINLINE` (the package is not in this repo; `DBA_COMMANDS` grants execute on it).
- **`SilUser`.** `SilUser.defaultUserApplicationOrgUnit()`, which read `MOF_USER_ORG_DEFAULT`, is commented out.
- **Matrix.** `SIL99USERORGDEFAULTACTION` is granted to UPD, DECL, APPR and ADMIN. `/Save` is granted to UPD, DECL, APPR and ADMIN. `/Go` is granted to DECL and ADMIN.
- **Behaviour today.** A direct request would fail: the form-bean class cannot be found. In RESULTS the default org unit now comes from the WebADE selected organization (`ResultsUser.getUser_org_unit()`).
- **Intended purpose** (from names): let a user with several org units choose and save a default org unit per application. **Do not port** unless the business confirms; WebADE/organization selection replaces it.

---

### SIL98 Default Client Location (+ `multiClientSelection.jsp`)

#### `multiClientSelection.jsp` (WebADE multi-client chooser)

- **Configured in web.xml** on the RESULTS action servlet: `webade.user.context.switch.enabled=true`, `webade.user.context.switch.page=/multiClientSelection.jsp`.
- **Shown by** the WebADE library (not RESULTS code) when a BCeID user is authorized for more than one client. It runs before the user reaches RESULTS screens.
- **Content.** A 400px table titled "Ministry of Forest Client Selector", with text:
  > **ATTENTION:** We have detected that you have the ability to act on behalf of multiple clients.
  >
  > From this screen you can choose which client you are going to do work on behalf of for this session. Once you have selected a client number from the list, choose "**Continue**" and you will be acting on behalf of that client for the entire session. In order to change to another client, simply close the browser and restart your session with this application and you will be prompted with this dialog again.

  This is followed by `<mof:userContextForm />`, a WebADE tag that renders the client list and the Continue button.
- **Unclear.** The JSP declares only the `webadeutil` taglib prefix, not `mof`. Unless the WebADE framework processes the tag differently, the tag would be emitted literally. The form content and behaviour live in the external WebADE jar and cannot be determined from this repo.
- **Effect.** The selected client becomes `user.getDefaultClient()`, which drives `SilUser.getUser_client()` and therefore every licensee default and client lock described above.
- **Port.** Implement as a post-login client picker when the IdP or authorization returns several clients for a BCeID user.

#### Sil98 Default Client Location screen

- **struts.** `/sil98DefaultClientLocationAction` → `sil/common/web/action/Sil98DefaultClientLocationAction` (extends `SilAction`; **not** via the adapter). Form `sil98DefaultClientLocationForm` (`Sil98DefaultClientLocationForm`, session, `validate=true`).
  - Input/success/failure `/sil98DefaultClientLocation.jsp`. **That JSP does not exist.**
  - `success_forward` → `/indexAction.do` (redirect).
  - Global forward `defaultClientLocation` → `/sil98DefaultClientLocationAction.do?userAction=&p_forward=Y` (redirect).
- **Trigger.** `SilRequestProcessor.processActionPerform` would forward any request to `defaultClientLocation` when all of these hold:
  - the servlet-**context** init param `enable-default-client-location` is `TRUE`,
  - the action is not Sil98,
  - `ClientLocationManager.userMayHaveClientLocation(user)` (the user has a client number),
  - `user.getUser_client_locn()` is blank.

  In web.xml the param is defined as a **servlet** init-param with value `false`, so `getServletContext().getInitParameter` returns null. **The screen is never triggered.**
- **Form fields (from code).**

  | Field | Source |
  |---|---|
  | `p_client_number` | user's client, formatted `00000000` |
  | `p_client_name` / `p_client_display_name` | `SIL_GET_CLIENT_NAME`, falling back to the number |
  | `locations` | list of `ClientLocation(code, name, expired)` from `SIL_98_DFLT_CLIENT_LOCN_V001.GET_LOCATIONS` |
  | `p_client_location` | selected location; default = current default location from `GET_DEFAULT` |
  | `p_forward` | `Y` = after saving, continue to the index page |
  | `userCanChangeLocation` | user has a client |

- **Actions.**

  | Action | Behaviour |
  |---|---|
  | `""` | Load locations and the current default |
  | `Save` | Validator: the location must exist for the client and not be expired, otherwise `sil.web.error.client_locn_expired` "Client Location is expired." Then `SilUser.setUser_client_locn(loc)` → `ClientLocationManager.setDefaultClientLocation` → `SIL_98_DFLT_CLIENT_LOCN_V001.SET_DEFAULT` (`put`; commit if `p_error_message` is empty, else rollback and throw). Message `sil.web.warning.save.success` "Save successful." If there are no errors and `p_forward=Y`, forward `success_forward` → `/indexAction.do`. |

- **Security.** `SIL98DEFAULTCLIENTLOCATIONACTION` is **absent from the role matrix**, so WebADE would deny it (`sil.web.error.usr.not-authorized`).
- **Still used in practice.** `SilUser.getUser_client_locn()` → `ClientLocationManager.getDefaultClientLocation(appCode, guid, client, userid)` → `SIL_98_DFLT_CLIENT_LOCN_V001.GET_DEFAULT` is called by live screens. For example, RESULTS110 defaults `p_user_client_locn_code`. On exception it returns `"00"`.
- **Port.** Treat the default client location as a per-user and application preference read at login. The selection screen itself is dormant.

---

### Summary of in-scope screen quirks to preserve or decide on

1. **Minimum-criteria rules differ per screen.** Error texts often do not match the rule. For example, `results.web.error.user.searchCriteriaRequired` says "a minimum of two criteria" but the code requires one from a list.
2. **Opening ID (SIL56) and Standards ID (RESULTS110) override all other criteria.** Each shows an informational message.
3. **Licensee scoping depends on the UI.** It relies on the disabled client field plus PL/SQL client filters. SIL56 never passes `p_user_client_number`, so an Opening ID search by a licensee is unrestricted.
4. **Wildcard behaviour varies by field and screen.** Prefix, contains or exact; case-sensitive in some places (licensee opening id on 105/110). User-typed `%` is honoured.
5. **No ORDER BY** on RESULTS120 and RESULTS125.
6. **Paging is fixed at 50 rows per page** through `/pagerAction`. There is no export or print on any of these screens.

## Inbox, approval workflow and data submission

This section covers the approval "inbox" (RESULTS201) and the screens it routes to: standards approval (205), the standards list popup (206), the pre-approve comment popup (202) and amalgamation approval (210). It also covers the data-submission screens that feed it: the FRPA s.108 application (108), opening amalgamation submission (345) and annual silviculture accomplishments (341). After the screens it documents the shared confirm/reason popups, the e-mail notifications and the status transitions.

Paths are relative to `source/ear/src/main/` (Java under `java/ca/bc/gov/mof/results/`, JSP under `webapp/`) and `database/ddl/pkg/` (PL/SQL).

General conventions used by every screen below:
- **Action dispatch.** Every Struts form here extends `SearchForm`/`SilForm`. `setSubmitAction(x)` copies a non-blank `submitAction` into `userAction`, so a JS-set hidden `submitAction` acts exactly like pressing a `userAction` button with that value. WebADE checks authorization on `<UPPER(struts path without "/")>/<userAction>` (see matrix).
- **Messages.** These come from `ApplicationResources.properties`. Common ones:
  - `results.web.warning.save.success` = "Save successful."
  - `results.web.warning.delete.success` = "Delete successful."
  - `results.web.warning.submit.success` = "Submit successful."
  - `results.web.error.usr.noRecord` = "No records found."
  - `sil.web.exception.trace` = "System Exception\n{0} {1}."
  - `results.web.usr.database.record.modified` = "Another user has modified this data, please reload data before making changes. (Table {2} Package/procedure {0},{1})"
  - `results.web.usr.database.record.modified2` = "Another user has modified this data, please reload data before making changes."
  - `results.web.usr.database.record.modified.inbox` = "Data has been modified since the search results were generated. Click 'Search' to reselect data and then retry the operation."
  - `results.web.usr.database.invalid.function` = "Unknown database action - {0}"
  - `results.web.usr.database.unexpected` = "An unexpected error has occurred in package/procedure {0}, {1} - {2}, {3}."
  - `results.web.usr.database.record.toomany` / `.duplicate` / `.invalid`: generic messages with the table and package/procedure names.
- **Page size.** `header.jsp` declares `maxRecords = 50`, `nextString = "[Next]"`, `prevString = "[Prev]"` and `resultPageString = "Result Pages:"`.
- **Role abbreviations.** VIEW, RPT, UPD, DECL, PREV, APPR, ADMIN, PVIEW and PUPD, as in the matrix. In the matrix the PREV column is blank for almost every action in this section, including the base `RESULTS201INBOXSRCHACTION`. A user who has *only* RESULTS_PREVIEW therefore cannot open the inbox. In practice previewers must also hold another role, such as UPD or DECL. PREV is the **only** role granted `…/Pre-Approve` (APPR and ADMIN are not).

---

### RESULTS201 Inbox Search

- **JSP:** `results201InboxSrch.jsp`. It includes `header.jsp`, `checkError.jsp` and `footer.jsp`, and uses `pg:pager` from pager-taglib. JS comes from `javascript/submit.js` and `javascript/confirmDelete.js` (both included by `header.jsp`) plus an inline script.
- **Struts:** path `/results201InboxSrchAction`. Action `Results201InboxSrchAction` (1694 lines). Form `results201InboxSrchForm` = `Results201InboxSrchForm`, scope **session**, `validate="true"`, input `/results201InboxSrch.jsp`.
- **Forwards:**
  - `success` and `failure` → `/results201InboxSrch.jsp`
  - `searchClient` → `/sil21ClientSearch.do`
  - `searchTenure` → `/sil56OpenTenSrchAction.do`
  - `searchStandards` → `/results501StdsSrchAction.do`
  - `/results108FRPAAppAction`, `/results205StdsProposalAction`, `/results210AmgAppAction`, `/results301OpeningInquiryAction`, `/results505StdsProposalAction`, `/results310StockingStdsAction`: each goes to the matching `.do`
  - `multiStandards` → `/results206StandardsAction.do` (all forwards redirect)
  - Global forward `searchEventTrackHist` → `/results610EventTrackHistAction.do`
- **Helpers:** `biz/Results201ButtonManager` and `biz/Results201FieldManager`, initialised in `setBean`/`setSaveBean` with the screen name `RESULTS201INBOXSRCHACTION`.
- **Purpose:** a ministry or licensee work queue. It lists draft openings (DFT), amendments in progress (AMD) or submitted (SUB), amalgamation requests (AMG), submitted FRPA s.108 relief applications (Relief), and standards regimes (DFT/SUB). It is the launch point for submit, accept, approve, not approve, pre-approve, bulk approve, delete, details and history.
- **Entry points:** the main menu "Inbox". Many screens also return here: `inboxSearch` forwards from other mappings (struts-config lines 378, 482, 610, 614), and Back from 205 and 108.
- **Help file:** `RESULTS/Online_Tech_Specs/Tech_Specs/Inbox/InBox_-_RESULTS201_-_InBox_Search.htm`.

#### Fields

Search header (form 0):

| Label | Property | Control | Req | Max / size | Format | Source | Read-only / hidden | Notes |
|---|---|---|---|---|---|---|---|---|
| Org Unit | `dataBean.p_admin_district_no` | select (blank first) | see validation | – | – | `codesManager.getExtCodes("sil.lookup.orgunit")` → `PKG_SIL_CODE_LISTS.GET_ORG_UNIT`; option value `code`, label `extDescription` | – | Default: ministry user → `user.getUser_org_unit()`. Licensee → no default. |
| Opening (4 parts) | `dataBean.p_opening_number_1..4` | 4 text boxes | – | 4 / 3 / 3 / 4 | `forceFormats` on Search applies `Opening.formatOpeningField1..4` | – | – | The PL/SQL `LPAD`s part 1 to 4, part 2 to 3 with '0', part 4 to 4. Part 1 chars 1-3 = mapsheet grid, char 4 = letter. Part 3 char 1 = quad, char 3 = sub-quad. |
| Opening Id | `dataBean.p_opening_id` | text | – | 10 / 10 | integer | – | – | `IntegerFieldValidator(this,"p_opening_id"," Opening ID ",false,true)` |
| Licensee Opening Id | `dataBean.p_licensee_opening_id` | text | – | 30 / 30 | – | – | – | Matches with `LIKE value%` |
| Client | `clientDisplayField.id` | text | – | 8 / 10 | – | `Sil30ValidatingClientDisplayField` | **disabled** when `protectClient` (licensee) | Licensee default = `user.getUser_client()` and protected. Maps to `p_client_number`. |
| Client Locn | `clientDisplayField.locationCode` | text | – | 2 / 2 | – | – | – | Maps to `p_client_locn_code`. Search icon → `setSubmit('searchClient')`. |
| Licence No | `dataBean.p_licence_no` | text | – | 6 / 6 | uppercased on Search | – | – | `LIKE value%` |
| CP | `dataBean.p_cutting_permit_id` | text | – | 3 / 5 | uppercased | – | – | exact match |
| Timber Mark | `dataBean.p_timber_mark` | text | – | 6 / 8 | uppercased | – | – | exact |
| Cut Block | `dataBean.p_cut_block_id` | text | – | 10 / 10 | uppercased | – | – | exact. Search icon → `setSubmitTarget('searchTenure','Content')` |
| Status | `dataBean.p_opening_status_code` | select, **hard-coded options** | – | – | – | `"" / AMG Amalgamate / AMD Amended / DFT Draft / SUB Submitted / RELIEF Relief` | – | `openingStatusCodes` (`results.lookup.openingStatCodes`) is loaded but unused by the JSP. APP is rejected by the `noApp` validator. |
| XML File Name | `dataBean.p_xml_file_name` | text | – | 50 / 50 | – | – | – | `RESULTS_ELECTRONIC_SUBMISSION.USER_FILENAME` exact match |
| Standards ID | `dataBean.p_standards_id` | text | – | 10 / 10 | integer | – | – | Search icon → `setSubmitTarget('searchStandards','Content')` (501 search) |
| Sort By | `dataBean.p_sort_by` | radio `T` = Type, `S` = Submitted Date | – | – | – | – | – | Default `T` |
| Pre-Approved | `dataBean.p_preapproved_ind` | checkbox | – | – | Y/N | – | – | `reset()` sets N when absent. When Y, the bulk-approve UI appears and only pre-approved records are returned. |
| (hidden) | `submitAction`, `selectedIndex`, `selectList`, `rejectReason`, `previewComment` | hidden | – | – | – | – | – | Set by JS popups |

Hidden or derived parameters sent on Search (`forceFormats`):
- `p_user_type` = `L` for a non-ministry user, `M` for a ministry user.
- `p_user_role` = `user.getUsersRoleName()`: the highest role in `rolesHierarchy` held by the user.
- `dataBean.items.clear()`, `clearSaveBean()`.

Result grid. It is shown when `dataBean.itemsExist != "N"`. The header reads "**N** rows returned". Each row is its own `<form>` with hidden `submitAction`, `selectedIndex` (= global row index) and `dataBean.multi_ssu_ind`.

| Column | Property | Notes |
|---|---|---|
| Approve (only when `bulkApproveIsVisible`) | checkbox `selectApprove` | Rendered only when `getCheckboxApproveIsVisible(type,status)`: bulk mode and status SUB or AMG. Otherwise the cell is empty. Disabled unless `Approve Selected` is enabled. |
| Type | `inbox_type` | **Link** → `setSubmitFormNum('history', n)` → **History** action. Values: `Opening` (opening status DFT), `Amalgamate` (AMG), `Amendment` (AMD/SUB), `Relief`, `Standards`. |
| Opening ID | `open_id` | Also a hidden `ro.open_id` |
| Licence | `licence` | CBOA prime licence `forest_file_id` |
| Cutting Permit | `cp` | |
| Timber Mark | `tm` | |
| Cut Block | `cb` | |
| Client & Locn | `client_desc` | `client_number||' '||client_locn_code`. For Standards it is only `src.client_number`. |
| Status | `status` | Opening status, relief application status, or standards regime status |
| Cmt (bulk mode only) | `preview_comment_ind` | "Yes" is a link → `showPreviewCommentsPopup(rip_id)` (RESULTS202). Otherwise "No". |
| Submit Date | `submit` | SUB amendment → `oah.submitted_date`. AMD → `op.update_timestamp`. Relief → `sra.submitted_date`. Standards SUB → `sr.update_timestamp`. Otherwise blank. Text, converted by `Sil_Date_Conversion.convert_to_char`. |
| Standards ID | `standards_id` | When `multi_ssu_ind = 'Y'` it renders as `<id>&nbsp;(+)`, a link → `showStandardsPopup(open_id)` (RESULTS206). The value is the regime of the first SU, ordered by `standards_unit_id`. |
| buttons | see below | |

Paging: `<pg:pager maxPageItems="100">`. The index is rendered twice, once at the top of the table and once at the bottom, as "Result Pages: [Prev] 1 **2** 3 [Next]". There is no export or print. A Back button (`resultsTags:backButton`) appears above and below.

#### Buttons / actions

| Label | userAction / submitAction | What it does | Visible / enabled when | Roles (matrix) |
|---|---|---|---|---|
| Search | `Search` | Validators, then `handleGet`: `RESULTS_201_INBOX_SRCH.MAINLINE` with `P_ACTION='GET'`. When there are 0 rows it adds `results.web.error.usr.noRecord`. | always | VIEW RPT UPD DECL APPR ADMIN |
| Clear | `Clear` | `formBean.clearDataBean()`: new bean, clears client, `setDefaultValues()` | always | same as Search |
| (client / tenure / standards search icons) | `searchClient` / `searchTenure` / `searchStandards` | `requestSearch(...)` sub-search. The return is processed by `process*SearchResults`. A licensee cannot pick a client other than their own (silently ignored). Tenure fills licence, CP, TM and CB. Standards fills `p_standards_id`. | always | VIEW..ADMIN |
| Type link | `History` (sent lower-case `history`, compared ignoring case) | Standards row: bucket `p_regime_id = standards_id`, `p_event_tracking_type = 'S'`. Other rows: bucket `p_opening_id`, type `'O'`. Then `requestSearch("searchEventTrackHist", …)` → RESULTS610. | always | VIEW..ADMIN |
| Details | `Details` | Routes by `inbox_type` (see Details routing below) | always | VIEW..ADMIN |
| Submit | `Submit` | `inbox_type = Standards` → `handleSubmitStandards`: `StandardsManager.getStandardsData` then `submitStandards` → `RESULTS_505_STDS_PROPOSAL.SUBMIT`, then `results.web.warning.submit.success` and a re-search. Otherwise → `handleChange("Submit")`: `MAINLINE` `P_ACTION='SUBMIT'` (see PL/SQL), commit, re-search, `save.success`, then the e-mails `districtAmendSubmitEmail` + `licenseeAmendSubmitEmail`. | **visible**: (`Amendment` and status `AMD`) or (`Standards` and `DFT`). **enabled**: `buttonManager.getSaveEnabled(user,"Submit")` = `canPerformAction("RESULTS201INBOXSRCHACTION/Submit")`. Opening security is ENABLE because the button manager has blank opening, client and org. | UPD DECL APPR ADMIN |
| Accept | `<input type=button>` → `getAcceptPopup(idx,'confirmAccept.htm',170,300)`. **On "Accept" the popup calls `setAcceptPopup(true)`, which posts `submitAction='Approve'`**, not `Accept`. | Intended: `handleChange("Accept")` → `MAINLINE` `P_ACTION='ACCEPT'` with status DFT → opening DFT→APP. **As coded**, the post is "Approve" → `handleApprove` → `inbox_type='Opening'` matches no branch → **no-op** (no message). See Notes. | **visible**: `Opening` and `DFT`. **enabled**: `Results201ButtonManager.getAcceptIsEnabled`: sysadmin, or `user_org_unit` equals the row's `admin_district_no`. | Accept: UPD DECL APPR ADMIN. The actual post is checked against `…/Approve`: APPR ADMIN. |
| Approve (row) | button → `getAcceptPopup(idx,'confirmAmendmentApprove.htm',300,300)` for `Amendment`, or `'confirmStandardApprove.htm'` for `Standards` → `submitAction='Approve'` | `handleApprove` by type. Amendment → `handleAmendmentApprove`. Standards → `handleStandardsApprove`. (Amalgamate and Relief branches exist but have no row button.) | **visible**: `fieldManager.getApproveIsVisible(approveEnabled,status)`: status SUB or AMG **and** Approve enabled. JSP renders it only for `inbox_type` Amendment or Standards. **enabled**: `canPerformAction(".../Approve")` | APPR ADMIN |
| Pre-Approve | button → `getPreapprovePopup(idx)` → `confirmPreApprove.jsp` → `setPreapprovePopup(comment)` → `submitAction='Pre-Approve'` | `handlePreApprove`: `RESULTS_INBOX_PREVIEW_PKG.MAINLINE` `P_ACTION='SAVE'` with `p_results_inbox_preview_id = rip_id` (blank → ADD), type-specific key, `p_previewer_comment`. Commit if no error, then re-search. **No success message.** | **visible**: `getPreApprovedIsVisible`: user `isPreview` **and** not Approve-enabled **and** the row's `admin_district_no` is one of `user.getOrgUnits()` **and** `rip_id` is blank (not yet pre-approved) **and** status SUB or AMG. **enabled**: `canPerformAction(".../Pre-Approve")` | PREV only |
| Not Approve | button → `getRejectReasonPopup(idx)` → `getRejectReason.jsp` → `setRejectReasonPopup(text)` → hidden `rejectReason`, `submitAction='Not Approve'` | Validators `rejectNoteLength` and `rejectNoteRequired`, then `handleReject` by type (see Server-side validation and Data access), then a re-search | **visible**: status SUB or AMG (any type). **enabled**: `canPerformAction(".../Not Approve")` | PREV APPR ADMIN |
| Delete | `Delete` (submit, `onclick="return confirmDelete()"`) | `handleDelete`: `MAINLINE` `P_ACTION='REMOVE'` with `p_op_revision_count`. Commit, `delete.success`, re-search. | **visible**: `Opening` and `DFT`. **enabled**: `canPerformAction(".../Delete")` | UPD DECL APPR ADMIN |
| Select All / Deselect All | JS only (`selectYesToAll(n)` / `selectNoToAll(n)`) | Checks or unchecks every checkbox in forms ≥ n | bulk mode. Disabled unless Approve Selected is enabled. | – |
| Approve Selected | JS `listSelected(n)` → `selectList` (comma list of row indexes) and `submitAction='Approve Selected'` | `handleBatchApprove`: for each index → `handleAmendmentApprove` / `handleAmalgamationApprove` / `handleStandardsApprove` / `handleReliefApprove` (each commits independently and sends its e-mail), then one re-search. **No confirmation dialog.** | **visible**: `bulkApproveIsVisible` = `dataBean.p_preapproved_ind == 'Y'`. **enabled**: `canPerformAction(".../Approve Selected")` | APPR ADMIN |
| Back | `resultsTags:backButton` | standard back stack | always | BACKACTION |
| (none) | `Cancel` | returns `success` (no-op) | – | APPR ADMIN |
| (none) | `""` (empty) | When `resultsBucket.getRequery201() == "true"`: reset the flag and re-run `handleGet` (auto refresh after returning from detail screens). Pager links also arrive with an empty action. | – | base action |

Details routing (`action = Details`). It always sets `bucket.p_processRequest = /results201InboxSrchAction`.
- `Amendment`: bucket `p_opening_id`, forward `/results310StockingStdsAction`.
- `Amalgamate`: bucket `p_opening_id`, forward `/results210AmgAppAction`.
- `Relief`: bucket `p_silv_relief_application_id` and `p_opening_id`, forward `/results108FRPAAppAction`. RESULTS108 opens in approve/reject mode.
- `Opening` with status SUB or DFT: bucket `p_opening_id`, forward `/results301OpeningInquiryAction`.
- `Standards` with status SUB: bucket `p_opening_id = ""`, `p_standards_id`, forward `/results205StdsProposalAction`. With status DFT: forward `/results505StdsProposalAction`.
- Any other combination falls through and re-renders the page.

#### Client-side validation (JS)

- `confirmDelete()` (confirmDelete.js): `confirm("Are you sure you want to delete?")`.
- `getRejectReasonPopup(index)`: stores `indexSelector`, then opens `getRejectReason.jsp` with `window.open` (500x600, centred, `_blank`). `setRejectReasonPopup(reasonValue)` submits only if the reason is a string containing a non-whitespace character **and** `indexSelector !== undefined`. A blank reason means nothing happens. It calls `onClickDisableAllButtons(null,true)` and submits form 0.
- `getPreapprovePopup(index)`: opens `confirmPreApprove.jsp` (500x600). `setPreapprovePopup(reasonValue)` sets `previewComment` and `submitAction='Pre-Approve'`, and sets `selectedIndex = index`. **Bug:** it references the undefined JS variable `index` rather than `indexSelector`, which raises a ReferenceError, so Pre-Approve from the inbox never posts in a modern browser. The "no reason" branch also tests `else if (indexSelector)`, which is false for row 0.
- `getAcceptPopup(index, template, w, h)` (confirmDelete.js) opens the template. `setAcceptPopup(result)` posts `submitAction='Approve'` with `selectedIndex` when `result` is truthy. It is shared by Accept, Approve-Amendment and Approve-Standards.
- `showStandardsPopup(openingId)` → `window.open("results206StandardsAction.do?noStack=true&openingId=…","Standards", 290x365, scrollbars, resizable)`.
- `showPreviewCommentsPopup(ripId)` → `window.open("results202PreviewCommentAction.do?noStack=true&ripId=…","Preview Comments", 290x365)`.
- `listSelected(formNumber)`: index = `h - formNumber - 1`, computed from the position of the `<form>` on the page.

#### Server-side validation

Form validators (`initValidators`), keyed by userAction:
- **Search**
  - `clientDisplayField` (Sil30 client validation: client/location existence and format).
  - `openingNumeric` → `sil.error.usr.numeric.int.type` "{0} must be an integer." with label " Opening ID ".
  - `mandatoryFields`: if client id **and** locn are both blank **and** org unit, standards id, opening id and all four opening-number parts are blank → `results.web.error.user.searchCriteriaRequired` "If one of {0} is not included, then a minimum of two criteria must be entered." with {0} = " Org Unit, Opening Id, Opening Number, Standards ID, or Client Number and Location ". The code does not then enforce "two criteria".
  - `standardsNumeric` → integer (" Standards ID ").
  - `noApp`: status `APP` → `results.web.error.usr.entry.not.allowed` "Openings of status APP are not viewable on this screen please select another status." This cannot happen from the UI because APP is not an option.
- **Not Approve**
  - `rejectNoteLength` (`StringLengthValidator` 1800) → `results.web.error.invalid.length` "{0} may not exceed {1} characters." with "Reject Note", 1800.
  - `rejectNoteRequired` → `sil.error.usr.required` "{0} is mandatory." with "Rejection reason".
  - Both validate `saveForm.testBean.p_reject_note`, which `setRejectReason()` fills.

PL/SQL errors in `RESULTS_201_INBOX_SRCH`:
- `results.web.usr.database.record.modified:RESULTS_201_INBOX_SRCH,SUBMIT_AMENDMENT,<table>`: OAH or OPENING not updated on submit (revision count mismatch).
- `results.web.usr.database.record.modified`: approve_amendment.
- `results.web.usr.database.record.modified.inbox`: CHANGE (DFT accept or SUB reject revision mismatch).
- `results.web.usr.database.invalid.function:<action>`.
- Delete calls `RESULTS_DELETE_OPENING`, which can return:
  - `results.web.usr.database.record.activities.exist` = "Deletion is not permitted until all attached activities are deleted."
  - `results.web.usr.database.record.sparRequest.exist` = "Deletion is failed due to the presence of SPAR_REQUEST entries."
  - `results.web.usr.database.record.modified:RESULTS_201_INBOX_SRCH,REMOVE,<table>`
  - geometry package errors.

Other errors by record type:
- Standards approve, reject and submit: `RESULTS_505_STDS_PROPOSAL` modified, toomany, duplicate, invalid and unexpected keys.
- Pre-approve: `results.web.usr.database.record.already_preapproved` = "The selected record had already been pre-approved."
- Amalgamation: see RESULTS210.
- Relief: see RESULTS108.

#### Security / role gating

- Button enablement is the WebADE action check only. The `BaseButtonManager.getSaveEnabled` opening-security check always returns ENABLE because no opening context is set.
- **Accept** additionally requires sysadmin or `user_org_unit == row.admin_district_no`.
- **Pre-Approve** requires `isPreview`, the row's district in the user's org units, Approve *not* enabled, and no existing RIP.
- **Approve** is hidden (not just disabled) when the user lacks `…/Approve`.
- **Client field:** licensee users get their client number pre-filled and the field disabled, and `p_user_type = 'L'`.
- **Data restrictions (PL/SQL `get`):**
  - Licensee scope is enforced only through the client-number criterion; the opening queries do not otherwise use `p_user_type` or `p_user_role`.
  - **Standards rows:**
    - Licensee: DFT standards only, any client match, and `RESULTS_STANDARDS_LINKED_FSP(id) = 'N'`.
    - Ministry VIEW/RPT/UPD/DECL: DFT only.
    - Ministry PREV/APPR/ADMIN: any status `<> 'APP'`, i.e. DFT and SUB.
  - Standards rows are only added when no opening-specific criteria are given (opening id or number, licensee opening id, xml file, licence, CP, TM, CB).
  - Openings with no tenure (`SelectQuery4`) are only included for non-licensee users with no client criterion and no tenure criteria.

#### Data access

- `BasicStore("ca.bc.gov.mof", user, action)` → **`RESULTS_201_INBOX_SRCH.MAINLINE`**. Parameters, in order:
  - `P_ACTION`, `P_USER_TYPE`, `P_USER_ROLE`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_XML_FILE_NAME`, `P_LICENSEE_OPENING_ID`, `P_CUT_BLOCK_ID`, `P_TIMBER_MARK`, `P_CUTTING_PERMIT_ID`, `P_LICENCE_NO`, `P_OPENING_STATUS_CODE`, `P_OPENING_ID`
  - `P_OPENING_NUMBER_1..4`, `P_STANDARDS_ID`, `P_UPDATE_USERID`, `P_SORT_BY`, `P_REJECT_NOTE`, `P_OP_REVISION_COUNT`, `P_CBOA_REVISION_COUNT`, `P_SSU_REVISION_COUNT`, `P_ADMIN_DISTRICT_NO`, `P_AUDIT_EVENT_ID`, `P_PREAPPROVED_IND`, `P_ERROR_MESSAGE`
  - `P_RESULTS` (cursor)
- MAINLINE always calls `results_globals.reset_all` and `set_auditing_enabled_ind('N')` first and last. The actions:
  - `GET`: `get()` builds dynamic SQL (`SelectQuery1r`, `SelectQuery1`, `SelectQuery2`, `SelectQuery3r`, `SelectQuery3`, `SelectQuery5`, conditionally `SelectQuery4`, plus the standards UNION). It runs `INSERT INTO RESULTS201_INBOX_SEARCH_TEMP` (after deleting it), then a static `INSERT … SELECT` of `Relief` rows (`SILV_RELIEF_APPLICATION.silv_relief_appl_status_code='SUB'` and opening status AMD/SUB/APP; `p_opening_status_code='RELIEF'` selects relief only).
  - `ACCEPT`: `Results_Audit.insert_audit_event(APP,'Opening is approved.')` → audit id → `save` → `CHANGE`:
    - status **DFT**: `UPDATE OPENING SET status='APP', approve_date, app_ent_by_userid` with a revision check.
    - status **SUB**: `approve_amendment`: disable auditing; `prepare_for_copy` (delete live stocking); `copy_amendment` (copy `_AMD` stocking into live); `results_standards.recalc_standards_from_geom`; `delete_stocking_amendment`; delete RIP; OAH `app_ent_by_userid` and `approve_date`; `OPENING status='APP'`; if the category has a compliance date rule → `Results_Milestones.update_opening_milestones(...,'N')`. It then returns the MAX audit id.
  - `REJECT`: audit `REJ` "Opening amendment is rejected, status set back to AMD(amended). Rejection note contents: <note>" → CHANGE (SUB): delete RIP for the current amendment, touch OAH, `OPENING status='AMD'` with a revision check.
  - `SUBMIT`: audit `SUB` "Opening is submitted for review." → CHANGE (AMD) → `submit_amendment`: OAH `submitted_by_userid`, `submitted_date=SYSDATE`; `OPENING status='SUB'` with a revision check.
  - `REMOVE`: audit `DEL` "Opening deleted." → `results_delete_opening(opening_id, op_revision_count, user, err)`.
- Cursor columns (adaptor `Results201InboxSrchBeanJDBCAdaptor`): `ADMIN_DISTRICT_NO`, `INBOX_TYPE`, `CLIENT_DESC`, `OPEN_ID`, `OPENING_AMENDMENT_NUMBER`, `SILV_RELIEF_APPLICATION_ID`, `OPENING_AMALGAMATION_ID`, `RIP_ID`, `PREVIEW_COMMENT_IND`, `LICENCE`, `CP`, `TM`, `CB`, `STATUS`, `SUBMIT`, `STANDARDS_ID`, `MULTI_SSU_IND`, `OPENING_NUMBER`, `SUBMITTED_BY_USERID`, `OP_REVISION_COUNT`, `CBOA_REVISION_COUNT`, `SSU_REVISION_COUNT`.
- Opening query variants. Every variant is restricted to `op.opening_status_code IN ('AMD','SUB','AMG','DFT')`, CBOA prime licence, and the latest amendment number for AMD/SUB.
  - `1r`: `cut_block_client` type 'R'.
  - `1`: type 'O' with no 'R'.
  - `2`: `forest_file_client` type 'A' with no O/R cut block client.
  - `3r`/`3`/`5`: the same, restricted to `open_viewable_category` viewable categories.
  - `4`: CBOA with null file, CP and CB (no tenure).
  - RIP is joined by opening_id (amendment), the opening_amalgamation_id of the new opening (`rip2`), and the amalgamated opening (`rip3`).
  - Pre-approved filter: `rip.id>0 OR rip2.id>0`.
- Approve/reject delegation for non-opening types:
  - **Amalgamate**: `RESULTS_210_AMALG_APP.MAINLINE` `GET` then `APPROVE` / `REJECT`.
    - On approve the inbox builds `AmalgamateOpening[]` from `results_amal_opening_object` (function store) and sends a JMS message, `SpatialAgentMessenger.amalgamateOpening(newOpeningId, list, onlineApplication = xml_submission!='Y', user, landStatusDate)`. The queues come from the WebADE prefs `RENDERING_QUEUE_NAME`/`SEA_QUEUE_NAME`, and the land status date from `OpeningDataManager.getLandStatusDate`. **RESULTS210's own Approve does not send this message.**
    - On reject: `P_ACTION='EMAIL'` per opening to set the audit email-sent flag.
  - **Standards**: `StandardsManager.getStandardsData` → only if the regime is still `SUB` → `RESULTS_505_STDS_PROPOSAL.APPROVE` / `REJECT` (`StandardsDataManager`). The SUB guard exists because a regime can appear once per client.
  - **Relief**: `RESULTS_108_FRPA_APP.MAINLINE` `GET` (with tombstone from the user) then `APPROVE` (status `APP`, approved by and date) or `REJECT` (status `DFT`, `p_reject_comment`).
  - **Pre-Approve**: `RESULTS_INBOX_PREVIEW_PKG.MAINLINE` `SAVE`. Keys by type:
    - Amendment: `p_opening_id` + `p_opening_amendment_number`
    - Amalgamate: `p_opening_amalgamation_id`
    - Standards: `p_standards_regime_id`
    - Relief: `p_silv_relief_application_id`

#### Search specifics

- **Criteria and defaults:** as in the field table. Default sort `T`. A ministry user defaults to their org unit. A licensee defaults to (and is locked to) their client.
- **Sort:** done in the PL/SQL `get` cursor.
  - `T` → `ORDER BY 2,14,16,3` = inbox_type, status, standards_id, client_desc.
  - `S` → `ORDER BY 15,3,16,2` = **submit (a `YYYY-MM-DD` string)**, client_desc, standards_id, inbox_type.
  - Docs say "Type, Status, Client and Locn" / "Submitted Date, Client & Locn, Type". The code also sorts by standards id.
- **Paging:** 100 rows per page, client-side via pager-taglib, over the full result held in the session form.
- **Row links:** Type → History (610). Cmt "Yes" → 202 popup. "(+)" Standards → 206 popup.

#### Notes / unclear items

1. **Accept is effectively broken.** `confirmAccept.htm` → `setAcceptPopup` always posts `submitAction='Approve'`. The ACCEPT path (`handleChange("Accept")`, DFT→APP) is unreachable from the UI. The old `showModalDialog` code that submitted `Accept` is commented out. For an identical port, decide whether to reproduce the intent (Accept → `P_ACTION='ACCEPT'`) or the bug; the intent is recommended.
2. **Pre-Approve from the inbox** throws a JS ReferenceError (`index` undefined in `setPreapprovePopup`).
3. **Tenure sub-search.** The `searchTenure` forward goes to `/sil56OpenTenSrchAction.do`, but the return handler checks for searcher `/results56OpenTenSrchAction`. Results from that search may therefore never be applied. Unclear without running.
4. **Bulk-approve index.** `listSelected` uses the page-local form position, but `selectedIndex` and the bean list are global. On pager page 2 and later, the wrong records could be approved. The page size is 100, so this is rare.
5. `handleAmendmentReject`'s `finally` block calls `store.rollback()` whenever `messages.size()>0`. This happens after commit, so it has no effect.
6. Reject of an Amendment does **not** check that the record is still SUB on the Java side; the PL/SQL revision count guards it.
7. Sorting by Submitted Date is a string sort on `YYYY-MM-DD`, which is chronological.
8. Docs say "One of Org Unit or Client/Client Location is mandatory". The code accepts org unit, opening id, any opening-number part, standards id, or client.

---

### RESULTS202 Inbox Pre-Approve Comment (popup)

- **JSP:** `results202PreviewComment.jsp`. Plain `<body>` without frames; `header.jsp` and `checkError.jsp`.
- **Struts:** `/results202PreviewCommentAction`, `Results202PreviewCommentAction`, form `results202PreviewCommentForm` (`Results202PreviewCommentForm`, session, validate=true). Forwards `success` and `failure` → the JSP.
- **Purpose:** read-only display of the previewer's comment. It is opened only from the RESULTS201 Cmt "Yes" link: `results202PreviewCommentAction.do?noStack=true&ripId=<rip_id>` in a 290x365 window named "Preview Comments".
- **Title:** "Inbox Pre-Approve Comment:".

#### Fields

| Label | Property | Control | Notes |
|---|---|---|---|
| (comment) | `dataBean.p_previewer_comment` | `bean:write` (escaped text) | No label |

#### Buttons / actions

| Label | Action | Roles |
|---|---|---|
| Close | `html:reset` with `onclick="window.close()"` | base `RESULTS202PREVIEWCOMMENTACTION`: VIEW RPT UPD DECL **PREV** APPR ADMIN |

On load (empty userAction) the action reads request param `ripId` → `dataBean.p_results_inbox_preview_id` → `handleGet`.

#### Data access

**`RESULTS_INBOX_PREVIEW_PKG.MAINLINE`** (`ResultsInboxPreviewPkg`). Parameters:
- `P_ACTION`, `P_RESULTS_INBOX_PREVIEW_ID`, `P_OPENING_ID`, `P_OPENING_AMENDMENT_NUMBER`, `P_STANDARDS_REGIME_ID`, `P_SILV_RELIEF_APPLICATION_ID`, `P_OPENING_AMALGAMATION_ID`
- `P_PREVIEWER_USERID`, `P_DATE_PREVIEWED`, `P_PREVIEWER_COMMENT`
- `P_ENTRY_USERID`, `P_ENTRY_TIMESTAMP`, `P_UPDATE_USERID`, `P_UPDATE_TIMESTAMP`, `P_REVISION_COUNT`, `P_ERROR_MESSAGE`

Actions:
- `GET`: by PK if given. Otherwise by any non-null combination of the opening + amendment, standards, relief and amalgamation keys.
- `SAVE`: `CHANGE` when the id is non-blank, else `ADD`.
  - `ADD` first looks for an existing row with the same keys; if found → `results.web.usr.database.record.already_preapproved` (no trailing ';'). Otherwise it inserts with `RIP_SEQ.NEXTVAL`, `PREVIEWER_USERID = update_userid`, `DATE_PREVIEWED = SYSDATE`, revision 1.
  - `CHANGE` updates with an optimistic revision check. `DATE_PREVIEWED` is converted with mask `'MM-DD-YYYY HH12:MM:SS'`; the `MM` used for minutes is a legacy bug.
- `REMOVE`: delete with a revision check.
- Errors: toomany, duplicate, invalid and unexpected with `RESULTS_INBOX_PREVIEW_PKG`.

RIP rows are deleted automatically when the item is approved or rejected:
- `approve_amendment` and inbox `CHANGE` REJECT
- `RESULTS_505_STDS_PROPOSAL.APPROVE` / `REJECT`
- `RESULTS_108_FRPA_APP` `approve` and `REJECT`

Whether amalgamation approve or reject deletes the RIP is unclear (not seen in `RESULTS_210_AMALG_APP`).

#### Notes

`handleGet` does not set a package mapping explicitly; it relies on the default mapping for `ResultsInboxPreviewPkgBean`. There is no validation.

---

### RESULTS205 Standards Proposal (approval view from inbox / 501)

- **JSPs:** `results205StdsProposal.jsp` + `results205tabs.jsp` (layer tabs).
- **Struts:** path `/results205StdsProposalAction`. **Action class `Results505StdsProposalAction`** (shared with RESULTS505). Form `results205StdsProposalForm` = **`Results505StdsProposalForm`**, a separate session instance.
- **Forwards:**
  - `success` and `failure` → `/results205StdsProposal.jsp`
  - `standardsProposal` → `/results505StdsProposalAction.do`
  - `/results501StdsSrchAction`, `/results201InboxSrchAction`, `/results505StdsProposalAction`: each goes to the matching `.do`
- **Purpose:** read-only view of a standards regime: header, obligations, org units, clients, attachments, BGC, the layer per tab, and preferred and acceptable species. It offers Approve / Pre-Approve / Not Approve when called from the inbox, or Copy / Save (effective and expiry dates) when called from RESULTS501.
- **Entry:** inbox Details on a `Standards` row with status SUB (bucket `p_standards_id`, `p_processRequest=/results201InboxSrchAction`), or RESULTS501.
  - On load (empty action): `formBean.clear()`. Request param `p_standards_id` overrides the bucket.
  - When the bucket has a standards id and `copy` is blank: `callingScreen = bucket.p_processRequest`, unless that is 205 or 505 itself, then `handleGet`.
- **Help file:** `…/Inbox/InBox_-_RESULTS205_-_Standards_Approval.htm`.

#### Fields

All are `bean:write` (read-only) unless noted.

| Label | Property | Notes |
|---|---|---|
| Standards ID | `standardsBean.standardsRegimeId` | |
| FSP ID | `form.getFsp_Ids_As_Links()` | HTML links to the FSP system |
| Name | `standardsBean.standardsRegimeName` | |
| Ministry Default Standard | `standardsBean.p_default_ind` | "Yes"/"No" |
| Objective | `standardsBean.standardsObjective` | |
| Regulation | `regulationCode` - `regulationDescription` | |
| Geographic | `geographicDescription` | |
| Status | `standardsRegimeStatusCode` - `statusDescription` | |
| Submitted By User | `submittedByUserId` | |
| Regen Obligations: Regen Delay / FG Early / FG Late | `regenDelayOffsetYrs`, `freeGrowingEarlyOffsetYrs`, `freeGrowingLateOffsetYrs` | |
| No Regen Obligations: Early / Late | `noRegenEarlyOffsetYrs`, `noRegenLateOffsetYrs` | |
| Additional Standards | `additionalStandards` | |
| Org Unit(s) | iterate `standardsBean.orgUnits` → `orgUnitName` | 3 per row |
| Client(s) | iterate `standardsBean.clients` → `clientName` | 3 per row |
| Attachments grid | `standardsBean.attachments`: Description, File Name, File Size "n KB", **View** button | View posts in target `_new`. Hidden fields are bound to `results505StdsProposalForm` (the other form!). |
| BGC grid | `standardsBean.bgcZones`: BGC Zone, Subzone, Variant, Phase, Site Series, Site Phase, Seral | |
| Layer tabs | `layerSelected` I/4/3/2/1. Labels "Single", "Layer 4 - Regen", "Layer 3 - Sapling", "Layer 2 - Pole", "Layer 1 - Mature" | Single layer: only the Single tab is a link. Multi layer: only Layers 4-1 are links. Each link → `setAutoScrollSubmit('TabLayerX', …)`. |
| Layer: Target / Min Horiz (m) / Min Pref / Min / Max | `layerBean.p_target_stocking`, `p_min_horizontal_distance`, `p_min_pref_stocking_standard`, `p_min_stocking_standard`, `p_residual_basal_area`, `p_min_post_spacing`, `p_max_post_spacing` | columns: Well Spaced Trees/ha, Residual Basal Area (m2ha), Post Spacing Density (st/ha) |
| Max Coniferous (st/ha) | `layerBean.p_max_conifer` | |
| Height Relative to Comp (cm/%) | `p_hght_relative_to_comp` + `p_tree_size_unit_code` | |
| Preferred Species / Min Height | `preferredSpeciesBean.items` → `species_description`, `min_height` | |
| Acceptable Species / Min Height | `acceptableSpeciesBean.items` | |
| Effective (YYYY-MM-DD) | `standardsBean.effectiveDate` | **Editable** (`BodyTag:popCal`) when callingScreen = 201 and status SUB, or callingScreen = 501. Otherwise text. |
| Expiry (YYYY-MM-DD) | `standardsBean.expiryDate` | Same rule. **Bug:** with callingScreen 201 and status ≠ SUB it displays `effectiveDate`. |
| Reject Note | `standardsBean.rejectNote` | Textarea 12x133 when callingScreen = 201. Otherwise text. |

#### Buttons / actions

| Label | userAction | Behaviour | Visible / enabled | Roles |
|---|---|---|---|---|
| Back | `Back` | forward to `bucket.p_processRequest`; clears the bucket standards id and `standardsBean` | always | VIEW..ADMIN |
| Add New | `Add New` | clears and forwards `standardsProposal` (505) in new mode | only when callingScreen = 501 | UPD DECL APPR ADMIN |
| Edit | `Edit` | `bucket.p_processRequest = /results205StdsProposalAction`, forward 505 | enabled: `buttonManager.getEditEnabled()` = **sysadmin only** | ADMIN |
| Tabs | `TabLayerSingle`, `TabLayer1..4` | sets `layerSelected` and re-gets | – | VIEW..ADMIN |
| View (attachment) | `View` | `handleViewAttachment`, streams the file, returns null | – | VIEW..ADMIN |
| Approve | `Approve` | `handleApprove`: `StandardsManager.approveStandards` → `RESULTS_505_STDS_PROPOSAL.APPROVE(regime_id, effective, expiry, submitted_by, audit_id OUT, user, rev, err OUT)`. Then `save.success`, re-get, e-mail `standardsProposalEmail.txt` ("approved") to the submitter. | callingScreen = 201 and `buttonManager.isApproveVisible`. Enabled: `getApproveEnabled` = `canPerform(…/Approve)` **and** status SUB **and** (sysadmin, or (`isApproval` **and** `getEnableSave()`)). `getEnableSave` = authorized for Save, and (timber-sale org level 'T', or sysadmin, or no FSP, and (new, or user org unit in regime org units, or user client in regime clients)). | APPR ADMIN |
| Pre-Approve | JS `getPreapprovePopup()` → `showModalDialog("confirmPreApprove.jsp")` → `previewComment`, `submitAction='Pre-Approve'` | `handlePreApprove`: `RESULTS_INBOX_PREVIEW_PKG.MAINLINE` SAVE with `standards_regime_id` and `rip_id`; commit, re-get, no message | callingScreen = 201 and `isPreviewVisible` = not Approve-enabled **and** `isPreview` **and** `ripId` blank **and** `get205SaveEnabled()` (status APP/SUB and (sysadmin, or approval/preview with matching org unit or client)) | PREV |
| Not Approve | `Not Approve` | validator `rejectNote` (`RequiredFieldValidator(…"rejectNote","Rejection Note")` → "Rejection Note is mandatory."). `handleReject` → `RESULTS_505_STDS_PROPOSAL.REJECT(..., reject_note, ...)`, then `save.success`, re-get, e-mail ("rejected") | callingScreen = 201. Enabled: `getRejectEnabled` = `canPerform(…/Not Approve)` **and** SUB **and** (sysadmin, or (approval or preview) **and** `get205SaveEnabled`) | PREV APPR ADMIN |
| Copy | `Copy` (button → `setSubmitFormNum('Copy',n)`) | `handleCopy`. Since `currentScreen == RESULTS205STDSPROPOSALACTION`, it puts the new id in the bucket and forwards to 505 | callingScreen = 501. Enabled `get205CopyEnabled`: sysadmin; IDIR with approval, declaration or update; BCEID with declaration or update | UPD DECL APPR ADMIN |
| Save | `Save` | `handleSave` (effective/expiry dates) with 505 Save validators: effective and expiry date format `sil.error.usr.date.format.general` "{0} must be a valid date in the format {1}.", year range, effective ≤ expiry `sil.error.usr.field.lessthanequal` "{0} must be less than or equal to {1}.", plus the full 505 Save set | callingScreen = 501. Enabled `get205SaveEnabled` | APPR ADMIN |

`isApproveVisible` = `approveEnabled || (!approveEnabled && !previewVisible)`. The Approve button therefore shows, disabled, whenever Pre-Approve is not shown.

#### Client-side validation

None beyond the popups. `getPreapprovePopup` uses **`window.showModalDialog`**, which current browsers no longer support. The form it targets (`forms[0]`) has no `previewComment` element. Pre-Approve is therefore non-functional in modern browsers.

#### Data access

- `StandardsManager.getStandardsData` → `StandardsDataManager` (`RESULTS_505_STDS_PROPOSAL` get procs), plus the layer and species stores (`RESULTS_505_SUB_LAYERS`, `RESULTS_505_SUB_SPECIES`).
- APPROVE PL/SQL:
  - audit `APP` "Standard is approved." with `email_sent_ind 'N'` and `user_id = submitter`
  - `STANDARDS_REGIME SET status='APP', REJECT_NOTE=NULL, EFFECTIVE_DATE, EXPIRY_DATE, APPROVED_DATE=SYSDATE, APPROVED_BY_USERID` with a revision check
  - delete RIP
- REJECT: audit `REJ` "Standard proposed is rejected. Rejection note contents: <note>", then `status='DFT'`, `REJECT_NOTE`, the dates, and delete RIP.

#### Notes

- The attachment hidden inputs reference `results505StdsProposalForm`/`results505StdsProposalAction` (copy-paste). View therefore populates the 505 session form, not the 205 one. Unclear whether View works from 205.
- Docs (Business Rules): "If the Regime has an FSP ID and the user is NOT a Sys Admin user then the Save button will be disabled". This matches `getEnableSave`, but 205 Save uses `get205SaveEnabled`, which does **not** check FSP. That is a discrepancy.

---

### RESULTS206 Standards (popup)

- **JSP:** `results206Standards.jsp` (no frames).
- **Struts:** `/results206StandardsAction`, `Results206StandardsAction`, form `Results206StandardsForm` (session). Forwards `success` and `failure` → the JSP.
- **Purpose:** lists the SUs of an opening and their standards regime ids. It is opened from the RESULTS201 "(+)" link: `results206StandardsAction.do?noStack=true&openingId=<id>` (290x365, window "Standards").
- **Title:** "RESULTS206 - Standards".
- **Help file:** `…/Inbox/InBox_-_RESULTS206_-_Standards.htm`.

#### Fields

| Label | Property | Notes |
|---|---|---|
| Opening ID: | `dataBean.p_new_opening_id` | from request param `openingId` |
| SU (grid) | `standards_unit_id` | `<pg:pager maxPageItems=maxRecords (50)>`, but no `pg:index` is rendered, so items beyond 50 are hidden with no paging links (legacy bug) |
| Standards ID (grid) | `stocking_standard_unit_id` | Despite its name, this holds `STANDARDS_REGIME_ID` |

#### Buttons

Close (`html:reset onclick=window.close()`). Base role: VIEW RPT UPD DECL APPR ADMIN. The action also contains dead handlers (`Cancel`, `handleSave`/`handleDelete`/`handleUpdate`) that are never invoked. When there are 0 rows → "No records found."

#### Data access

`RESULTS_206_STANDARDS.MAINLINE(P_ACTION='GET', P_NEW_OPENING_ID, P_ERROR_MESSAGE, P_RESULTS)`. The cursor is `SELECT STANDARDS_UNIT_ID, STANDARDS_REGIME_ID STOCKING_STANDARD_UNIT_ID FROM STOCKING_STANDARD_UNIT WHERE OPENING_ID = :id ORDER BY STANDARDS_UNIT_ID`. Any other action → invalid.function.

---

### RESULTS210 Amalgamation Submission View / Approval

- **JSP:** `results210AmgApp.jsp`. Page title text "RESULTS210 - Amalgamation Submission View".
- **Struts:** `/results210AmgAppAction`, `Results210AmgAppAction`, form `Results210AmgAppForm` (session, form type OPENING).
- **Forwards:**
  - `success` and `failure` → JSP
  - `/results335SpmapAction` → `.do`
  - `/results301OpeningInquiryAction` is returned by `handleRedirect`. **It is not declared in this mapping**; unclear whether a global forward resolves it.
- **Purpose:** an approver reviews an amalgamation request and approves it (merge into the new opening, delete the old ones), rejects it (delete the new opening, revert the list to APP), or pre-approves it.
- **Entry:** inbox Details for `Amalgamate` (bucket `p_opening_id`). On load: when the bucket has an opening id → `clear()` and `handleGet`. Opening id can be either the new AMG opening or one of the amalgamated openings; MAINLINE resolves `p_new_opening_id`.
- **Help file:** `…/Inbox/inbox_-_results210_-_opening_amalgamation_approval.htm`.

#### Fields

Header (read-only):

| Label | Property |
|---|---|
| Submitted By | `dataBean.p_submitted_by_user` (= `OPENING.entry_userid` of the new opening) |
| District | `p_org_unit_code` - `p_org_unit_name` (`org_unit` of `o.geo_district_no`) |
| Submission Date | `p_submission_date` (`OPENING.entry_timestamp` of the new opening) |
| XML Submission | `p_xml_submission` (`OPENING_AMALGAMATION.xml_submission_ind`) |

Section "Amalgamation Opening" (one row, shown when `p_new_opening_id` is non-blank):

| Column | Property |
|---|---|
| Opening Id | `p_new_opening_id` |
| Gross Area (ha) | `p_amg_opening_gross_area` = SUM of the CBOA gross area of all amalgamated openings |
| Actual Disturbance Start | `p_amg_act_harv_start_dt` |
| Post Harvest Declared | `p_amg_ph_declared_dt` |
| Regeneration Due | `p_amg_rg_declared_dt` |
| Free Growing Due | `p_amg_fg_declared_dt` |
| Map | "SP Map" link |
| Details button | – |

The date columns come from `get_milestone_information(opening, 'PH'|'RG'|'FG')`:
- PH: the max declared date, only if all SUs are declared.
- RG/FG: the max declared date if all SUs are declared. Otherwise the max due-late date formatted `YYYY-MM`, or else the late-offset years.

Section "Amalgamation List" (scrolling div 800x140) shows the `bean.items` cursor ordered by `primary_opening_ind DESC`. Columns: Opening Id (`opening_id`), Gross Area (`opening_gross_area`), Actual Disturbance Start, Post Harvest Declared, Regeneration Due, Free Growing Due, Map ("SP Map" → `setIndex(i)`), Primary Opening (`primary_ind` Y/N), Details (`setIndex(i)`).

Hidden fields: `submitAction`, `selectedIndex` (`""` = header row), `rejectReason`, `previewComment`.

#### Buttons / actions

| Label | Action | Behaviour | Visible / enabled | Roles |
|---|---|---|---|---|
| Back (top and bottom) | BACKACTION | back stack | always | (matrix shows no roles for `RESULTS210AMGAPPACTION/Back`; it uses BACKACTION) |
| SP Map | `submitAction=spMap` (URL) | `handleRedirect`: bucket `p_opening_id` = the selected row's opening, or the new opening → forward `/results335SpmapAction` | – | DECL APPR ADMIN |
| Details | `Details` | the same bucket logic → `/results301OpeningInquiryAction` | – | DECL APPR ADMIN |
| Approve | JS `approveConfirm()` → `submitAction='Approve'` | `handleApprove`: `RESULTS_210_AMALG_APP.MAINLINE` `P_ACTION='APPROVE'` → commit → `licenseeAmalgDecisionEmail` ("Approved", "Deleted", list, "The new opening id is N") → `clearDataBean` → messages `results.web.warning.amalgamation.approval.success` "Amalgamation Approval succeeded. An email has been sent to notify the submission user." + `save.success` | visible unless `isPreviewVisible`. Enabled `getApproveIsEnabled` = `hasAuthority(systemAdmin)` or `canPerformAction("RESULTS210AMGAPPACTION/Approve")` | APPR ADMIN |
| Pre-Approve | JS `getPreapprovePopup()` (`showModalDialog` `confirmPreApprove.jsp`) | `handlePreApprove`: RIP SAVE with `p_rip_id` and `p_opening_amalgamation_id`; commit, re-get | `isPreviewVisible` = not Approve-enabled **and** `isPreview` **and** `p_rip_id` blank **and** `user_org_unit == p_org_unit_no` | PREV |
| Not Approve | JS `getRejectReasonPopup()` → `showModalDialog("getRejectReason.jsp?title=amalag")` → `rejectReason`, `submitAction='Not Approve'` | `handleReject`: MAINLINE `REJECT` with `p_reject_note` → commit → e-mail ("Rejected", "Updated", "Rejection Note: \n<note>") → for each list opening `P_ACTION='EMAIL'` (sets audit email-sent) → messages `results.web.warning.amalgamation.rejection.success` " Amalgamation Rejection succeeded. An email has been sent to notify the submission user. All openings have been updated to APP." + `save.success` | enabled `getNotApproveIsEnabled` (sysadmin or `…/Not Approve`) | PREV APPR ADMIN |

After a successful Approve or Not Approve the action calls `formBean.clear()`, so the page renders empty.

#### Client-side validation

`approveConfirm()`: `confirm('Approval of this amalgamation will result in a new opening being created as well as all openings in the list being amalgamated and deleted.\n Are you sure you wish to contine?')`. The typo "contine" is in the original.

`getRejectReasonPopup` / `getPreapprovePopup` use `showModalDialog`. `getRejectReason.jsp` now calls `window.opener.setRejectReasonPopup`, which 210 does not define. Not Approve and Pre-Approve on 210 are therefore broken in modern browsers. A null return is treated as cancel. **There is no server-side required check for the reject note on 210** (the form has no validators).

#### Data access

`RESULTS_210_AMALG_APP.MAINLINE`. Parameters:
- `P_ACTION`, `P_NEW_OPENING_ID`, `P_OPENING_ID`, `P_SUBMITTED_BY_USER`, `P_XML_SUBMISSION`, `P_ORG_UNIT_NO`, `P_ORG_UNIT_CODE`, `P_ORG_UNIT_NAME`
- `P_AMG_OPENING_GROSS_AREA`, `P_AMG_ACT_HARV_START_DT`, `P_AMG_PH_DECLARED_DT`, `P_AMG_RG_DECLARED_DT`, `P_AMG_FG_DECLARED_DT`
- `P_SUBMISSION_DATE`, `P_REJECT_NOTE`, `P_AUDIT_EVENT_ID`, `P_USER_ID`, `P_EMAIL_SENT_IND`, `P_RIP_ID`, `P_OPENING_AMALGAMATION_ID`
- `P_LICENCE_NO`, `P_CUTTING_PERMIT`, `P_CUT_BLOCK`
- `P_UPDATE_USERID`, `P_UPDATE_TIMESTAMP`, `P_REVISION_COUNT`, `P_ERROR_MESSAGE`, `P_RESULTS`

There is also `GET_MILESTONE_INFORMATION`. The actions:
- If only `p_opening_id` is given, `p_new_opening_id` is resolved from `opening_amalgamation`/`amalgamated_opening`.
- `GET`: as above. When the new opening row is missing → `results.web.usr.database.record.modified2`.
- `APPROVE`:
  - If `xml_submission_ind='N'` → `results_opening_amalgamation.merge(new, user, submitted_by, err)`. Otherwise `approve_xml_submission`.
  - The merge covers activities, land status, audit and amendments, tenure and spatial. Each old opening is deleted with audit `DEL` "Opening is deleted : …". The new opening gets audit `APP`, `opening_status_code='APP'`, and the old openings are deleted (`DELETE FROM opening`).
  - Then `Results_Milestones.update_opening_milestones(new, user, 'Y', err)`, the new opening's CBOA licence, CP and CB, and the MAX audit id.
- `REJECT`: `results_opening_amalgamation.reject`. It audits `REJ` "Opening amalgamation is rejected, all openings in list will have status set back to APP(approve). Rejection note: …", sets every amalgamated opening to `APP`, then `results_delete_opening(new)` with audit `DEL` "Opening created for amalgamtaion is deleted : Opening ID = …".
- `EMAIL`: `Results_Audit.set_email_sent_ind(audit_id or MAX(audit for opening), user_id, ind)`.
- Errors: modified2, invalid.function, `results.web.usr.database.unexpected:results_210_amalg_app,MAINLINE,…`.

#### Notes

- **The 210 Approve does not send the `SpatialAgentMessenger.amalgamateOpening` JMS message.** Approving from the inbox (bulk or "Approve Selected") does. Unclear whether this is intended.
- `getIsPreviewVisible` compares with `p_org_unit_no`. That is only populated when `get` resolves through the amalgamated-opening branch, not when called with the new opening id, so Pre-Approve may never show.
- The adaptor's result-set mapper sets `org_unit_code` twice (`P_ORG_UNIT_NO`, then `P_ORG_UNIT_CODE`). The callable-statement adaptor is correct.
- The docs say a not-approved amalgamation is "reverted… status set to APP and amalgamation request is deleted", which matches the code.

---

### RESULTS108 FRPA Application (s.108 silviculture relief)

- **JSP:** `results108FRPAApp.jsp` (771 lines). Multipart form; includes `tombstone.jsp` and the custom tag `resultsTags:silvBaseTechMethFundFilter`.
- **Struts:** `/results108FRPAAppAction`, `Results108FRPAAppAction extends TombstoneAction`, form `Results108FRPAAppForm` (session, form type OPENING).
- **Forwards:**
  - `success` and `failure` → JSP
  - `searchClient` → `/sil21ClientSearch.do`
  - `searchMethod` → `/sil67ActivityCodeSearchAction.do`
  - `searchTenure` → `/results56OpenTenSrchAction.do`
  - `openForestCover` → `/results321OpenForestCovAction.do`
  - `results201InboxSrch` → `/results201InboxSrchAction.do`
  - `results312SsAmendRqst` → `/results312SsAmendRqstAction.do`
- **Biz:** `biz/silvreliefapplication/SilvReliefApplicationManager` → `data/manager/SilvReliefApplicationDataManager`.
- **Packages:** `RESULTS_108_FRPA_APP`, `RESULTS_108_FRPA_AMENDMENTS`.
- **Purpose:** a licensee or ministry user files a FRPA s.108 application for an opening's disturbance (DN) activity. It holds before and after forest cover dates, a planned activity regime (funding request), eligibility declarations, attachments, and the amended SUs. The user then Submits, and a district approver Approves, Pre-Approves or Not Approves.
- **Entry points:**
  - The main menu (Data Submission).
  - RESULTS301 Opening Inquiry.
  - The inbox Details on a `Relief` row: bucket `p_silv_relief_application_id` and `p_opening_id`. This sets `isApproveRejectMode = true` and `p_number_of_apps=""`.
  - The e-mail link `results-url?isMenuPick=true&tabscreen=results108FRPAAppAction.do&screen=results108FRPAAppAction.do&p_opening_id=…`.
- **Help file:** `…/Data_Submission/Data_Submission_-_RESULTS108_-_FRPA_Application.htm`.

#### Fields

The tombstone (opening search / Go) is the common `tombstone.jsp`, documented with the shell. The body below is shown only when `dataBean.p_new_opening_id` is non-blank.

| Label | Property | Control | Req | Max | Source / notes | Read-only when |
|---|---|---|---|---|---|---|
| Status of Application | `p_silv_relief_appl_status_code` - `p_silv_relief_appl_status_desc` | text | – | – | shown when an app id exists | always RO |
| Application Number | `p_silv_relief_application_no` | text | – | – | | RO |
| Relief from Obligation | `p_obligation_relief_ind` | checkbox | – | – | Y/N | When `saveIsEnabled` is false: a disabled checkbox plus a hidden field if Y, otherwise the text "Not Checked" |
| Disturbance Activity (ATU) | `p_dis_atu_id` | select, `onchange=setSubmit('Select Disturbance')` | Save/Submit | – | `results.lookup.frpaDisturbanceList` (param opening id) → `RESULTS_CODE_LISTS.get_frpa_disturbance_list`, value `code`, label `extDescription` | – |
| Disturbance grid | `p_dis_atu_id`, `p_dis_base_code`, `p_dis_tech_code`, `p_dis_dist_desc`, `p_dis_system_code`, `p_dis_variant_code`, `p_dis_phase`, `p_dis_start_date`, `p_dis_completion_date`, `p_dis_area` | text | | | from `GET DISTURBANCE` | RO |
| Activity Map | `p_dis_atu_map_id` | "N" or a "Y" link → `results337ActivityMapAction.do?results_bucket.p_activity_treatment_unit_id=…&results_bucket.p_opening_id=…&results_bucket.p_processRequest=/results315ActivitiesAction` | | | | |
| Before Event Date | `p_pre_event_forest_cover_date` | select | Save/Submit | – | `results.lookup.getForCvrObsDate` (opening id), label `description`. A "Forest Cover Details" link appears when set. | |
| After Event Date | `p_post_event_forest_cover_date` | select | Save/Submit | – | same | |
| Activity Base | `p_silv_base_code` | select (filtered by JS) | Save Activity | – | `results.lookup.baseCodes`. `onchange=filterOnBase` | |
| Technique | `p_silv_technique_code` | select | – | – | `results.lookup.techniqueCodes`. `filterOnTechnique` | |
| Method | `p_silv_method_code` | select + search icon (`searchMethod`) | – | – | `results.lookup.methodCodes` | |
| Funding Source | `p_silv_fund_source_code` | select | Save Activity | – | `results.lookup.silvFundSrceCodes` | |
| Area:(ha) | `p_treatment_amount` | text | Save Activity | 11 | float, 1 decimal, 0..999999999.9 | |
| Cost:($) | `p_funding_cost` | text | Save Activity | 8 | integer 1..99999999 | |
| Licensee ID | `p_activity_licensee_id` | text | – | 30 | | |
| (warning) | – | italic "FRPA Application must be saved before a Planned Activity Regime can be saved" | | | shown when the app id is blank | |
| Activity grid | items: `silv_base`, `silv_technique`, `silv_method`, `silv_fund_source`, `treatment_amount`, `planned_treatment_cost`, `activity_licensee_id` | text + Update/Delete | | | `RESULTS_108_FRPA_APP` cursor ordered by `silv_base_code DESC` | |
| Amendment No | `p_opening_amendment_number` | text | | | | RO |
| Applicable SU grid | `amndBean.items`: SU (`standards_unit_id`), Amendment Proposed (`amend_updated_ind`; "Y" is a link → `setStockingStandardUnitId(id)` → `Frpa Stocking Standard` → RESULTS312) | | | | loaded only when the opening status is AMD/SUB and an amendment number exists | |
| Attachment Description | `attachmentBean.attachmentDescription` | text | Save Attachment | 120 / 30 | must not contain the configured invalid chars | |
| Attachment file | `attachmentFile` | `html:file` | | | Max 5 attachments. Non-empty for new rows. Virus-scanned (`FileUtils.isCleanFile`). Stored in S3 (`ObjectStorageHandler`) by GUID. | |
| Attachment grid | `dataBean.attachments`: Description, File Name, File Size ("n KB", from S3 `getFileSizesMap`), Update / Delete / View | | | | | |
| Eligibility (4 checkboxes) | `p_obligation_met_ind` "Obligation cannot be met without significant extra expense due to the damaging event.", `p_cause_damage_ind` "Obligation holder did not cause or contribute to the cause of the damage.", `p_officially_induced_error_ind` "Obligation holder contributed to the cause of the damage but only as a result of an officially induced error.", `p_due_diligence_ind` "Obligation holder exercised due diligence in relation to the cause of the damage." | checkbox | Submit: at least one | | | disabled with a hidden mirror when not `saveIsEnabled` |
| Authorization | `p_authorization_checked_ind` "I am authorized by the holder of these silviculture obligations to make this submission and I confirm that I have the appropriate professional designation to make this submission." | checkbox | Submit | | | same |
| Application Rejection Reason | `p_reject_comment` | textarea 12x133 | Not Approve / Reject | – | shown when `isApproveRejectMode` or the comment is non-blank | disabled unless `isApproveRejectMode` |
| Submitted By / Date, Approved By / Date | `p_submitted_by_userid`, `p_submitted_date`, `p_approved_by_userid`, `p_approved_date` | text | | | | RO |

Hidden fields: `previewComment`, `submitAction`, `recordSelected`, `selectedIndex`, `forestCoverDateSelected`, `stockingStandardUnitId`, `dataBean.p_silv_relief_application_id`, `attachmentBean.*` (revisionCount, resultsFrpaAttachmentId, attachmentName, mimeTypeCode, resultsFrpaAttachmentGuid, silvRelieveApplicationId), `selectedAttachmentIndex`.

#### Buttons / actions

| Label | userAction | Behaviour | Visible / enabled | Roles |
|---|---|---|---|---|
| Go / Clear / search icons / History (tombstone) | `Go`, `Clear`, `searchClient`, `searchTenure`, `history` | Go: `clearNonTombstone`, `p_selected_record=""`, defaults, `handleGet` (TombstoneAction validators). Clear: `formBean.clear()`, `clearBucketTombstone`. | – | Go/Clear/History/search: VIEW..ADMIN |
| Add New | `Add New` | `performKeyChangedTest`, then `clearNonTombstone`, keep `p_number_of_apps`, `p_selected_record = number_of_apps` | disabled in approve/reject mode | UPD DECL APPR ADMIN |
| `<` / `>` | `<` `>` | navigate the opening's applications (`p_selected_record` ±1), re-get | `getPreviousIsEnabled`: selected > 1. `getNextIsEnabled`: selected < number_of_apps | VIEW..ADMIN |
| (select disturbance) | `Select Disturbance` | key-changed test; `MAINLINE` `GET DISTURBANCE` (keeps items) | onchange | UPD DECL APPR ADMIN |
| Forest Cover Details link | `Forest Cover Details` | bucket `p_processRequest`, `setOpeningSelected`, session attribute `fc_date` = the before or after date → forward `openForestCover` (RESULTS321) | date selected | VIEW..ADMIN |
| SU "Y" link | `Frpa Stocking Standard` | map tombstone → bucket `p_stocking_standard_unit_id` → RESULTS312 | | VIEW..ADMIN |
| Save Activity | `Save Activity` | key test; `MAINLINE` `SAVE ITEM` → `save_relief_atu_regime` (dup check `results.web.usr.database.record.SilvReliefActivity` "The Planned Activity Regime entered already exists for this Application."); commit, re-get, clear the editor, save.success | enabled `getSaveActivityIsEnabled`: app id exists **and** status DFT **and** (sysadmin, approval or declaration) **and** `getSaveEnabled(…, "RESULTS325MILESTONESACTION/Save")` | Save Activity: UPD DECL APPR ADMIN |
| Cancel | `Cancel` | `handleCancel` clears the activity editor fields | same as Save Activity | VIEW..ADMIN |
| Update (row) | button → `setIndex(i); setSubmit('Update Activity')` | key test; copies the row into the editor (`getCodeValue` takes the first token of "CODE - desc") | enabled `getSaveIsEnabled` | UPD DECL APPR ADMIN |
| Delete (row) | `confirmDeleteSetIndex(i)` → `Delete Activity` | key test; `MAINLINE` `DELETE ITEM`; commit, re-get, delete.success | `getSaveIsEnabled` | UPD DECL APPR ADMIN |
| Save (attachment) | `descriptionMandatoryCheck` → `confirmSaveApplication('Save Attachment', n)` | validators; virus check (fail → `results.error.badFile`, **a key missing from the bundle**; the bundle has `results.web.error.badFile` "Cannot upload attachment, file is corrupt or has a virus."); new GUID; `SAVE_ATTACHMENT`; upload to S3; re-get; save.success | enabled `getSaveActivityIsEnabled` | (not in matrix; WebADE base) |
| Cancel (attachment) | `Cancel Attachment` | clear `attachmentBean` | same | – |
| Update (attachment row) | `attachmentSubmit('Update Attachment', …)` | **No handler in the action.** The posted `attachmentBean.*` fields just populate the editor row for re-save. | `getSaveIsEnabled` | – |
| Delete (attachment row) | `confirmDelete()` → `attachmentSubmit('Delete Attachment', …)` | `REMOVE_ATTACHMENT`, delete the S3 object, re-get, delete.success | `getSaveIsEnabled` | – |
| View (attachment row) | `viewAttachment('View', …)` | stream from S3 with `Content-Disposition: attachment; filename="<name>"`. A blank GUID redirects to `404.jsp`. Returns null. | always | VIEW..ADMIN |
| Save | `Save` | key test; status forced `DFT`; `MAINLINE` `SAVE`; commit, re-get, save.success | shown when not approve/reject mode; enabled `getSaveIsEnabled`: status blank or DFT **and** (sysadmin, approval or declaration) **and** `getSaveEnabled(…, "RESULTS325MILESTONESACTION/Save")` | UPD DECL APPR ADMIN |
| Delete | `Delete` (`confirmDelete()`) | key test; `MAINLINE` `DELETE`; commit; e-mail `hqFrpaDeleteEmail.txt` **to the district** (`sendEmailToDistrict(org_unit_no)`, despite the "hq" name); `clearNonTombstone`; re-get; delete.success | same as Save | UPD DECL APPR ADMIN |
| Submit | `Submit` | key test; status `SUB`, submitted by and date; `MAINLINE` `SAVE`; commit; e-mails `licenseeFrpaSubmitEmail` (to `bean.p_userid`), `districtFrpaSubmitEmail` (district), `hqFrpaSubmitEmail` (HQ 1617); re-get; save.success | not approve/reject mode; enabled `getSubmitIsEnabled` = app id exists **and** `getSaveIsEnabled` | UPD DECL APPR ADMIN |
| Approve | `Approve` | key test; status `APP`, approved by and date; `MAINLINE` `APPROVE`; commit; e-mails `licenseeFrpaDecisionEmail` (submitter), `hqFrpaDecisionEmail` (HQ) and, when `p_obligation_relief_ind='Y'`, `fprFrpaDecisionEmail` (FPB 1610); re-get; save.success | approve/reject mode and `isApproveVisible` (= not preview-visible); enabled `canPerformAction("RESULTS108FRPAAPPACTION/Approve")` | APPR ADMIN |
| Pre-Approve | JS `getPreapprovePopup()` (`showModalDialog`) | RIP SAVE with `p_rip_id` and `silv_relief_application_id`; commit, re-get | `isPreviewVisible` = not Approve-enabled and `isPreview` and `p_rip_id` blank | PREV |
| Not Approve | `Not Approve` | validator `rejectCommentRequired` ("Reject Comment is mandatory."); status `DFT`; `MAINLINE` `REJECT`; commit; decision e-mails ("Rejected"); re-get; save.success | approve/reject mode; enabled `canPerformAction(".../Not Approve")` | PREV APPR ADMIN |
| Back | backButton (`forceFormats` on "back" → `clear()`) | | | VIEW..ADMIN |

`performKeyChangedTest` (TombstoneAction) rejects the action when the tombstone criteria changed since the last Go. See the shell section for its message.

#### Client-side validation

- `descriptionMandatoryCheck(index)`: `alert("The description field must be entered.")` when the description is blank.
- `confirmDelete()`: "Are you sure you want to delete?".
- `confirmDeleteSetIndex`: sets the index, then `confirmDelete`.
- `attachmentSubmit` / `viewAttachment` parse `attachmentResults.toString()` (the `{a,b,c,…}` format of `FrpaAttachmentBean`). Positions: [0] id, [1] app id, [2] name, [3] description, [4] revision, [5] mime, [8] guid. This is fragile because commas inside the description break it.
- The Base/Technique/Method/Funding dropdown cascade comes from `resultsTags:silvBaseTechMethFundFilter` (`filterOnBase`, `filterOnTechnique`).

#### Server-side validation (form `initValidators`)

- **Go:** `clientDisplayField`, plus the tombstone validator set.
- **Save and Submit:**

  | Check | Message |
  |---|---|
  | `disActivityRequired` | "Disturbance Activity is mandatory." |
  | Before and after event date validity (`DateValidator` yyyy-MM-dd) | `sil.error.usr.date.*` messages |
  | Before and after event date required | "Before Event Date is mandatory." / "After Event Date is mandatory." |
  | `forestCoverDatesCompare` (before < after) | `sil.error.usr.field.lessthan` "{0} must be less than {1}." with "Before Event Date", "After Event Date" |
  | Year validators | `sil.error.usr.field.range` "{0} field must be in the range [{1},{2}]." (1900, 2050) |

- **Submit only:**

  | Check | Message |
  |---|---|
  | `checkedReasonRequired` | `result.web.error.eligibility.check.required` "At least one of the Eligibilty checkBoxes must be checked in order to Submit" |
  | `authorizationCheckRequired` | `sil.error.usr.required` "Authorized CheckBox is mandatory." |
  | `amdStatusAmendmentRequired` (opening AMD/SUB and `p_amendment_opening_id` blank) | `result.web.error.amendment.required` "The opening status is AMD - Amendment. An Amendment Number must be included in the application in order to Submit" |

- **Save Activity:**

  | Check | Message |
  |---|---|
  | Base required | "Activity Base is mandatory." |
  | Fund required | "Funding Source is mandatory." |
  | Cost required | "Cost is mandatory." |
  | Cost integer | `sil.error.usr.numeric.int.type` |
  | Area required | "Area is mandatory." |
  | Area chain: ≤ 999999999.9 | `sil.error.usr.field.lessthanequal` "Area", "999999999.9" |
  | Area chain: 1 decimal | `results.web.error.user.decimal_places` "{0} can only have {1} decimal place(s)." |
  | Area chain: float | `sil.error.usr.numeric.float.type` "{0} must be numeric." |
  | Area chain: range 0..999999999.9 | `sil.error.usr.field.range` |
  | `activityAreaLessThenNarValidator` (area ≤ NAR) | `sil.error.usr.field.lessthanequal` "Activity Regime Area", "Total NAR" |
  | Expired base, technique, method or fund codes | `sil.web.error.usr.code-expired` "{0} is an expired code, please pick a non-expired code." |
  | Cost range 1..99999999 | `sil.error.usr.field.range` / `sil.error.usr.numeric.type` |

  `checkActXrefValidator` is defined but **not registered**.

- **Reject and Not Approve:** `rejectCommentRequired`.
- **Save Attachment:**

  | Check | Message |
  |---|---|
  | `fileSizeValidator` (new attachment with a 0-byte file) | `results.web.error.emptyFile` "The uploaded file was empty." |
  | `maxAttachmentsValidator` (≥ 5 and new) | `results.web.error.maxNumAttachments` "The max number of attachments uploadable ({0}) is reached.  Cannot upload any more files." with 5 |
  | `attachmentDescriptionValidator` | `results.web.error.invalidcharacters` "The attachment description can not contain any of the following characters {0}." |

- **PL/SQL:**
  - `results.web.usr.database.record.SilvReliefApp` "The Disturbance Activity entered already exists in another FRPA Application for this Opening."
  - `…SilvReliefActivity`
  - `results.web.usr.database.record.modified:RESULTS_108_FRPAAPP,SAVE|DELETE|REMOVE,…`
  - `results_atu` errors on approve
  - the attachment procedure errors
  - invalid.function

#### Security / role gating

- Save, Submit and Delete require sysadmin, approval or declaration **in code**, beyond the WebADE matrix. UPD-only users see them disabled.
- They also require `canPerformAction("RESULTS325MILESTONESACTION/Save")` (DECL APPR ADMIN), not the 108 action, plus opening security (client or org-unit match; see the shell).
- Once the status is SUB or APP, everything is read-only; only DFT is editable.
- Approve and Not Approve appear only in approve/reject mode, i.e. arriving from the inbox with an application id.

#### Data access

- `SilvReliefApplicationManager.getSilvReliefApplicationData` → `RESULTS_108_FRPA_APP.GET_SILV_APP(…88 params…)`. It returns the tombstone (via `Results_Tombstone.mainline`) and the selected application:
  - It picks the `p_selected_record`-th by `silv_relief_application_no DESC`, or by app id.
  - It returns `p_number_of_apps`, the activity regime cursor, attachments and `p_rip_id`.
  - When the amendment number is null and the opening is SUB/AMD → current amendment.
- When the opening is AMD/SUB and has an amendment number → `RESULTS_108_FRPA_AMENDMENTS.MAINLINE GET(p_opening_id)`: a cursor of `standards_unit_id`, `stocking_standard_unit_id`, `amend_updated_ind`. The indicator is 'Y' when the `_AMD` row (SU, layer or layer-species) has a newer `update_timestamp` than the live one.
- `RESULTS_108_FRPA_APP.MAINLINE` actions:
  - `GET`
  - `GET DISTURBANCE` (`get_disturbance`)
  - `SAVE` → `save`: `find_dup_applications`, then `update_app` or `insert_app`. If status SUB and the opening is AMD with an amendment number → audit and **`Results_201_Inbox_Srch.submit_amendment`** (opening AMD→SUB).
  - `APPROVE` → delete RIP, `save`; if APP → audit, `insert_activities` (copies the planned regime into `ACTIVITY_TREATMENT_UNIT`); if the opening is SUB and no other SUB applications remain → **`results_201_inbox_srch.approve_amendment`** (opening → APP, copies the amendment).
  - `REJECT` → delete RIP, `save` (status DFT, reject comment).
  - `SAVE ITEM`, `DELETE`, `DELETE ITEM`
- Attachments use `GET_ATTACHMENT_BLOB`, `GET_ATTACHMENT_BLOB_FOR_UPDATE`, `SAVE_ATTACHMENT` and `REMOVE_ATTACHMENT`. Content lives in S3; legacy `RESULTS_FRPA_ATTACH_CONTENT` holds the old content.

#### Notes / unclear

- Submit and delete e-mails use the key `"${OPENING_ID} "` **with a trailing space**, so `${OPENING_ID}` is not substituted in `licenseeFrpaSubmitEmail`, `districtFrpaSubmitEmail`, `hqFrpaSubmitEmail` and `hqFrpaDeleteEmail` (legacy bug). The delete e-mail also passes only 4 keys, so License/CP/BLOCK stay as literal placeholders.
- The submit e-mail goes to `bean.p_userid` (the user from `initTombstoneFromUser`), i.e. the submitter.
- Doc package name "RESULTS_108_FRPA_APPLIC" differs from the code (`RESULTS_108_FRPA_APP`).
- `FrpaAttachmentInvalidCharacters` is initialised with `""`; the actual invalid characters are set elsewhere (unclear).

---

### RESULTS345 Opening Amalgamation (submission)

- **JSP:** `results345OpenAmalg.jsp` (includes `tombstone.jsp`).
- **Struts:** `/results345OpenAmalgAction`, `Results345OpenAmalgAction extends TombstoneAction`, form `Results345OpenAmalgForm` (session).
- **Forwards:**
  - `success` and `failure` → JSP
  - `searchClient` → `/sil21ClientSearch.do`
  - `searchTenure` and `/results56OpenTenSrchAction` → `/results56OpenTenSrchAction.do`
  - `/results335SpmapAction`
- **Purpose:** build a list of APP openings from the same district (one primary plus others) and submit an amalgamation request. That creates a new AMG opening which goes to the inbox.
- **Entry:** main menu (Data Submission). On load, `p_new_opening_id = bucket.p_opening_id` and a get when present.
- **Help file:** `…/Data_Submission/Data_Submission_-_RESULTS345__-__Opening__Amalgamation.htm`.

#### Fields

The tombstone (Go) selects an opening. The other parts:

| Label | Property | Notes |
|---|---|---|
| Opening Id: | `dataBean.p_opening_id` | shown with the two buttons when non-blank |
| Primary Opening grid (div 800x70) | `primaryOpening`: `p_opening_id`, `p_opening_gross_area`, `p_act_harv_start_dt`, `p_ph_declared_date`, `p_rg_declared_date`, `p_fg_declared_date`, SP Map link, Remove | |
| Amalgamation List grid (div 800x140) | `openingsVector` items, same columns, SP Map (`setIndex`), Remove (`setIndex`) | |
| (hidden) | `submitAction`, `selectedIndex` (`""` → primary) | |

#### Buttons / actions

| Label | userAction | Behaviour | Enabled | Roles |
|---|---|---|---|---|
| Select as Primary | `Select as Primary` | validators (district, duplicate) → `primaryOpening = dataBean` | `getSlcPrimeIsEnabled`: opening status APP **and** no primary yet | UPD DECL APPR ADMIN |
| Add to Amalgamation List | `Add to Amalgamation List` | validators → `openingsVector.add(dataBean)` | `getSlcAmalgListIsEnabled`: status APP | same |
| Remove | `Remove` | `selectedIndex` blank → primary = null; else remove the vector element | – | same |
| SP Map | `spMap` (URL) | bucket `p_opening_id` = the row's or the primary's → RESULTS335 | – | same |
| Submit Amalgamation | `Submit Amalgamation` | `handleSave`: `p_opening_ids_list = "<primary>,<id1>,<id2>,…,"` (trailing comma); `RESULTS_345_OPEN_AMALG.MAINLINE` `P_ACTION='SAVE'` (called via `store.get`); commit; e-mails `licenseeAmalgSubmitEmail` (to `dataBean.p_userid`) and `districtAmalgSubmitEmail` (to `dataBean.p_org_unit_no`); `clearAll()`; messages save.success + `results.web.warning.amalgamation.submission.success` "Amalgamation submission succeeded. Request now under review by the district manager." | `getSubmitIsEnabled`: primary `p_new_opening_id` non-blank **and** vector size > 0 | same |
| Go / Clear / Back / History / searches | tombstone actions | Go → `handleGet`. When the status is not APP → info `results.web.warning.amalgamate.approve.status.only` "Only Openings with a status of APP can be selected for amalgamation." | – | UPD DECL APPR ADMIN (VIEW, RPT and PREV cannot open 345) |

#### Validation

- `openingDistrictValidator`: the current opening's `p_org_unit_no` must equal the primary's, or the first list item's when there is no primary. Otherwise `results.web.error.usr.app.district.not.same` "Openings must belong to the same district in order to be amalgamated".
- `dupOpeningsValidator`: `sil.error.usr.field.duplicateEntries` "{0} must have unique entries." with "Openings".
- Go: `clientDisplayField` plus the tombstone set.
- PL/SQL `results_opening_amalgamation.save`:
  - an opening already in `AMALGAMATED_OPENING` → `results.web.usr.database.record.openingAlreadyInAmalgTable:<id>` "Opening id number {0} is already included in another amalgamation list."
  - an opening update rowcount ≠ 1 → `modified2`
  - a list without a comma raises `e_invalid_opening_list`, which is unhandled (generic Oracle error).
- Docs list data-ownership rules (BCTS: only FTSBF category; licensee: own client; ministry: own district; admin: any). In code these are enforced only through tombstone/opening security on Go. The 345 buttons do not check ownership.

#### Data access

`RESULTS_345_OPEN_AMALG.MAINLINE`. Its parameters are the tombstone parameters plus `P_OPENING_GROSS_AREA`, `P_ACT_HARV_START_DT`, `P_PH/RG/FG_DECLARED_DATE`, `P_OPENING_IDS_LIST`, `P_AMALG_OPENING_ID`, `P_AUDIT_EVENT_ID`, …

- `GET`: `results_tombstone.mainline`, then `get` (CBOA prime gross area, disturbance start, milestones).
- `SAVE`: `results_opening_amalgamation.save(list, userid, 'N', amalg_opening_id OUT)` then the MAX audit id. For the first id in the list:
  - `o_seq.NEXTVAL` new opening: audit `UPD` "Opening/Tenure Online Amalgamation Entry"; insert into OPENING (copy of the primary with **status 'AMG'**); a CBOA prime row with no tenure; audit `SUB` "Opening Amalgamation Submission" (status AMG); `OPENING_AMALGAMATION` (xml 'N', submitted by and date).
  - For every id: audit `UPD` "Opening ID n Submitted for Amalgamation." (AMG); `UPDATE opening SET status='AMG'`; insert `AMALGAMATED_OPENING` (primary 'Y' for the first id).

#### Notes

`addtoAmalgamationList` stores a reference to the current `dataBean`. A later Go replaces `formBean.dataBean` via `setBean(store result)`; whether the store returns a new object or mutates the same one (which would alter list entries) is unclear. The JSP Remove buttons are submit buttons with `setIndex`, but the primary's Remove has no `setIndex`, so a stale `selectedIndex` could remove a list item instead of the primary. That is a potential bug.

---

### RESULTS341 Annual Silviculture Accomplishments

- **JSP:** `results341AnnualSilvAccomp.jsp`.
- **Struts:** `/results341AnnualSilvAccompAction`, `Results341AnnualSilvAccompAction`, form `Results341AnnualSilvAccompForm` (session). Forwards `success` and `failure` → JSP, `searchFile` → `/sil001TenureSearchAction.do`, `searchMethod` → `/sil67ActivityCodeSearchAction.do`.
- **Purpose:** record licence-level silviculture accomplishments (base, technique, method, fund, area) per org unit and fiscal year, for activities not recorded against openings. The data goes to `SILV_ACTIVITY_SUMMARY`.
- **Entry:** main menu (Data Submission).
- **Help file:** `…/Data_Submission/Data_Submission_-_RESULTS341_-_Annual_Silviculture_Accomplishments.htm`.

#### Fields

| Label | Property | Control | Req | Max | Source | Notes |
|---|---|---|---|---|---|---|
| District | `dataBean.p_org_unit_no` | select with read-ahead (`filterOrg`) | Go/Save | – | `sil.lookup.districtOrgUnitCode` → `PKG_SIL_CODE_LISTS.GET_DISTRICT_ORG_UNIT_CODE` | Default: the user's org unit when org level ≠ 'H' and userAction is blank |
| Licence | `dataBean.p_forest_file_id` | text + search icon (`setSubmitTarget('searchFile','Content')`) | Go/Save | 10 / 10 | – | uppercased on Go |
| Client | `p_client_acronym` + `p_client_locn_code` | text | – | – | GET | RO |
| Name | `p_client_name` | text | – | – | `sil_get_client_name` | RO |
| Fiscal Year Ending | `dataBean.p_fiscal_year` | select | Go/Save | – | `results.lookup.fiscalCodes` → `RESULTS_CODE_LISTS.GET_FISCAL_CD` | |
| (hidden) | `dataBean.p_user_client_number` | | | | user client | |

The detail section is shown only when org unit, licence and fiscal year are all non-blank **and** `areErrors != true`. It has an editor row (form 1, bound to `saveBean`) and a grid.

Editor row:

| Label | Property | Control | Req | Source |
|---|---|---|---|---|
| Base | `saveBean.p_silv_base_code` | select (filled by `silvBaseTechMethFundFilter`, `queueFilter('filterOnBase')`) | Save | `results.lookup.baseTechMethXref.341` (`RESULTS_CODE_LISTS.GET_BASE_TECH_METH_XREF_341`) |
| Technique | `saveBean.p_silv_technique_code` | select | if Method entered | `results.lookup.techniqueCodes` |
| Method | `saveBean.p_silv_method_code` | select + search icon (`searchMethod`) | – | `results.lookup.methodCodes` |
| Funding Source | `saveBean.p_silv_fund_srce_code` | select | Save | `results.lookup.baseFundXref.341` (`GET_BASE_FUND_XREF_341`) for the filter; `results.lookup.silvFundSrceCodes` |
| Area (ha) | `saveBean.p_area` | text, right-aligned | Save | – |

Hidden editor fields: `saveBean.p_silv_activity_summary_id`, `p_revision_count`, `p_update_userid`, `p_user_client_number`, `p_user_is_ministry_ind`.

The Area input has maxlength 12.

Grid columns: Base (`silv_base_code_desc` = "CODE - desc"), Technique, Method, Funding Source (`*_desc`), Area (ha) (`area`), Update, Delete. Each row form carries hidden `saveBean.*` copies of the row values.

#### Buttons / actions

| Label | userAction | Behaviour | Enabled | Roles |
|---|---|---|---|---|
| Go | `Go` | `handleGet` (`p_user_is_ministry_ind` Y/N). On error → `areErrors = true` (detail hidden). 0 rows → "No records found." | – | VIEW..ADMIN |
| Save | `Save` | `handleSave`: copies org, licence and fiscal year from `dataBean`; `MAINLINE` `SAVE`; commit; clear the editor; re-get; save.success | `getSaveEnabled` → `isSaveEnabled(user, licence, "RESULTS341ANNUALSILVACCOMPACTION/Save", p_sb_fund_ind)` | UPD DECL APPR ADMIN |
| Cancel | `Cancel` | `clearSaveBean()` | – | UPD DECL APPR ADMIN |
| Update (row) | `Update` | **No handler.** The row's hidden `saveBean.*` fields populate the session `saveBean`, so the editor is loaded with the row for editing; the next Save updates it (id and revision present). | `getUpdateEnabled` (same rule, `…/Update`) | UPD DECL APPR ADMIN |
| Delete (row) | `Delete` (`return confirmDelete()`) | `handleDelete`: `MAINLINE` `REMOVE` (row `saveBean`); commit; `clearSaveBean`; re-get. **No success message.** | `getDeleteEnabled` (`…/Delete`) | UPD DECL APPR ADMIN |
| search icons | `searchFile`, `searchMethod` | sub-search. Returns: the licence from `Sil001TenrSrchBean`; base, method and technique from the activity code search | – | searchFile: VIEW..ADMIN. searchMethod: UPD.. |
| Back | `back` | `createSearchResponse(…)` (acts as a search screen when invoked as such) | – | VIEW..ADMIN |

`isSaveEnabled` returns false (disabled) in any of these cases:
- The user lacks the action.
- A ministry user with no client, whose org unit ≠ the district and whose org level is not 'H'.
- A non-ministry user whose client ≠ the licence's `p_client_number`.
- A ministry user with a client (BCTS) whose `p_sb_fund_ind` is not 'Y'.

Sysadmin is always enabled.

#### Validation

- **Go:** District, Licence and Fiscal Year Ending required → "District is mandatory.", "Licence is mandatory.", "Fiscal Year Ending is mandatory."
- **Save:**
  - The same three.
  - Chain: Base required → `checkActXrefValidator` (`CheckActivityXrefIdBean`; null → `sil.error.usr.invalid.value` "Invalid {0}." with "Activity Base/Technique/Method Combination") → `checkBaseFundValidator`. **Bug:** this tests `dataBean`'s base and fund for non-blank rather than `saveBean`'s, so it effectively never runs. Its message is `results.web.error.invalid.value` "Invalid {0}." with "Activity Base/Funding Source Combination".
  - Funding Source required.
  - Area required.
  - `techMethodRequiredValidator`: `sil.error.usr.mandatory` "{0} must be entered when {1} is {2}." with "Technique", "Method", "entered".
  - Area chain: float (`sil.error.usr.numeric.float.type`), range 0.1..9999999999.9 (`sil.error.usr.field.range`), 1 decimal (`results.web.error.maxDecimalsExceeded` "{0} cannot contain more than {1} decimal places.").
  - Expired codes (`sil.web.error.usr.code-expired`).
- **PL/SQL (`RESULTS_341_ANNUAL_SILV_ACCOMP`):**

  | Key | Text |
  |---|---|
  | `results.web.usr.database.record.LicenceNotFound` | "The licence number provided does not exist in RESULTS." (GET when not authorized to VIEW or the licence is not found) |
  | `results.web.usr.database.record.cannotSaveLicence` | "User is not authorized for update on this licence." |
  | `results.web.usr.database.record.summDup` | "The Activity entered already exists for the Licence and Fiscal Year." |
  | `results.web.usr.database.record.summDupATU` | "The Activity entered is already recorded against an Opening in the Fiscal Year specified." (a RESULTS ATU with the same base, technique, method and fund, completed between Apr 1 of FY-1 and Mar 31 of FY, on any opening of the licence) |
  | `sil.web.usr.database.record.modified.no.params` | (modify revision mismatch) |
  | `results.web.usr.database.unexpected:RESULTS_341_ANNUAL_SILV_ACCOMP,REMOVE,…` | |

#### Data access

`RESULTS_341_ANNUAL_SILV_ACCOMP.MAINLINE`. Parameters:
- `P_ACTION`, `P_ORG_UNIT_NO`, `P_CLIENT_ACRONYM`, `P_CLIENT_NUMBER`, `P_CLIENT_LOCN_CODE`, `P_CLIENT_NAME`, `P_FOREST_FILE_ID`, `P_FOREST_REGION`, `P_SB_FUND_IND`, `P_FISCAL_YEAR`, `P_REVISION_COUNT`
- `P_SILV_BASE_CODE`, `P_SILV_TECHNIQUE_CODE`, `P_SILV_METHOD_CODE`, `P_SILV_FUND_SRCE_CODE`, `P_AREA`, `P_SILV_ACTIVITY_SUMMARY_ID`
- `P_USER_IS_MINISTRY_IND`, `P_USER_CLIENT_NUMBER`, `P_USER_CLIENT_LOCN_CODE`, `P_UPDATE_USERID`, `P_ERROR_MESSAGE`, `P_RESULTS`

Actions:
- `GET`: `is_user_authorized('VIEW')`. A ministry user sees everything; a non-ministry user must be the 'A' client of the file.
  - Header: client acronym or number, locn, region, name, `harvest_sale.sb_fund_ind`.
  - Cursor: `silv_base_code`, `silv_technique_code`, `silv_method_code`, `silv_fund_srce_code`, the `*_desc` columns, `area` (`treatment_area`), `silv_activity_summary_id`, `revision_count`. It is filtered by fiscal year, file and org unit, ordered by base, technique, method, fund.
- `SAVE`: `validate` (`is_user_authorized('UPDATE')`: a ministry user with no client may; a ministry user with a client (BCTS) only when `harvest_sale.bcts_org_unit = p_org_unit_no`; a licensee only as the 'A' client; then the duplicate checks), then `add` or `modify`.
- `REMOVE`

Docs: "BCTS users can view data for any Licence but can only save data for Small Business Funded Licences." The Java uses `sb_fund_ind`; the PL/SQL (CR14) uses the BCTS org unit match. Both apply.

---

### Popups and confirm pages

All live under `webapp/`. "Returns" describes what the popup hands back to its opener.

| Page | Opened by (callers) | Title / text | Fields / buttons | Returns |
|---|---|---|---|---|
| `getRejectReason.jsp` | RESULTS201 Not Approve (`window.open`, 500x600). RESULTS210 Not Approve (`showModalDialog("getRejectReason.jsp?title=amalag")`; the `title` param is ignored). | page title "Reject Reason" | `<textarea name="reason" cols=40 rows=20>`, button "Save" → `closeThis()` | `window.opener.setRejectReasonPopup(text)`, then close. No length check (the 1800 limit is enforced on the server in 201). From 210 there is no `window.opener`, so it fails. |
| `getAmalgamationRejectReason.jsp` | **no callers (orphan)** | "RESULTS 210 - Amalgamation Request - Reason For Rejecting Request" | textarea `reason` 40x20, "Save" → `closeThis()` (**undefined** in this page) | Intended `validateAndClose()`: over 1800 chars → `confirm("The rejection note exceeds the maximun of 1800 characters allowed.Press Ok to truncate the note or Cancel to edit the note")`, then OK truncates; sets `window.returnValue`. Dead code. |
| `getUndeclareReason.jsp` | RESULTS325 Milestones "Undeclare" (`getUndeclareReasonPopup(formNum)`, `window.open`) | "RESULTS 325 - Milestone - Undeclare Reason" | textarea `reason` 50x15 maxlength 1980; "Save" → `validateAndClose()` | Over 1980 → `confirm("The undeclare note exceeds the maximun of 1980 characters allowed.Press Ok to truncate the note or Cancel to edit the note")`, then OK truncates and returns. Empty → `alert("Undeclare note is a required field. Please enter a note")`. Otherwise `window.opener.setUndeclareReasonPopup(note)`. Server side: `Results325MilestonesAction` sets `p_undeclare_note`. |
| `confirmAccept.htm` | RESULTS201 Accept (`getAcceptPopup(i,'confirmAccept.htm',170,300)`) | window title "Accept Confirmation". Text: "I am authorized to commit the license holder to these standards. On their behalf, I agree to and accept these standards." | buttons "Accept" (`closeThis(true)`), "Don't Accept" (`closeThis(false)`) | `opener.setAcceptPopup(bool)`; true → posts **`Approve`** (see the 201 Notes) |
| `confirmAmendmentApprove.htm` | RESULTS201 Approve on an Amendment row (300x300) | "Approve Confirmation". "About to Approve an Amendment. Do you wish to proceed?" | "Yes" / "No" | `opener.setAcceptPopup(true/false)` → `submitAction=Approve` |
| `confirmStandardApprove.htm` | RESULTS201 Approve on a Standards row | "Approve Confirmation". "About to Approve a Standards Proposal. Do you wish to proceed?" | "Yes" / "No" | same |
| `confirmPreApprove.jsp` | RESULTS201 (`window.open`). RESULTS205, RESULTS108, RESULTS210 (`showModalDialog`, 370x380). | "About to Pre-Approve an Amendment. Do you wish to proceed?" then heading "Comment" | textarea `reason` 40x15 (optional); "Yes" → `sendReason()`, "No" → close | `opener.setPreapprovePopup(comment)`. The modal callers expect `window.returnValue` and `dialogArguments.ok` (commented out), so they never post. The wording says "Amendment" even for standards, amalgamation and relief. |
| `confirm310AmendmentNoApproval.htm` | RESULTS310 `confirmDecision(auditActionValue, action)` → `confirmAcceptPrompt(…,450,500)` | "Accept Confirmation". Text: "I wish to change information in a RESULTS opening record.<br/>These updates will conform:" • "for silviculture prescriptions and site plans previously approved under the Forest Practices Code of British Columbia Act, to the requirements of the Forest Practices Code of British Columbia Act section 42.1 and Operational and Site Planning Regulation sections 7.1 and 7.3; and/or the Forest and Range Practices Act sections 189, 191, 192, and/or 197; or," • "for site plans developed under the Forest and Range Practices Act, to the requirements of the Forest and Range Practices Act sections 5, 8, 16 and 20, and Forest Planning and Practices Regulation sections 22.1, 29, and 30." / "Where discrepancies are identified between RESULTS data and an approved paper document, the approved paper document will be deemed to be the official document." / "I attest that the changes I am about to make were prepared by a qualified professional who is fully conversant with the legislative requirements for making amendments, and wish to proceed." | "Accept" / "Don't Accept" | `opener.setConfirmDecision(bool)`; true → sets `submitAction=<action>`, `auditActionValue`, and submits form 0 |
| `confirm310AmendmentWithApproval.htm` | RESULTS310 `confirmAmendment(formNumber, action)`, only when `dataBean.p_opening_status_code == 'APP'` (otherwise it proceeds without the popup) | same text as above | "Accept" / "Don't Accept" | `opener.setConfirmAmendment(bool)` → sets `submitAction` on `forms[formNumber]` but **submits `forms[0]`** (legacy quirk) |
| `confirm310SubmitAmendment.htm` | RESULTS310 `confirmSubmitDecision(action)` (300x400) | "Accept Confirmation". "I hereby confirm that I have the appropriate professional certification and authorization of the agreement holder or the person holding the silviculture obligations for this block to make the following stocking standards amendment proposal." | "Accept" / "Don't Accept" | `opener.setConfirmSubmitDecision(bool)`; true → submit `action` |
| `confirm302SaveApprovedRecord.jsp` | RESULTS302 `confirmSaveOpening(action, formNum)` when "include Exhibit A" is checked → `confirmAccept('confirm302SaveApprovedRecord.jsp',230,450)` | title "Confirm Exhibit A Spatial Save". "Spatial has been saved, however, will not appear until after Standard Units have been entered." | "Yes" / "No" (use `window.dialogArguments.ok`) | Designed for `showModalDialog`. **`confirmAccept()` is commented out in confirmDelete.js**, so the caller throws a ReferenceError. |
| `confirm505SaveApprovedRecord.jsp` | RESULTS505 `confirmSaveStandards(action, formNum, list)` when the regime is used by stocking standards (`list` ≠ "0") → `confirmAccept('confirm505SaveApprovedRecord.jsp?list='+list,230,450)` | title "Confirm Standards Proposal Save". "The Standards Regime you are attempting to modify is in use by existing Stocking Standards. If you modify the Regime, the changes will not be carried through to the Stocking Standards that use this Regime." / "Currently, this regime is used by **<list>** stocking standard(s), do you wish to continue?" (the `list` request param is unescaped, an XSS risk) | "Yes" / "No" (`dialogArguments.ok`) | Same broken `confirmAccept` dependency |

Port guidance: the popups that work today use `window.open` with `window.opener.<callback>`. Modal ones (`showModalDialog`) do not work in modern browsers. A React port should use in-page modal dialogs with the same texts and the same "blank reason means cancel" semantics.

---

### E-mail notifications

**Mechanism.** `biz/EmailNotification`:
- `Template` reads `webapp/templates/*.txt` (web.xml `templates-dirPath=/templates/`). Subject = the text between `Subject:` and the first newline. Body = everything after `Body:`.
- The body first has `${TO_EMAIL}` and `${TO_RECIPIENT}` replaced, then the caller's keys. A null value becomes the string "null"; unknown placeholders remain literally.
- Delivery: `utils/EmailDelivery` with `email-from-address` and `email-host` servlet init params.

Recipients:
- `sendEmailToUser(userId)`: the address and display name come from WebADE `User(application, userId)`. Afterwards the audit e-mail flag is updated: `ResultsCommonFunctions.RESULTS_SET_EMAIL_SENT_IND(audit_event_id, user, 'Y'|'N')`, only if an audit id is given.
- `sendEmailToDistrict(orgUnitNo)`: `DistrictOptions.inboxNotifierEmail` from `OracleDistrictOptionsManager`.
- `sendEmailToHQ`: org unit **1617** (HFPSP - Silviculture Practices Section).
- `sendEmailToFPR`: org unit **1610** (HFP - Forest Practices Branch).

Warnings, all of type confirmation (none block the action):

| Key | Text |
|---|---|
| `results.web.submittedBy.email.notfound` | "NOTE: Email address was not found for userid: {0}, email was not sent." |
| `results.web.error.noDistrictEmail` | "The district {0} does not have an email address defined.  Unable to send email to district." |
| `results.web.error.emailError` | "There was a problem sending an email to {0}.  Please ensure that this address is correct." |
| `results.web.error.templateNotFound` (added as an *error*) | "The email template {0} is either empty or does not exist.  Please contact the system administrator." |

| Template (subject) | Sent by (screen / action) | Recipient | Keys supplied → values |
|---|---|---|---|
| `licenseeAmendSubmitEmail.txt` ("Opening Amendment Submission") | 201 Submit (Amendment). Also RESULTS310 submit. | current user | `${OPENING_ID}` open_id, `${OPENING_STATUS}` "SUB", `${SUBMITTER}` user, `${SUBMISSION_DATE}` system date, `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`, `${LINK}` = `results-url?isMenuPick=true&tabscreen=results610EventTrackHistAction.do&screen=results610EventTrackHistAction.do&p_event_tracking_type=O&p_opening_id=<id>` |
| `districtAmendSubmitEmail.txt` (same subject) | 201 Submit (Amendment). RESULTS310. | district `admin_district_no` | same |
| `licenseeAmendDecisionEmail.txt` ("Opening Amendment Decision") | 201 Approve / Approve Selected / Not Approve (Amendment) | `submitted_by_userid` | `${OPENING_ID}`, `${OPENING_STATUS}` (APP on approve, AMD on reject; derived from the lowercase "approved"/"rejected" argument with a case-insensitive compare), `${SUBMITTER}`, `${SUBMISSION_DATE}` (row submit), `${APPROVED_REJECTED}` "approved"/"rejected", `${REJECT_NOTE}`, `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`, `${LINK}` (610 history) |
| `standardsProposalEmail.txt` (" Standards Proposal Decision") | 201 Approve / Not Approve / bulk (Standards). 205 Approve / Not Approve. | regime `submittedByUserId` | `${STANDARDS_ID}`, `${STANDARDS_NAME}`, `${APPROVED_REJECTED}` "approved"/"rejected", `${DISTRICT_MANAGER}` acting user id, `${REJECT_NOTE}` |
| `licenseeAmalgSubmitEmail.txt` ("Opening Amalgamation Submission") | 345 Submit Amalgamation | `dataBean.p_userid` (submitter) | `${OPENING_ID}` new AMG opening id, `${SUBMITTER}`, `${SUBMISSION_DATE}` system date, `${OPENING_ID_LIST}` "id1,id2,…," (with trailing comma) |
| `districtAmalgSubmitEmail.txt` (same) | 345 Submit Amalgamation | district `p_org_unit_no` | same |
| `licenseeAmalgDecisionEmail.txt` ("Opening Amalgamation Decision") | 210 Approve / Not Approve. 201 Approve Selected or Not Approve (Amalgamate). | `p_submitted_by_user` | `${OPENING_ID}` new opening, `${SUBMITTER}`, `${SUBMISSION_DATE}`, `${APPROVED_REJECTED}` "Approved"/"Rejected", `${UPDATED_DELETED}` "Deleted"/"Updated" (**not in the template**), `${OPENING_ID_LIST}` "a, b, c", `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`, `${REJECT_NOTE}` = "The new opening id is N" on approve, or "Rejection Note: \n<note>" on reject |
| `licenseeFrpaSubmitEmail.txt` ("FRPA Submission") | 108 Submit | `bean.p_userid` | `"${OPENING_ID} "` (trailing space, so **not substituted**), `${SUBMITTER}`, `${SUBMISSION_DATE}`, `${DISTRICT}` "CODE - Name", `${DISTURBANCE_DESCRIPTION}`, `${LICENSEE}` (licensee opening id), `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`, `${LINK}` = `results-url?isMenuPick=true&tabscreen=results108FRPAAppAction.do&screen=results108FRPAAppAction.do&p_opening_id=<id>` |
| `districtFrpaSubmitEmail.txt` ("FRPA Submission") | 108 Submit | district `p_org_unit_no` | same |
| `hqFrpaSubmitEmail.txt` ("FRPA Submission") | 108 Submit | HQ 1617 | same |
| `licenseeFrpaDecisionEmail.txt` ("FRPA Decision") | 108 Approve / Not Approve. 201 Approve Selected / Not Approve (Relief). | submitter | `${OPENING_ID}`, `${SUBMITTER}`, `${SUBMISSION_DATE}`, `${APPROVED_REJECTED}` "Approved"/"Rejected", `${DISTRICT}`, `${DISTURBANCE_DESCRIPTION}`, `${LICENSEE}`, `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`, `${REJECT_NOTE}`, `${LINK}` (108) |
| `hqFrpaDecisionEmail.txt` ("FRPA Decision") | same | HQ 1617 | same |
| `fprFrpaDecisionEmail.txt` ("FRPA Decision") | same, only on **Approve** with `p_obligation_relief_ind = 'Y'` | FPB 1610 | same |
| `hqFrpaDeleteEmail.txt` ("FRPA Deletion") | 108 Delete | **district** `p_org_unit_no` (not HQ) | `"${OPENING_ID} "` (not substituted), `${DISTRICT}`, `${DISTURBANCE_DESCRIPTION}`, `${LICENSEE}`. License, CP and BLOCK are left as literal placeholders. |
| `hqOpeningRemovalEmail.txt` ("Opening Retired") | RESULTS301 Retire (other section) | HQ 1617 | `${OPENING_ID}`, `${SUBMITTER}`, `${DATE}`, `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}` |
| `licenseeOpeningRemovalEmail.txt` ("Opening Retired") | RESULTS301 Retire | current user | same |
| `illrOpeningRemovalEmail.txt` | **unused** | – | – |
| `addressNotFound.txt` | **unused** (uses `${TOEMAIL}`; it has no Subject/Body markers) | – | – |

The batch job `batch/EmailByDistrict` uses a separate `batchDistrictAmendSubmitEmail.txt`, which is not in `webapp/templates`.

---

### Workflow / status transitions (as implemented)

The docs' diagrams (`Technical_Overview/Workflow`, images `WorkFlow_Openings.gif` and `WorkFlow_Standards.gif`) show:
- Openings: DFT -Accept-> APP; SUB -Approval-> APP; SUB -Reject-> AMD; APP -Amendment Request-> AMD; AMD -Submit-> SUB.
- Standards: Add New → DFT -Submit-> SUB -Approval-> APP; SUB -Reject-> DFT; Copy creates a new DFT.

The code matches these and adds AMG and Relief.

**Openings (`OPENING.OPENING_STATUS_CODE`)**

| From | Event (screen → PL/SQL) | To | Side effects |
|---|---|---|---|
| (new, ESF/XML) | electronic submission (out of scope) | DFT | appears in the inbox as `Opening` |
| DFT | Accept (201 → `RESULTS_201_INBOX_SRCH` ACCEPT → CHANGE) | APP | audit APP "Opening is approved."; `approve_date`, `app_ent_by_userid`. **UI currently posts Approve, a no-op.** |
| DFT | Delete (201 REMOVE → `results_delete_opening`) | (deleted) | audit DEL |
| APP | Amendment request (RESULTS310 / 312, other section) | AMD | `_AMD` stocking tables populated |
| AMD | Submit (201 SUBMIT → `submit_amendment`; 310 submit; 108 Submit when the app proposes an amendment → `submit_amendment`) | SUB | audit SUB "Opening is submitted for review."; OAH `submitted_by`/`date`; e-mails |
| SUB | Approve (201 ACCEPT → `approve_amendment`; 108 Approve when the last SUB application → `approve_amendment`) | APP | copy `_AMD` → live stocking, recalc geometry, delete `_AMD`, delete RIP, OAH approve fields, milestone update; audit APP; e-mail |
| SUB | Not Approve (201 REJECT) | AMD | audit REJ with note; delete RIP; e-mail (status AMD) |
| APP (each) | 345 Submit Amalgamation (`results_opening_amalgamation.save`) | AMG | the new opening is created with status AMG; `OPENING_AMALGAMATION` and `AMALGAMATED_OPENING` rows; audits UPD/SUB |
| AMG (new) | Approve (210 or 201 → `merge` / `approve_xml_submission`) | APP (new); old openings deleted | merge activities, land status, audit, amendments, tenure, spatial; milestones; JMS spatial message (inbox path only); e-mail |
| AMG (all) | Not Approve (210 or 201 → `reject`) | old openings → APP; new opening deleted | audit REJ / DEL; e-mail; audit e-mail flags |
| APP | Retire (RESULTS301, other section) | RET (other section) | removal e-mails |

**Standards regimes (`STANDARDS_REGIME.STANDARDS_REGIME_STATUS_CODE`)**

| From | Event | To | Side effects |
|---|---|---|---|
| – | Add New / Copy (505) | DFT | |
| DFT | Submit (201 row Submit or 505 → `RESULTS_505_STDS_PROPOSAL.SUBMIT`) | SUB | audit SUB "Standard is submitted for review."; `SUBMITTED_BY_USERID`, `SUBMITTED_DATE` |
| SUB | Approve (201 / 205 → APPROVE) | APP | audit APP; effective and expiry dates; `REJECT_NOTE=NULL`; approved by and date; delete RIP; e-mail |
| SUB | Not Approve (201 / 205 → REJECT) | DFT | audit REJ with note; `REJECT_NOTE`; delete RIP; e-mail |

**FRPA s.108 applications (`SILV_RELIEF_APPLICATION.SILV_RELIEF_APPL_STATUS_CODE`)**

| From | Event | To | Side effects |
|---|---|---|---|
| – / DFT | Save (108) | DFT | |
| DFT | Submit (108) | SUB | submitted by and date; opening AMD → SUB when there is an amendment; e-mails to licensee, district and HQ |
| SUB | Approve (108 / 201) | APP | delete RIP; insert planned activities into ATU; when the opening is SUB and no other SUB apps → `approve_amendment`; e-mails to licensee and HQ (+ FPB if relief) |
| SUB | Not Approve (108 / 201) | DFT | delete RIP; reject comment; e-mails |
| DFT | Delete (108) | (deleted with regimes and attachments) | district e-mail |

**Pre-approval (`RESULTS_INBOX_PREVIEW`).** A RESULTS_PREVIEW user in the record's district can add one RIP row per item (amendment, standards, amalgamation, relief), with an optional comment. In the inbox, a RIP row sets `rip_id` and the Cmt column, and the "Pre-Approved" filter shows only those items and enables bulk "Approve Selected" for approvers. RIP rows are deleted on approve or reject.

## Stocking standards and standards administration

This section covers two groups of screens:

- **Opening-level stocking standards** (opening tab 3 "Stocking Standards"):
  - RESULTS310 view
  - RESULTS311 correction, variation and minor/site-plan amendment editor
  - RESULTS312 major amendment request editor
  - RESULTS313 SU history and RESULTS314 history detail
  - RESULTS506 additional-standards popup
- **Standards regime administration:** RESULTS501 Standards Search and RESULTS505 Standards Proposal.

RESULTS205, the approval view of a regime, is documented in section 30 under "RESULTS205 Standards Proposal". So are the `confirm310*.htm` and `confirm505SaveApprovedRecord.jsp` popups ("Popups and confirm pages").

The following are documented in section 10 and referenced here:

- the common framework: request lifecycle, `submitAction`, `multiformSaveCheck`, `onClickDisableAllButtons`, `confirmDelete()` ("Are you sure you want to delete?"), dirty flag
- the tombstone (C2) and the opening tab bar (C3)
- **opening security** (`BaseButtonManager.getSaveEnabled`/`getOpeningSecurity`), cited below as "opening security for `<ACTION>/<button>`"

Generic validator texts are in the validator catalogue:

| Validator | Message key | Text |
|---|---|---|
| `RequiredFieldValidator` | `sil.error.usr.required` | "{0} is mandatory." |
| `FloatFieldValidator` | `sil.error.usr.numeric.float.type` | "{0} must be numeric." |
| `IntegerFieldValidator` | `sil.error.usr.numeric.int.type` | "{0} must be an integer." |
| `FloatRangeValidator` / `IntegerLimitsValidator` | `sil.error.usr.field.range` | "{0} field must be in the range [{1},{2}]." |
| `FloatRangeValidator` (negative value) | `sil.error.usr.float.negative` | "Negative floats are not allowed for {0}." |
| `IntegerLimitsValidator` (not a number) | `sil.error.usr.numeric.type` | "{0} must be numeric." |
| `DecimalPlacesValidator` | `results.web.error.maxDecimalsExceeded` | "{0} cannot contain more than {1} decimal places." |
| `AlphaNumericValidator` | `sil.error.usr.field.notAlphaNumeric` | "{0} must be alpha numeric [A-Z, 0-9]" |
| `GreaterThanLessThanValidator` | `sil.error.usr.field.greaterthan` | "{0} must be greater than {1}." |
| `ANDFieldValidator` with custom key | `results.web.error.fieldcombo` | "{0} must be entered in combination." |
| `CodeExpiryValidator` | `sil.web.error.usr.code-expired` | "{0} is an expired code, please pick a non-expired code." |
| `BecValidatorSet` | `results.error.usr.bgc.partial.entry` | "The BGC data must be entered in a left to right fashion." |

### Shared concepts (all stocking-standard screens)

#### Terms

- **SU (standards unit)** = `STOCKING_STANDARD_UNIT`. Its children are:
  - `STOCKING_ECOLOGY` (BEC fields)
  - `STOCKING_LAYER` (one row per layer)
  - `STOCKING_LAYER_SPECIES` (preferred, with `preferred_ind='Y'`, or acceptable, with `'N'`, per layer)
  - `STOCKING_MILESTONE` (RG = regen, FG = free growing, NR = no regen; holds the early/late offsets)
- **Amendment copies** live in `*_AMD` tables, for example `STOCKING_STANDARD_UNIT_AMD`. They are edited on RESULTS312 while the opening status is `AMD`.
- **History snapshots** live in `*_ARCHIVE` tables keyed by `STOCKING_EVENT_HISTORY`.
- **Standards regime** (`STANDARDS_REGIME`, "Standards ID"/SSID) is the template. Its children are:
  - `STANDARDS_REGIME_LAYER` and `STANDARDS_REGIME_LAYER_SPECIES`
  - `STANDARDS_REGIME_SITE_SERIES` (BGC)
  - `STANDARDS_REGIME_ORG_UNIT` and `STANDARDS_REGIME_CLIENT`
  - `STANDARDS_REGIME_ATTACHMENT`
  - `FSP_STANDARDS_REGIME_XREF` (links to FSPs)

  Regime status codes (`results.lookup.stndsRegStatCodes` = `RESULTS_CODE_LISTS.GET_STNDS_REG_STAT_CD`) are `DFT` (draft), `SUB` (submitted) and `APP` (approved). REJECT sets the status back to `DFT`.

#### Layer codes

| Code | Tab label |
|---|---|
| `I` | "Single" (even-aged single layer). The code-table description is "I - Inventory Layer". |
| `4` | "Layer 4 - Regen" |
| `3` | "Layer 3 - Sapling" |
| `2` | "Layer 2 - Pole" |
| `1` | "Layer 1 - Mature" |

- An SU or regime is either single-layer (one `I` layer) or multi-layer (layers 1-4).
- Default tab on load: Single if it exists, otherwise the first existing of 4, 3, 2, 1. RESULTS505 falls back to Single when no layer exists.

#### Layer fields

These fields are identical on 311, 312, 505 and 314.

| Label | Property | Max length / size | Validation (Java) |
|---|---|---|---|
| Well Spaced Trees/ha - Target: | `p_target_stocking` | 5 / 5 | Integer; range 0-99999 (311/312); not negative (505) |
| Min Horiz (m): | `p_min_horizontal_distance` | 4 / 5 | Float; max 1 decimal (311/312); range 0.1-99.9 |
| Min Pref: | `p_min_pref_stocking_standard` | 5 / 5 | Integer; 0-99999 |
| Min: | `p_min_stocking_standard` | 5 / 5 | Integer; 0-99999 |
| Residual Basal Area (m2/ha) Min | `p_residual_basal_area` | 5 / 5 | Integer; 0-99999 |
| Post Spacing Density (st/ha) Min / Max: | `p_min_post_spacing` / `p_max_post_spacing` | 10 / 10 each | Integer; 0-99999; Max > Min (`GreaterThanLessThanValidator`, label "Post Density (Max)" vs "Post Density (Min)") |
| Max Coniferous (st/ha): | `p_max_conifer` | 10 / 10 | Integer; 0-99999 |
| Height Relative to Comp (cm/%): | `p_hght_relative_to_comp` | 3 / 4 | Integer. Range 0-999 is checked only when the unit is also entered. Must be entered in combination with the unit: `results.web.error.fieldcombo` "Height Relative to Comp, Height Relative to Comp (Unit) must be entered in combination." |
| (unit select) | `p_tree_size_unit_code` | | `results.lookup.treeSizeUnitCodes` = `RESULTS_CODE_LISTS.GET_TREE_SIZE_UNIT_CD`. The label shows the code only, with a blank first option. |

#### Species

- **Preferred / Acceptable Species** select: `p_silv_tree_species_code_new`, from `results.lookup.silvTreeSpCodes` = `RESULTS_CODE_LISTS.GET_SILV_TREE_SP_CD` (option label `extCodeDescription`).
- **Min Height** (`p_min_height`): float, 1 decimal, range 0.0-99.9.
  - Mandatory on layer `4` or `I` (`sil.error.usr.required` "Preferred Min Height is mandatory." / "Acceptable Min Height is mandatory.").
  - On 311/312 it is mandatory only when the opening approve date is ≥ 1994-04-01 or blank.
- Species duplicate check (PL/SQL `RESULTS_STOCKING_LAYER_SPECIES.validate`, mirrored in the regime/amd packages): `results.web.usr.database.species.exists` "That species already exists for that layer in the list of {0} species." The argument is `Preferred` or `Acceptable`. It also fires when the species exists in the *other* list of the same layer.
- **Copy Layers** copies the current layer (values and species) into the checked target layers. The current layer's checkbox is disabled.
  - Java validation: `results.web.error.usr.entry.empty.copy.list` "Please select the layers you wish to copy to using the checkboxes."
  - When copying to layer 4, every species must have a Min Height: `results.web.usr.database.species.layer4MinHeightReq` "One or more of the species has no value for Min Height. Cannot copy to layer 4 Regen." On 311/312 this applies only for openings approved on or after 1994-04-01.
  - DB check (`RESULTS_COPY_STND_LAYER.MAINLINE('COPY')`, procedures `copy_layers_311`, `copy_layers_312` and `copy_layers_505` chosen by `p_calling_screen`): a non-empty target layer gives `results.web.usr.database.record.layerRecordExists` "Copy aborted because Layer {0} is not empty. Copy function aborted, no data copied". An empty existing layer row is filled; a missing one is inserted.
- **Delete Layer** blanks every layer value. The DB performs an update, not a delete.
  - Not allowed while species exist: `results.web.error.usr.no.pref.species.allowed.for.delete` "The layer cannot be deleted if preferred species exist." and `results.web.error.usr.no.acc.species.allowed.for.delete` "The layer cannot be deleted if acceptable species exist." Both are checked in Java and in PL/SQL `RESULTS_STOCKING_LAYER.validate_remove`.
- **Convert To Multi / Convert To Single** (`RESULTS_STOCKING_LAYER.convert_layers` and its amd/regime equivalents):
  - Single to multi: the `I` layer is recoded to `4`, and empty layers 1, 2 and 3 are inserted.
  - Multi to single: the highest layer code (4 first) is recoded to `I`. All other layers **and their species are deleted** without confirmation beyond the button.
  - No layers: an `I` layer is inserted. Legacy defect: for opening SUs it is inserted into `STOCKING_LAYER_AMD`, not `STOCKING_LAYER`.
  - Otherwise: `results.web.usr.database.record.indeterminateLayer` "Data error: could not determine even or uneven aged."
  - The button label is "Convert To Multi Layer" when the selected tab is blank or `I`, otherwise "Convert To Single Layer". The submitted action is "Convert To Multi" / "Convert To Single".
- **BEC fields** (`resultsTags:becFieldsContainer` = `ca.bc.gov.mof.sil.taglib.BECControlTag`; header row "BGC Zone, BGC Subzone, Variant, Phase, Site Series, Site Phase, Seral"):

  | Field | Input name | Max length |
  |---|---|---|
  | BGC Zone | `bgcZoneCode` | 4 |
  | BGC Subzone | `bgcSubzoneCode` | 3 |
  | Variant | `bgcVariant` | 1 |
  | Phase | `bgcPhase` | 1 |
  | Site Series | `becSiteSeriesCd` | 4 |
  | Site Phase | `becSiteSeriesPhaseCd` | 3 |
  | Seral | `becSeral` | 4 |

  - All inputs are plain text with `onchange=setDirtyFlg` and are **never disabled**; editing is controlled only by button enablement.
  - `readOnly="true"` renders the values as text.
  - `showSearchButton` adds a magnifier → `searchBgc` → `/sil52BgcSearchAction.do` (BGC/site series search). The returned values replace all 7 fields (fields not returned are blanked).
  - Values are written without HTML escaping.
  - On save, Java upper-cases the zone and lower-cases the subzone (501 also lower-cases the phase).
- **Regen / free-growing offsets (years):**
  - **Regen Obligations** (`regen_obligation_ind='Y'`): Regen Delay (`regen_delay_offset_yrs`, RG late), Free Growing Early / Late (`free_grow_early_offset_yrs` / `free_grow_late_offset_yrs`, FG milestone).
  - **No Regen Obligations** (`'N'`): No Regen Early / Late (`no_regen_early_offset_yrs` / `no_regen_late_offset_yrs`, NR milestone).
  - Each offset is an integer 0-99, max length 2. Late must be > Early (`sil.error.usr.field.greaterthan` "Late (Freegrow) must be greater than Early (Freegrow)."; on 505 the labels are "Late (Regen)"/"Early (Regen)" and "Late (No Regen)"/"Early (No Regen)").
  - Required: `results.web.results505.Regen.required` "You must supply values for the Regen and Late fields when the Regen Obligations button is set." and `results.web.results505.noRegen.required` "You must supply a value for the No Regen late field when the No Regen Obligations button is set."
  - For opening SUs the offsets are derived from `STOCKING_MILESTONE` (310 GET: `MIN(DECODE(type,'NR','N','Y'))` gives the indicator, and MAX per type gives the offsets).

---

### S310 Stocking Standards (RESULTS310) - opening tab 3

#### Overview

- **JSP:** `results310StockingStds.jsp` (tombstone + `resultsTabs tabSet="openings" maxTd="7"`).
  - `results310Tabs.jsp` exists but is **not included anywhere** (orphan). It contains layer-tab links `TabLayer1..4` that the action does not handle.
  - `stockingStatusTypeFilter.js` is **not used by any stocking-standard screen**. It is used only by RESULTS321 Forest Cover (`stockingCodeTypeFilter` tag); see section 50.
  - `StockingStandardButtonManager` is not used by 310. It is the base class of `Results311ButtonManager` and `Results312ButtonManager`.
  - `StockingStandardsFieldManager` is an interface implemented by `StockingStandardsAmndFieldManager`, which is the base of `Results311FieldManager` and is used directly by 312.
- **Struts:** `/results310StockingStdsAction`, action `Results310StockingStdsAction` (extends `TombstoneAction`), form `results310StockingStdsForm` = `Results310StockingStdsForm` (session).
- **Forwards:**
  - `success`/`failure` → JSP
  - `searchClient` → `/sil21ClientSearch.do`
  - `searchTenure` → `/results56OpenTenSrchAction.do`
  - `seeComments` → `/results131CommentListAction.do`
  - `amdmtRequest` → `/results312SsAmendRqstAction.do`
  - `approvedVariationRequest` → `/results311AppVarAction.do`
  - `/results110StdUnitSrchAction`, `/results201InboxSrchAction`, `/results56OpenTenSrchAction`, `/results311AppVarAction`
- **Entry points:**
  - opening tab "Stocking Standards"
  - menu Openings > Stocking Standards (`menuLinks.js` `Menu3_3`, `results310StockingStdsAction.do?isMenuPick=true`)
  - RESULTS110 Standards Unit Search (`Details`, passing the SU id in the bucket)
  - RESULTS201 inbox
  - RESULTS501/505 (forward names exist)
- **Purpose:** read-only display of the opening's stocking standard units, one SU per page with the VCR navigator. It is the launch point for the four "no approval" change modes (311), the major amendment (312), the amendment submit, SU history (313), comments (131) and additional standards (506).
- **Help:** `RESULTS/Online_Tech_Specs/Tech_Specs/Opening/Openings_-_RESULTS310_-_Stocking_Standards.htm`.

#### Request handling (`execute`)

1. `performAutoFill` runs unless the action is `seeComments`. Then the client/tenure search responses are processed. A licensee may only accept their own client; a tenure search sets `p_new_opening_id`.
2. **`""` (tab/menu):** take `p_new_opening_id` = `bucket.p_opening_id` and `standards_unit_id` = `bucket.p_stocking_standard_unit_id`. If an opening exists: reset the pager, set `bucket.pagerOffset=""`, then `handleGet`.
3. **`Go`:** if the bucket holds an SU id, the action calls `StandardsUnitDataManager.getSUList(openingId)`, which uses `RESULTS_310_STOCKING_STDS.GET_SU_LIST` (a WebADE DB action; trimmed `standards_unit_id` ordered by `standards_unit_id`). It positions the pager on that SU's index, then runs `handleGet`.
4. **`handleGet`:**
   - `RESULTS_310_STOCKING_STDS.MAINLINE('GET')` calls `RESULTS_TOMBSTONE.MAINLINE` (view-access rules, see C2). If no error, `get` opens the cursor and returns `p_approve_date`, `p_revision_count_op`, `p_spatial_required_ind` (`RESULTS_IS_SPATIAL_REQUIRED(opening, category, approve_date, SYSDATE)`) and `p_opening_gross_area`.
   - Cursor columns per SU, ordered by `standards_unit_id`:
     - `stocking_standard_unit_id`, `standards_unit_id`, `net_area`
     - `expiry_date` (regime)
     - `max_allow_soil_dist_pct`
     - `bgc_zone_code`, `bgc_subzone_code`, `bgc_variant`, `bgc_phase`, `bec_site_series_cd`, `bec_site_series_phase_cd` (= `bec_site_type`), `bec_seral`
     - `regen_obligation_ind`
     - `opening_amendment_number`: the max from `OPENING_AMENDMENT_HISTORY`. When the status is `AMD` or `SUB` it is max−1 (shown blank if 0).
     - `standards_regime_name`, `additional_standards`
     - the 5 offsets
     - `revision_count_ssu`, `stocking_ecology_id`, `revision_count_se`
     - `standards_regime_id`
     - `fsp_id_list` = `results_get_fsp_id_list(regime)` (max 4 FSP ids from `FSP_STANDARDS_REGIME_XREF`)
     - `attachments_yn` (regime has attachments)
     - `stds_regime_id_display_only` = `results_milestones_declared(ssu)`
     - `regen_date` = `results_milestones_regen_date`
     - `comment_yn` = `results_get_comment(NULL, ssu)`
     - `additional_standards_yn` ('Yes'/'No')
     - `silv_comment_type_cd`
   - No rows: "No records found." (`results.web.error.usr.noRecord`) and the bucket SU id is cleared.
   - When paging (first/prev/next/last) and the row count changed: `results.web.error.usr.result_set_changed` "The result set has changed since your last transaction.".
   - Pager offset beyond the end: reset to 0 with error `sil.web.usr.database.recordSet.modified.no.params` "Data has modified, please reload data before making changes.".
   - The layer grid then loads through `RESULTS_310_SUB_LAYER.MAINLINE` → `get_layers(ssu_id)`.
   - Finally `handleMilestoneGet` loads the opening's milestones with `RESULTS_325_MILESTONES.MAINLINE('GET')`, under the WebADE action of `/results325MilestonesAction`. They are used by `milestoneDatesAcceptable()`.
5. **`first`/`prev`/`next`/`last`** (VCR `pg:vcrNavigator`, page size 1, "n of m"): `handleGet`.
6. **`Clear`:** clear the form and the bucket tombstone, then `setDefaultValues`.
   - Licensee: client = the user's client, with the name from `SIL_GET_CLIENT_NAME`.
   - Ministry non-HQ: `p_new_org_unit_no` = the user's org unit.
7. **`Back`:** forward to `bucket.p_processRequest` (e.g. 610/110/201).
8. Tombstone actions as in C2.

#### Header fields

All header fields are read-only `bean:write`.

| Label | Property | Notes |
|---|---|---|
| (tombstone) | C2 | |
| "n of m" + VCR | pager over `dataBean.items` | one SU per page |
| SU: | `saveBean.standards_unit_id` | |
| Net Area To Be Reforested (ha): | `saveBean.net_area` | |
| Max Soil Disturbance: | `saveBean.max_allow_soil_dist_pct` + "%" | "%" shown only when not blank |
| Comment: | `saveBean.comment_yn` | Shown as a link `setSubmitTarget('seeComments','Content')` when `comment_yn='Y'` **or** the opening status is neither RET nor AMG; otherwise plain text. `seeComments` stores the bucket `p_processRequest`, `p_silv_comment_source="SU"`, `p_silv_comment_type=silv_comment_type_cd` and the SU id, then opens RESULTS131. |
| Attachment: | `saveBean.attachments_yn` | When `Y`: link `results205StdsProposalAction.do?p_standards_id=<standards_regime_id>`, which opens the regime in RESULTS205. |
| Amendment #: | `saveBean.opening_amendment_number` | |
| "Amendment Proposed" link | | Shown when the opening status is `AMD` or `SUB`. Target `results310StockingStdsAction.do?userAction=Amendment%20Request`; in those statuses this re-GETs and forwards to RESULTS312. |
| "SU History" link | | Shown when an opening is loaded. Target `results313StdsHistoryAction.do?p_opening_id=<id>`. |
| BEC row | BECControlTag `readOnly` | 7 values |
| Standards Regime: Standards ID: / Standards Name: / Expiry Date: | `standards_regime_id`, `standards_regime_name`, `expiry_date` | |
| FSP ID: | `form.getFsp_Ids_As_Links()` | `FSPLinks.getFsp_Ids_As_Links`: for each id in `fsp_id_list`, calls `RESULTS_FSP_AMD_NUM(fsp_id)` (the max `fsp_amendment_number` with status APP/INE; a WebADE DB action that only UPD/DECL/APPR/ADMIN hold) and renders `<a href="fspLnkAction.do?fsp_id=X&amd_num=N" target="_blank">X</a>`, comma-separated. `/fspLnkAction` redirects to the external FSP Tracking system. |
| Regen Obligations: (radio image) | `regen_obligation_ind` | Image `radio_selected.gif` / `radio_unselected.gif`. Delay = `regen_delay_offset_yrs`, Early = `free_growing_early_offset_yrs`, Late = `free_growing_late_offset_yrs`. |
| No Regen Obligations: | | Inverse image. Early = `no_regen_early_offset_yrs`, Late = `no_regen_late_offset_yrs`. |
| Additional Standards: | `additional_standards_yn` | When "Yes": link opening `window.open('results506AdditionalStandards.jsp','Standards','width=500,height=300,…,scrollbars=yes,resizable=yes')` (see S506). |

#### Layer grid (read-only, all layers at once)

The grid has two header rows: "Species Ht(m)" (2 columns), "Well Spaced Trees (st/ha)" (4 columns), "Post Spacing Density(st/ha)" (2 columns).

| Column | Source (`RESULTS_310_SUB_LAYER.get_layers`) |
|---|---|
| Layer | `layer` = `stocking_layer_code ' - ' STOCKING_LAYER_CODE.description`. If the value equals "I - Inventory Layer" the cell is blank. |
| Preferred | `preferred_species`: up to 11 entries `CODE/minheight` separated by ", ", ordered by `species_order` |
| Acceptable | `acceptable_species` (same format) |
| Target | `target_stocking` |
| Min | `min_stocking_standard` |
| Min Pref | `min_pref_stocking_standard` |
| Min Hz(m) | `min_horizontal_distance` |
| Basal Area | `residual_basal_area` |
| Min | `min_post_spacing` |
| Max | `max_post_spacing` |
| Max Conif (st/ha) | `max_conifer` |
| Ht To Comp | `hght_relative_to_comp` concatenated with `tree_size_unit_code` |

Rows are ordered by layer descending (I, 4, 3, 2, 1).

#### Hidden fields

- `saveBean.p_stocking_ecology_id`
- `p_revision_count_ssu`, `p_revision_count_op`, `p_revision_count_se`
- `p_stocking_standard_unit_id`, `p_old_standards_regime_id`, `p_standards_unit_id`, `silv_comment_type_cd`
- `dataBean.p_new_opening_id`, `dataBean.p_opening_status_code`
- `auditActionValue`
- `submitAction`
- `results312SsAmendRqstForm.saveBean.p_opening_id` (bound to the 312 form)

#### Buttons

The four mode buttons carry `title="No Approval Required"`; Amendment carries `title="Approval Required"`.

| Label | Submitted action | Shown when | Enabled when | Behaviour | Roles |
|---|---|---|---|---|---|
| Approved Variation | `Approved Variation` (audit `VAR`) | `showSitePlanButtonsEnabled` = opening loaded **and** the SU has a standards regime | All of: status not RET/AMG; `milestoneDatesAcceptable()`; SU id present; regime present; status `APP`; opening security for `RESULTS310STOCKINGSTDSACTION/Approved Variation` | See notes 1 and 2 | UPD DECL APPR ADMIN |
| Site Plan Amendment | `Site Plan Amendment` (`SPA`) | same as above | Status not RET/AMG; not (no SU id and `spatial_required_ind='Y'`); regime present; status `APP`; opening security for `…/Minor Amendment` (the action name passed is "Minor Amendment") | same | UPD DECL APPR ADMIN |
| Correction | `Correction` (`COR`) | `showSilvCultureButtonsEnabled` = opening loaded **and** the SU has **no** regime | Status not RET/AMG; not (no SU id and spatial required); **no** regime; status `APP`; opening security for `…/Correction` | same | UPD DECL APPR ADMIN |
| Minor Amendment | `Minor Amendment` (`MIN`) | same as Correction | Status not RET/AMG; SU id present; no regime; status `APP`; opening security for `…/Minor Amendment` | same | UPD DECL APPR ADMIN |
| Amendment | `Major Amendment` | an opening is loaded | Status not RET/AMG; `milestoneDatesAcceptable()`; status in SUB/AMD/APP; **no** regime; not (no SU id and spatial required); opening security for `…/Major Amendment` | See notes 3 and 4 | UPD DECL APPR ADMIN |
| Submit Amendment | `Submit Amendment` | `showSubmitButton` = opening loaded and status AMD or SUB | Status not RET/AMG; status = `AMD`; opening security for `…/Submit Amendment` | See notes 5 and 6 | UPD DECL APPR ADMIN |
| Back | `Back` (back button tag) | | | | VIEW..ADMIN |

Notes on the buttons:

1. **Mode buttons, JS step.** `confirmDecision(audit, label)` opens `confirm310AmendmentNoApproval.htm` (450x500). On Accept, `setConfirmDecision(true)` sets `submitAction` and `auditActionValue`, disables the buttons and submits form 0.
2. **Mode buttons, server step.** `handleMinorAmendment` calls `RESULTS_GET_OPEN_STATUS(opening)` (function bean). If the status is not `APP`, the action re-GETs and shows `results.web.usr.database.record.openingInAmdStatus` "Corrections and Minor Amendments cannot be applied to openings that are currently being amended.". Otherwise it sets `bucket.p_processRequest`, the SU id, `p_311_audit_mode_value=<VAR|SPA|COR|MIN>` and the pager offset, then forwards to RESULTS311.
3. **Amendment, JS step.** `confirmAmendment(formNumber,'Major Amendment')`: if `dataBean.p_opening_status_code=='APP'` it opens `confirm310AmendmentWithApproval.htm`; otherwise it submits directly.
4. **Amendment, server step.**
   - If the status is not AMD/SUB: `MAINLINE('AMENDMENT')` → `create_amendment`. When the opening is `APP` this calls `RESULTS_OPENING.create_amendment`, which copies the standards into the `*_AMD` tables, puts the opening into `AMD` and creates the amendment-history row. On success: commit, `confChangedRegimeSave` warning, re-GET, "Save successful.".
   - If the status is AMD/SUB: re-GET only.
   - With no errors it forwards to RESULTS312, with `bucket.p_processRequest=/results310StockingStdsAction` and the SU id.
5. **Submit Amendment, JS step.** `confirmSubmitDecision` opens `confirm310SubmitAmendment.htm` (300x400).
6. **Submit Amendment, server step.**
   - `RESULTS_201_INBOX_SRCH.MAINLINE('SUBMIT')` through `Results201InboxSrchBean`, with the opening id, status, `op_revision_count` and user. It sets the opening to `SUB` (see section 30, workflow).
   - Then commit and send two e-mails: `districtAmendSubmitEmail.txt` to the district (`EmailNotification.sendEmailToDistrict(org_unit_no…)`) and `licenseeAmendSubmitEmail.txt` to the submitting user.
   - E-mail keys: `${OPENING_ID}`, `${OPENING_STATUS}`="SUB", `${SUBMITTER}`, `${SUBMISSION_DATE}`, `${LICENSE}`, `${CUTTING-PERMIT}`, `${BLOCK}`, and `${LINK}` = `<results-url>?isMenuPick=true&tabscreen=results610EventTrackHistAction.do&screen=results610EventTrackHistAction.do&p_event_tracking_type=O&p_opening_id=<id>`.
   - Finally re-GET and "Save successful.".

Additional rules:

- **`milestoneDatesAcceptable()`:** for the displayed SU, if any FG milestone's `due_late_date` (format `yyyy-MM`) is before today, Approved Variation and Amendment are disabled. Docs do not mention this rule.
- **`confChangedRegimeSave`:** if `p_old_standards_regime_id` differs from `p_new_standards_regime_id`, a one-time warning `results.web.usr.database.record.regChange` "Standards Regime ID has changed and has been overwritten.". It toggles `warnUser`.

#### Validation

- On `Go`: `Sil30ValidatingClientDisplayField` (client/location) plus the tombstone validator set (`results.web.tombstone.minimum.criteria`).
- No other client-side JS beyond the popups.

#### Data access summary

| Call | Purpose |
|---|---|
| `RESULTS_310_STOCKING_STDS.MAINLINE` (GET, AMENDMENT) | Main GET and amendment creation. An unknown action gives `results.web.usr.database.invalid.function` "Unknown database action - {0}". |
| `.GET_SU_LIST` | SU positioning on Go |
| `RESULTS_310_SUB_LAYER.MAINLINE` | Layer grid. `results.web.usr.database.unexpected` on an exception. |
| `RESULTS_325_MILESTONES.MAINLINE('GET')` | Milestones for `milestoneDatesAcceptable()` |
| `RESULTS_201_INBOX_SRCH.MAINLINE('SUBMIT')` | Submit Amendment |
| `RESULTS_GET_OPEN_STATUS` | Status check before the mode buttons |
| `RESULTS_FSP_AMD_NUM` | FSP links |
| `SIL_GET_CLIENT_NAME` | Client name defaults |

#### Notes / unclear

- The doc says the FSP ID shows "the first four". Code: `results_get_fsp_id_list` uses `rownum < 5` *before* `ORDER BY`, so the selection is arbitrary.
- `RESULTS_FSP_AMD_NUM` is not granted to VIEW/RPT. What VIEW/RPT users see in place of FSP links is **unclear** (probably an exception or a link with an empty amd_num).
- The hidden field bound to `results312SsAmendRqstForm` is a copy-paste artefact.
- The WebADE matrix lists `RESULTS310STOCKINGSTDSACTION/Add`, which no ADMIN-level role holds and no button uses.

---

### S311 Stocking Standard - Correction / Approved Variation / Minor Amendment / Site Plan Amendment (RESULTS311)

#### Overview

- **JSP:** `results311AppVar.jsp`, which includes `results311tabs.jsp` (copy-layer checkboxes and layer tabs). The opening tab bar highlights "Stocking Standards".
- **Struts:** `/results311AppVarAction`, `Results311AppVarAction` (extends `ResultsAction`), form `results311AppVarForm` = `Results311AppVarForm` (session).
- **Forwards:**
  - `success`/`failure` → JSP
  - `searchStandards` → RESULTS501
  - `modifiedRecord` → RESULTS310
  - `searchBgc` → SIL52
- **Managers:**
  - `Results311ButtonManager` (extends `StockingStandardButtonManager`), initialised with `auditCode = bucket.p_311_audit_mode_value`, screen `RESULTS311APPVARACTION`, header and saveBean.
  - `Results311FieldManager` (extends `StockingStandardsAmndFieldManager`).
- **Title:** "RESULTS311 - Stocking Standard " + `getPageTitle()`:

  | Audit code | Title |
  |---|---|
  | `MIN` | "Minor Amendment" |
  | `VAR` | "Approved Variation" |
  | `SPA` | "Site Plan Amendment" |
  | `COR` | "Correction" |
  | otherwise | "***********INVALID AUDIT CODE in Results311AppVarForm.getPageTitle: [x]************************" |

- **Mode upgrade:** in `handleGet`, if the bucket code is `MIN` and the SU has a regime, the mode silently becomes `SPA`.
- **Entry:** only from RESULTS310 mode buttons (`bucket.p_processRequest=/results310StockingStdsAction`).
  - On `""` it clears the form, sets the pager to `bucket.pagerOffset` and the SU id from the bucket, initialises the comment container, sets `p_processRequest` to itself, maps the tombstone and runs `handleGet`.
  - If the loaded SU ≠ the bucket SU: error `sil.web.usr.database.record.modified.no.params` "Another user has modified this data, please reload data before making changes." and forward `modifiedRecord` (back to 310).
- **Opening status:** every DB write goes through `RESULTS_311_APP_VAR.MAINLINE`, which raises `results.web.usr.database.record.openingInAmdStatus` unless the opening status is `APP` (except `GET_COMPARE`).
- **Amendment numbers in SPA mode:** for SAVE/SAVE_SU/REMOVE_SU/SAVE_COMMENT, MAINLINE calls `results_opening.create_amendment_history` when `p_opening_amendment_number` is null. The returned number is kept in `dataBean.p_opening_amendment_number` so that later saves in the same session reuse it. In other modes the amendment number is NULL.
- **Archiving:** after SAVE/SAVE_SU/REMOVE_SU/SAVE_COMMENT, `results_stocking_standard_unit.archive_stocking_standard(opening, mode, amd#)` writes a history snapshot for 313.
  - The mode is replaced by `'197'` when the new regime is a FRPA-197 election (`results_is_election197`), and either the old one was not and the mode is not SPA, or the mode is SPA and the old regime has no FSP.

#### Form 0: SU header

| Label | Property | Control | Max / size | Enabled / notes |
|---|---|---|---|---|
| Org Unit: / Client Number: / Locn: / Name: / Opening (4 parts) / Opening ID: / Licensee Opening ID: | `dataBean.*` | read-only header (not the full tombstone) | | |
| Page n of m | pager over items | | | |
| SU: | `saveBean.p_standards_unit_id` | text | 4/4 | Disabled unless `getEnableChildPanels()` (false when mode `MIN` and no regime). Upper-cased on save. |
| Net Area To Be Reforested (ha): | `saveBean.p_net_area` | text, right-aligned | 8/8 | always enabled |
| Expiry Date: | `saveBean.expiry_date` | text | | |
| Max Soil Disturbance: | `saveBean.p_max_allow_soil_dist_pct` + "%" + mandatory icon | text | 4/4 | Enabled like SU. Defaults to "5" on Save_Su when blank on a new SU (`forceFormats`). |
| Comment: | `saveBean.comment_yn` | text | | |
| FSP ID: | `getFsp_Ids_As_Links()` | links | | |
| Standards ID: | `saveBean.p_new_standards_regime_id` | text + magnifier `searchStandards` | 10/10 | See the Standards ID notes below |
| Standards Name: | `saveBean.standards_regime_name` | text | | |
| Amended: | `saveBean.variance_ind` | text | | Shows "N" when blank |
| Objective: / Geographic: | `dataBean.p_standards_objective` / `p_geographic_description` | text | | |
| BEC row | BECControlTag editable, `showSearchButton` | | | |
| Include Exhibit A Spatial | `saveBean.p_include_exhibit_a_ind` | checkbox (value Y), `onclick=disableAdd()` | | See the Exhibit A notes below |
| Regen Obligations: radio | `saveBean.p_regen_obligation_ind`=Y, `onclick=clearRegenObligations('Y',this)` | radio | | Enabled when `getEnableChildPanels` and no regen/no-regen/FG declared date |
| Regen Delay | `p_regen_delay_offset_yrs` | text | 2/3 | Disabled if regen or no-regen is declared |
| FG Early / Late | `p_free_grow_early_offset_yrs` / `p_free_grow_late_offset_yrs` | text | 2/3 | Disabled if no-regen or FG is declared |
| No Regen Obligations: radio | value N | radio | | |
| No Regen Early / Late | `p_no_regen_early_offset_yrs` / `p_no_regen_late_offset_yrs` | text | 2/3 | Disabled if any of regen, no-regen or FG is declared |
| Additional Standards: | `dataBean.p_additional_standards` | text (force-wrapped) | | |

Standards ID notes:

- Enabled only in `SPA`/`MIN` modes and only when FG is not declared (`StockingStandardsAmndFieldManager.getEnableStandardRegimeId`).
- The magnifier shows only when enabled. It opens RESULTS501 in select mode.
- On return, `processStandardResults` sets the new regime id and calls `StandardsManager.getStandardsData` (`RESULTS_505_STDS_PROPOSAL.GET`).
- If no-regen is not declared, it copies the regime's FG early/late, no-regen early/late, additional standards and obligation indicator. It copies the regen delay only if regen is not declared.

Exhibit A notes:

- The row is visible only when the opening category code ends in "WL" (woodlot). `displayExhibitASpatial()` runs on body load.
- The checkbox is disabled when there is more than one SU. For non-woodlots it is unchecked and hidden.
- Checking it disables Add. Unchecking re-enables Add if `isAddDSUButtonEnabled`.

Buttons in form 0:

| Button | Action | Enabled (`StockingStandardButtonManager`) | Roles |
|---|---|---|---|
| Save | `Save_Su` | `isSaveSUButtonEnabled`: user `hasAuthority(update)`, ≥1 SU, status ≠ SUB, opening security for `RESULTS311APPVARACTION/Save_Su` | UPD DECL APPR ADMIN |
| Add | `Add_Su` (`styleId=addButton`) | `isAddSUButtonsEnabled`: update authority; `spatial_required_ind ≠ 'Y'`; mode COR/AMD/SPA and status ≠ SUB; opening security for `/Add_Su` | VIEW..ADMIN in the matrix (the in-code checks restrict it) |
| Delete | `Delete_Su` after `confirmDelete()` | `isDeleteSUButtonsEnabled`: update authority; SU id present; not spatial-required; mode COR/AMD/SPA; status ≠ SUB; opening security | VIEW..ADMIN (matrix) |

#### Form 1: layer (`results311tabs.jsp`)

- **Copy row:** shown only when the SU is multi-layer (`showSingleLayer` is false; single when `p_layer_single_id` is set or no layer ids exist).
  - Checkboxes 4, 3, 2, 1 (`html:multibox copyToLayer`).
  - The selected layer's box is **disabled** (`isCopyLayerCheckBoxEnabled` returns true for the current layer, and the JSP passes it as `disabled`).
  - Submit "Copy Layers" is enabled when the layer has any value. There is no role or opening-security check in code; WebADE restricts it to UPD/DECL/APPR/ADMIN.
- **Tabs:** "Single" is never a link (it sits inside a contradictory `logic:equal` within a `logic:notEqual`). "Layer 4 - Regen" … "Layer 1 - Mature" are links `setAutoScrollSubmit('TabLayerN', form, 'layerForm', 'layerBean.p_target_stocking', true)` only for multi-layer SUs. The current tab is plain text.
- **Fields:** the shared layer fields. All are disabled unless `isSaveChildButtonsEnabled`: update authority, mode ≠ `MIN`, status ≠ SUB, SU id present, and opening security for `Save_Su`.

Layer buttons:

| Button | Action | Enabled |
|---|---|---|
| Save | `Save Layer` | SaveChild |
| Cancel | `Cancel Layer` | SaveChild |
| Delete | `Delete Layer` (`multiformSaveCheck` + `confirmDelete`) | `isSaveLayerChildButtonsEnabled` = SaveChild + the selected layer id exists |
| Convert To Multi Layer / Convert To Single Layer | `Convert To Multi` / `Convert To Single` | SaveLayerChild |

- **Save Layer:** `RESULTS_311_SUB_LAYERS.MAINLINE('SAVE')` (`results_stocking_layer` add or change by revision count). Sets `variance_ind='Y'` unless COR. Audit "Opening/related details were modified." with the mode code.
- **Cancel Layer:** clears the fields when new, otherwise re-GETs.
- **Delete Layer:** `MAINLINE('REMOVE')` blanks the values; then "Delete successful.".
- **Convert:** `MAINLINE('CONVERT_LAYERS')`.

#### Forms: preferred and acceptable species

- **Entry form:** species select `savePreferredSpeciesBean.p_silv_tree_species_code_new`. It is disabled when a species is already loaded for edit (`getSpeciesDropListEnabled`: only blank codes are editable) or when SaveChild is false. Min Height is a 5/5 text field. Save (`Save Preferred`) and Cancel (`Cancel Preferred`) are enabled by SaveLayerChild.
- **Rows** (`BodyTag:row`): species description and min height. Update (`Update Preferred`) copies the row into the entry form (`DataMapper.copy`). Delete (`Delete Preferred`, after confirm) is enabled by SaveChild.
- **DB:** `RESULTS_311_SUB_SPECIES.MAINLINE('SAVE'|'REMOVE'|'GET')`, keyed by `layerSelectedId` and `preferred_ind`.
- **Defect:** `handleSavePreferred` sets `packageMapping(null)` (the default mapping is used). On error it clears the *acceptable* beans.
- The acceptable side is identical, with the `… Acceptable` actions.

#### Last form: rationale comment

- Label `<page title> Rationale:`. Textarea `commentValue`, 10x70. Disabled unless `isSaveCommentButtonEnabled` (SU id present and opening security for `Save Comment`).
- Button "Save Comment" → `MAINLINE('SAVE_COMMENT')` → `results_upsert_rationale_cmt` + `results_standards.update_audit_info`.
- The value is cached per SU in a `StockingStandardCommentsContainer` (session). A blank comment with no id does nothing.
- Validation: `results.web.error.invalid.length` "<Title> Rationale may not exceed 1950 characters."

#### Back

Back clears the form and the bucket SU id, then forwards to `p_processRequest`.

#### Client-side JS (311)

**`clearRegenObligations(v, field)`** (form 0):

- `N`: blanks and disables Regen Delay, FG Early and FG Late; enables No Regen Early/Late.
- `Y`: blanks and disables No Regen Early/Late; enables the three regen fields.
- Then `setDirtyFlg`.

The server mirrors this in `clearStaleRegenValues()`, which on every `setBean`/`forceFormats` blanks the inactive group.

**Other handlers:**

- `displayExhibitASpatial()` and `disableAdd()`: see the Exhibit A notes above.
- Delete buttons use `confirmDelete()`.
- Layer and species deletes also use `multiformSaveCheck`.

#### Server-side validation (form `initValidators`)

| userAction | Validators (key: text) |
|---|---|
| `Save_Su` | Required SU ("SU is mandatory."); required Net Area ("Net Area To be Reforested is mandatory."); SU alphanumeric; Net Area float, 1 decimal, range 0.0-999999.9; Standards ID float; `validateRegimeID` (a "." in the value gives `results.web.error.invalid.value` "Invalid Standards ID, this field must be in an integer format."); `nullChangedRegimeSave` (`sil.error.usr.mandatory` "Standards ID must be entered when a previous value exists and Standards ID is enabled for edit.", when the old regime is set, the new one is blank and the regime is not display-only); `RegimeIDRequired` (mode SPA, blank regime and any other SU of the opening has a regime: `resutls.web.usr.database.record.SUMandatoryRegime` (misspelt key) "Standards Id is mandatory if other SU's for the opening have a Standards Id."); Max Soil Dist float, 1 decimal, 0.0-99.9; the 5 offsets integer 0-99; Late > Early for both groups; `regenOffsetFieldsRequired` (skipped when a regime is chosen on a new SU) |
| `Save Layer` | layer validators (see Shared) |
| `Delete Layer` | no species |
| `Copy Layers` | empty list; layer-4 min height |
| `Save Preferred` / `Save Acceptable` | species mandatory ("Preferred Species is mandatory."); min height (1 decimal, float, 0.0-99.9, required on layer 4/I when approved on or after 1994-04-01) |
| `Save Comment` | length 1950 |

Created but **never registered**:

- `BecValidatorSet`
- tombstone validators
- `CodeExpiryValidator` for tree size unit and species ("Tree Size Unit"/"Tree Species")

As a result, BEC validity is checked only in PL/SQL.

#### Server-side processing per action (`RESULTS_311_APP_VAR.MAINLINE`)

**`Save_Su`** → `MAINLINE('SAVE_SU')`:

1. **Regime defaults.** When the regime changed (or was added on a new SU), Java first refreshes the obligation, offsets and additional standards from `StandardsManager.getStandardsData`; the regen delay is skipped if regen is already declared.
2. **Audit event** "Stocking information added." or "Stocking information modified.", with the mode code (or `197`).
3. **`SAVE_SU`:**
   - `results_milestones.derive_stocking_standard_info`.
   - `results_standards.edit_standard` (online, `p_submission_ind='N'`).
   - Add or change of `STOCKING_STANDARD_UNIT`:
     - new: `variance_ind='N'`, milestones created by `results_milestones.create_milestones`
     - change: `variance_ind='Y'` unless COR
   - `STOCKING_ECOLOGY` add or change.
   - On a regime change: `update_su_milestones` with the regime offsets (declared regen/no-regen values are kept) and `results_audit.audit_regime_change`.
   - On add or regime change: layers and species are deleted and recreated, from the regime (`create_layer_spp_for_regime`) or empty (`create_layer_spp_no_regime`).
   - `save` (milestone offsets).
   - With Exhibit A checked: `results_woodlot_exhibit_a.create_ssu_geometry`.
4. **After commit in Java:** with Exhibit A checked, `ResultsMapImageHandler.processExhibitASpatial(opening, 0, "SP")`. A `HandlerException` gives `results.web.error.exhibit.a.spatial.fail` "{0}".
5. **Messages:** "Save successful.", plus "Map is being rendered, it may take 5 to 10 minutes before it is available" (`results.web.warning.save.success.exhibit.waiting`) when Exhibit A was checked.
6. **Regime changed:** the warning `results.web.usr.database.record.regChange`, and the layer selection is reset.

**`Delete_Su`** → `REMOVE_SU`:

- FG declared → `results.web.usr.database.record.cannot.deleteSU.milestone.FG` "Cannot delete SUs that have FG declared."
- `remove_edits`:
  - status ≠ APP → `results.web.usr.database.record.deleteSUStatus` "Opening Status must be 'APP' in order to Add or Remove a Stocking Standard."
  - forest cover exists → `results.web.usr.database.record.deleteSUChildFC` "Cannot delete a Stocking Standard because Forest Cover information exists."
- Audit "Stocking information deleted." then `remove`. Revision mismatch → `results.web.usr.database.record.modified` "Another user has modified this data, please reload data before making changes. (Table {2} Package/procedure {0},{1})".
- Audit `MIL` "Milestone was modified."
- Then "Delete successful.".
- **Defect:** the next-record pick uses `Integer.parseInt(getPagerOffset("pager") + 1)`, which is string concatenation ("2"+"1" = 21) and can throw.

**`Save`** → `MAINLINE('SAVE')` (obligation offsets only, `regen_no_regen_edit` + `update_su_milestones`): **no button posts it**. Every visible Save posts `Save_Su`.

**PL/SQL `RESULTS_STANDARDS.edit_standard` checks (online path):**

| Condition | Key | Text |
|---|---|---|
| MIN mode with a regime that is not FRPA-197; or SPA where the old regime had no FSP and the new regime has an FSP and is not 197 | `results.web.usr.database.record.regimeNotValidForFRPA197:{id}` | "SSID {0} is not valid for FRPA 197 Rollover." |
| Regime changed while FG is declared | `results.web.usr.database.record.cannot.amendSU.milestone.FG` | "Cannot amend SUs that have FG declared." |
| SU id duplicated within the opening | `results.web.usr.database.record.SUExists` | "A Stocking Standard already exists with this Id." |
| New SU id exists in the amendment table | `results.web.usr.database.record.SUAmdExists` | "Cannot add Stocking Standard - SU Id exists in the current Amendment." |
| New SU and spatial is required by opening category (as of a date) | `results.web.usr.database.spatial.required:{date}` | "Spatial information must be provided for this opening category (as of {0})." |
| Net area < 0 | `results.web.usr.database.record.SUNetAreaZero` | "The net area for the Standard must be greater than zero." |
| Net area > opening gross area | `results.web.usr.database.record.SUNetAreaOpening` | "The net area for the Standard must not be greater than the Opening Gross Area." |
| Sum of all NARs > gross area | `results.web.usr.database.gross.area` | "Total of all Net Areas for this Opening exceeds the Opening Gross Area." |
| `RESULTS_VALIDATE_BGC` fails, with site-series info entered | `results.web.usr.database.record.badBECSiteSeries` | "The BGC site series entered is not valid for the zone/subzone/variant/phase entered." |
| `RESULTS_VALIDATE_BGC` fails, without site-series info | `results.web.usr.database.record.badBEC` | "The combination of zone, subzone, phase and variant are not a valid Biogeoclimatic Ecosystem Classification." |
| Subzone without zone | `results.web.usr.database.record.badBECZone` | "When a BGC sub zone is entered a BGC zone must also be entered" |
| New SU, missing zone/subzone and category in `OPEN_CATEGORY_SITE_PLAN_CODE` | `results.web.usr.database.record.badBECSPExempt` | "The BGC zone and subzone are mandatory for openings that are not site plan exempt." |

Regime (`edit_ssid`) checks, applied when a regime is given:

| Condition | Key | Text |
|---|---|---|
| Regime not found | `results.web.usr.database.record.regimeNRF` | "The standards regime entered does not exist in RESULTS." |
| Regime status ≠ APP | `results.web.usr.database.record.regimeAPP` | "The standard must have an approved standard regime." |
| Regime expired or not yet effective, when newly assigned or changed | `results.web.usr.database.record.regimeExpired` | "The standards regime entered has expired." |
| Regime has clients and the SU client is not one of them, when newly assigned | `results.web.usr.database.record.regimeClient` | "The standards regime is not valid for the your client and location." |
| Opening district not covered by the regime's org units (district, its region, or an HQ org) | `results.web.usr.database.record.regimeDistrict` | "The standards regime is not valid for the Admin District." |

Checks that cannot fire online: `maxAllowSDP100`, `regimeSPExempt` and `SUUpdateRegime` are guarded by `v_true_action_code`, which is NULL online. PL/SQL three-valued logic makes those guards false. Only ESF submissions get these edits.

#### Notes / unclear

- The WebADE matrix grants VIEW/RPT the 311 screen action and Add/Delete/Delete_Su/Convert/Delete Layer/Delete Preferred. The in-code `hasAuthority(update)` and opening-security checks are what stop them.
- `reset()` checks request parameter `dataBean.p_include_exhibit_a_ind`, but the field is `saveBean.p_include_exhibit_a_ind`. The flag therefore always resets to "N" before population. This works by accident.
- The tech spec title for 311 is "Stocking Standard Amendment Request", but the code is the no-approval modes screen.

---

### S312 Stocking Standard Amendment Request (RESULTS312) - major amendment

#### Overview

- **JSPs:** `results312SsAmendRqst.jsp` (form 0, SU header), which includes `results312SsAmendRqstInclude.jsp` via `jsp:include` (forms 2…, layer, species, rationale, delete). The include in turn includes `results312Tabs.jsp`.
- **Printer mode:** request param `mode=printer` (link "Printer Friendly" → `openMapPrinterFriendly('results312SsAmendRqstAction.do?mode=printer')`) renders all values as text without tabs or buttons. The page shows "Click to Print This Page" (`window.print()`). The rationale is converted with newlines turned into `<br><br>` (`convertCommentText`, `getPrinterCommentValue`).
- **Struts:** `/results312SsAmendRqstAction`, `Results312SsAmendRqstAction`, form `results312SsAmendRqstForm` (session).
- **Forwards:** `/results310StockingStdsAction`, `/results108FRPAAppAction`, `searchStandards` (501), `searchBgc`, and the global `searchEventTrackHist` (`/results610EventTrackHistAction.do`).
- **Managers:**
  - `Results312ButtonManager` (extends `StockingStandardButtonManager`), initialised with audit code **`"AMD"`**.
  - `StockingStandardsAmndFieldManager`, initialised with the header bean (declared dates) and `regen_date`.
- **Entry:** from 310 Amendment, the "Amendment Proposed" link, or the inbox.
  - On `""`: if `bucket.p_stocking_standard_unit_id` is set, reset the layer and pager to 0, clear the form and compare beans, and use that SU. Then clear the bucket SU, map the tombstone and `handleGet`.
- **Data model:** all edits target the `*_AMD` copy. Each field is compared with the currently approved SU (compare beans loaded through the 311 beans/packages: `Results311AppVarBean` GET via `RESULTS_311_APP_VAR.MAINLINE('GET_COMPARE')`, plus the 311 layer and species GETs).
  - `compareText`/`compareSelect` render the value with `changedStyleClass` (`changedtextfield`/`changedtextfieldright` CSS) when it differs from the approved value.
  - `ResultsBECFieldsContainer` (`ResultsBECControlTag`) does the same for each BEC field.
  - Species rows: species not in the approved list are shown with code and value in red (`color:red`). A different min height shows the value in red.

#### Header (form 0)

- The same fields as 311, with these differences:
  - `compareText` is used for SU, Net Area, Max Soil Dist (mandatory icon), Standards ID and the offsets.
  - The radio is bound to `saveBean.regen_obligation_ind`.
  - Objective and Geographic come from the `saveBean`.
- There is no title suffix: "RESULTS312 - Stocking Standard Amendment Request".
- The opening tab bar is shown only in normal mode.
- Extra buttons at the top: Back, and **History** (`History`, which sets bucket `p_event_tracking_type="O"` and goes to RESULTS610).
- Standards ID is editable when FG is not declared (base field manager, no mode restriction). Search behaviour is as in 311, except the regen delay is copied only when `dataBean.p_regen_declared_date` is blank.
- Exhibit A: as in 311 (woodlot only, disabled when there is more than one SU). `disableAdd()` behaves the same.

Buttons in form 0:

| Button | Action | Enabled | Roles |
|---|---|---|---|
| Save | `Save_Su` | update authority, ≥1 SU, status ≠ SUB, opening security for `RESULTS312SSAMENDRQSTACTION/Save_Su` | UPD DECL APPR ADMIN |
| Add | `Add_Su` | update authority, not spatial-required, (audit `AMD`) status ≠ SUB, opening security | same |
| Delete | `Delete_Su` (confirm) | + SU id present | same |

**Add_Su** appends a blank SU, sets obligation=Y, positions the pager on it and clears child and compare beans.

**Save_Su** → `RESULTS_312_SS_AMEND_RQST.MAINLINE('SAVE_SU')`:

- MAINLINE first gets `results_get_amendment_number(opening)`. If null: `results.web.usr.database.opening.status.changed` "The opening status has been modified by another user. Please reselect data.".
- Audit `AMD` "Stocking information added." / "Stocking information modified.".
- `SAVE_SU` runs `results_standards.edit_standard_amd` (keys as in 311: SUExists, SUNetAreaZero, SUNetAreaOpening, gross.area, badBEC*, badBECSPExempt, maxAllowSDP100, regimeSPExempt, SUUpdateRegime, spatialReqd, regenDate, bgc mandatory) and recreates the amd layers on add or regime change (`create_layer_spp_regime_amd` / `_no_regime_amd`).
- The amendment rationale comment is passed as well. When blank in the save bean, `dataBean.amendment_rationale_comment` is used.
- Java then handles Exhibit A as in 311, the regime change (`resetRegimeData`, layer reset, regChange warning), "Save successful.", and a re-GET positioned on the new SU.

**Delete_Su** → `REMOVE_SU`:

- FG declared → "Cannot delete SUs that have FG declared." (then still runs `remove_edits`)
- `deleteSUStatus`, `deleteSUChildFC`
- Audit "Stocking information deleted."
- `remove_amended_su`

#### Layer / species / tabs

These behave as in 311, but on the `*_AMD` packages:

- `RESULTS_312_SUB_LAYERS_AMD` (GET/SAVE/REMOVE/CONVERT_LAYERS)
- `RESULTS_312_SUB_SPECIES_AMD`
- `RESULTS_COPY_STND_LAYER` with `p_calling_screen='RESULTS312'`. This is called with `store.get`, not `put`. Unclear whether that changes the commit behaviour.

Enablement differences from 311:

- The layer fields are **not disabled** (the `compareText` tags have no `disabled` attribute).
- The species Min Height entry fields are always enabled. Only the drop-list follows `isPreferredSpeciesDropListEnabled`.
- Save/Cancel Layer use `isSaveChildButtonsEnabled`. Delete and Convert use `isSaveLayerChildButtonsEnabled`.
- The species entry Save/Cancel use SaveLayerChild. Row Update/Delete use SaveChild.
- Copy Layers is enabled only when status = `AMD` and the layer has any value (`Results312ButtonManager.isCopyLayerButtonEnabled`).
- Tabs: the Single link appears only in normal mode and for single-layer SUs (in practice never, same contradictory nesting as 311). Layer links appear for multi-layer SUs.

#### Rationale and delete form

- "Amendment Rationale:" textarea `saveBean.amendment_rationale_comment`, 10x70.
- **Save** (submit tag `Save`, SAVE button type) is enabled by SaveChild. It calls `MAINLINE('SAVE')` with audit `AMD` "Stocking information modified.".
  - `SAVE` stores the offsets and the rationale on `STOCKING_STANDARD_UNIT_AMD`.
  - Validation: `amendmentRationalMaxLength` (`results.web.error.invalid.length` "Amendment Rational may not exceed 2000 characters.") is registered on **`Save_Su`**, not on `Save`. The rationale Save is therefore not length-checked in Java.
- **Back**.
- **Delete Amendment Request** (`Delete Amendment`, after `multiformSaveCheck` + `confirmDelete`):
  - Enabled when status = `AMD` and opening security for `Delete Amendment`.
  - Calls `MAINLINE('REMOVE')`: audit `DEL` "Proposed Amendment Deleted.", then `remove`. This deletes all `*_AMD` rows, the amendment's archive and event-history rows and the `OPENING_AMENDMENT_HISTORY` row, and sets the opening back to `APP` (checking the revision; mismatch → `results.web.usr.database.record.modified:…`).
  - Message "Save successful." then forward to RESULTS310.
- **Submitted By:** `dataBean.p_submitted_by_userid`; **Submitted Date:** `p_submitted_date` (read-only, bottom of page).

#### Server-side validation

Validators are registered as in 311 (`Save_Su`, `Save Layer`, `Copy Layers`, `Delete Layer`, `Save Preferred`, `Save Acceptable`). There is no `RegimeIDRequired` and no comment validator. The `regenOffsetFieldsRequired` condition differs: the check runs when the new regime is blank or equal to the current regime.

#### Roles

The 312 screen action is VIEW/UPD/DECL/APPR/ADMIN; all buttons and tabs are UPD/DECL/APPR/ADMIN. VIEW users can open the screen but get WebADE denials on tabs and paging.

#### Notes / unclear

- The PL/SQL unknown-action key is misspelt `results.web.usr.databasea.invalid.function` and has no text.
- REMOVE is called with 3 arguments while the visible `REMOVE` body takes 5. An overload is assumed.
- The 312 JS function `clearRegenObligations` operates on `forms[0]` (the comment says "formnumber is 0 now after merging").

---

### S313 Stocking Standards History (RESULTS313)

#### Overview

- **JSP:** `results313StdsHistory.jsp` (tombstone + opening tab bar, tab "Stocking Standards").
- **Struts:** `/results313StdsHistoryAction`, `Results313StdsHistoryAction` (`TombstoneAction` behaviour: `performAutoFill`, tombstone actions), form `Results313StdsHistoryForm` (session).
- **Forwards:** `Details` (self), `searchClient`, `searchTenure`, `stdsHistDetails` → `/results314StdsHistoryDetailAction.do`.
- **Help:** `…/Opening/Openings_-_RESULTS313_-_Stocking_Standard_History.htm`.
- **Entry:**
  - the RESULTS310 "SU History" link (`?p_opening_id=`). With empty action, the action uses `bucket.p_opening_id` and loads when it is present.
  - the tombstone Go.
- **Purpose:** list of stocking-standard events (snapshots in `STOCKING_EVENT_HISTORY`) for the opening.

#### Data access

`StandardsUnitManager.getStandardsUnitHistoryList` → `StandardsUnitDataManager.getStockingEventList` → `{call RESULTS_313_STOCKING_STD_HIS.GET(tombstone_obj, gross_area, err, cursor)}` (a WebADE DB action).

- `RESULTS_TOMBSTONE.get_tombstone_object` applies the view-access rules.
- `get_list` columns, ordered by `seh.entry_timestamp DESC`:
  - `amend_event_timestamp` = `NVL(oah.submitted_date, seh.amend_event_timestamp)`, format 'YYYY-MM-DD HH:MI AM'
  - `stocking_event_history_id`, `opening_amendment_number`
  - action = `RESULTS_AUDIT_ACTION_CODE.description`
  - `number_of_sus`, `total_nar` (count and sum of net area in `STOCKING_STANDARD_UNIT_ARCHIVE`)
  - `esf_submission_id` (`results_submission_id`)
  - `submitted_by` = `NVL(oah.submitted_by_userid, seh.entry_userid)`
  - `approved_by` = `oah.app_ent_by_userid`
  - `approve_date` (YYYY-MM-DD)
- No events: "No records found." (`results.web.error.usr.noRecord`).

#### Grid

The grid shows "N rows returned" and uses a pager of 50 per page with "Result Pages: [Prev] 1 2 … [Next]" top and bottom. Each row is its own form.

| Column | Property |
|---|---|
| Amend # | `amendmentNumber` |
| Event Date/Time | `amendmentEventTimestamp` |
| Action | `actionDescription` |
| # SUs | `suCount` |
| Total NAR | `totalNAR` |
| ESF Submission Id | `esfSubmissionId` |
| User Id - Submitted By | `submittedByUserId` |
| User Id - Approved By | `approvedByUserId` |
| Approved Date | `approvedDate` |
| (button) **Details** | puts the row's `StockingEventBean` in `bucket.bean` and goes to RESULTS314 |

#### Buttons and roles

- Back, tombstone Go/Clear/History/search: VIEW..ADMIN for every 313 action.
- Read-only screen; no validation other than the tombstone and client field validators.

### S314 Stocking Standard History Details (RESULTS314)

#### Overview

- **JSP:** `results314StdsHistoryDetail.jsp` + `results314Tabs.jsp`. There is no tombstone: the header shows a read-only Org Unit (`SIL_GET_ORG_UNIT_CODE` + " - " + `SIL_GET_ORG_DESC`), Client Number, Locn, Name, Opening (4 parts), Opening ID and Licensee Opening ID.
- **Struts:** `/results314StdsHistoryDetailAction`, `Results314StdsHistoryDetailAction`, `Results314StdsHistoryDetailForm` (session). Field manager `StandardsHistoryFieldManager`.
- **Help:** `…/Openings_-_RESULTS314_-_Stocking_Standards_History_Details.htm`.
- **Entry:**
  - RESULTS313 Details
  - RESULTS610 event link `Details314` (events that have a `stocking_event_history_id`)

#### Data access

`RESULTS_314_STCKNG_STD_HIS_DET.GET(tombstone_obj, event_hist_id, su_id, su_list cursor, base_event_obj, compare_event_obj, base_su_obj, compare_su_obj, err)`.

- **Base** = the selected event.
- **Compare** = the previous event: `MAX(stocking_event_history_id) < selected` for the opening.
- `p_openings_list` = the distinct SU ids present in either event, ascending. The VCR pager ("n of m", `|< < > >|`) walks this list.
- The SU is chosen by `validate_set_base_su` / `validate_set_comp_su`: the requested SU, otherwise the minimum SU in that event, otherwise 0.
- A missing compare event is tolerated (`WHEN OTHERS`).
- The objects carry the archived SU, ecology, layers (`results_stckng_lyr_arc`) and species.

Actions:

| Action | Behaviour |
|---|---|
| Any action other than tabs and paging (including entry) | Pager reset, then GET |
| `prev`/`next`/`first`/`last` | GET for `suIds[pager]` |
| `TabLayerSingle` / `TabLayer4..1` | Only set `layerSelected` (`0`/`4`/`3`/`2`/`1`); no DB call |

Default tab: `0` (single), or `4` when the base SU is multi-layer.

#### Display rule (`resultsTags:compareSSHistText` = `CompareSSHistTextTag`)

| Case | Output |
|---|---|
| Both events exist | The compare (previous) value in normal style. If the base (current) value differs, it is followed by the delimiter and "(base value)" in `changedStyleClass` `textfieldleftitalred` (red italic). |
| Only the compare event exists | The compare value, plus "()" when the base layer id is set. Shows deletion. |
| Only the base event exists | The base value in the changed style. |
| Both values blank | Nothing |

#### Sections

- **Event table:** two rows (previous event, then current event). Columns: Amend #, Event Date/Time, Action, # SUs, Total NAR, ESF Submission Id, User Id (Submitted By, Approved By), Approved Date.
- **SU section:**
  - SU (`suId`), plus a status from `fieldManager.getSuStatus()`: "(deleted)" when the base has no SU but the compare does; "(added)" for the reverse.
  - Net Area To Be Reforested (ha), Max Soil Disturbance %, Standards ID, Name, Expiry Date, Objective, Geographic.
  - BGC Zone, BGC Subzone, Variant, Phase, Site Series, Site Phase, Seral.
  - Regen Obligations / No Regen Obligations radio images, with Regen, Early and Late offsets.
- **Layer tabs** (`results314Tabs.jsp`):
  - "Single" is a link when `fieldManager.hasSingleLayer` (base or compare single). Layer 4..1 are links when `hasMultiLayer`.
  - The tab style turns red italic (`textfieldcenteritalred`) when the layer differs.
  - `getLayerTabStatus()` shows "(Multi Layer)" or "(Single Layer)" when the single/multi structure changed between events.
- **Layer fields:** Target, Min Horiz (m), Min Pref, Min, Residual Basal Area, Post Spacing Min/Max, Max Coniferous, Height Relative to Comp + unit. All use `compareSSHistText`.
- **Preferred Species / Acceptable Species** (`resultsTags:coIterate` over base and compare species lists): each row shows "CODE - description" and the min height (compare value, then base value in parentheses).
  - Since FY2017Q2: a species that moved from preferred to acceptable shows in the preferred list as deleted (compare only, with "()") and in the acceptable list as added (base only). The reverse move is handled the same way.
- **Amendment Rationale** boxes: "Amendment Rationale(<compare amend#> - <compare action>)" and "Amendment Rationale(<base amend#> - <base action>)", read-only.

#### Buttons and roles

Back only. Roles: VIEW..ADMIN.

### S506 Additional Standards popup (RESULTS506)

- **JSP:** `results506AdditionalStandards.jsp`. There is no action of its own; the page wraps a `resultsTags:form` to `/results310StockingStdsAction` but never submits it.
- **Reached only from** RESULTS310 "Additional Standards:" when the value is "Yes": `window.open('results506AdditionalStandards.jsp','Standards','width=500,height=300,toolbar=no,location=no,directories=no,status=yes,menubar=no,scrollbars=yes,resizable=yes')`.
- **Content:**
  - title "RESULTS506 - Additional Standards"
  - the session `results310StockingStdsForm.saveBean.additional_standards`, written unescaped
  - "Close" button (`window.close()`)
- **Port note:** the popup reads the 310 session form directly, so it shows the additional standards of the SU currently displayed on 310. A React port can render this as a modal on 310.

---

### S501 Standards Search / Standards Admin (RESULTS501)

#### Overview

- **JSP:** `results501StdsSrch.jsp` (no tombstone, no tabs). Title "RESULTS501 - Standards Search". Help `…/Admin/Admin_-_RESULTS501_-_Standards_Search.htm`.
- **Struts:** `/results501StdsSrchAction`, `Results501StdsSrchAction`, form `results501StdsSrchForm` = `Results501StdsSrchForm` (session, `SearchForm`).
- **Forwards:**
  - `results110StdUnitSrchAction`
  - `searchClient` (SIL21), `searchBgc` (SIL52)
  - `results310StockingStds`, `results311AppVar`, `results312SsAmendRqst`
  - `inboxSearch`
  - `eventTracking` → RESULTS610
  - `standardsProposal` → RESULTS505
  - `standardsApproval` → RESULTS205
- **Menu entries.** All three are `results501StdsSrchAction.do?isMenuPick=true` and behave identically:
  - Search > Code Table Search > **Standards Search** (`Menu1_4_6`)
  - Admin > **Standards Admin** (`Menu6_1`)
  - Event Tracking > **Standards Search** (`Menu7_2`; the user then presses the row's History)
- **Lookup mode:** called from RESULTS311/312 (`searchStandards`) and RESULTS201/110 (forward `searchStandards`). In this mode a `SearchRequest` is present and each row gets a **Select** button. Back returns an empty `SearchResponse` (`createSearchResponse(form, new bean)`).

#### Criteria

All criteria are in form 0.

| Label | Property | Control | Max/size | Source / default |
|---|---|---|---|---|
| Org Unit: | `dataBean.p_org_unit_no` | select, blank first | | `sil.lookup.orgunit` = `PKG_SIL_CODE_LISTS.GET_ORG_UNIT` (value `extCode`, label `extDescription`). Default for ministry users: the user's org unit (`setDefaultValues`). |
| Client: | `clientDisplayField.id` | text + magnifier `setSubmit('searchClient')` | 8/10 | Licensee default: own client number. |
| Name: | `dataBean.p_client_name` | text | | Filled by the client lookup / `SIL_GET_CLIENT_NAME`; blanked on Search if no client number. |
| Standards ID: | `dataBean.p_standards_regime_id` | text | 10/10 | Integer ("Standard ID") |
| Name: | `dataBean.p_standards_regime_name` | text | 50/50 | LIKE `%x%` (case-sensitive) |
| FSP ID: | `dataBean.p_fsp_id` | text | 10/10 | Integer ("FSP ID"); exact FSP via `FSP_STANDARDS_REGIME_XREF` |
| Default Standards Indicator: | `dataBean.p_default_ind` | select: blank / Y "Yes" / N "No" | | `MOF_DEFAULT_STANDARD_IND = x` |
| Objective: | `dataBean.p_standards_objective` | text | 50/40 | LIKE `%x%` |
| Geographic: | `dataBean.p_geographic_description` | text | 50/40 | LIKE `%x%` |
| Preferred Species: | `dataBean.p_preferred_species` | select | | `results.lookup.silvTreeSpCodes`; a regime layer species with `preferred_ind='Y'` |
| Acceptable Species: | `dataBean.p_acceptable_species` | select | | same list; `preferred_ind='N'` |
| Regime Status: | `dataBean.p_standards_regime_status_code` | select | | `results.lookup.stndsRegStatCodes` |
| BEC row (7 fields) + magnifier `searchBgc` | `dataBean.bgc*` | BECControlTag | | Each is `LIKE %x%` on `STANDARDS_REGIME_SITE_SERIES`. Zone upper-cased; subzone and phase lower-cased. |

#### Buttons

| Button | Behaviour | Roles |
|---|---|---|
| Back | | VIEW..ADMIN |
| Search | Validates, then `RESULTS_501_STDS_SRCH.MAINLINE('GET')` | VIEW..ADMIN |
| Add New | Clears bucket `p_standards_id`/`copy`, sets `p_processRequest`, forwards to RESULTS505 (new) | UPD DECL APPR ADMIN |
| Clear | `formBean.clear()` + defaults | VIEW..ADMIN |

There is no in-code gating; the buttons are always enabled.

#### Search validation (`Search`)

- Client/location field validator.
- `searchCriteria`: at least one of client, location, org unit, standards id, name, FSP id, default ind, objective, preferred species, geographic, acceptable species, status, or any BEC field. Otherwise `results.web.error.user.oneSearchCriteriaRequired` "At least one search criteria is required for this search.".
- `BecValidatorSet` on `Search` (left-to-right BGC entry; invalid code `results.web.error.invalid.value`).
- Integer validators on Standard ID and FSP ID.

#### Search specifics (PL/SQL `get`, dynamic SQL)

- **Standards ID entered:** all other criteria **except** FSP ID and Default Ind are ignored.
- **Joins:**
  - org unit via `STANDARDS_REGIME_ORG_UNIT` (exact `org_unit_no`)
  - client via `STANDARDS_REGIME_CLIENT` (exact)
  - species via `STANDARDS_REGIME_LAYER(_SPECIES)`
- **No data-access restriction by user.** Licensees see every regime that matches. Their client number is only a default criterion that can be cleared.
- **Rows:** `SELECT DISTINCT` per regime × client × FSP (the cursor also selects `fsrx.FSP_ID` and `src.client_number`), so a regime can appear several times.
- **Sort:** `ORDER BY sr.standards_regime_id, src.client_number`. No user-selectable sort.
- **Paging:** 50 rows per page (`maxRecords`), "Result Pages: [Prev] n… [Next]" at top and bottom. Header shows "Note:(*)= Default Standards ID" and "N rows returned".

Result columns:

| Column | Source |
|---|---|
| Standards ID | `standards_regime_id`, followed by " (*)" when `p_default_ind`/`MOF_DEFAULT_STANDARD_IND='Y'` |
| Standards Name | `standards_regime_name` |
| Objective | `standards_objective` |
| BGC | First site series by `standard_regime_site_series_id`: zone, subzone, variant, phase, site series, site type and seral, space-separated |
| Client Number | `client_number` |
| Status | `STANDARDS_REGIME_STATUS_CODE.description` |
| Expiry Date | `expiry_date` (YYYY-MM-DD) |
| FSP ID | `getFsp_ids_as_links()`, built in the adaptor from `results_get_fsp_with_amd_list(regime)`. The list holds "fsp,amd,fsp,amd" pairs, max 4 FSPs (`rownum<5`) with `MAX(fsp_amendment_number)` regardless of status. Rendered as `<a href="fspLnkAction.do?fsp_id=X&amd_num=N" target="_blank">X</a>`, comma-joined. |

Row buttons:

| Button | Behaviour |
|---|---|
| **Details** | Stores `bucket.p_standards_id` and `p_processRequest`. If the regime has any FSP (`fsp_id_list` not blank) **or** its status description ≠ "Draft": `requestSearch("standardsApproval")` → RESULTS205 read-only view (Copy/Save/Add New offered there). Otherwise `requestSearch("standardsProposal")` → RESULTS505 editor. |
| **Select** | Only in lookup mode. `createSearchResponse(row)` returns the regime id and name to the caller (311/312 then load the regime defaults). |
| **History** | Sets bucket `p_regime_id`, `p_event_tracking_type="S"`, `p_processRequest`, then `requestSearch("eventTracking")` → RESULTS610 standards history. |

#### Other behaviour

- On empty action, if `bucket.p_regime_id` is set (returning from 610), the search re-runs automatically.
- **WebADE DB actions:** `RESULTS_501_STDS_SRCH.MAINLINE` via the bean store; `results_get_fsp_with_amd_list` (matrix: UPD/DECL/APPR/ADMIN only). The function is called inside the SQL, so the grant matters only if WebADE checks it. **Unclear.**
- **Roles:** the screen and Search/Details/History/Select/Clear/Back are VIEW..ADMIN. Add New is UPD/DECL/APPR/ADMIN.

#### Notes

- Name/objective/geographic quotes are doubled, but other values (FSP id, client, status) are concatenated into dynamic SQL; FSP id is integer-validated in Java.
- The doc lists the menu "Standards Admin" separately, but it is the same screen.

---

### S505 Standards Proposal (RESULTS505) - standards regime editor

#### Overview

- **JSPs:** `results505StdsProposal.jsp` + `results505tabs.jsp`; popup `confirm505SaveApprovedRecord.jsp`. Title "RESULTS505 - Standards Proposal". No tombstone.
- **Struts:** `/results505StdsProposalAction`, `Results505StdsProposalAction`, form `results505StdsProposalForm` = `Results505StdsProposalForm` (session).
  - The same action class also serves `/results205StdsProposalAction` with a separate form instance. `formBean.currentScreen` = `getAction()` upper-cased (`RESULTS505STDSPROPOSALACTION` or `RESULTS205…`) drives the WebADE checks in `StandardsButtonManager`.
- **Forwards:** `searchBgc`, `searchClient`, `/results501StdsSrchAction`, `/results201InboxSrchAction`, `/results205StdsProposalAction`.
- **Entry:**
  - 501 Add New (new regime)
  - 501 Details (DFT regime without FSP)
  - 205 Edit (sysadmin) / Copy (new copy) / Add New
  - `?p_standards_id=` parameter
- **On empty action:** `formBean.clear()`. The `p_standards_id` param overrides the bucket.
  - With `bucket.p_standards_id` set and `copy` blank: `callingScreen` = `bucket.p_processRequest` (unless 205/505), then `handleGet`.
  - Otherwise: new regime with `populateOrgSelectLists()` and `setDefaults()`:
    - obligation = "Y"
    - licensee, or ministry user with a client: the user's client is added to Client(s) (name from `SIL_GET_CLIENT_NAME`)
    - the user's org unit is moved into the selected Org Unit(s)
- **Purpose:** create and maintain standards regimes (FSP standards or ministry default standards):
  - header, obligations, org units, clients
  - attachments (max 5)
  - BGC site series list
  - layers (single or multi) with preferred/acceptable species
  - Submit for approval (DFT → SUB), Copy, Delete
- Approval and rejection happen on RESULTS205 from the inbox (same action class; see section 30).

#### GET

`StandardsManager.getStandardsData` → `StandardsDataManager.getStandards` → `RESULTS_505_STDS_PROPOSAL.GET(regime_id, layer_code, layer_id, …)`. It returns:

- header columns, including `fsp_id_list`, `REGULATION_DESCRIPTION`, status code and description, `REJECT_NOTE`, `SUBMITTED_BY_USERID`, `RIP_ID` (`RESULTS_INBOX_PREVIEW`)
- `STANDARDS_USED_BY_SSU_IND` = `RESULTS_SREG_USED_BY_SSU(id)`, the number of SUs using the regime
- org units, clients, attachments, BGC rows

Then:

- the layer via `RESULTS_505_SUB_LAYERS.MAINLINE('GET')` and species via `RESULTS_505_SUB_SPECIES.MAINLINE('GET')` (Y and N)
- attachment file sizes from object storage (`ObjectStorageHandler.getFileSize`/`getFileSizesMap` by GUID)
- `initButtonManager()`

If the revision count is blank: "No records found." (`sil.web.error.usr.noRecord`).

#### Section 1: header (form 0)

| Label | Property | Control | Max/size | Rules |
|---|---|---|---|---|
| Standards ID: | `standardsBean.standardsRegimeId` | text | | read-only |
| FSP ID: | `getFsp_Ids_As_Links()` | links | | via `RESULTS_FSP_AMD_NUM`, as on 310 |
| Name: | `standardsBean.standardsRegimeName` | text | 50/40 | no Java validation |
| Ministry Default Standard: | `standardsBean.p_default_ind` | select Yes(Y)/No(N), no blank | | Disabled unless `hasApproveAuthority()` (approval or higher) or sysadmin |
| Objective: | `standardsObjective` | text | 50/40 | |
| Regulation: | `regulationCode` | select, blank first | | `results.lookup.regulationCodes` = `RESULTS_CODE_LISTS.GET_STATUTE_CD` (label `extCodeDescription`) |
| Geographic: | `geographicDescription` | text | 50/45 | |
| Status: | `statusDescription` | text | | |
| Effective (YYYY-MM-DD): | `effectiveDate` | `BodyTag:popCal` | | Disabled when `isLinkedToFsp()` (`RESULTS_STANDARDS_LINKED_FSP(id)='Y'`). Validation: `sil.error.usr.date.format.general` "Effective Date must be a valid date in the format YYYY-MM-DD."; `ResultsDateYearValidator` year range; Effective ≤ Expiry (`sil.error.usr.field.lessthanequal` "Effective Date must be less than or equal to Expiry Date.") |
| Expiry (YYYY-MM-DD): | `expiryDate` | popCal | | always enabled; same format and year checks |
| Regen Obligations: | `regenObligationInd`=Y radio, `onclick=clearObligationFields1()` | | | |
| Regen Delay / FG Early / FG Late | `regenDelayOffsetYrs`, `freeGrowingEarlyOffsetYrs`, `freeGrowingLateOffsetYrs` | text | 2/5 | `readonly` when the obligation is N. Integer 0-99; Late > Early; Regen and Late required when Y |
| No Regen Obligations: | radio N, `clearObligationFields2()` | | | |
| No Regen Early / Late | `noRegenEarlyOffsetYrs`, `noRegenLateOffsetYrs` | text | 2/5 | `readonly` when Y. Late required when N |
| Additional Standards: | `additionalStandards` | textarea 6x70 | 4000 | `results.web.error.invalid.length` "Additional Standards may not exceed 4000 characters." |
| Org Unit(s): available list | `availableOrgUnitsSelected` | multi-select size 10 | | Options from `getShownOrgUnitCodes()`: if Save is enabled, `results.lookup.orgUnitFiltered` (`RESULTS_CODE_LISTS.GET_ORG_UNIT_FILTERED` with the user's org units); otherwise all org units (`sil.lookup.orgunit`). Selected org units are removed from this list. |
| `<<` `<` `>` `>>` | buttons (30px) | | | Move all/selected between the lists (server round trip, no DB). Enabled by `getSelectionEnabled()`: true for a Timber Sales Office user (org level T) authorised for Save; for sysadmin, BCeID users or users with a client it equals `getEnableSave()`; **false for IDIR users without a client**. When the selection changed, the JSP sets `dirtyFlg='Y'`. |
| (selected org units) | `actualOrgUnitsSelected` | multi-select size 10 | | Required on Save: `sil.error.usr.required` "Org Unit is mandatory." |
| Client(s): | `clientDisplayField.id` | text | 8/8 | Readonly/disabled unless `getEnableClient()` (sysadmin **and** authorised `Select Client` **and** `getEnableSave()`). Magnifier `searchClient` (guarded by `multiformSaveCheck`) shown when enabled. Name: `clientBean.clientName`. |
| Select Client | `Select Client` | | | `clientDisplayField` validator; duplicate → `sil.error.usr.field.alreadyExists` "Client already exists."; `addClient()` |
| `<<` (Remove All Clients) / `<` (Rmv Selected Clients) | | | | enabled like the client field |
| (client list) | `clientsSelected` | multi-select size 10, value `clientNumber`, label `clientName` | | changes set the dirty flag |
| **Save** | `Save` via `confirmSaveStandards('Save', …, regimeUsed)` | | | Enabled by `getEnableSave()` |

**Save** → `RESULTS_505_STDS_PROPOSAL.SAVE` (21 parameters):

- The org unit list and client list are sent as comma-terminated strings.
- New regime: `ADD`, which inserts with status **`DFT`** and creates the org-unit and client rows.
- Existing regime: `CHANGE`, which updates the fields, replaces the org units and clients, and checks the revision count (`results.web.usr.database.record.modified`). The status is not changed.
- An audit event (action code = current status, "Standard was added." / "Standard was modified.") is written only when the status ≠ DFT.
- Then "Save successful.", re-GET, and the bucket standards id is set.

#### Section 2: Attachments

Shown only once the regime is saved (id not blank).

- **Entry row:** Description (`attachmentBean.attachmentDescription`, max 120, size 30) and a file input (`attachmentFile`).
- **Entry Save:** `Save Attachment`, after `multiformSaveCheck` and `descriptionMandatoryCheck()` (alert "The description field must be entered."), then `confirmSaveStandards`.
  - Validators: empty upload → `results.web.error.emptyFile` "The uploaded file was empty."; 5 or more attachments and new → `results.web.error.maxNumAttachments` "The max number of attachments uploadable (5) is reached.  Cannot upload any more files.".
  - A new file gets a GUID (`ObjectStorageHandler.generateGuid`). `RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT` saves the metadata (an update with no id → `results.web.usr.database.record.invalid`). On success the file is uploaded to object storage.
- **Entry Cancel:** `Cancel Attachment`.
- **Grid** columns: Description, File Name, File Size ("n KB").
- **Row Update:** `Update Attachment`. No handler exists: the hidden row fields populate `attachmentBean`, so the entry row is filled for edit.
- **Row Delete:** `Delete Attachment` (confirm). `REMOVE_ATTACHMENT`, then the object-storage file is deleted.
- **Row View:** a plain submit with `target=_new`. Streams the file from object storage with `Content-Disposition: attachment`.
- Save, Cancel, Update and Delete are enabled by `getEnableSave()`. View is always enabled.

#### Section 3: BGC site series

- **Entry:** editable BECControlTag (`bgcZoneBean`, with search).
- **Save:** `Save Bgc` (`confirmSaveStandards`; `BecValidatorSet` on `Save Bgc`) → `SAVE_BGC_ITEM`.
  - A duplicate combination gives `results.error.usr.bgc.combination` "The BGC Zone/Subzone/Var & Phase/Site Series combination must be unique.".
  - Audit when the status ≠ DFT.
- **Cancel:** `Cancel Bgc`.
- **Grid** columns: Zone, Subzone, Variant, Phase, Site Series, Site Phase, Seral.
- **Row Update:** `Update Bgc` (no handler; fills the entry).
- **Row Delete:** `Delete Bgc` → `REMOVE_BGC_ITEM`.
- All are enabled by `getEnableSave()`.

#### Section 4: layer (`results505tabs.jsp`)

- **Copy row:** shown when multi-layer. Checkboxes 4..1; the selected layer's box is disabled.
  - Copy Layers (`confirmSaveStandards`) is enabled by `getCopyLayerEnabled`: a layer is selected, any layer value is present, and `getEnableSave()`.
  - Calls `RESULTS_COPY_STND_LAYER` `copy_layers_505`.
- **Tabs:** Single is never a link (same nesting defect). Layer 4..1 are links for multi-layer (`setAutoScrollSubmit('TabLayerN', …)`).
- **Fields:** the shared layer fields. They are **always editable**; there is no disabled attribute. Saving is gated by the buttons.
- **Validators on `Save Layer`:** integer/float checks as listed in Shared; `minHorizWellSpacedRange` 0.1-99.9; Post Max > Min; height combination; no-negative checks (`sil.error.usr.numeric.negativeNotAllowed` "{0} may not be a negative number." for "Target Well Spaced Trees", "Min Pref Well Spaced Trees" (the validator named MinHorizontalDistNeg actually checks min pref), "Min Well Spaced Trees", "Min Residual Basal Area (m2ha)", "Min Post Spacing Density (st/ha)", "Max Post Spacing Density (st/ha)", "Max Coniferous (st/ha)"). The 0-99999 limit validators and the min-horizontal decimal check are **not** registered on 505.

Layer buttons:

| Button | Action | Enabled |
|---|---|---|
| Save | `Save Layer` (`confirmSaveStandards`) → `RESULTS_505_SUB_LAYERS.MAINLINE('SAVE')` (add/change) | `getEnableSave()` |
| Cancel | `Cancel Layer` | `getEnableSave()` |
| Delete | `Delete Layer` (`multiformSaveCheck` + `confirmDelete`; species must be empty) → REMOVE | `getEnableDeleteLayer()`: authorised `Delete Layer`, enableSave, layer id present |
| Convert To Multi-Layer / Convert To Single Layer | `Convert To Multi` / `Convert To Single` (`multiformSaveCheck` + `confirmSaveStandards`) → `RESULTS_505_SUB_LAYERS.convert_layers` (same semantics as the opening version) | `getEnableSave()`. The label depends on `isSingleLayer` (single id set, or no layer ids at all). |

#### Section 5: preferred / acceptable species

- **Select:** disabled when the layer has no id.
- **Min Height:** max length **4** (5 on 311/312). The preferred field is disabled unless `getEnableLayerSpecies()` (enableSave and layer id). The acceptable field is disabled only when there is no layer id.
- **Save/Cancel** (`Save Preferred` via confirm, `Cancel Preferred`) and **row Update/Delete**: enabled by `getEnableLayerSpecies()`.
- **Validation:** species required; min height float 0.0-99.9; required on layer 4/I (with no 1994 date condition).
- **DB:** `RESULTS_505_SUB_SPECIES.MAINLINE` SAVE/REMOVE (species.exists check).

#### Section 6: footer

- "Reject Note:" with `standardsBean.rejectNote` (read-only). Shown only when the current layer id is not blank (odd condition).
- Buttons:

| Button | Action | Enabled | Behaviour |
|---|---|---|---|
| **Copy** | `Copy` | `getEnableCopy()`: authorised `Copy`, layer id present, and (sysadmin or no FSP) | `RESULTS_505_STDS_PROPOSAL.COPY(id, …, user org unit, user client)` creates a new regime (`SR_SEQ`): same name and fields, status `DFT`, NULL effective/expiry/approved/submitted. Org units become the user's org unit if valid, otherwise the source's. Client is the user's client. Site series, layers and species are copied (attachments are not copied). Then "Copy successful." (`results.web.warning.copy.success`). From 205, the new id goes in the bucket and the action forwards to 505. |
| **Submit** | `Submit` | `getEnableSubmit()`: authorised `Submit`, status `DFT`, `getEnableSaveNonFsp()` (as enableSave without the FSP and timber-sale clauses), layer id present | `SUBMIT`: audit `SUB` "Standard is submitted for review.", then status `SUB` with `submitted_by_userid`/`submitted_date` (revision check). "Submit successful." (`results.web.warning.submit.success`). The regime then appears in the RESULTS201 inbox. |
| **Delete** | `Delete` (`multiformSaveCheck` + `confirmDelete` + `confirmSaveStandards`) | `getEnableDelete()`: authorised `Delete`, enableSave, status `DFT` | `REMOVE` deletes the species, layers, org units, clients, attachment files/rows, site series and the regime (audit `DEL` "Standard was deleted." only when not DFT). Java first deletes from object storage only the GUID currently in the attachment edit buffer, so the other attachment blobs are orphaned (defect). Then "Delete successful.", and the form resets to a new regime. |

#### `getEnableSave()` (`StandardsButtonManager`)

Evaluated in order:

1. Not authorised for `<SCREEN>/Save` → false.
2. Timber Sales Office user (org level `T`) → true.
3. Sysadmin → true.
4. Regime has an FSP list → false. The comparison is `!= ""` (Java reference inequality), so any non-null list counts.
5. New regime → true.
6. The user's org unit is in the regime's selected org units → true.
7. The user's client is in the regime's clients → true.
8. Otherwise false.

**Status is not checked.** Org-matching users can therefore edit APP or SUB regimes. The docs say only DFT records are editable except by sysadmin.

#### `confirmSaveStandards(action, formNum, list)`

`list` = `STANDARDS_USED_BY_SSU_IND`.

- If `list` is not "0", it calls `confirmAccept('confirm505SaveApprovedRecord.jsp?list='+list, 230, 450)`. The popup says the regime "is in use by existing Stocking Standards … changes will not be carried through", with Yes/No.
- `confirmAccept` is commented out in `confirmDelete.js`, so for regimes in use **every Save/Copy Layers/Delete action raises a JS error and nothing is submitted** (see section 30).

#### Other JS

- `clearObligationFields1()` (Yes): unlocks and blanks the three regen fields; locks and blanks the no-regen fields.
- `clearObligationFields2()` (No): locks and blanks the regen fields; unlocks the no-regen fields and **pre-fills Early = "1", Late = "2"**.

#### Other actions handled by the same class (used from 205)

`Pre-Approve`, `Approve`, `Reject`/`Not Approve`, `Edit`, `Go`, `Back`. See section 30.

- Back forwards to `bucket.p_processRequest` and clears the standards id.
- Approve and Reject send `standardsProposalEmail.txt` with keys `${STANDARDS_ID}`, `${STANDARDS_NAME}`, `${APPROVED_REJECTED}` ("approved"/"rejected"), `${DISTRICT_MANAGER}` (the user) and `${REJECT_NOTE}`, to the submitter.

#### Roles (WebADE matrix)

| Action(s) | Roles |
|---|---|
| Screen, tabs, View, Select Client, Remove/Rmv clients, `<` `>` `<<` `>>`, Convert To Multi/Single | VIEW..ADMIN |
| Save | UPD DECL **PREV** APPR ADMIN |
| All other edit actions (Add New, Copy, Copy Layers, Delete*, Save *, Cancel *, Update *, Submit, Go, searchBgc, searchClient) | UPD DECL APPR ADMIN |

DB-level WebADE actions:

| DB action | Roles |
|---|---|
| `RESULTS_505_STDS_PROPOSAL.GET` / `GET_ATTACHMENT_BLOB` | VIEW..ADMIN |
| `SAVE`, `COPY`, `SUBMIT`, `REMOVE`, `SAVE_ATTACHMENT`, `REMOVE_ATTACHMENT`, `SAVE_BGC_ITEM`, `REMOVE_BGC_ITEM` | UPD DECL APPR ADMIN |
| `APPROVE`, `REJECT` | APPR ADMIN |
| `RESULTS_STANDARDS_LINKED_FSP` | DECL APPR ADMIN PVIEW PUPD |
| `RESULTS_IS_DEFAULT_STANDARDS` | DECL APPR ADMIN PUPD. Used only by RESULTS108 (`SilvReliefApplicationDataManager`), not by these screens. |
| `RESULTS_FSP_AMD_NUM` | UPD DECL APPR ADMIN |

Because `RESULTS_STANDARDS_LINKED_FSP` is not granted to UPD, for UPD users the connection fails, the exception is swallowed, `isLinkedToFsp()` returns false, and Effective Date stays enabled. **Unclear / likely a defect.**

#### Notes / unclear (505)

- `OneMandatoryPrefSpecies` (`results.web.error.usr.mandatory.pref.species.for.submit` "The standard must have at least one preferred species saved before submission.") is defined but **not registered**. Submit does not enforce preferred species.
- Doc: "If the Regime has an FSP ID and the user is NOT a Sys Admin user then the Save and Delete button will be disabled". This matches `getEnableSave` (except for TSO users). Submit ignores FSP.
- Doc: "Ministry with RESULTS_UPDATE or RESULTS_DECLARATION cannot insert data into client number / location, only the org unit". Code: only sysadmin can add clients, and IDIR users without a client cannot move org units at all.
- Attachment hidden fields in the row forms are named `results505StdsProposalAction.selectedIndex` (a wrong bean name; harmless).

---

### Workflow summary (stocking standards)

| From | Event | To |
|---|---|---|
| Opening `APP` | 310 Correction/Variation/Minor/Site Plan → 311 edits | Opening stays `APP`; audit COR/VAR/MIN/SPA (or 197); history archived; SPA creates an amendment-history number |
| Opening `APP` | 310 Amendment (`AMENDMENT`) | Opening `AMD`; `*_AMD` copy; edit on 312 |
| Opening `AMD` | 312 Delete Amendment Request | Opening `APP`; amd data and amendment history deleted |
| Opening `AMD` | 310 Submit Amendment | Opening `SUB`; e-mails to district and submitter; approval/rejection in RESULTS201/108 (section 30) |
| Regime new | 505 Save | `DFT` |
| Regime `DFT` | 505 Submit | `SUB` (inbox) |
| Regime `SUB` | 205 Approve | `APP` (effective/expiry set) |
| Regime `SUB` | 205 Not Approve | `DFT` with reject note |
| Any regime | 505/205 Copy | New `DFT` regime |

## Activities, disturbances, forest cover and milestones

### A315 Activities (RESULTS315) - opening tab 4
- JSP `results315Activities.jsp` (tombstone + tabs). `/results315ActivitiesAction`, `Results315ActivitiesAction` (extends `TombstoneAction`), `Results315ActivitiesForm` (session).
- Forwards: `addPlanActivity` -> `/results317MntActRsltsAction.do`; `addPlanActivityComplete` -> `/results317MntActRsltsAction.do?PL=COMPLETE`; `addPlanActivityPlanned` -> `...?PL=PLANNED`; `addDisturbance` -> `/results316DisturbRsltsAction.do`; `seeComments`/`seeTrialComments` -> `/results131CommentListAction.do`; `Copy Regime` -> `/results530TreatmentRegimeAction.do`; `/results105ActivitySearchAction`; `/results56OpenTenSrchAction`; searchClient/searchTenure.
- Purpose: list all activity treatment units (ATUs: planned and completed silviculture activities and disturbances) for the opening; entry point to add/edit activities and disturbances and to copy a treatment regime.
- DB: `RESULTS_315_ACTIVITIES.MAINLINE` with `GET` (default sort: completion date), `Sort` (re-query sorted by disturbance start date; Java then additionally orders results (Y) before planned), `REMOVE` (`RESULTS_ATU.init/get/validate_remove/remove`, audit event `DEL` "Deleting Activity: Activity ID=<id>; Activity Base = <base>").

Controls (form 0, shown when an opening is loaded):
| Label | Control | Values / behaviour |
|---|---|---|
| Sort Order | select `sortOrder`, `onchange="doSort()"` | `COMPLETION_DATE` "COMPLETION DATE OF COMPLETED ACTIVITIES" (default, server GET) / `DISTURBANCE_DATE` "DISTURBANCE START DATE" (submits `Sort`) |
| Activity Status | select `ACTIVITY_TYPE` (client-only), `onclick="doFilter()"` | `BOTH` "<BOTH>" (default), `COMPLETE`, `PLANNED` - shows/hides table rows whose id is COMPLETE/PLANNED (row id = `results_ind`), recalculates row shading; no server call |
| Trial Comment: | link `setSubmitTarget('seeTrialComments','Content')` showing `p_trial_comment` | opens RESULTS131 for trial comments |

Grid ("N rows returned"; pager with page index top and bottom; each row its own form): Rslt (`results_ind` Y=completed/N=planned), ATU ID (`activity_treatment_unit_id`), Activity: Base (`silv_base_code`), Tech (`silv_technique_code`), Method (`silv_method_code`), Objective (`silv_objective`), Start Date (`atu_start_date`), Completion Date (`completion_date`), Area (`treatment_amount`), Fund (`silv_fund_srce_code`), Project Id (`project_id`), Cmt (`cmt`, link `seeComments` -> RESULTS131 for the ATU), Map (`map`; when Y a link to RESULTS337 Activity Map with `results_bucket.p_activity_treatment_unit_id`, `p_opening_id`, `p_processRequest`), buttons **Details**, **Delete**.

Buttons:
| Button | Behaviour | Enabled when | Roles (WebADE) |
|---|---|---|---|
| Details (row) | base `DN` (disturbance) -> RESULTS316 for the ATU; completed (`results_ind=Y`) -> RESULTS317 `?PL=COMPLETE`; planned -> RESULTS317 `?PL=PLANNED`; ATU id stored in bucket | opening loaded and status not AMG | VIEW..ADMIN |
| Delete (row) | JS `confirmRemove`: confirm "Do you wish to delete this activity?" then disable buttons; `MAINLINE('REMOVE')`; "Delete successful." | visible unless status RET; enabled when status not RET/AMG, opening loaded and opening security for `RESULTS315ACTIVITIESACTION/Delete` | UPD, DECL, APPR, ADMIN |
| Copy Regime | -> RESULTS530 Treatment Regime list (select a regime to copy its planned activities into the opening) | status not RET/AMG, opening loaded, security `/Copy Regime` | UPD, DECL, APPR, ADMIN |
| Add Activity | -> RESULTS317 blank (new activity) | same, security `/Add Activity` | UPD, DECL, APPR, ADMIN |
| Add Disturbance | maps tombstone into bucket, clears ATU id, -> RESULTS316 blank | same, security `/Add Disturbance` | UPD, DECL, APPR, ADMIN |
| Back | if came from 610/105 returns there (`p_processRequest`) else back stack | | |
PL/SQL remove errors (`RESULTS_ATU.validate_remove`): `results.web.usr.database.record.childrenExist` "Cannot delete {0}, {1} exist.", `results.web.usr.database.record.modified2` "Another user has modified this data, please reload data before making changes.", `results.web.usr.database.record.DataErr` "Database may not be in a stable state: {0}. Please contact support." `RESULTS_BUTTON_SECURITY` legacy rule: save only.

### A316 Disturbance Results (RESULTS316)
- JSP `results316DisturbRslts.jsp` (tombstone, tab = Activities). `/results316DisturbRsltsAction`, `Results316DisturbRsltsAction`, `Results316DisturbRsltsForm`. Sub-searches: client, tenure, `searchSystem` -> SIL35 Silvicultural System Search (magnifier next to Cut Phase), `searchActivityCode` -> SIL67. Forward `/results315ActivitiesAction` (after Delete/Back/Go on another opening), `seeComments`.
- Purpose: record a disturbance (harvest/logging, salvage, fire, etc.) ATU with base `DN` for the opening.
- On open with an opening but no ATU id: `MAINLINE('GET_DEFAULTS')` pre-fills the prime licence (licence/CP/block) from the opening's primary tenure (`handleGetPrimeLicenceDefaults`). With an ATU id: `GET`; if none found message `results.web.warning.disturb.notfound` "No disturbance result records found.".
- DB: `RESULTS_316_DISTURB_RSLTS.MAINLINE` `GET`, `GET_DEFAULTS`, `SAVE` (ADD/CHANGE; edit via `RESULTS_ACTIVITY.edit_disturbance`), `REMOVE`.

| Label | Property (`dataBean.*`) | Control | Req | Max | Source / rules |
|---|---|---|---|---|---|
| ATU ID: | `p_activity_treatment_unit_id` | text | | | read-only |
| Licensee Activity ID: | `p_activity_licensee_id` | text | | 30 | |
| Actual Base Activity: | `p_silv_base_code_desc` | text | | | read-only ("DN - Disturbance") |
| Silviculture Systems - System: | `p_silv_system_code` | select (label = code), `onchange="queueFilter('filterOnSystem', this)"` | cond. | | `results.lookup.silvSystemCodes` = `GET_SILV_SYSTEM_CD`; required when Disturbance Code is L or S, must be blank otherwise |
| Variant: | `p_silv_system_variant_code` | select, `queueFilter('filterOnVariant', this)` | | | `GET_SILV_SYS_VAR_CD`, filtered by system (`silvSystemVariantPhaseFilter.js` / `SilvSystemVariantPhaseFilterTag` using xref `results.lookup.silvSysVarPhaseXref` = `get_silv_sys_var_phase_xref`) |
| Cut Phase: | `p_silv_cut_phase_code` | select + magnifier `searchSystem` | | | `GET_SILV_CUT_PHASE_CD`, filtered by system+variant |
| Disturbance Start Date (YYYY-MM-DD): | `p_disturbance_start_date` | date (popCal) | Y | | valid date, year range, <= today, <= end date |
| Disturbance End Date (YYYY-MM-DD): | `p_atu_completion_date` | date | cond. | | valid date, <= today; required if Disturbance Complete checked |
| Disturbance Area(ha): | `p_treatment_amount` | text size 11 | Y | 11 | numeric, > 0, <= 999999999.9, 1 decimal |
| Licence Number: | `p_dr_forest_file_id` | text | | 10 | |
| Disturbance Code: | `p_disturbance_code` | select (code - description) | Y | | `results.lookup.disturbanceCodes` = `GET_DISTURBANCE_CODE` |
| Cutting Permit: | `p_dr_cutting_permit_id` | text size 5 | | 3 | |
| Cut Block: | `p_dr_cut_block_id` | text | | 10 | |
| Disturbance Complete: | `p_disturbance_completed_ind` | checkbox | | | disabled when end date blank and indicator = N |
| Comments: | `p_comments_ind` | Yes/No (link to RESULTS131 `seeComments` once saved) | | | |
| Map: | `p_map_image_ind` | Y link to RESULTS337 | | | |
Hidden: `p_revision_count`, `p_opening_revision_count`. (Technique `p_silv_technique_code` from `results.lookup.dnTechniqueCodes` = `GET_DN_TECHNIQUE_CODE` is validated for expiry but not shown.)

Buttons: tombstone; **Save** (`MAINLINE('SAVE')`, commit, "Save successful."; enabled = opening loaded and opening security for `RESULTS316DISTURBRSLTSACTION/Save`); **Delete** (`confirmDelete()`; `REMOVE`; "Delete successful."; back to 315; enabled = record exists (revision count) and security `/Delete`); Back (to 315). WebADE Save/Delete -> UPD, DECL, APPR, ADMIN.
Server validation (Save): `DateValidator` (yyyy-MM-dd) on both dates (`sil.error.usr.date.format` "{0} must be in the format {1}." etc.), required Start Date / Area / Disturbance Code (`sil.error.usr.required`), start <= end (`sil.error.usr.field.lessthanequal` "{0} must be less than or equal to {1}." with "Disturbance Start Date","Disturbance End Date"), year range (`ResultsDateYearValidator` -> `sil.error.usr.field.range`), area 1 decimal (`results.web.error.user.decimal_places` "{0} can only have {1} decimal place(s)."), numeric, start/end <= "Today's Date", area <= 999999999.9, area > 0 (`sil.error.usr.field.greaterthan` "{0} must be greater than {1}."), expired codes (technique, system, variant, phase, disturbance), disturbance code L/S requires system (`results.web.usr.database.record.DistCode.SilvSystemCutPhaseCodeRequired` "If Disturbance Code equals L - Logged or S - Salvage then the silviculture system must be entered.") and other codes require blank system (`...SilvSystemCutPhaseCodeNotRequired` "If Disturbance Code does not equal L - Logged or S - Salvage then the silviculture system must be blank."), completed checkbox requires end date (`results.web.error.distEndDateMandCompleteInd` "Cannot leave Disturbance End Date blank if Disturbance Completed checkbox is checked."). Go: client.
PL/SQL (`RESULTS_ACTIVITY.edit_disturbance`, `RESULTS_ACTIVITY_VALIDATION`): `results.web.usr.database.record.LicenceNotFound`, `CPNoMark`, `MarkDistrict` (texts as in 302), `results.web.usr.database.record.DistTenure` "The tenure information provided does not exist for the Opening.", `results.web.usr.database.record.DupActivity` "The activity specified is not unique to the opening.", `results.web.usr.database.record.DistCode` "The disturbance code is not valid.", `results.web.usr.database.record.DistTechnique` "The technique specified is not valid for a Disturbance.", `results.web.usr.database.record.SilvSystemVariantPhase` "The combination of silviculture system, silviculture variant and silviculture cut phase code is not valid or has not been supplied.", `results.web.usr.database.record.SilvSystemCode` "The silviculture system code is not a valid.", `...SilvSystemVariantCode` "The silviculture system variant code is not valid.", `...SilvSystemCutPhaseCode` "The silviculture system cut phase code is not valid.", `sil.error.usr.date.invalid.yearRange` "{0} has an invalid year; valid values are between 1901 and 2049.", `results.web.usr.database.record.DistCompleteDate` "The disturbance completion date submitted cannot be in the future.", `results.web.usr.database.record.DistGrossArea` "The gross area for the disturbance must be greater than zero.", `results.web.usr.database.dist.area.tolerance` "Disturbance Area is not within the allowed range.", `record.modified`.

### A317 Maintain Activity Detail (RESULTS317) - planned/completed silviculture activity
- JSPs: `results317MntActRslts.jsp` (main) including exactly one base-specific section: `results317MntActRsltsBASE.jsp` (any base other than DS/JS/PR/PL/SP/SU: only Save/Delete), `...DS.jsp` (Direct Seeding), `...JS.jsp` (Juvenile Spacing), `...PR.jsp` (Pruning), `...PL.jsp` (Planting), `...SP.jsp` (Site Preparation), `...SU.jsp` (Surveys). Tab highlight = Activities.
- `/results317MntActRsltsAction`, `Results317MntActRsltsAction`, `Results317MntActRsltsForm` (holds `activityBean` = `biz.activity.ActivityBean`, planting stock rows `PlantingStockBean`), `Results317ButtonManager`, `Results317FieldManager`, `Results317ValidationManager`.
- Entry: 315 Add Activity / Details (`PL=COMPLETE|PLANNED`), RESULTS105 Activity Search row, RESULTS525 Maintain Project (activities of a project), RESULTS108 FRPA. Sub-searches: `searchMethod` -> SIL67 Activity Code Search; `searchObjective1|2|3` -> RESULTS120 Objective Search; `searchProjectId` -> RESULTS520 Projects Search; client; tenure. Base change triggers `refresh` round trip to render the proper base section.
- Title: "RESULTS317 - Maintain Activity Detail" + `pageTitle`.
- DB: `RESULTS_317_MNT_ACT_RSLTS.GET` (with `RESULTS_TOMBSTONE_OBJ` object type), `SAVE` (ATU + planting/direct seeding rows via `RESULTS_PLANTING_RSLT`, `RESULTS_ACTIVITY`, `RESULTS_ATU`), `remove`. Messages: `results.web.usr.database.record.projectId` "The entered project ID belongs to another Org Unit."; warning `results.web.warning.project.status.updated` "Modifying this entry has updated the Project Status."

Common fields:
| Label | Property (`activityBean.*`) | Control | Req | Max | Source / rules |
|---|---|---|---|---|---|
| Activity Status: Complete / Planned | `newActivityType` | radio COMPLETE / PLANNED, `onclick="doFilter()"` | | | client-side switch between planned-only and completed sections |
| ATU ID: | `activityUnitId` | text | | | read-only |
| Licensee Activity ID: | `licenseeId` | text 30 | | 30 | |
| Activity Base: | `silvBaseCode` | select, `onchange="queueFilter('filterOnBase', this); setSubmitTarget('refresh','Content')"` | Y | | `results.lookup.baseCodes` = `GET_SILV_BASE_CODE`; **disabled once a base is set** (`FieldManager.getBaseCodesEnabled`); `DN` not allowed (`results.web.error.user.cannotBeEntered.specific` "{0} can not be {1}." -> "Activity Base can not be DN") |
| Technique: | `silvTechniqueCode` | select, `queueFilter('filterOnTechnique', this)` | | | `GET_SILV_TECHNIQUE_CODE` filtered by base (`results.lookup.baseTechMethXref` = `GET_BASE_TECH_METH_XREF`) |
| Method: | `silvMethodCode` | select + magnifier `searchMethod` | | | `GET_SILV_METHOD_CODE` filtered by base+technique |
| Objectives: (3) | `silvObjectiveCode1..3` | text each max 3 + magnifier `searchObjective1..3` | | 3 | must be unique (`sil.error.usr.field.duplicateEntries` "{0} must have unique entries." {0}="Objective Codes"); valid for base (`results.lookup.silvBaseObjectiveXref`; PL/SQL `results.web.usr.database.record.BaseObj` "The Objective specified is not valid for the Base.") |
| Funding Source: | `silvFundSourceCode` | select | Y | | `GET_SILV_FUND_SRCE_CD` filtered by base (`GET_BASE_FUND_XREF`); PL/SQL `results.web.usr.database.record.BaseFund` "The Funding Source specified is not valid for the Base." |
| Planned Date (YYYY-MM-DD): | `plannedDate` | date | one of planned/completion date required | | disabled for completed existing ATUs (`getPlannedFieldsEnabled`: resultsInd=Y and ATU exists -> disabled) |
| Planned Amount: + unit (`silvActivityMeasurementCode`) | `plannedTreatmentAmount` | text 12 | with Planned Date | 12 | 0.1-9999999999.9, 1 decimal |
| Planned Costs ($): | `plannedTreatmentCost` | text 9 | | 9 | integer 0-999999999; only if Planned Date |
| Completion Date (YYYY-MM-DD): | `completionDate` | date | cond. | | valid date, year range, <= today; required for PL/DS completed results |
| Treated Amount: + unit | `treatmentAmount` | text 12 | with Completion Date | 12 | 0.1-9999999999.9, 1 decimal; PL/SQL tolerance `results.web.usr.database.actvty.area.tolerance` "Activity Treated Area is not within the allowed range." |
| Actual Cost ($): | `actualTreatmentCost` | text 9 | required for completed activities **unless** fund source is FRP, FTL, FTM or GFS (cr009) | 9 | integer 0-999999999 |
| Inter-agency No: | `fiaProjectId` | text 10 | | 10 | |
| Project Id: | `projectId` | text 13 + magnifier `searchProjectId` | | 13 | editable only for `RESULTS_PROJECT_UPDATE` or System Admin (`getProjectIdEnabled`); `ProjectIdValidator`: `results.web.error.usr.field.invalidProjectId` "Project Id must be at least 10 characters long and in the following format PL2004DCR####.", `results.web.error.usr.field.partialProjectId`; PL/SQL `results.web.usr.database.record.ActvtyProjStatus` "Cannot add this Activity to the Silviculture Project specified as the project has been cancelled." |
| Comments: | `commentsInd` | Yes/No link `seeComments` -> RESULTS131 (once saved) | | | |
| Map: | `spatialInd` | Y link -> RESULTS337 | | | |
Hidden: `revisionCount`, `isCompletionRequired`.

Base-specific sections:
- **JS - Spacing Specifications**: Target Inter-tree Distance(m) `interTreeTargetDistance` (max 4; 0.0-99.9, 1 dec), Allowable Variation in Inter-tree Distance(m) `interTreeVariation` (max 4; 0.0-99.9, 1 dec), Allowable Trees Per Plot `maxTreesPerPlot` (max 2; integer 1-99), Per Ha `maxTreesPerHa` (max 4; integer 1-9999). Save/Delete.
- **PR - Pruning Specifications**: Total Stems per Ha `totalStemsPerHa` (4; integer 0-9999; required when any other pruning spec entered: `results.web.error.activity.stemsTotal.required` "Total Stems per Ha is required when any other Pruning Specification is entered."), Stems per Ha to Prune `stemsToPrune` (4; 1-9999), Target Inter-tree Distance(m) `interTreeTargetDistance` (4; required when minimum entered: `results.web.error.activity.intertreeTarget.required` "Target Inter-tree Distance(m) is required when Minimum Inter-tree Distance has a value."), Minimum Inter-tree Distance `interTreeMinDistance` (4; 0.0-99.9), Height Above Ground(m) `pruneHeight` (4; 0.0-99.9, 1 dec), Minimum % Live Crown `pruningMinCrownPct` (3; integer 0-100).
- **SP - Site Prep Specifications**: Target Prepared Spot Per Ha `targetPreparedSpots` (4; integer 0-9999). Delete uses plain `confirmDelete()`.
- **SU - Surveys Specifications**: No. of Plots `surveyNumPlots` (4; 0-9999; required when Min. Plots per Stratum entered: `results.web.error.activity.noOfPlots.required` "No. of Plots is required when Min. Plots per Stratum has a value."), Min. Plots per Stratum `surveyMinPlotsPerStratum` (2; 0-99).
- **PL - Planting Specifications**: Total Planted (`actPlantedNum`, read-only sum), Inter-tree Spacing `interTreeTargetDistance` (4; 0.0-99.9), Min. Accept. Inter-tree Spacing `interTreeMinDistance` (4; 0.0-99.9), Min. Accept. Density `minAcceptableDensity` (4; integer 1-9999); **planting stock grid** ("N rows returned", rows named `plantingStockBean_<n>.*`): Index, Species (`silvTreeSpeciesCode`, select from `results.lookup.silvTreeSpCodes` = `GET_SILV_TREE_SP_CD`, required), Number Planted (`numberPlanted`, text 10, integer, > 0 (0 allowed only in special case), not negative), Number Beyond Transfer Limit (`plantedNoBeyondXferLimit`, text 10, integer 0-9999999999, <= Number Planted), CBST (`climateBasedSeedXferInd` radio Yes/No), Request ID (`sparRequestId`, text 12; SPAR sowing request YYYYOOOSSSS), Lot (`seedlotNumber`, text 5, `LotNumberValidator`), Stock Type / Cntr / Age (`seedlingStockTypeCode`, `seedlingContainerCode`, `seedlingStockAgeCode` - read-only, derived from SPAR), Bid Price Per Tree ($) (`bidPricePerTree`, text 6, 0.1-9.9999), **Remove** (JS `deletePlantingStockRow(this)` removes/blanks the row client-side; enabled by `ButtonManager.getEnableRemove`), **Add Planting Stock Row** (JS `createNextPlantingStockRow(null,'BOTH')` clones a blank row client-side; hidden `plantingStockSize`, `plantingStockLastIndex`). Rules: completed PL requires at least one stock row unless technique CG/SE or method LAYOT (`results.web.error.seedlot.record.required` "If Activity Base = PL and there is a completion date then at least one planting stock record is required."); each completed row needs Request Id or Lot (`results.web.error.seedlot.required` "Row {0}: For completed activities the planting stock records MUST have a Request Id or Lot value."); sum of number planted <= opening NAR x 3000 (`results.web.error.activity.total_planted.exceeds.nar` "For PL activity, the sum of the number planted cannot be greater than the Opening Net Area (NAR) * 3000."); row-level labels prefixed "Row n: ".
- **DS - Direct Seeding**: same grid without Request ID / stock / bid price (Index, Species, Number Planted, Number Beyond Transfer Limit, CBST, Lot); sum of number planted must be < 100,000 (`results.web.error.activity.total_planted.exceeds` "For DS activity, the sum of the number planted must be less than 100,000."); PL/DS with results require Completion Date ("Completion Date is mandatory.") and species rows (PL/SQL `results.web.usr.database.record.SpeciesReqForCplActivities` "Activities of type PL or DS can not have a Completion Date if no species records exist.").

PL/SQL planting validations (`RESULTS_PLANTING_RSLT`): `results.web.usr.database.planted.beyond(.row)` "Row {0}: The Beyond Transfer Limit can not be greater than the Numbers of Trees Planted.", `results.web.usr.database.planted.tolerance(.row)` "Row {0}: Numbers of Trees Planted is not within the allowed range.", `results.web.error.usr.lot_not_found(.row)` "Row {0}: Lot information not found.", `results.web.error.usr.invalid_species_for_lot(.row)` "Row {0}: Species is invalid for the selected Lot.", `results.web.usr.database.record.BadSRQRqst(.row)` "Row {0}: Sowing Request format may be invalid. Valid format is YYYYOOOSSSS: YYYY - Sowing Year ; OOO - Org Unit Code ; SSSS - Sequence.  e.g. 2006DCR0001", `results.web.usr.database.record.SRQRqstNRF(.row)` "Row {0}: The specified Sowing Request could not be found in SPAR.", `results.web.usr.database.record.LotSpeciesRqstAgree(.row)` "Row {0}: Lot and/or Species and/or Request ID do not agree."; also `results.web.usr.database.record.BaseTechMthd` "The technique specified is not valid for a Disturbance." (sic), `record.modified2`.

Other Save validations (in order): Activity Base required (chain), Actual Cost conditional required, one of Planned/Completion date (`ORFieldValidator`), date formats (`sil.error.usr.date.format.general` "{0} must be a valid date in the format {1}."), Completion Date <= today, year ranges, duplicate objectives, amounts/costs numeric & ranges (`results.web.error.maxDecimalsExceeded`, `sil.error.usr.field.range`, `sil.error.usr.numeric.int.type`), Funding Source required (`sil.error.usr.required` "Funding Source"), pairs: Completion Date + Treated Amount (`sil.error.usr.field.and` "If either {0} or {1} are entered they both must contain values."), Planned Date + Planned Amount (`sil.error.usr.field.and`), Actual Cost only if Completion Date / Planned Cost only if Planned Date (`sil.error.usr.field.onlyif` "If {1} is entered, then {0} must contain values."), Project Id format, base-specific requireds, total planted, expired codes (base, technique, method, objectives 1-3, fund source, species).

Buttons (base section): **Save** (`handleSave`, "Save successful."; enabled = `Results317ButtonManager.getEnableSave()`: user is System Admin, or has district jurisdiction over the opening org unit, or has a client number (licensee) - and base `getEnableSave` (WebADE `RESULTS317MNTACTRSLTSACTION/Save` + opening security)); **Delete** (`confirmDeleteActivity(this)` confirm; returns to 315; enabled when ATU exists, user authorised for `/Delete`, same permission, and **not** when a saved activity already has planting stock rows); **Cancel**/**Clear**/**Go**/**Back**. WebADE: Save/Delete -> UPD, DECL, APPR, ADMIN (+ project roles for some sub-actions, see matrix).

### F320 Forest Cover Summary (RESULTS320) - opening tab 6
- JSP `results320ForestCovSumm.jsp` (tombstone + tabs). `/results320ForestCovSummAction`, `Results320ForestCovSummAction`, `Results320ForestCovSummForm`. Forwards: `openingForestCover` -> `/results321OpenForestCovAction.do` (Details), `fcNew` and `openingForestCoverEdit` -> `/results321OpenForestCovEditAction.do`, `fcHistory` -> `/results329ForestCoverHistAction.do`, `fcMap` -> `/results336MapAction.do`, `seeComments` -> RESULTS131.
- DB: `RESULTS_320_FOREST_COV_SUMM.MAINLINE('GET')`; delete via `ResultsForestCoverDataManager.removeForestCover` -> `{call RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER(?,?,?)}` (also `REMOVE_FC_WITH_LAYERS`, `GET_IMAGE_GUID_LIST`, function `RESULTS_GET_LATEST_IMAGE_ID`). Delete blocked when linked to an s.108 application: `results.web.warning.delete.fc` "Unable to delete forest cover record that is associated with a s.108 application."
- Links (top): **Delete Forest Cover** (`confirmDelete()` then `setSubmitIf('fcDelete', enabled)`; enabled only for **System Admin**, when rows exist and opening status not AMG/AMD/DFT/SUB - RESULTS-128), **New Forest Cover** (`fcNew`; enabled when opening loaded, status not AMG/AMD/DFT/SUB, user may save (`RESULTS321OPENFORESTCOVEDITACTION/Save` + opening security), and for categories starting `FT` only if a disturbance exists), **Forest Cover History** (`fcHistory`; enabled when rows exist).
- Header: Last Action Date (`p_last_action_date`), Comments (`p_stocking_comment`, link `seeComments`), **Forest Cover Map** link (`fcMap` -> RESULTS336).
- Grid ("N rows returned"): SU (`stocking_standard_unit_id`), Polygon ID (`silv_polygon_no`), Non-Mapped Area (`non_mapped_area_id`), Layer (`layer_no`), Polygon Area Gross (`silv_polygon_area`) / Net (`silv_polygon_net_area`), Stocking Stat (`stocking_status`) / Type (`stocking_type`), Reference Year (`reference_year`), Species Code 1/2/3 (`tree_species_1..3`), Stems/ha Total (`total_stems_per_ha`), Total Well Spaced (`total_well_spaced_stems_per_ha`), Well Spaced (`well_spaced_stems_per_ha`), Free Growing (`free_growing_stems_per_ha`); row button **Details** -> RESULTS321 positioned on that polygon.
- WebADE: `RESULTS320FORESTCOVSUMMACTION` (+`/fcDelete`, `/fcNew`, `/fcHistory`, `/fcMap`, `/Details`, ...) per matrix; DB-level actions `RESULTS_320_FOREST_COV_SUMM.*` (see matrix). Legacy `RESULTS_BUTTON_SECURITY`: save only.

### F321 Forest Cover Detail (RESULTS321, read-only)
- JSPs `results321OpenForestCov.jsp` + included `results321Layer.jsp` (per layer). `/results321OpenForestCovAction`, `Results321OpenForestCovAction`, `Results321OpenForestCovForm`. Forwards `edit` -> RESULTS321 Edit, `seeComments`.
- Shows one polygon at a time with pager "n of N" (VCR actions `first`, `prev`, `next`, `last`); if entered from 330/320 the polygon matching session `fc_date`/bucket `p_forest_cover_id` is shown; "The result set has changed since your last transaction." (`results.web.error.usr.result_set_changed`) if list size changed.
- **Edit** link (`setSubmitValuesIf('FCEdit', [['dataBean.forest_cover_id', id]], saveFCEnabled)`) -> RESULTS328 edit screen; enabled by `getSaveFCEnabled()` (security `RESULTS321OPENFORESTCOVEDITACTION/Save`).
- Polygon fields (read-only, `mainBean.*`): Last Action Date, Comments (`comment_ind`, link when Yes), SU (`standards_unit_id`), Forest Cover ID, Polygon (`silv_polygon_no`), Gross Area(ha), Net Area(ha), Reference Year, Reserve Type (`silv_reserve`), Reserve Objective, Site Class, Site Index, Site Index Source, Stocking Status, Stocking Type, SI Species (`tree_species`), Tree Cover Pattern, Re-Entry Year.
- Non Mapped Area table: Id, Area, Status, Type (`Results321SubNonMappedBean`).
- Per layer (`getLayers()`: layer code/description/show flag; layers e.g. I = inventory, 1-4 silviculture strata, V veteran): Species table (order, `tree_species`, %, Average Age, Average Height), layer attributes (Crown Closure %, Basal Area, Stems/ha Total, Total Well Spaced, Well Spaced, Free Growing), Damage Agent table (`silv_damage_agent`, % `incidence_pct`, Area `incidence_area`).
- DB: `RESULTS_321_OPEN_FOREST_COV.MAINLINE` (GET/GET_SU, `first/prev/next/last`), sub-packages `RESULTS_321_SUB_SPECIES`, `RESULTS_321_SUB_DAMAGE_AGENT`, `RESULTS_321_SUB_LAYER`, `RESULTS_321_SUB_NON_MAPPED` (`GET`). Exhibit A messages: `results.web.usr.database.record.ExhibitA.NoGeometry` "No Exhibit A Spatial exists for the primary block associated with this opening. Please uncheck the Include Exhibit A Spatial and resubmit your data. Please contact your district off..." , `results.web.usr.database.record.ExhibitA.TooManyRecords` "Can not include Exhibit A Spatial when multiple tenures exist."

### F328 Forest Cover Edit (title "RESULTS328 - Forest Cover Edit"; struts path RESULTS321 edit)
- JSPs `results321OpenForestCovEdit.jsp` + `results321LayerEdit.jsp`. `/results321OpenForestCovEditAction`, `Results321OpenForestCovEditAction`, `Results321OpenForestCovEditForm` (biz objects `ForestCover`, `ForestCoverPolygon`, `ForestCoverLayer`, `Layer`, `ForestCoverSpecies`, `DamageAgent`, `NonMappedArea`). Tech spec page: "Openings - RESULTS328 - Forest Cover Edit".
- Entry: 320 "New Forest Cover" (new forest cover submission: `New`, all polygons editable, Add/Delete Polygon available) or 321 "Edit" (existing; polygon number and gross area read-only).
- Edits a whole forest cover (all polygons) in session; every structural change is a server round trip (`setSubmitIndices(action, scrollAnchor, [[key,value]...])` sets hidden `layerIndex`, `stratumIndex`, `selectedSpeciesIndex`, `selectedDamageIndex`, `nmaIndex`, `polygonIndex`, `focusLayer`; page scrolls to `#<focusLayer>` anchor on return).
- Toolbar: **Save Forest Cover** (top and bottom; `Save`), polygon pager label (`polygonPagerLabel`) with `|<`, `<`, `>`, `>|` (enabled per `enablePager(n)`), **Delete Polygon** (confirm; new FC only), **Add Polygon** (new FC only).

Polygon fields (`currentPolygon.*`):
| Label | Property | Control | Max | Rules / source |
|---|---|---|---|---|
| Last Action Date: | `lastActionDate` | text | | read-only |
| Comments: | `currentPolygonHasComment` | Yes/No link `confirmNavigateToComments()` (warns about unsaved changes, then RESULTS131) | | |
| SU: | `stockingStandardUnitId` | select (`suCodes`: value `stocking_standard_unit_id`, label `standards_unit_id`) | | from `RESULTS_321_OPEN_FOREST_COV.GET_SU` |
| Forest Cover ID: | `forestCoverId` | text | | read-only |
| Polygon: | `polygonNo` | text 30 (new) / read-only | 30 | alphanumeric (`results.web.forestcover.error.alphanumeric.polygon` "{0} is a {1}-character field. Polygon{2}") |
| Gross Area(ha): | `polygonArea` | text 8 (new) / read-only | 8 | numeric (`results.web.forestcover.error.numeric.polygon` "{0} is a {1}-character numeric field. Polygon{2}") |
| Net Area(ha): | `polygonNetArea` | text | | read-only (calculated) |
| Reference Year: | `referenceYear` | text 4 | 4 | numeric |
| Reserve Type: | `reserveTypeCode` | select | | `results.lookup.silvReserveCodes` = `GET_SILV_RESERVE_CD` |
| Reserve Objective: | `reserveObjectiveCode` | select | | `results.lookup.resObjectiveCodes` = `GET_SILV_RES_OBJ_CD` |
| Site Class: | `siteClassCode` | text | | read-only (`GET_SITE_CLASS_CD`) |
| Site Index: | `siteIndex` | text 5, `onchange="SiSpeciesEdit()"` | 5 | numeric; SI species required when entered (JS) |
| Site Index Source: | `siteIndexSourceCode` | select | | `GET_SITE_INDX_SRC_CD` |
| Stocking Status: | `stockingStatusCode` | select, `queueFilter('filterOnStockingCode', this)` | | `GET_STOCKING_STATUS_CD` |
| Stocking Type: | `stockingTypeCode` | select filtered by status (`StockingStatusTypeFilterTag`, xref `results.lookup.stockingStatusTypeXref` = `get_stocking_sts_type_xref`) | | `GET_STOCKING_TYPE_CD` |
| SI Species: | `treeSpeciesCode` | select | | `GET_TREE_SPECIES_CD` |
| Tree Cover Pattern: | `treeCoverPatternCode` | select | | `GET_TREE_COV_PATT_CD` |
| Re-Entry Year: | `reEntryYear` | text 4 | 4 | >= Reference Year (`results.web.error.usr.field.reentry` "The Re-Entry Year must be greater than or equal to the Reference Year Polygon {0}") |
| Include Exhibit A Spatial | `includeExhibitAInd` | checkbox `onclick="disableAdd()"` | | shown only for categories ending `WL`; disabled when more than one polygon; checking disables Add Polygon |

Non Mapped Area section: **Add** (`Add NMA`), rows: Id (`nonMappedAreaId`, text 3, alphanumeric `results.web.forestcover.error.alphanumeric.nma` "{0} is a {1}-character alpha-numeric field. Polygon {2} Non-Mapped Area {3}"), Area (`nonMappedArea`, text 8, `results.web.forestcover.error.decimal.nma` "{0} is a {1} character number field. Polygon {2} Non-Mapped Area {3}"), Status (`stockingStatusCode` select, filters Type via `filterOnStockingCodeList`), Type (`stockingTypeCode`), **Delete** (confirm, `Delete NMA`).
Layer mode toggle button (label from `getMultiLayerToggleLabel()`: "...Single..." -> `gosingle`, "...Multi..." -> `gomulti`) switching between single-layer and multi-layer (stratified) forest cover; per inventory layer **Add Silviculture Layer** (disabled when one exists or layer deleted) and add-layer buttons ("Add Layer"/"Add Veteran"/"Add Silviculture" -> `golayer`).
Per layer (`results321LayerEdit.jsp`): **Delete <layer>** (confirm, `Delete Layer`), Crown Closure (`crownClosure`, text 3), Basal Area (`basalArea`, 5), Stems/ha Total (`totalStems`, 10; read-only on stratum 1 where it is computed), Total Well Spaced (`totalWellSpaced`, 10), Well Spaced (`wellSpaced`, 10), Free Growing (`freeGrowingStems`, 10); Species grid (**Add** = `Add Species`): order (2), species (select `GET_TREE_SPECIES_CD`), % (3), Average Age (3), Average Height (4), **Delete** (`Delete Species`); Damage Agent grid (**Add** = `Add Damage`): agent (select `results.lookup.silvDamAgenCodes` = `GET_SILV_DAM_AGEN_CD`), % (3), Area (7), **Delete** (`Delete Damage`). Layer field errors: `results.web.forestcover.error.alphanumeric.layer.required` "{0} is a required {1}-character alpha-numeric field. Polygon {2} Layer {3}.", `results.web.forestcover.error.numeric.layer` "{0} is a {1}-character numeric field. Polygon {2} Layer {3}", `results.web.forestcover.error.number.range` "{0} is a numeric field in the range {1} Polygon {2} Layer {3}", `results.web.forestcover.error.decimal.layer` "{0} is a {1} decimal field. Polygon {2} Layer  {3}".

Save processing (`ForestCoverStore.put`): the forest cover is loaded into the electronic-submission temp tables (`RESULTS_XML_SUBMISSION.CLEAR_TEMP_TABLES`, `RESULTS_XML_SUBMISSION.USER_SUBMISSION_DATA`), validated with **`RESULTS_FOR_COVER_VALIDATION.FOREST_COVER_VALIDATION`** (same rules as ESF/XML forest cover submissions: polygon area tolerance, average age/height, stems tolerances (`is_total_stems_in_tolerance`, `is_ws_stems_in_tolerance`, `is_total_ws_stems_in_tolerance`, `is_fg_stems_in_tolerance`), reserve, silviculture layer presence, non-mapped areas, layer species, forest health, milestones) whose messages come from the DB error reference (shown through `results.web.usr.xml-submission.error` "{0}." - full list in WebHelp "Error_Messages_Electronic_Submission"), then applied with `RESULTS_PROCESS_XML.PROCESS_FOREST_COVER`. Success: "Save successful." + if Exhibit A included "Map is being rendered, it may take 5 to 10 minutes before it is available" (`results.web.warning.save.success.exhibit.waiting`); Exhibit A spatial failure -> `results.web.error.exhibit.a.spatial.fail` "{0}".
Enablement: all edit buttons `getSaveEnabled()` = opening security for `RESULTS321OPENFORESTCOVEDITACTION/Save` (cached per licence). WebADE `RESULTS321OPENFORESTCOVEDITACTION/*` (33 button actions) -> UPD, DECL, APPR, ADMIN; view -> VIEW..ADMIN.

### F329 Forest Cover History (RESULTS329)
- JSP `results329ForestCoverHist.jsp` (tab = Forest Cover). `/results329ForestCoverHistAction`, `Results329ForestCoverHistAction`, `Results329ForestCoverHistForm`. Forwards `map` (-> RESULTS336 history map for the selected date), `readOnlyForestCover` (-> RESULTS321 for the selected date; index 0 = current).
- Grid ("N rows returned"): Date (`fc_date`), NP (ha) + NSR (ha) + IMM (ha) + Other (ha) = Total (`np`, `nsr`, `imm`, `other`, `total`), Map (Yes link -> `map` / No), Details link (when `history` not blank, else "No Details Available").
- DB: `RESULTS_329_FOREST_COVER_HIST.MAINLINE('GET')`. Read-only. "No records found." when empty.

### M325 Milestones (RESULTS325) - opening tab 7
- JSP `results325Milestones.jsp` (tombstone + tabs); popups `results325MilestonesCommentEditor.jsp` (`/results325MilestonesCommentEditorAction`, `Results325MilestonesCommentEditorAction`, `Results325MilestonesCommentEditorForm`), `results326AuthorizationConfirm.jsp` (`/results326AuthorizationConfirmAction`, `Results326AuthorizationConfirmAction`, form `results325MilestonesForm`), `getUndeclareReason.jsp`. `/results325MilestonesAction`, `Results325MilestonesAction`, `Results325MilestonesForm`, `Results325ButtonManager`.
- Purpose: declare / undeclare stocking-standard milestones (Post Harvest, Regeneration, Free Growing, No Regeneration Required...) per standards unit (SU).
- Default (Clear): BCeID users get their own client (name via `SIL_GET_CLIENT_NAME`), ministry users their org unit unless HQ.
- DB: `RESULTS_325_MILESTONES.MAINLINE` with `GET`, `SAVE_ITEM` (-> `CHANGE_ITEM`; plus `RESULTS_132_COMMENT_EDITOR` SAVE for new/changed milestone comments in the same transaction), `undeclare`. Business package `RESULTS_MILESTONES`.

Edit area (top form, the selected row; `saveBean.*`): "Compliance Date Indicator:" (`dataBean.p_compliance_date_ind`), SU (`standards_unit_id`), SU Area (`net_area`), Declaration Type (`silv_milestone`), Due Early (`due_early_date`), Due Late (`due_late_date`), **Declared Date (YYYY-MM-DD)** (`p_declared_date`, popCal; disabled when status RET), User ID (`declared_userid`), Cmt (`comment_ind`, link `showCommentsWindow(-1,false)` -> comment editor popup in edit mode), **DEP** (Declared to the Extent Practicable, `p_extent_feasible_declared_ind` radio Y/N, Free Growing only), Submission Date (`submission_date`); buttons **Save** / **Cancel** (disabled when status RET/AMG, no selected row (revision count blank) or no opening security for `RESULTS325MILESTONESACTION/Save`).
Grid ("N rows returned", "Page n of N"): SU, SU Area, Declaration Type, Due Early (date or `early_offset_years`), Due Late (date or `late_offset_years`), Declared Date, User ID, Cmt (Yes -> read-only comment popup), DEP (FG only), Submission Date; row buttons:
- **Update**: `showAuthorizeWindow(formNum)` - if no authorization token in session for (opening id, licence no, user id), opens popup **RESULTS326 Authorization Confirmation** ("I am authorized by the holder of the silviculture obligations to make this submission and I confirm that I have the appropriate professional designation to make this submission." buttons **Authorized** / **Not Authorized**); on Authorized (or token already present) submits `Authorized`, which stores the token in session and loads the row into the edit area. Enabled (`Results325ButtonManager.getUpdateIsEnabled`): status not RET/AMG; not (milestone FG or NR without forest cover - `update_fc_exist_ind = N`); opening status APP or FG; user is System Admin, Approval or Declaration; and opening security `Save`.
- **Undeclare**: opens `getUndeclareReason.jsp` ("RESULTS 325 - Milestone - Undeclare Reason", textarea 50x15 maxlength 1980, **Save**; if > 1980 chars confirm "The undeclare note exceeds the maximun of 1980 characters allowed.Press Ok to truncate the note or Cancel to edit the note" and truncates); non-blank reason is posted as `undeclareReason` with `Undeclare` -> `MAINLINE('undeclare')`, "Save successful.". Enabled: status not RET/AMG; status APP or FG; milestone declared; Declaration users only if they declared it or their client matches the opening client; user System Admin/Approval/Declaration; opening security.
Comment popup (`results325MilestonesCommentEditor.jsp`, "View Comments"): tab strip, one tab per existing comment (caption = comment date or "New Comment") each with a textarea; in edit mode **Save** and **Add New** (`ADD NEW`) buttons; comments are kept in the session milestone composite and written on milestone Save.
Server validation (Save): Declared Date required & format (`sil.error.usr.date.format.general`), <= today ("Declared Date must be less than or equal to Today's Date."), year range, Declaration user check (`results.web.error.user.declared_date.declared` "Declared Date can only be updated by the declared user, or user's default client matches the opening's client."), comment <= 2000 chars (`sil.error.usr.field.char.length` "{0} cannot exceed {1} characters."). PL/SQL: `results.web.usr.database.record.FGDeclDue` "Free Growing Milestone declaration date cannot be earlier than due date -- amendment required.", `results.web.usr.database.decl.fg.nr.fc` "Cannot declare {0} milestone for an SU without Forest Cover.", `results.web.usr.database.record.MilestoneNR` / `MilestoneRG` "Obligations cannot be modified because milestones have been declared.", `record.modified`. (Tech spec: Free Growing declaration disabled when the opening has a pending stocking-standard amendment or the user lacks forest-professional accreditation.)
WebADE: `RESULTS325MILESTONESACTION/Save|Update|Undeclare|Cancel|Authorized` -> DECL, APPR, ADMIN (UPD has view/edit per matrix); `RESULTS326AUTHORIZATIONCONFIRMACTION` (3 actions); `RESULTS325MILESTONESCOMMENTEDITORACTION` (3 actions).

## Projects, administration and reports

### P520 Projects Search (RESULTS520)
- JSP `results520ProjectsSearch.jsp`; `/results520ProjectsSearchAction`, `Results520ProjectsSearchAction`, `Results520ProjectsSearchForm` (`ProjectSearchBean`), `biz.project.ProjectSearchButtonManager`, `ProjectSearchFieldManager`, `ProjectSearchValidationManager`. Forwards: `Details` / `Add New` -> `/results525MaintainProjectAction.do`; `searchClient` -> SIL21; returns to `results105ActivitySearchAction` / `results317MntActRsltsAction` / `results525MaintainProjectAction` when used as a sub-search (then a **Select** button appears per row, except when the requestor is 525).
- Entry: menu Projects > Projects Search; Project Id magnifier on RESULTS317 and RESULTS525; RESULTS105.
- DB: `RESULTS_520_PROJECT_SEARCH.get` (dynamic SQL, **sorted by `p.silv_base_code, p.fiscal_year, o.org_unit_code, p.project_sequence`**). WebADE DB action `RESULTS_520_PROJECT_SEARCH`.

Criteria:
| Label | Property (`projectSearchBean.*`) | Control | Max | Source / rules |
|---|---|---|---|---|
| Project Id: | `searchProjectId` | text 13 | 13 | format `<base 2><fiscal yr 4><org code 3><seq 4>` e.g. PL2004DCR0001 (`ProjectIdValidator`: `results.web.error.usr.field.invalidProjectId` "Project Id must be at least 10 characters long and in the following format PL2004DCR####.", partial -> `results.web.error.usr.field.partialProjectId`); a full id overrides other criteria (warning `results.web.warning.projectSearch.ignoreOtherCriteria` "Full Project Id has been provided. All other search criteria will be ignored.") |
| Contractor: | `clientDisplayField.id` | text 8 + magnifier `searchClient` | 8 | client validated (SIL30) |
| Org Unit: | `orgUnitNum` | select (`extCode`/`extDescription`), `onchange="setSubmit('Select ORG')"` refilters Admin Zone | | `sil.lookup.districtOrgUnitCode` = `PKG_SIL_CODE_LISTS.GET_DISTRICT_ORG_UNIT_CODE` |
| Admin Zone: | `adminZone` | select | | filtered by org unit (`filterAdminZones`, `GET_ADMIN_ZONE_ORG`) |
| Date From / To (YYYY-MM-DD) + type | `dateFrom`, `dateTo`, `dateSearchType` | 2 dates + select START / COMPLETE / UPDATE ("Start", "Complete", "Update") | | valid dates, within allowed range, From <= To (`sil.error.usr.field.lessthanequal`) |
| Project Status: | `projectStatusCode` | select | | `results.lookup.projectStatus` = `GET_PROJECT_STATUS_CODE` |
| Project Type: | `projectTypeCode` | select | | silviculture base codes (`sil.lookup.baseCodes` = `PKG_SIL_CODE_LISTS.GET_SILV_BASE_CODE`) |
| Total Bid From / To: | `totalBidPriceFrom`, `totalBidPriceTo` | text 10 | 10 | numeric 0.0-9999999.99, 2 decimals; To >= From (`sil.error.usr.field.greaterthanOrEqual` "Total Bid Range To must be greater than or equal to Total Bid Range From") (range/decimal validators defined; registered set = date and required checks) |
Minimum criteria (`RequiredSearchFieldsValidator`): Project ID, or Client Number, or Org Unit plus one other criterion -> else `sil.error.usr.required` "Project ID, Client Number or Org Unit and one other search criteria is mandatory." Defaults: org unit of a district (`D`-level) user.
Buttons: **Search**, **Clear**, **Add New** (-> RESULTS525 blank; enabled by WebADE `RESULTS520PROJECTSSEARCHACTION/Add New`), Back.
Results ("N rows returned"; no paging): Project ID (`searchProjectId`), Location (`projectLocation`), Admin Zone, Start Date, Completion Date, Project Status (`projectStatusCode`), Contractor (`clientName`), Total Bid (`totalBidPrice`); row **Details** (-> RESULTS525; WebADE `/Details`) and **Select** (sub-search return; `/Select`). Licensee users may only pick their own client (`processClientSearchResults`: ministry or project-update users may pick any). Roles: PVIEW/PUPD + main roles per matrix.

### P521 Opening Projects (RESULTS521) - opening tab 5
- JSP `results521OpeningProjects.jsp` (tombstone + tabs); `/results521OpeningProjectsAction`, `Results521OpeningProjectsAction`, `Results521OpeningProjectsForm` (`OpeningQuery`), `OpeningProjectsValidationManager` (Go: opening number (required, partial allowed), Opening Id integer, minimum criteria `results.web.tombstone.minimum.criteria`, client). Forward `Details` -> RESULTS525.
- DB: `RESULTS_521_OPENING_PROJ_LIST.get` / `get_list` (WebADE DB action `RESULTS_521_OPENING_PROJ_LIST`).
- Grid (read-only, "N rows returned"): Project ID, Location, Admin Zone, Start Date, Completion Date, Project Status, Contractor, Total Bid; row **Details** -> RESULTS525. "No records found." when none.

### P525 Maintain Project (RESULTS525)
- JSP `results525MaintainProject.jsp`; `/results525MaintainProjectAction`, `Results525MaintainProjectAction`, `Results525MaintainProjectForm` (`ProjectBean`, `ActivityBean`), `biz.project.ProjectManager` (session), `MaintainProjectsButtonManager`, `MaintainProjectsFieldManager`, `MaintainProjectsValidationManager`. Forwards: `searchProjectId` -> RESULTS520, `searchClient` -> SIL21, `Details` -> RESULTS317 (activity), `Add Activity` -> RESULTS105 Activity Search (select ATUs to attach), `Comment` -> RESULTS131 (project comments).
- Entry: menu Projects > Maintain Project; 520/521 Details/Add New.
- DB: `RESULTS_525_MAINTAIN_PROJECTS` `get`, `SAVE`, `save_item` (activity unit bid price), `remove` (project), `remove_item` (detach activity). WebADE DB-level actions `RESULTS_525_MAINTAIN_PROJECTS.*`. Concurrency: `results.web.usr.database.record.modified2`. Not found: `results.web.usr.database.no.records.found` "Project ID not found in RESULTS."

Form 0: Project ID (`projectBean.searchProjectId`, text 13, magnifier `searchProjectId`) + **Go**.
Project form:
| Label | Property | Control | Req | Max | Rules |
|---|---|---|---|---|---|
| Map View (button) | | `openMapView(mapview-url + mapViewParams)` | | | enabled by `getEnableMapView()` |
| Project Id: | `fieldManager.projectParseId` (base+fiscal year+org code, read-only) + `projectBean.projectSequence` | text 10 disabled + text 4 | Y (sequence) | 4 | sequence alphanumeric (`AlphaNumericValidator` "Project Number portion of Project ID": `sil.error.usr.field.notAlphaNumeric` "{0} must be alpha numeric [A-Z, 0-9]") |
| Org Unit: | `orgUnitNum` | select, `onchange="selectORG('Select ORG',...)"` | Y | | `GET_DISTRICT_ORG_UNIT_CODE`; editable only for new projects |
| Project Type: | `silvBaseCode` | select | Y | | base codes; editable only for new projects |
| Admin Zone: | `adminZone` | select | | | filtered by org unit |
| Location: | `projectLocation` | text 30 | | 30 | |
| Contractor: | `clientDisplayField.id` | text 10 + magnifier | cond. | 10 | client name shown; required for certain statuses (`ClientNumValidator` -> "Contractor is mandatory.") |
| Project Status: | `projectStatusCode` | select | | | `GET_PROJECT_STATUS_CODE`; `StatusCodeValidator`: `results.web.error.project.status.notActiveComplete` "There are no Activities associated with this project so project status cannot be Active or Complete.", `...notPlannedActive` "All associated Activities have a Completion Date so project status cannot be Planned or Active.", `...notPlanned` "One or more associated Activities has a Completion Date so project status cannot be Planned.", `...notCompleteCancelled` "One or more Activity does NOT have a completion date so project status cannot be Complete or Cancelled." |
| Viewing Date: (YYYY-MM-DD) | `viewDate` | date | | | valid, in range, <= Start Date |
| Start Date: (YYYY-MM-DD) | `startDate` | date | Y | | valid, in range |
| Contract Coordinator: | `coordinatorUserId` | text 30 | | 30 | |
| Completion Date: | `completionDate` | text | | | read-only (derived) |
| Unit Bid Code: | `unitBidCode` | select | Y | | `GET_UNIT_BID_CODE`; per-tree contracts require per-tree bid price on planting stock (`results.web.error.project.unitBidPriceInvalid` "Per Tree Bid Price must be entered on the Planting Stock screen for Per Tree Contracts.") |
| Crew Hire Code: | `crewHireCode` | select | | | `GET_CREW_CONTRACT_HIRE_CODE` |
| Avg Unit Cost / Avg Unit Bid Price | `fieldManager.avgUnitCostBidPrice*` | text | | | read-only; label switches to "Avg Unit Bid Price" when a unit bid price exists |
| Total Planned On-Site Cost / Total Actual On-Site Cost | `fieldManager.totalOnSiteCost*` | text | | | read-only; "Actual" when actual cost exists |
| Completed: Area (ha) / Trees / Plots | `completedArea`, `completedTrees`, `completedPlots` | text | | | read-only |
| Remaining: Area (ha) / Trees / Plots | `remainingArea`, `remainingTrees`, `remainingPlots` | text | | | read-only |
| Total Bid Price: | `totalBidPrice` | text | | | read-only |
| Total Overhead Cost: | `totalOverheadCost` | text 10 | | 10 | 0.0-9999999.99, 2 decimals |
| Project Comments: | `buttonManager.commentLabel` | link `setSubmitTarget('Comment','Content')` -> RESULTS131 | | | |
Buttons: **Save** (`SAVE`; "Save successful."), **Add New** (clear for new project; disabled for `RESULTS_PROJECT_VIEW` users), **Delete** (confirm "Do you wish to delete this Project?"; only when the project has no activities; `remove`), **Add Activity** (-> RESULTS105 to pick activities; only for saved projects).
Project Units: edit row (selected activity: Unit ID, Opening, Activity ATU/Base/Tech/Method, Admin Zone, Area, **Unit Bid Price** (`activityBean.unitBidPrice`, text 10, 0.0-9999999.99, 2 decimals - validators on `Save Update`), Completion Date, Actual Cost; buttons **Save** (`Save Update` -> `save_item`) and **Cancel**), and the activity list ("N rows returned"): Unit ID (`projectUnitId`), Opening (`openingMapSheet`), Activity: ATU (`activityUnitId`), Base, Tech, Method, Admin Zone (`distAdminZone`), Area (`treatmentAmount`), Unit Bid Price, Completion Date, Actual Cost; row **Details** (-> RESULTS317), **Update** (load into edit row), **Remove** (detach; if the activity has a completion date confirm "This Activity has results entered.  Do you still wish to remove it from the Project?"; `remove_item`).
Enablement (`MaintainProjectsButtonManager`): every button requires WebADE `RESULTS525MAINTAINPROJECTACTION/<button>` and `getUserPermission()` = System Admin, or district jurisdiction over the project org unit (district-level users only their district), or user has a client number; plus button-specific state (above). Validation on `Save`: client, Org Unit, Project Type, sequence, Viewing/Start date format & range, view <= start, overhead cost, status, unit bid code, project id (`searchProjectId` required/format when Go).

### AD510 Activity Maintenance (RESULTS510) - Admin > Activity Codes
- JSP `results510ActivityMaint.jsp`; `/results510ActivityMaintAction`, `Results510ActivityMaintAction`, `Results510ActivityMaintForm`, `Results510FieldManager`.
- Purpose: maintain the base/technique/method cross-reference with unit of measure and estimated unit cost (`SILV_ACTIVITY_XREF`).
- Criteria: Base (`dataBean.p_silv_base_code`, select `GET_SILV_BASE_CODE`, required on Go: "Base is mandatory."), Technique (`p_silv_technique_code`, select `GET_SILV_TECHNIQUE_CODE`); **Go**.
- Edit row (`saveBean.*`): Base, Technique, Method (`p_silv_method_code`, `GET_SILV_METHOD_CODE`), UOM (`p_silv_activity_measure_code`, `GET_SILV_ACT_MEASURE_CODE`) - selects disabled when editing an existing xref (`getSaveEnable`: xref id blank = new); Unit Cost (`p_estimated_unit_cost`, text 10, required "Estimated Unit Cost is mandatory.", 0.0-99999999.99); Description (read-only); **Save** / **Cancel**.
- List ("N rows returned", "Page n of N"): Base, Technique, Method, UOM, Unit Cost, Description, row **Update**.
- Validation (Save): Base and UOM required; Method requires Technique (`sil.error.usr.mandatory` "{0} must be entered when {1} is {2}." -> "Technique must be entered when Method is entered."); expired codes; PL/SQL duplicate `results.web.usr.database.record.duplicate.combo` "This Base, Technique and Method combination already exists.", `record.modified2`.
- DB: `RESULTS_510_ACTIVITY_MAINT.mainline` (`GET`, `SAVE` -> ADD/CHANGE). WebADE `RESULTS510ACTIVITYMAINTACTION` (15 actions) -> ADMIN only for update actions (see matrix).

### AD515 District Options (RESULTS515) - Admin > District Options
- JSP `results515DistrictOptions.jsp`; `/results515DistrictOptionsAction`, `Results515DistrictOptionsAction`, `Results515DistrictOptionsForm`, `biz.DistrictOptions`, `OracleDistrictOptionsManager` / `DistrictOptionsManager`.
- Fields: District (`searchOrgUnitNo`, select `results.lookup.orgUnitFiltered` = `GET_ORG_UNIT_FILTERED`; enabled only for System Admin or users with more than one org unit, otherwise fixed to own district), **Go**; Autogenerate Opening Numbers (`districtOptions.openingNoGenerate`, checkbox), District Inbox Email (`districtOptions.inboxNotifierEmail`, text 30, max 128) - address notified of new district inbox items; **Save** (enabled once a district is loaded).
- Validation: Go/Save District required ("District is mandatory."); Save: district changed since Go -> `results.web.error.user.keychanged.generic` "Key fields have changed. Please reselect data."; e-mail must contain exactly one "@" and none of `!^%#$&*|{}:;/~`"'` -> `results.web.error.invalidEmailFormat` "The email address entered is invalid.  Please ensure invalid characters are not in entry. (i.e. !#$%^&*|)".
- DB: `RESULTS_DISTRICT_OPTIONS.MAINLINE` (`get`, `save` -> `add`/`change`/`remove`). WebADE `RESULTS515DISTRICTOPTIONSACTION` (3 actions).

### AD530 Treatment Regime List (RESULTS530) - Admin > Treatment Regimes
- JSP `results530TreatmentRegime.jsp`; `/results530TreatmentRegimeAction`, `Results530TreatmentRegimeAction`, `Results530TreatmentRegimeForm`, `biz.treatmentregime.TreatmentRegimeManager`, `TreatmentRegimeListButtonManager`, `TreatmentRegimeListFieldManager`, `TreatmentRegimeListValidationManager`. Forward `Details` -> RESULTS531; `searchBgc` -> SIL52 BGC search.
- Entry: Admin menu; RESULTS315 "Copy Regime" (requestor 315: list then Details -> 531 in "copy to opening" mode).
- Criteria: Org Unit (`dataBean.orgUnitNum`, select `GET_DISTRICT_ORG_UNIT_CODE`, required on Go) + **Go**.
- Edit area: ID (read-only), Name (`treatmentRegime.treatmentRegimeName`, text 30, required on Save; disabled per field manager), BEC fields container (`resultsTags:becFieldsContainer` / BEC control: BGC Zone, Subzone, Variant, Phase, Site Series, Site Series Phase, Seral; validated by `BecValidatorSet`: `results.error.usr.bgc.partial.entry` "The BGC data must be entered in a left to right fashion.", `results.web.error.invalid.value` "Invalid {0}."), **Save** / **Cancel**.
- List ("N rows returned"): ID, Name, BGC Zone, Sub Zone, Variant, Phase, Site Series, Site Series Phase, Seral; row **Details** (-> 531), **Update** (load into edit area), **Delete** (confirm "Do you wish to delete this treatment regime?").
- Enablement: Save/Update/Delete require WebADE action, ministry user and (System Admin or district jurisdiction over the org unit); Cancel requires org unit selected, not in copy mode, ministry user.
- DB: `RESULTS_530_TREATMENT_REGIME` `get`, `SAVE`, `remove` (WebADE DB actions `RESULTS_530_TREATMENT_REGIME.GET|SAVE|REMOVE`).

### AD531 Treatment Regime Details (RESULTS531)
- JSP `results531TreatmentRegimeDetails.jsp`; `/results531TreatmentRegimeDetailsAction`, `Results531TreatmentRegimeDetailsAction`, `Results531TreatmentRegimeDetailsForm`, `TreatmentRegimeDetailsButtonManager`, `TreatmentRegimeDetailsFieldManager`, `TreatmentRegimeDetailsValidationManager`. Forwards `Delete` (back to 530), `Copy` (back to 315 after copying).
- Header (read-only): Org Unit (`orgUnitDesc`), Opening ID (copy mode), Regime ID, Disturbance Start Date, Regime Name, Disturbance Completion Date, BGC Zone, Subzone, Variant, Phase, Site Series, Site Series Phase, Seral; **Delete** regime (confirm; only in maintenance mode, ministry user, permission).
- **Maintenance mode** (no opening id): activity edit row - Offset (`activityStartOffsetYears`, text 2, required integer -9..99), Base (required; `queueFilter('filterOnBase')`), Tech, Method (filtered via `SilvBaseTechMethFundFilterTag`), Objective 1/2/3 (selects `GET_SILV_OBJECTIVE_CD`, unique - "Objective Codes must have unique entries."), **Save** / **Cancel**; duplicate activity -> "Activity must have unique entries." (`sil.error.usr.field.duplicateEntries`); expired codes.
- **Copy mode** (opened from 315 with an opening): Over-ride Activation Date (YYYY-MM-DD) (`overrideActivationDate`, popCal; valid date <= today; mandatory when the opening has no disturbance dates: `results.web.error.usr.regime.date.error` "Over-ride Activation Date is Mandatory if no Disturbance Dates exist for the opening."), **Recalculate Plan. Date** (`Date`; "Plan. Date(s) have been recalculated."), **Copy Regime Activities** (`Copy` -> `RESULTS_531_TRMT_REG_ACT.copy` creates planned ATUs on the opening; "Copy successful."; if activation date differs from the one last used to recalculate: `results.web.error.usr.regime.copy.error` "Your Over-ride Activation Date does not match the last date used to recalculate Planned Dates.<br>Please recalculate the Planned Dates again before copying the regime.").
- Activity grid: Offset, Base, Tech, Method, Objective (1/2/3 joined), Plan. Date, Unit Cost; in maintenance mode row **Update** and **Delete** (confirm; `remove_item`).
- DB: `RESULTS_531_TRMT_REG_ACT` `get`, `SAVE`, `copy`, `remove`, `remove_item` (WebADE DB actions `RESULTS_531_TRMT_REG_ACT.GET|SAVE|COPY|REMOVE_ITEM`).

### R Reports and printables

#### In-application printables / exports
| Where | What | Mechanism |
|---|---|---|
| RESULTS301 "Opening Summary Report" link / `Summary Report` action | Opening Details report (JCRS RLSTCore01, location `JCRS/RESULTS/Reports/opening_summary_4`) for the current opening | redirect to `results.opening.summary.report.url` (deploy token) + `&p_opening_id=<id>&p_dist_num=<admin district>` in a new window |
| RESULTS335 / 336 / 337 / 342 | Printer-friendly map pages | `?mode=printer` page + "Click to Print This Page" (`window.print()`) |
| RESULTS312 amendment request | report link to amendment status (see stocking standards section) | |
| Menu Reports > JCRS Reports | JasperReports Server folder `/JCRS/RESULTS/Reports` | `window.open(jcrs-report-url + "&folderUri=/JCRS/RESULTS/Reports")` |
No CSV/Excel export exists inside the RESULTS screens themselves; all extracts are JCRS reports. `RESULTS701REPORTACTION` / `RESULTS_701_REPORT` package and `sil.struts.ReportSubmissionAction` (batch report with e-mail, message `sil.web.error.usr.batch.email` "Email address must be entered for the batch report option.") exist but are **not mapped** in struts-config (legacy CRS reporting). `RSLT_REPORT_PACKAGE` / `RESULTS_REPORT_PACKAGE` are the DB packages behind several JCRS reports.

#### JCRS reports (external JasperReports, launched from the Reports menu; not part of the RESULTS web app, listed for completeness)
| Report | Output | Jasper location | Package | Input controls ((req) = required) |
|---|---|---|---|---|
| RLSTActivity02 - Silviculture Five Year Planning Report | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_5_YR_PLANNING.rpt |  | Org Unit (req); Admin Zone (req); Client number; Management Unit (req); Opening Category (req); Silviculture Base Code (req); Funding Source (req); Planned Fiscal Start Date From (req); Format (req) |
| RLSTCore01-Opening Details_Report | PDF/HTML | JCRS/RESULTS/Reports/opening_summary_4 | Noted in each Report Subsection below | Opening Id; Mapsheet Grid; Mapsheet Letter; Mapsheet Square; Opening Number Start; Opening Number End; Forest File Id; Cut Block Id; Cut Permit Id; Timbermark; Client Number; Client Location; Licensee Opening Id; Opening Category; Changes from Date-From (YYYY-MM-DD); Changes from Date-To (YYYY-MM-DD); Org Unit (req); Include Comments Ind (req); Include Map Image Ind (req); Include ATU Details Ind (req) |
| RLSTCore05-Achievement of Ministry Free Growing Obligations Under Forest Stand Management Fund | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_RSLT_FG_OBLIG.rpt |  | Org Unit (req); Disturbance Start Date From (YYYY-MM-DD); Disturbance Start Date To (YYYY-MM-DD) |
| RLSTCore07-RESULTS FDP and FSP Stocking Standards Report | PDF/HTML | JCRS/RESULTS/Reports/RDD009-PDF | rslt_report_package | Org Unit (req); Client Number; FSP ID; FSP Amendment Number; Standards Regime Status; Zone; Subzone; Include Comments Ind; Default District Standards Ind; Order by Data by (req) |
| RSLTActivity01 - Silviculture Five Year Complete Report | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_5_YR_COMPLETE.rpt |  | Org Unit (req); Admin Zone (req); Client number; Management Unit (req); Opening Category (req); Silviculture Base Code (req); Funding Source (req); Completion Fiscal Start Date From (req); Format (req) |
| RSLTActivity03 - Recipient Silviculture Accomplishment in RESULTS | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_REC_SIL_ACC.rpt |  | Org Unit (req); Inter Agency Number; Completion Date: From (YYYY-MM-DD); Completion Date: To (YYYY-MM-DD); Funding Source (req); Silv. Base Code (req); Submission Date: From (YYYY-MM-DD); Submission Date: To (YYYY-MM-DD) |
| RSLTCore02-Changes in the Not Satisfactorily Restored (NRS) to Crown Land | PDF/HTML | JCRS/RESULTS/Reports/CI04 |  | Org Unit (req); GEO District Unit; BCTS Org Unit; Management Unit; Client Number; License Number; Land Status From Date (YYYY-MM-DD) (req); Land Status To Date (YYYY-MM-DD) (req) |
| RSLTCore03-% Permanent Access Structures - Summary Report | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_RSLT_PAS_SUMMARY.rpt |  | Disturbance Start Date From (YYYY-MM-DD) (req); Disturbance Start Date To (YYYY-MM-DD) (req) |
| RSLTCore04-% Permanent Access Structures | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_RSLT_PAS_OPENING.rpt |  | Org Unit (req); TSO (req); Management Unit (req); Client Number; Client Location; Opening Category Multi; Licence No; Cutting Permit; Timber Mark; BEC Zone; BEC Sub Zone; Actual PAS >= (req); Disturbance Start Date From (YYYY-MM-DD); Disturbance Start Date To (YYYY-MM-DD); Update TimeStamp From (YYYY-MM-DD); Update TimeStamp To (YYYY-MM-DD); Format (req) |
| RSLTCore06-Wildlife Tree Retention1 | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_RSLT_WLDLF_TREE_RTN1A.rpt |  | Org Unit (req); TSO (req); Client Number; Client Location; Opening Category (req); Management Unit (req); Licence No; Disturbance Start Date From (YYYY-MM-DD); Disturbance Start Date To (YYYY-MM-DD); Wildlife % Tolerance <=; Format (req) |
| RSLTExtract01 - CSV - Opening Report | CSV | JCRS/RESULTS/Reports/RDD001 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd001_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Disturbance End From Date (YYYY-MM-DD); Disturbance End To Date (YYYY-MM-DD); Opening When Updated From Date (YYYY-MM-DD); Opening When Updated To Date (YYYY-MM-DD) |
| RSLTExtract02 - CSV-Standards Units and Milestones Report | CSV | JCRS/RESULTS/Reports/RDD002 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd002_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Standards Unit Type; Milestone Type (req); Declared_Ind; Milestone Due From Date (YYYY-MM-DD); Milestone Due To Date (YYYY-MM-DD); Declared From Date (YYYY-MM-DD); Declared To Date (YYYY-MM-DD); Received/Submitted From Date (YYYY-MM-DD); Received/Submitted To Dat |
| RSLTExtract03 - CSV - Disturbance Report | CSV | JCRS/RESULTS/Reports/RDD003 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd003_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Silviculture System Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Disturbance End From Date (YYYY-MM-DD); Disturbance End To Date (YYYY-MM-DD); Disturbance Multi |
| RSLTExtract04 - CSV - Activity Report | CSV | JCRS/RESULTS/Reports/RDD004 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd004_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Silv Base Multi; Silv Technique Multi; Silv Method Multi; Silv Fund Source Multi; Interagency Number; Activity Type (req); Planned Activity From Date (YYYY-MM-DD); Planned Activity To Date (YYYY-MM-DD); Completed Activity From Date (YYYY-MM-DD); Completed Activit |
| RSLTExtract05 - CSV - Planting Report | CSV | JCRS/RESULTS/Reports/RDD005 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd005_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Silv Technique PL Multi; Silv Fund Source Multi; Interagency Number; Activity Type (req); Completed Activity From Date (YYYY-MM-DD); Completed Activity To Date (YYYY-MM-DD); Planted Species Multi; Lot Number; Genetic Class Multi; Superior Providence Ind |
| RSLTExtract06 - CSV - Forest Cover Inventory Report | CSV | JCRS/RESULTS/Reports/RDD006 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd006_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Stocking Status Multi; Stocking Type Multi; Reserve Multi; Reserve Objective Multi; Site Index; Site Index Operator (req); Site Index Value; Stand Structure; Inv Layer (req); Total Stems Per HA Operator (req); Total Stems Per Hectare; Species 1; Species 1 Operato |
| RSLTExtract07-CSV-Forest Cover Silviculture Report1 | CSV | JCRS/RESULTS/Reports/RDD007 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd007_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Stocking Status Multi; Stocking Type Multi; Reserve Multi; Reserve Objective Multi; Site Index; Site Index Operator (req); Site Index Value; Stand Structure; Silviculture Layer (req); Well Spaced Stems Per HA Operator (req); Well Spaced Stems Per HA; Species 1; S |
| RSLTExtract08-CSV-Forest Cover Tree Species Report1 | CSV | JCRS/RESULTS/Reports/RDD008 | sqrl.sqrl_rslt_rpt_pkg.rsltrpt_rdd008_jr | Org Unit Multi (req); Geo District Unit Multi; Opening Category Multi; Opening Status Multi; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Management Unit Multi; Include all associated Timber Supply Blocks Ind; License Number; Client Number; File Type Multi; Zone Multi; Subzone Multi; Variant Multi; Stocking Status Multi; Stocking Type Multi; Reserve Multi; Reserve Objective Multi; Site Index; Site Index Operator (req); Site Index Value |
| RSLTExtract09-CSV-RESULTS FDP and FSP Stocking Standards Report1 | CSV | JCRS/RESULTS/Reports/RDD009-CSV | rslt_report_package | Org Unit (req); Client Number; FSP ID; FSP Amendment Number; Standards REgime Status; Zone; Subzone; Include Comments Ind; Default District Standards Ind; Order by Data by (req) |
| RSLTExtract10-CSV-Milestone Report1 | CSV | JCRS/RESULTS/Reports/RDD011 | rslt_report_package | Org Unit (req); Geo District Unit; Client Number; License Number; Management Unit; Opening Category; Opening Status; Zone Multi; Subzone Multi; Variant Multi (req); Silv Milestone Type Multi (req); Declared Ind; Milestone Due From Date (YYYY-MM-DD); Milestone Due To Date (YYYY-MM-DD); Declared From Date (YYYY-MM-DD); Declared To Date (YYYY-MM-DD); Received/Submitted From Date (YYYY-MM-DD); Received/Submitted To Date (YYYY-MM-DD0; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD) |
| RSLTExtract11-CSV-Regeneration/Free Growing Assessment Report1 | CSV | JCRS/RESULTS/Reports/ISSAWM01_CSV | rslt_report_package | Silv Milestone Type (req); Org Unit (req); Geo District Unit; Client Number; License Number; Management Unit; Opening Status; Opening Category Multi; Zone Multi; Subzone Multi; Variant Multi; Declared Ind; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Disturbance End From Date (YYYY-MM-DD); Disturbance End To Date (YYYY-MM-DD); Milestone Due From Date (YYYY-MM-DD); Milestone Due To Date (YYYY-MM-DD); Declared From Date (YYYY-MM-DD); Declared To Date (YYYY-MM-DD); Received/Submitted From Date (YYYY-MM-DD); Received/Submitted To Date (YYYY-MM-DD) |
| RSLTExtract12-CSV-Stocking Standards Unit Modifications Summary Report | CSV | JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_SUMMARY_CSV.rpt | N/A | Org Unit (req); Client Number; Client Location; Opening Id; Opening Category (req); Licence No; Cutting Permit; Event Code (req); Event Date From (YYYY-MM-DD) (req); Event Date To (YYYY-MM-DD) (req); Include Comments (req) |
| RSLTExtract13-CSV-Stocking Standards Unit Modifications Detail Report | CSV | JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_DETAIL_CSV.rpt | rsltrpt_ssu_mod_detail_pkg | Org Unit (req); Client Number; Client Location; Opening Id; Opening Category (req); Opening Status (req); Licence No; Cutting Permit; Event Code (req); Event Date From (YYYY-MM-DD) (req); Event Date To (YYYY-MM-DD) (req) |
| RSLTExtract14-CSV-% Permanent Access Structures - Opening Report | CSV | JCRS/RESULTS/Reports/RSLTRPT_RSLT_PAS_OPENING_CSV.rpt | rslt_report_package | Org Unit (req); TSO (req); Management Unit (req); Client Number; Client Location; Opening Category Multi; Licence No; Cutting Permit; Timber Mark; BEC Zone; BEC Sub Zone; Actual PAS >= (req); Disturbance Start Date From (YYYY-MM-DD); Disturbance Start Date To (YYYY-MM-DD); Update Timestamp From (YYYY-MM-DD); Update Timestamp To (YYYY-MM-DD) |
| RSLTExtract15-CSV-Wildlife Tree Retention | CSV | JCRS/RESULTS/Reports/RSLTRPT_RSLT_WLDLF_TREE_RTN1A_CSV.rpt | rsltrpt_report_package | Org Unit (req); TSO (req); Client Number; Client Location; Opening Category (req); Management Unit (req); Licence No; Disturbance End Date From: (YYYY-MM-DD); Disturbance End Date To: (YYYY-MM-DD); Wildlife % Tolerance <= |
| RSLTExtract16-CSV-Recipient Silviculture Accomplishments in RESULTS | CSV | JCRS/RESULTS/Reports/RSLTRPT_REC_SIL_ACC_CSV.rpt | RSLT_REPORT_PACKAGE | Org Unit (req); Inter Agency Number; Completion Date: From (YYYY-MM-DD); Completion Date: To (YYYY-MM-DD); Funding Source (req); Silv. Base Code (req); Submission Date: From (YYYY-MM-DD); Submission Date: To (YYYY-MM-DD) |
| RSLTMilestone01-Regeneration/Free Growing Report | PDF/HTML | JCRS/RESULTS/Reports/ISSAWM01 |  | Org Unit (req); Client Name; Client Number; Client Location; Forest File; Opening Category; Due Start Date (YYYY-MM-DD); Due End Date (YYYY-MM-DD); Declared Ind; Received Start Date (YYYY-MM-DD); Received End Date (YYYY-MM-DD); Silv Milestone Type (req) |
| RSLTMilestone02-Regeneration/Free Growing Assessment Report | PDF/HTML | JCRS/RESULTS/Reports/ISSAWM01_PDF |  | Silv Milestone Type (req); Org Unit; Geo District Unit; Client Number; License Number; Management Unit; Opening Status; Opening Category Multi; Zone Multi; Subzone Multi; Variant Multi; Declared Ind; Disturbance Start From Date (YYYY-MM-DD); Disturbance Start To Date (YYYY-MM-DD); Disturbance End From Date (YYYY-MM-DD); Disturbance End From Date (YYYY-MM-DD); Milestone Due From Date (YYYY-MM-DD); Milestone Due To Date (YYYY-MM-DD); Declared From Date (YYYY-MM-DD); Declared To Date (YYYY-MM-DD); Received/Submitted From Date (YYYY-MM-DD); Received/Submitted To Date (YYYY-MM-DD) |
| RSLTSU01-Stocking Standards Unit Modifications Summary Report | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_SUMMARY.rpt |  | Org Unit (req); Client Number; Client Location; Opening Id; Opening Category (req); Opening Status (req); Licence No; Cutting Permit; Event Code (req); Event Date From (req); Event Date To (req); Include Comments (req) |
| RSLTSU02-Stocking Standards Unit Modifications Detila Report | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_SSU_MOD_DETAIL.rpt |  | Org Unit (req); Client Number; Client Location; Opening Id; Opening Category (req); Opening Status (req); Licence No; Cutting Permit; Event Code (req); Event Date From (req); Event Date To (req) |
| RSLTSU03-Amendment Status Report (and Variance Status Report) | PDF/HTML | JCRS/RESULTS/Reports/RSLTRPT_RSLT_AMEND_STATUS.rpt |  | Org Unit (req); TSO (req); Client Number; Client Location; Opening Id; Opening Category (req); Licence No; Cutting Permit; Status (req); Amendment Submitted Date From (YYYY-MM-DD); Amendment Submitted Date To (YYYY-MM-DD); Amendment Approved Date From (YYYY-MM-DD); Amendment Approved Date To (YYYY-MM-DD) |

Older CRS (Crystal) reports documented in the tech specs (superseded by the JCRS list): RESULTSR001 % Permanent Access Structures - Opening, R002 PAS Summary (KOI), R003 Achievement of Ministry Free Growing Obligations under FSMF, R004 Changes in NSR Crown Land, R005 Regeneration Delay, R006 Wildlife Tree Retention, R007 Detailed Amendment Status (& Variance), R008 Free Growing Risk Assessment, R011 Recipient Silviculture Accomplishments, RACAM01-04 project/five-year planning reports, species monitoring R012 Billed Volume Based, R013 Previous Leading Species, R014 Planting by Species, R015 Regenerated Forest Cover (each with a CRSnnn parameter screen).

#### Batch with UI impact
`RESULTS_601_BATCH_SCRIPT` (tech spec "Admin - RESULTS601 - Overdue Items Batch Script") flags overdue regeneration / free-growing obligations (drives the "Regeneration Overdue" / "Free Growing Overdue" values on RESULTS301) and inbox overdue items; `RESULTSBATCHACTION` is the only WebADE action with `PRIVILEGED_IND='Y'` (System Admin only) and has no struts mapping (batch entry point).

### Dead / unreferenced artifacts (do not port unless confirmed)
- Struts mappings whose JSP does not exist: `/resultsDashboardAction`, `/resultsDisplayImageAction` (`resultsDashboard.jsp`), `/sil53ManagementUnitSearch`, `/sil54NurserySearch`, `/sil55RequestKeySearch` (JSPs missing), `/sil98DefaultClientLocationAction` and `/sil99UserOrgDefaultAction` (JSPs missing; menu item commented out; `enable-default-client-location=false`), `/dummyAction` (`dummy.jsp`).
- Action/Form classes not mapped: `ResultsOpeningsIndexAction`/`ResultsOpeningsTopAction` (+forms, used only by the legacy `resultsOpeningsIndex.jsp` frameset), `Sil25ResearchProjSrch*`, `Sil56OpeningTenureSearch*`, `Sil60BgcMaintenance*`, `Sil60BgcMaintDetails*`, `Sil98aDefaultClientLocationAdmin*`, `SilSampleSubSearch*`, `BECContainerForm`. (`Sil21ClientSearchAction`, `Sil35SilvSysSrchAction`, `Sil52BgcSearchAction`, `Sil56OpenTenSrchAction`, `Sil67ActivityCodeSearchAction` are used indirectly through `SilAdapterAction`.)
- JSPs referenced nowhere in code: `getAmalgamationRejectReason.jsp`, `mapHeader.jsp`, `results310Tabs.jsp`, `sessionExpired.jsp` (welcome page handles expiry instead); `multiClientSelection.jsp` is referenced only from `web.xml` (WebADE context switch); `securityError.htm` / `unavailable.htm` only via global forwards.
- WebADE actions without code: `FORESTCOVERTESTACTION/*`, `RESULTS610EVENTTRACKINGHIST*`, `RESULTSOPENINGSINDEX*`, `administerServices`.

## Appendix A. Server-side validator catalogue

Reusable validators referenced by the screens (class -> message keys it can raise, with bundle text from `ApplicationResources.properties`). Screen sections list which validators are registered for which button (`addValidator("<userAction>", ...)`).

| Validator | Messages |
|---|---|
| `DataTypeValidator` (results/data/validators) |  |
| `DateLessThanGreaterThanValidator` (results/data/validators) |  |
| `LongLimitsValidator` (results/data/validators) | `sil.error.usr.numeric.type`: {0} must be numeric.<br>`sil.error.usr.field.range`: {0} field must be in the range [{1},{2}].<br>`sil.error.usr.required`: {0} is mandatory. |
| `ProjectIdValidator` (results/data/validators) | `results.web.error.usr.field.invalidProjectId`: Project Id must be at least 10 characters long and in the following format PL2004DCR####.<br>`results.web.error.usr.field.partialProjectId`: Only partial piece of the project id provided. Please provide completed sections of project id for a search.<br>`results.web.error.usr.char.type`: {0} must be alpha [A-Z, a-z]<br>`sil.error.usr.numeric.type`: {0} must be numeric.<br>`sil.error.usr.field.notAlphaNumeric`: {0} must be alpha numeric [A-Z, 0-9] |
| `ResultsDateYearValidator` (results/data/validators) | `sil.error.usr.field.range`: {0} field must be in the range [{1},{2}]. |
| `TombstoneValidatorSet` (results/data/validators) | `results.web.tombstone.minimum.criteria`: Minimum criteria must be one of: Opening; Opening Id; Timber Mark/Cut Block; Licensee Opening ID/Client Number/Location; or Licence No/Cut Block. Please provide at least minimum criteria. |
| `ANDFieldValidator` (sil/common/validators) | `sil.error.usr.field.and`: If either {0} or {1} are entered they both must contain values.<br>`sil.error.usr.required.field.multi`: {0} are required entries. |
| `AbstractFieldValidator` (sil/common/validators) | `sil.error.usr.required.field`: (no text) |
| `AlphaNumericValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.field.notAlphaNumeric`: {0} must be alpha numeric [A-Z, 0-9] |
| `BatchDeliveryValidator` (sil/common/validators) |  |
| `BecValidatorSet` (sil/common/validators) | `results.error.usr.bgc.partial.entry`: The BGC data must be entered in a left to right fashion.<br>`results.web.error.invalid.value`: Invalid {0}.<br>`sil.web.exception.trace`: System Exception\n{0} {1}. |
| `CodeExpiryValidator` (sil/common/validators) | `sil.web.error.usr.code-expired`: {0} is an expired code, please pick a non-expired code. |
| `CodeListValidation` (sil/common/validators) |  |
| `DBFieldValidator` (sil/common/validators) | `sil.usr.field.code.invalid`: (no text)<br>`sil.usr.field.entryNotFound`: (no text)<br>`sil.error.usr.field.entryNotFound`: {0} entry does not exist.<br>`sil.error.usr.field.alreadyExists`: {0} already exists.<br>`sil.error.usr.required.field`: (no text)<br>`sil.web.exception.trace`: System Exception\n{0} {1}. |
| `DateGreaterThanValidator` (sil/common/validators) | `sil.error.usr.field.greaterThan`: (no text)<br>`sil.error.usr.field.greaterthanOrEqual`: {0} must be greater than or equal to {1}.<br>`sil.error.usr.required`: {0} is mandatory. |
| `DateLessThanValidator` (sil/common/validators) | `sil.error.usr.field.lessThan`: (no text)<br>`sil.error.usr.field.lessthanequal`: {0} must be less than or equal to {1}.<br>`sil.error.usr.required`: {0} is mandatory. |
| `DateRangeCompareValidator` (sil/common/validators) | `sil.error.usr.date.compare.required`: {0} must be entered if {1} is entered. |
| `DateRangeValidator` (sil/common/validators) | `sil.error.usr.field.range`: {0} field must be in the range [{1},{2}].<br>`sil.error.usr.required`: {0} is mandatory. |
| `DateValidator` (sil/common/validators) | `sil.error.usr.date.format`: {0} must be in the format {1}.<br>`sil.error.usr.date.format.general`: {0} must be a valid date in the format {1}.<br>`sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.date.invalid.year`: {0} has an invalid year.<br>`sil.error.usr.date.invalid.month`: {0} has an invalid month.<br>`sil.error.usr.date.invalid.hour`: {0} has an invalid hour.<br>`sil.error.usr.date.invalid.minute`: {0} has an invalid minute.<br>`sil.error.usr.date.invalid.second`: {0} has an invalid second.<br>`sil.error.usr.date.invalid.day`: {0} has an invalid day. |
| `DecimalPlacesValidator` (sil/common/validators) |  |
| `EmailValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.error.usr.email`: (no text)<br>`ca.bc.gov.mof.sil.webade.db.error.usr.required.field`: {0} is mandatory. |
| `EnsureBlankValidator` (sil/common/validators) | `sil.error.usr.mandatory.blank`: If {0} is blank, {1} must be blank.<br>`sil.error.usr.mandatory.notBlank`: {0} must be blank when {1} is selected. |
| `EnsureTextEntryValidator` (sil/common/validators) | `sil.error.usr.mandatory`: {0} must be entered when {1} is {2}. |
| `FloatFieldValidator` (sil/common/validators) | `sil.error.usr.numeric.float.type`: {0} must be numeric.<br>`sil.error.usr.required`: {0} is mandatory. |
| `FloatRangeValidator` (sil/common/validators) | `sil.error.usr.numeric.float.type`: {0} must be numeric.<br>`sil.error.usr.field.range`: {0} field must be in the range [{1},{2}].<br>`sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.float.negative`: Negative floats are not allowed for {0}. |
| `GreaterThanLessThanValidator` (sil/common/validators) | `sil.error.usr.field.greaterthan`: {0} must be greater than {1}.<br>`sil.error.usr.numeric.type`: {0} must be numeric.<br>`sil.error.usr.field.greaterthanOrEqual`: {0} must be greater than or equal to {1}.<br>`sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.field.and`: If either {0} or {1} are entered they both must contain values. |
| `GreaterThanValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.field.greaterthan`: {0} must be greater than {1}. |
| `HeadquartersOrgUnitValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory. |
| `IntegerFieldValidator` (sil/common/validators) | `sil.error.usr.numeric.int.type`: {0} must be an integer.<br>`sil.error.usr.required.field`: (no text) |
| `IntegerLimitsValidator` (sil/common/validators) | `sil.error.usr.numeric.type`: {0} must be numeric.<br>`sil.error.usr.field.range`: {0} field must be in the range [{1},{2}].<br>`sil.error.usr.required`: {0} is mandatory. |
| `LatLongComponentValidator` (sil/common/validators) | `sil.web.error.usr.allEntered`: (no text) |
| `LatitudeValidator` (sil/common/validators) | `sil.error.usr.numeric.type`: {0} must be numeric.<br>`sil.error.usr.field.greaterthanequal`: (no text)<br>`sil.error.usr.field.greaterthan`: {0} must be greater than {1}.<br>`sil.error.usr.mandatory.anyValue`: {0} must be entered when {1} is.<br>`sil.error.usr.required`: {0} is mandatory. |
| `LessThanValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.field.lessthanequal`: {0} must be less than or equal to {1}.<br>`sil.error.usr.field.lessthan`: {0} must be less than {1}. |
| `ListItemANDFieldValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.error.usr.field.and`: (no text)<br>`ca.bc.gov.mof.sil.webade.db.error.usr.required.field.multi2`: (no text) |
| `ListItemFloatFieldValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.error.usr.numeric.float.type`: (no text)<br>`ca.bc.gov.mof.sil.webade.db.error.usr.required.field`: {0} is mandatory. |
| `ListItemFloatRangeValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.error.usr.numeric.float.type`: (no text)<br>`ca.bc.gov.mof.sil.webade.db.error.usr.field.range`: (no text)<br>`ca.bc.gov.mof.sil.webade.db.error.usr.required.field`: {0} is mandatory. |
| `ListItemIntegerFieldValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.web.error.usr.required.field`: (no text) |
| `ListItemIntegerRangeValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.error.usr.field.range`: (no text)<br>`ca.bc.gov.mof.sil.webade.db.error.usr.required.field`: {0} is mandatory. |
| `LongitudeValidator` (sil/common/validators) | `sil.error.usr.numeric.type`: {0} must be numeric.<br>`sil.error.usr.field.greaterthan`: {0} must be greater than {1}.<br>`sil.error.usr.field.greaterthanequal`: (no text)<br>`sil.error.usr.mandatory.anyValue`: {0} must be entered when {1} is.<br>`sil.error.usr.required`: {0} is mandatory. |
| `LotNumberValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.lot_id.general`: {0} must be numeric if Seedlot and letter followed by four digits if Vegetative Lot.<br>`sil.error.usr.lot_id.veglot`: {0} must be a letter followed by four digits if Vegetative Lot. |
| `MandatoryBlankValidator` (sil/common/validators) |  |
| `MandatoryTextFieldValidator` (sil/common/validators) |  |
| `MustBeEnteredWithValidator` (sil/common/validators) | `ca.bc.gov.mof.sil.webade.db.error.usr.required.field4`: (no text) |
| `NoDuplicatesFieldValidator` (sil/common/validators) | `sil.error.usr.field.duplicateEntries`: {0} must have unique entries. |
| `NoDuplicatesTextValidator` (sil/common/validators) |  |
| `NotInStrValidator` (sil/common/validators) | `sil.error.usr.field.invalidChars`: {1} contains the following invalid character(s): {0}<br>`sil.error.usr.required`: {0} is mandatory. |
| `NumberOfEntriesValidator` (sil/common/validators) |  |
| `NumericAlphaSortValidator` (sil/common/validators) | `sil.web.error.usr.invalid.alpah.numeric.sort.value`: (no text) |
| `ORFieldValidator` (sil/common/validators) | `sil.error.usr.field.or`: You must enter values for either the {0} or the {1} field. |
| `OpeningValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.opening.partial.entry`: The Opening must be entered in a left to right fashion.<br>`sil.web.error.usr.opening.partial.notAllowed`: Partial entry of the opening fields is not allowed.<br>`sil.error.usr.invalid.value`: Invalid {0}.<br>`sil.error.usr.invalid.bcgs.format`: Invalid BCGS format. |
| `RadioSetValidator` (sil/common/validators) | `sil.error.usr.field.or`: You must enter values for either the {0} or the {1} field. |
| `RequiredFieldValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory. |
| `SetEqualToValidator` (sil/common/validators) |  |
| `SetValidator` (sil/common/validators) | `sil.error.usr.invalid.value`: Invalid {0}.<br>`sil.error.usr.required`: {0} is mandatory. |
| `StringEqualToValidator` (sil/common/validators) | `sil.error.usr.required`: {0} is mandatory.<br>`sil.error.usr.field.validValues`: {0} can only contain the following value(s): {1}. |
| `StringEqualValidator` (sil/common/validators) |  |
| `StringLengthValidator` (sil/common/validators) |  |
| `StringNotEqualToValidator` (sil/common/validators) | `sil.error.usr.required.field`: (no text)<br>`sil.error.usr.field.invalidValues`: {0} cannot contain the following value(s): {1}. |
| `StringNotEqualValidator` (sil/common/validators) |  |
| `ValidCodeValidator` (sil/common/validators) | `sil.error.usr.field.code.invalidCode`: {0} is invalid. |
| `XORFieldValidator` (sil/common/validators) | `sil.error.usr.field.xor`: Either {0} or {1} is required, but not both. |

Generic DB messages returned by most screen packages: `results.web.usr.database.record.modified` "Another user has modified this data, please reload data before making changes. (Table {2} Package/procedure {0},{1})", `results.web.usr.database.record.modified2` (same without table), `results.web.usr.database.record.duplicate` "A duplicate key has been detected on table {2} in package/procedure {0}, {1}", `results.web.usr.database.record.invalid` "No Records Found on table {2} in package/procedure {0}, {1}", `results.web.usr.database.record.toomany` "Multiple records were found in table {2} when expecting an exact fetch by package/procedure {0},{1}", `results.web.usr.database.unexpected` "An unexpected error has occurred in package/procedure {0}, {1} - {2}, {3}.", `results.web.usr.database.invalid.function` "Unknown database action - {0}". Oracle errors are mapped in `WEB-INF/errors.properties` (ORA-02291 "No parent found.", ORA-06512 "Mismatched Data Type", ORA-01722 "Invalid number", ORA-06553 "wrong number or types of arguments", ORA-01407/ORA-01400 "Illegal null field in record", ORA-04068 "Program unit not found", UNKNOWN "Unlisted code : "). Electronic-submission style errors (forest cover edit, XML) come from table `RESULTS_ERROR_REFERENCE` (`database/dml/RESULTS_ADD_ERROR_REFERENCE.sql`, 325 rows) and the WebHelp "Error_Messages_Electronic_Submission" pages.

## Appendix B. Code lists (drop-down sources)

Lookup codes used by forms via `CodesManager.getExtCodes(<lookup>)` (refresh every 5 minutes, `codesmanager-refresh`), mapped in `WEB-INF/packagemap.xml` to Oracle procedures. Expired codes are displayed for existing data but rejected on save by `CodeExpiryValidator` (`sil.web.error.usr.code-expired` "{0} is an expired code, please pick a non-expired code.").

| Lookup code | Oracle procedure |
|---|---|
| `ca.bc.gov.mof.sil.lookup.clientlocation` | `pkg_sil30_client.GET_LOCATION` |
| `ca.bc.gov.mof.sil.lookup.nurserylocation` | `pkg_sil30_client.GET_NURSERY` |
| `results.lookup.CrewHire` | `RESULTS_CODE_LISTS.GET_CREW_CONTRACT_HIRE_CODE` |
| `results.lookup.UnitBidCodes` | `RESULTS_CODE_LISTS.GET_UNIT_BID_CODE` |
| `results.lookup.activityMeasurementCodes` | `RESULTS_CODE_LISTS.GET_SILV_ACT_MEASURE_CODE` |
| `results.lookup.adminZoneCodes` | `RESULTS_CODE_LISTS.GET_ADMIN_ZONE_ORG` |
| `results.lookup.ageClassCodes` | `RESULTS_CODE_LISTS.GET_AGE_CLASS_CODE` |
| `results.lookup.auditActionCodes` | `RESULTS_CODE_LISTS.GET_AUDIT_ACTION_CODE` |
| `results.lookup.baseCodes` | `RESULTS_CODE_LISTS.GET_SILV_BASE_CODE` |
| `results.lookup.baseFundXref` | `RESULTS_CODE_LISTS.GET_BASE_FUND_XREF` |
| `results.lookup.baseFundXref.341` | `RESULTS_CODE_LISTS.GET_BASE_FUND_XREF_341` |
| `results.lookup.baseTechMethXref` | `RESULTS_CODE_LISTS.GET_BASE_TECH_METH_XREF` |
| `results.lookup.baseTechMethXref.341` | `RESULTS_CODE_LISTS.GET_BASE_TECH_METH_XREF_341` |
| `results.lookup.categoryCodes` | `RESULTS_CODE_LISTS.GET_OPEN_CATEGORY_CODE` |
| `results.lookup.disturbanceCodes` | `RESULTS_CODE_LISTS.GET_DISTURBANCE_CODE` |
| `results.lookup.dnTechniqueCodes` | `RESULTS_CODE_LISTS.GET_DN_TECHNIQUE_CODE` |
| `results.lookup.fiscalCodes` | `RESULTS_CODE_LISTS.GET_FISCAL_CD` |
| `results.lookup.forCovLayCodes` | `RESULTS_CODE_LISTS.GET_FOR_COV_LAY_CODE` |
| `results.lookup.frpaDisturbanceList` | `RESULTS_CODE_LISTS.get_frpa_disturbance_list` |
| `results.lookup.getForCvrObsDate` | `RESULTS_CODE_LISTS.get_for_cvr_obs_date` |
| `results.lookup.heightClassCodes` | `RESULTS_CODE_LISTS.GET_HEIGHT_CLASS_CODE` |
| `results.lookup.methodCodes` | `RESULTS_CODE_LISTS.GET_SILV_METHOD_CODE` |
| `results.lookup.openingStatCodes` | `RESULTS_CODE_LISTS.GET_OPENING_STAT_CODE` |
| `results.lookup.orgUnitFiltered` | `RESULTS_CODE_LISTS.GET_ORG_UNIT_FILTERED` |
| `results.lookup.projectStatus` | `RESULTS_CODE_LISTS.GET_PROJECT_STATUS_CODE` |
| `results.lookup.regulationCodes` | `RESULTS_CODE_LISTS.GET_STATUTE_CD` |
| `results.lookup.resAuditActCodes` | `RESULTS_CODE_LISTS.GET_RES_AUDIT_ACT_CD` |
| `results.lookup.resObjectiveCodes` | `RESULTS_CODE_LISTS.GET_SILV_RES_OBJ_CD` |
| `results.lookup.silvBaseObjectiveXref` | `RESULTS_CODE_LISTS.get_silv_base_objective_xref` |
| `results.lookup.silvCommSrcCodes` | `RESULTS_CODE_LISTS.GET_SILV_COMM_SRC_CD` |
| `results.lookup.silvCommTypCodes` | `RESULTS_CODE_LISTS.GET_SILV_COMM_TYP_CD` |
| `results.lookup.silvCommTypCodesFiltered` | `RESULTS_CODE_LISTS.GET_SILV_COMM_TYP_FILTER` |
| `results.lookup.silvCutPhaseCodes` | `RESULTS_CODE_LISTS.GET_SILV_CUT_PHASE_CD` |
| `results.lookup.silvDamAgenCodes` | `RESULTS_CODE_LISTS.GET_SILV_DAM_AGEN_CD` |
| `results.lookup.silvFundSrceCodes` | `RESULTS_CODE_LISTS.GET_SILV_FUND_SRCE_CD` |
| `results.lookup.silvImageTypeCodes` | `RESULTS_CODE_LISTS.GET_SILV_IMAGE_TYPE_CD` |
| `results.lookup.silvMapCategCodes` | `RESULTS_CODE_LISTS.GET_SILV_MAP_CATEG_CD` |
| `results.lookup.silvMileTypeCodes` | `RESULTS_CODE_LISTS.GET_SILV_MILE_TYPE_CD` |
| `results.lookup.silvObjectiveCodes` | `RESULTS_CODE_LISTS.GET_SILV_OBJECTIVE_CD` |
| `results.lookup.silvReserveCodes` | `RESULTS_CODE_LISTS.GET_SILV_RESERVE_CD` |
| `results.lookup.silvSysVarCodes` | `RESULTS_CODE_LISTS.GET_SILV_SYS_VAR_CD` |
| `results.lookup.silvSysVarPhaseXref` | `RESULTS_CODE_LISTS.get_silv_sys_var_phase_xref` |
| `results.lookup.silvSystemCodes` | `RESULTS_CODE_LISTS.GET_SILV_SYSTEM_CD` |
| `results.lookup.silvTreeSpCodes` | `RESULTS_CODE_LISTS.GET_SILV_TREE_SP_CD` |
| `results.lookup.siteClassCodes` | `RESULTS_CODE_LISTS.GET_SITE_CLASS_CD` |
| `results.lookup.siteIndexSrcCodes` | `RESULTS_CODE_LISTS.GET_SITE_INDX_SRC_CD` |
| `results.lookup.stndsRegStatCodes` | `RESULTS_CODE_LISTS.GET_STNDS_REG_STAT_CD` |
| `results.lookup.stockingClassCodes` | `RESULTS_CODE_LISTS.GET_STOCKING_CLASS_CD` |
| `results.lookup.stockingLayerCodes` | `RESULTS_CODE_LISTS.GET_STOCKING_LAYER_CD` |
| `results.lookup.stockingStatusCodes` | `RESULTS_CODE_LISTS.GET_STOCKING_STATUS_CD` |
| `results.lookup.stockingStatusTypeXref` | `RESULTS_CODE_LISTS.get_stocking_sts_type_xref` |
| `results.lookup.stockingTypeCodes` | `RESULTS_CODE_LISTS.GET_STOCKING_TYPE_CD` |
| `results.lookup.techniqueCodes` | `RESULTS_CODE_LISTS.GET_SILV_TECHNIQUE_CODE` |
| `results.lookup.treeCovPattCodes` | `RESULTS_CODE_LISTS.GET_TREE_COV_PATT_CD` |
| `results.lookup.treeSizeUnitCodes` | `RESULTS_CODE_LISTS.GET_TREE_SIZE_UNIT_CD` |
| `results.lookup.treeSpeciesCodes` | `RESULTS_CODE_LISTS.GET_TREE_SPECIES_CD` |
| `results.lookup.tsaNumberCodes` | `RESULTS_CODE_LISTS.GET_TSA_NUMBER_CD` |
| `results.lookup.tsbNumberCodes` | `RESULTS_CODE_LISTS.GET_TSB_NUMBER_CD` |
| `sil.lookup.baseCodes` | `PKG_SIL_CODE_LISTS.GET_SILV_BASE_CODE` |
| `sil.lookup.blockStatus` | `PKG_SIL_CODE_LISTS.GET_BLOCK_STATUS` |
| `sil.lookup.districtOrgUnitCode` | `PKG_SIL_CODE_LISTS.GET_DISTRICT_ORG_UNIT_CODE` |
| `sil.lookup.exceptionCause` | `PKG_SIL_CODE_LISTS.GET_EXCEPTION_CAUSE` |
| `sil.lookup.fileClientTypeCodes` | `PKG_SIL_CODE_LISTS.GET_FILE_CLIENT_TYPE_CODE` |
| `sil.lookup.fileSourceCodes` | `PKG_SIL_CODE_LISTS.GET_FILE_SOURCE_CODE` |
| `sil.lookup.fileStatusCodes` | `PKG_SIL_CODE_LISTS.GET_FILE_STATUS_CODE` |
| `sil.lookup.fileStatusFiltered` | `PKG_SIL_CODE_LISTS.GET_FILE_STATUS_FILTERED` |
| `sil.lookup.fileTypeCodes` | `PKG_SIL_CODE_LISTS.GET_FILE_TYPE_CODE` |
| `sil.lookup.filteredFileTypeCodes` | `PKG_SIL_CODE_LISTS.GET_FILE_TYPE_FILTERED` |
| `sil.lookup.geneticClass` | `PKG_SIL_CODE_LISTS.GET_GENETIC_CLASS` |
| `sil.lookup.intendedUse` | `PKG_SIL_CODE_LISTS.GET_INTENDED_USE` |
| `sil.lookup.isisFundSrce` | `PKG_SIL_CODE_LISTS.GET_ISIS_FUND_SRCE` |
| `sil.lookup.landDistrictCode` | `PKG_SIL_CODE_LISTS.GET_LAND_DISTRICT_CODE` |
| `sil.lookup.markStatusCode` | `PKG_SIL_CODE_LISTS.GET_MARK_STATUS_CODE` |
| `sil.lookup.mgmtUnitTypeCode` | `PKG_SIL_CODE_LISTS.GET_MGMT_UNIT_TYPE_CODE` |
| `sil.lookup.openCategory` | `PKG_SIL_CODE_LISTS.GET_OPEN_CATEGORY` |
| `sil.lookup.openingStatus` | `PKG_SIL_CODE_LISTS.GET_OPENING_STATUS` |
| `sil.lookup.orgUnitCodeOnly` | `PKG_SIL_CODE_LISTS.GET_ORG_UNIT_CODE_ONLY` |
| `sil.lookup.orgUnitFiltered` | `PKG_SIL_CODE_LISTS.GET_ORG_UNIT_FILTERED` |
| `sil.lookup.orgunit` | `PKG_SIL_CODE_LISTS.GET_ORG_UNIT` |
| `sil.lookup.plantingSeason` | `PKG_SIL_CODE_LISTS.GET_PLANTING_SEASON` |
| `sil.lookup.primaryIdCode` | `PKG_SIL_CODE_LISTS.GET_PRIMARY_ID_CODE` |
| `sil.lookup.requestType` | `PKG_SIL_CODE_LISTS.GET_REQUEST_TYPE` |
| `sil.lookup.responsibility` | `PKG_SIL_CODE_LISTS.GET_RESPONSIBILITY` |
| `sil.lookup.salvageTypeCode` | `PKG_SIL_CODE_LISTS.GET_SALVAGE_TYPE_CODE` |
| `sil.lookup.seedPlanZone` | `PKG_SIL_CODE_LISTS.GET_SEED_PLAN_ZONE` |
| `sil.lookup.seedlingContainer` | `PKG_SIL_CODE_LISTS.GET_SEEDLING_CONTAINER` |
| `sil.lookup.seedlingStockAge` | `PKG_SIL_CODE_LISTS.GET_SEEDLING_STOCK_AGE` |
| `sil.lookup.seedlingStockType` | `PKG_SIL_CODE_LISTS.GET_SEEDLING_STOCK_TYPE` |
| `sil.lookup.silvAdminZone` | `PKG_SIL_CODE_LISTS.GET_SILV_ADMIN_ZONE` |
| `sil.lookup.sparFundSrce` | `PKG_SIL_CODE_LISTS.GET_SPAR_FUND_SRCE` |
| `sil.lookup.sprRequestStatus` | `PKG_SIL_CODE_LISTS.GET_SPR_REQUEST_STATUS` |
| `sil.lookup.sprTenure` | `PKG_SIL_CODE_LISTS.GET_SPR_TENURE` |
| `sil.lookup.tenureTypeCodes` | `PKG_SIL_CODE_LISTS.GET_TENURE_APP_TYPE_CODE` |
| `sil.lookup.vegetation` | `PKG_SIL_CODE_LISTS.GET_VEGETATION` |

## Appendix C. WebADE role x action matrix

Source: `database/dml/webade/RESULTS_action.sql` and `RESULTS_action_lnk.sql` (an extract of the WebADE tables; production may differ). X = role granted. Columns: VIEW=RESULTS_VIEW_ONLY, RPT=RESULTS_REPORTING, UPD=RESULTS_UPDATE, DECL=RESULTS_DECLARATION, PREV=RESULTS_PREVIEW, APPR=RESULTS_APPROVAL, ADMIN=RESULTS_SYSTEM_ADMIN, PVIEW=RESULTS_PROJECT_VIEW, PUPD=RESULTS_PROJECT_UPDATE.

| WebADE ACTION_NAME | VIEW | RPT | UPD | DECL | PREV | APPR | ADMIN | PVIEW | PUPD |
|---|---|---|---|---|---|---|---|---|---|
| **administerServices** | | | | | | | | | |
| `administerServices` |  |  |  |  |  |  |  |  |  |
| **BACKACTION** | | | | | | | | | |
| `BACKACTION` | X | X | X | X |  | X | X |  |  |
| `BACKACTION/Back` | X | X | X | X |  | X | X |  |  |
| **FORESTCOVERTESTACTION** | | | | | | | | | |
| `FORESTCOVERTESTACTION` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/<` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/>` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/>\|` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/Add NMA` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/Delete NMA` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/Submit` |  |  |  |  |  |  | X |  |  |
| `FORESTCOVERTESTACTION/\|<` |  |  |  |  |  |  | X |  |  |
| **FSPLNKACTION** | | | | | | | | | |
| `FSPLNKACTION` | X | X | X | X |  | X | X |  |  |
| **FTALNKACTION** | | | | | | | | | |
| `FTALNKACTION` | X | X | X | X |  | X | X |  |  |
| `FTALNKACTION/920` | X | X | X | X |  | X | X |  |  |
| `FTALNKACTION/Go` | X | X | X | X |  | X | X |  |  |
| **INDEXACTION** | | | | | | | | | |
| `INDEXACTION` | X | X | X | X |  | X | X |  |  |
| **PAGERACTION** | | | | | | | | | |
| `PAGERACTION` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/<` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/>` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/first` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/last` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/next` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/prev` | X | X | X | X |  | X | X |  |  |
| `PAGERACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **POPULATE_FORM** | | | | | | | | | |
| `POPULATE_FORM` | X | X | X | X |  | X | X |  |  |
| **RESULTS000WELCOMEACTION** | | | | | | | | | |
| `RESULTS000WELCOMEACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTS105ACTIVITYSEARCHACTION** | | | | | | | | | |
| `RESULTS105ACTIVITYSEARCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/searchBlock` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/searchMethod` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/searchProjectId` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| `RESULTS105ACTIVITYSEARCHACTION/Select ORG` | X | X | X | X |  | X | X |  |  |
| **RESULTS108FRPAAPPACTION** | | | | | | | | | |
| `RESULTS108FRPAAPPACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Add New` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Approve` |  |  |  |  |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Cancel` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Delete Activity` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Forest Cover Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Frpa Stocking Standard` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Not Approve` |  |  |  |  | X | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Pre-Approve` |  |  |  |  | X |  |  |  |  |
| `RESULTS108FRPAAPPACTION/Reject` |  |  |  |  |  |  |  |  |  |
| `RESULTS108FRPAAPPACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Save Activity` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/searchMethod` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Select Disturbance` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/spMap` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Submit` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/Update Activity` |  |  | X | X |  | X | X |  |  |
| `RESULTS108FRPAAPPACTION/View` | X | X | X | X |  | X | X |  |  |
| **RESULTS110STDUNITSRCHACTION** | | | | | | | | | |
| `RESULTS110STDUNITSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/searchBgc` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/searchBlock` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/searchSeries` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/searchStandards` | X | X | X | X |  | X | X |  |  |
| `RESULTS110STDUNITSRCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **RESULTS120OBJECTIVESEARCHACTION** | | | | | | | | | |
| `RESULTS120OBJECTIVESEARCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS120OBJECTIVESEARCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS120OBJECTIVESEARCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS120OBJECTIVESEARCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **RESULTS125DAMAGEAGENTSRCHACTION** | | | | | | | | | |
| `RESULTS125DAMAGEAGENTSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS125DAMAGEAGENTSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS125DAMAGEAGENTSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS125DAMAGEAGENTSRCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **RESULTS130COMMENTSUMMARYACTION** | | | | | | | | | |
| `RESULTS130COMMENTSUMMARYACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS130COMMENTSUMMARYACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS130COMMENTSUMMARYACTION/commentList` | X | X | X | X |  | X | X |  |  |
| **RESULTS131COMMENTLISTACTION** | | | | | | | | | |
| `RESULTS131COMMENTLISTACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS131COMMENTLISTACTION/Add New` |  |  | X | X |  | X | X |  |  |
| `RESULTS131COMMENTLISTACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS131COMMENTLISTACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS131COMMENTLISTACTION/Go` | X | X | X | X |  | X | X |  |  |
| **RESULTS132COMMENTEDITORACTION** | | | | | | | | | |
| `RESULTS132COMMENTEDITORACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS132COMMENTEDITORACTION/Add New` |  |  | X | X |  | X | X |  |  |
| `RESULTS132COMMENTEDITORACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS132COMMENTEDITORACTION/Cancel` |  |  | X | X |  | X | X |  |  |
| `RESULTS132COMMENTEDITORACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS132COMMENTEDITORACTION/Save` |  |  | X | X |  | X | X |  |  |
| **RESULTS201INBOXSRCHACTION** | | | | | | | | | |
| `RESULTS201INBOXSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Accept` |  |  | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Approve` |  |  |  |  |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Approve Selected` |  |  |  |  |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Cancel` |  |  |  |  |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/multiStandards` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Not Approve` |  |  |  |  | X | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Pre-Approve` |  |  |  |  | X |  |  |  |  |
| `RESULTS201INBOXSRCHACTION/Reject` |  |  |  |  |  |  |  |  |  |
| `RESULTS201INBOXSRCHACTION/RejectReason` |  |  |  |  |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Remove` |  |  |  |  |  |  |  |  |  |
| `RESULTS201INBOXSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/searchStandards` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS201INBOXSRCHACTION/Submit` |  |  | X | X |  | X | X |  |  |
| **RESULTS202PREVIEWCOMMENTACTION** | | | | | | | | | |
| `RESULTS202PREVIEWCOMMENTACTION` | X | X | X | X | X | X | X |  |  |
| **RESULTS205STDSPROPOSALACTION** | | | | | | | | | |
| `RESULTS205STDSPROPOSALACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Add New` |  |  | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Approve` |  |  |  |  |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Copy` |  |  | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Edit` |  |  |  |  |  |  | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Go` |  |  | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Not Approve` |  |  |  |  | X | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/Pre-Approve` |  |  |  |  | X |  |  |  |  |
| `RESULTS205STDSPROPOSALACTION/Reject` |  |  |  |  |  |  |  |  |  |
| `RESULTS205STDSPROPOSALACTION/Save` |  |  |  |  |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/TabLayer1` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/TabLayer2` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/TabLayer3` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/TabLayer4` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/TabLayerSingle` | X | X | X | X |  | X | X |  |  |
| `RESULTS205STDSPROPOSALACTION/View` | X | X | X | X |  | X | X |  |  |
| **RESULTS206STANDARDSACTION** | | | | | | | | | |
| `RESULTS206STANDARDSACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTS210AMGAPPACTION** | | | | | | | | | |
| `RESULTS210AMGAPPACTION` | X |  | X | X |  | X | X |  |  |
| `RESULTS210AMGAPPACTION/Approve` |  |  |  |  |  | X | X |  |  |
| `RESULTS210AMGAPPACTION/Back` |  |  |  |  |  |  |  |  |  |
| `RESULTS210AMGAPPACTION/Details` |  |  |  | X |  | X | X |  |  |
| `RESULTS210AMGAPPACTION/Not Approve` |  |  |  |  | X | X | X |  |  |
| `RESULTS210AMGAPPACTION/Pre-Approve` |  |  |  |  | X |  |  |  |  |
| `RESULTS210AMGAPPACTION/Reject` |  |  |  |  |  |  |  |  |  |
| `RESULTS210AMGAPPACTION/spMap` |  |  |  | X |  | X | X |  |  |
| **RESULTS301OPENINGINQUIRYACTION** | | | | | | | | | |
| `RESULTS301OPENINGINQUIRYACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/130Comments` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Add` |  |  | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Delete` |  |  |  |  |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Retire` |  |  |  |  |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS301OPENINGINQUIRYACTION/Summary Report` | X | X | X | X |  | X | X |  |  |
| **RESULTS302ADDOPENINGACTION** | | | | | | | | | |
| `RESULTS302ADDOPENINGACTION` |  |  | X | X |  | X | X |  |  |
| `RESULTS302ADDOPENINGACTION/Cancel` |  |  | X | X |  | X | X |  |  |
| `RESULTS302ADDOPENINGACTION/Save` |  |  | X | X |  | X | X |  |  |
| **RESULTS305MULTITENUREACTION** | | | | | | | | | |
| `RESULTS305MULTITENUREACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Cancel` |  |  | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/first` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/last` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/next` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/prev` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/searchTimber` | X | X | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/Update` |  |  | X | X |  | X | X |  |  |
| `RESULTS305MULTITENUREACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **RESULTS310STOCKINGSTDSACTION** | | | | | | | | | |
| `RESULTS310STOCKINGSTDSACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Add` |  |  |  |  |  |  |  |  |  |
| `RESULTS310STOCKINGSTDSACTION/Amendment Request` | X |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Approved Variation` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Correction` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/first` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/last` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Major Amendment` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Minor Amendment` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/next` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/prev` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/searchClient` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Site Plan Amendment` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/Submit Amendment` |  |  | X | X |  | X | X |  |  |
| `RESULTS310STOCKINGSTDSACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **RESULTS311APPVARACTION** | | | | | | | | | |
| `RESULTS311APPVARACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Add` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Add_Su` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Cancel Acceptable` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Cancel Layer` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Cancel Preferred` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Convert To Multi` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Convert To Single` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Copy Layers` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Delete` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Delete Acceptable` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Delete Layer` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Delete Preferred` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Delete_Su` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/first` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/last` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/next` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/prev` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Save Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Save Comment` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Save Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Save Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Save_Su` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/searchBgc` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/searchSeries` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/searchStandards` |  |  | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/TabLayer1` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/TabLayer2` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/TabLayer3` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/TabLayer4` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/TabLayerSingle` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Update Acceptable` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/Update Preferred` | X | X | X | X |  | X | X |  |  |
| `RESULTS311APPVARACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **RESULTS312SSAMENDRQSTACTION** | | | | | | | | | |
| `RESULTS312SSAMENDRQSTACTION` | X |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/<` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/>` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/>\|` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Add_Su` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Back` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Cancel Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Cancel Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Cancel Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Convert To Multi` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Convert To Single` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Copy Layers` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Delete Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Delete Amendment` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Delete Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Delete Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Delete_Su` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/first` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Go` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/History` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/last` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/next` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/prev` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Save Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Save Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Save Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Save_Su` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/searchBgc` | X | X | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/searchSeries` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/searchStandards` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/TabLayer1` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/TabLayer2` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/TabLayer3` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/TabLayer4` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/TabLayerSingle` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Update Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/Update Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS312SSAMENDRQSTACTION/\|<` |  |  | X | X |  | X | X |  |  |
| **RESULTS313STDSHISTORYACTION** | | | | | | | | | |
| `RESULTS313STDSHISTORYACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS313STDSHISTORYACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS313STDSHISTORYACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS313STDSHISTORYACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS313STDSHISTORYACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS313STDSHISTORYACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS313STDSHISTORYACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| **RESULTS314STDSHISTORYDETAILACTION** | | | | | | | | | |
| `RESULTS314STDSHISTORYDETAILACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/first` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/last` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/next` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/prev` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/TabLayer1` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/TabLayer2` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/TabLayer3` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/TabLayer4` | X | X | X | X |  | X | X |  |  |
| `RESULTS314STDSHISTORYDETAILACTION/TabLayerSingle` | X | X | X | X |  | X | X |  |  |
| **RESULTS315ACTIVITIESACTION** | | | | | | | | | |
| `RESULTS315ACTIVITIESACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Add Activity` |  |  | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Add Disturbance` |  |  | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Copy Regime` |  |  | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/searchClient` | X | X |  | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS315ACTIVITIESACTION/seeTrialComments` | X | X | X | X |  | X | X |  |  |
| **RESULTS316DISTURBRSLTSACTION** | | | | | | | | | |
| `RESULTS316DISTURBRSLTSACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/Clear` |  |  | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/searchActivityCode` | X | X | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/searchClient` |  |  | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/searchSystem` |  |  | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS316DISTURBRSLTSACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| **RESULTS317MNTACTRSLTSACTION** | | | | | | | | | |
| `RESULTS317MNTACTRSLTSACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Cancel` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Delete Item` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Refresh` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Save Item` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/searchClient` |  | X |  | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/searchMethod` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/searchProjectId` |  |  |  |  |  |  | X |  | X |
| `RESULTS317MNTACTRSLTSACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/TechniqueSearch` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Update` |  |  | X | X |  | X | X |  |  |
| `RESULTS317MNTACTRSLTSACTION/Update Item` |  |  | X | X |  | X | X |  |  |
| **RESULTS320FORESTCOVSUMMACTION** | | | | | | | | | |
| `RESULTS320FORESTCOVSUMMACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/fcHistory` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/fcMap` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/fcNew` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS320FORESTCOVSUMMACTION/Select` |  |  |  |  |  |  |  |  |  |
| **RESULTS321OPENFORESTCOVACTION** | | | | | | | | | |
| `RESULTS321OPENFORESTCOVACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/FCEdit` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/first` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/last` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/next` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/prev` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **RESULTS321OPENFORESTCOVEDITACTION** | | | | | | | | | |
| `RESULTS321OPENFORESTCOVEDITACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add Damage` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add NMA` | X |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add Polygon` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add Silviculture` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add Species` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Add Veteran` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Cancel NMA` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Delete Damage` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Delete Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Delete NMA` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Delete Polygon` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Delete Species` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/golayer` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/gomulti` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/gosingle` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/New` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Save NMA` |  |  | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/seeComments` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/Update NMA` | X | X | X | X |  | X | X |  |  |
| `RESULTS321OPENFORESTCOVEDITACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **RESULTS325MILESTONESACTION** | | | | | | | | | |
| `RESULTS325MILESTONESACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/>\|` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Authorized` |  |  |  | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Cancel` |  |  |  | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/first` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/last` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/next` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/prev` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Save` |  |  |  | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/seeComments` |  |  | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Undeclare` |  |  |  | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/Update` |  |  |  | X |  | X | X |  |  |
| `RESULTS325MILESTONESACTION/\|<` | X | X | X | X |  | X | X |  |  |
| **RESULTS325MILESTONESCOMMENTEDITORACTION** | | | | | | | | | |
| `RESULTS325MILESTONESCOMMENTEDITORACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESCOMMENTEDITORACTION/Add New` | X | X | X | X |  | X | X |  |  |
| `RESULTS325MILESTONESCOMMENTEDITORACTION/Save` |  |  | X | X |  | X | X |  |  |
| **RESULTS326AUTHORIZATIONCONFIRMACTION** | | | | | | | | | |
| `RESULTS326AUTHORIZATIONCONFIRMACTION` |  |  |  | X |  | X | X |  |  |
| `RESULTS326AUTHORIZATIONCONFIRMACTION/Authorized` |  |  |  | X |  | X | X |  |  |
| `RESULTS326AUTHORIZATIONCONFIRMACTION/Init` |  |  |  | X |  | X | X |  |  |
| **RESULTS329FORESTCOVERHISTACTION** | | | | | | | | | |
| `RESULTS329FORESTCOVERHISTACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/map` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS329FORESTCOVERHISTACTION/Select` |  |  |  |  |  |  |  |  |  |
| **RESULTS330LANDSTATUSACTION** | | | | | | | | | |
| `RESULTS330LANDSTATUSACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/FCDetail` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS330LANDSTATUSACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| **RESULTS335SPMAPACTION** | | | | | | | | | |
| `RESULTS335SPMAPACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS335SPMAPACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS335SPMAPACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS335SPMAPACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS335SPMAPACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS335SPMAPACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| **RESULTS336MAPACTION** | | | | | | | | | |
| `RESULTS336MAPACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS336MAPACTION/Back` | X | X | X | X |  | X | X |  |  |
| **RESULTS337ACTIVITYMAPACTION** | | | | | | | | | |
| `RESULTS337ACTIVITYMAPACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS337ACTIVITYMAPACTION/Back` | X | X | X | X |  | X | X |  |  |
| **RESULTS341ANNUALSILVACCOMPACTION** | | | | | | | | | |
| `RESULTS341ANNUALSILVACCOMPACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/Cancel` |  |  | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/searchFile` | X | X | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/searchMethod` |  |  | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS341ANNUALSILVACCOMPACTION/Update` |  |  | X | X |  | X | X |  |  |
| **RESULTS342SPFCOVERLAYMAPACTION** | | | | | | | | | |
| `RESULTS342SPFCOVERLAYMAPACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS342SPFCOVERLAYMAPACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS342SPFCOVERLAYMAPACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS342SPFCOVERLAYMAPACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS342SPFCOVERLAYMAPACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS342SPFCOVERLAYMAPACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| **RESULTS345OPENAMALGACTION** | | | | | | | | | |
| `RESULTS345OPENAMALGACTION` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Add to Amalgamation List` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Back` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Clear` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Go` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/History` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Remove` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/searchClient` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/searchTenure` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Select as Primary` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/spMap` |  |  | X | X |  | X | X |  |  |
| `RESULTS345OPENAMALGACTION/Submit Amalgamation` |  |  | X | X |  | X | X |  |  |
| **RESULTS401ATTACHMENTSACTION** | | | | | | | | | |
| `RESULTS401ATTACHMENTSACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/130Comments` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Cancel` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/FTA` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Go` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Map View` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/searchTenure` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/SP Map` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/Update` | X | X | X | X |  | X | X |  |  |
| `RESULTS401ATTACHMENTSACTION/View` | X | X | X | X |  | X | X |  |  |
| **RESULTS501STDSSRCHACTION** | | | | | | | | | |
| `RESULTS501STDSSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/Add New` |  |  | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/searchBgc` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS501STDSSRCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **RESULTS505STDSPROPOSALACTION** | | | | | | | | | |
| `RESULTS505STDSPROPOSALACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/<` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/<<` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/>` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/>>` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Add New` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Cancel Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Cancel Attachment` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Cancel Bgc` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Cancel Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Cancel Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Convert To Multi` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Convert To Single` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Copy` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Copy Layers` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Delete Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Delete Attachment` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Delete Bgc` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Delete Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Delete Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Go` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Remove All Clients` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Rmv Selected Clients` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Save` |  |  | X | X | X | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Save Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Save Bgc` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Save Layer` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Save Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/searchBgc` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/searchClient` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Select Client` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Submit` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/TabLayer1` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/TabLayer2` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/TabLayer3` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/TabLayer4` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/TabLayerSingle` | X | X | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Update Acceptable` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Update Attachment` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Update Bgc` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/Update Preferred` |  |  | X | X |  | X | X |  |  |
| `RESULTS505STDSPROPOSALACTION/View` | X | X | X | X |  | X | X |  |  |
| **RESULTS510ACTIVITYMAINTACTION** | | | | | | | | | |
| `RESULTS510ACTIVITYMAINTACTION` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/<` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/>` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/>\|` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/Cancel` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/first` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/Go` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/last` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/next` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/prev` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/Save` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/searchBgc` |  |  |  |  |  |  |  |  |  |
| `RESULTS510ACTIVITYMAINTACTION/searchClient` |  |  |  |  |  |  |  |  |  |
| `RESULTS510ACTIVITYMAINTACTION/Update` |  |  |  |  |  |  | X |  |  |
| `RESULTS510ACTIVITYMAINTACTION/\|<` |  |  |  |  |  |  | X |  |  |
| **RESULTS515DISTRICTOPTIONSACTION** | | | | | | | | | |
| `RESULTS515DISTRICTOPTIONSACTION` |  |  |  |  |  | X | X |  |  |
| `RESULTS515DISTRICTOPTIONSACTION/Go` |  |  |  |  |  | X | X |  |  |
| `RESULTS515DISTRICTOPTIONSACTION/Save` |  |  |  |  |  | X | X |  |  |
| **RESULTS520PROJECTSSEARCHACTION** | | | | | | | | | |
| `RESULTS520PROJECTSSEARCHACTION` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/Add New` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/Clear` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/Details` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/Search` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/searchClient` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/Select` |  |  |  |  |  |  | X | X | X |
| `RESULTS520PROJECTSSEARCHACTION/Select ORG` |  |  |  |  |  |  | X | X | X |
| **RESULTS521OPENINGPROJECTSACTION** | | | | | | | | | |
| `RESULTS521OPENINGPROJECTSACTION` |  |  |  |  |  |  | X | X | X |
| `RESULTS521OPENINGPROJECTSACTION/Clear` |  |  |  |  |  |  | X | X | X |
| `RESULTS521OPENINGPROJECTSACTION/Details` |  |  |  |  |  |  | X | X | X |
| `RESULTS521OPENINGPROJECTSACTION/Go` |  |  |  |  |  |  | X | X | X |
| `RESULTS521OPENINGPROJECTSACTION/searchClient` |  |  |  |  |  |  | X | X | X |
| `RESULTS521OPENINGPROJECTSACTION/searchTenure` |  |  |  |  |  |  | X | X | X |
| **RESULTS525MAINTAINPROJECTACTION** | | | | | | | | | |
| `RESULTS525MAINTAINPROJECTACTION` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Add Activity` |  |  |  |  |  |  | X |  | X |
| `RESULTS525MAINTAINPROJECTACTION/Add New` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Back` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Cancel` |  |  |  |  |  |  | X |  | X |
| `RESULTS525MAINTAINPROJECTACTION/Comment` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Delete` |  |  |  |  |  |  | X |  | X |
| `RESULTS525MAINTAINPROJECTACTION/Details` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Go` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Remove` |  |  |  |  |  |  | X |  | X |
| `RESULTS525MAINTAINPROJECTACTION/Save` |  |  |  |  |  |  | X |  | X |
| `RESULTS525MAINTAINPROJECTACTION/Save Update` |  |  |  |  |  |  | X |  | X |
| `RESULTS525MAINTAINPROJECTACTION/Search` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/searchClient` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/searchProjectId` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Select ORG` |  |  |  |  |  |  | X | X | X |
| `RESULTS525MAINTAINPROJECTACTION/Update` |  |  |  |  |  |  | X |  | X |
| **RESULTS530TREATMENTREGIMEACTION** | | | | | | | | | |
| `RESULTS530TREATMENTREGIMEACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/Cancel` | X | X | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/Delete` |  | X | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/Go` |  | X | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/searchBgc` | X | X | X | X |  | X | X |  |  |
| `RESULTS530TREATMENTREGIMEACTION/Update` |  | X | X | X |  | X | X |  |  |
| **RESULTS531TREATMENTREGIMEDETAILSACTION** | | | | | | | | | |
| `RESULTS531TREATMENTREGIMEDETAILSACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Cancel` | X |  | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Copy` |  |  | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Date` |  |  | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Delete` |  |  | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Remove` |  |  | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Save` |  |  | X | X |  | X | X |  |  |
| `RESULTS531TREATMENTREGIMEDETAILSACTION/Update` |  |  | X | X |  | X | X |  |  |
| **RESULTS56OPENTENSRCHACTION** | | | | | | | | | |
| `RESULTS56OPENTENSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/History` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `RESULTS56OPENTENSRCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **RESULTS610EVENTTRACKHISTACTION** | | | | | | | | | |
| `RESULTS610EVENTTRACKHISTACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS610EVENTTRACKHISTACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS610EVENTTRACKHISTACTION/Details` | X | X | X | X |  | X | X |  |  |
| `RESULTS610EVENTTRACKHISTACTION/Details314` | X | X | X | X |  | X | X |  |  |
| **RESULTS610EVENTTRACKHISTDESCRACTION** | | | | | | | | | |
| `RESULTS610EVENTTRACKHISTDESCRACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTS610EVENTTRACKINGHIST** | | | | | | | | | |
| `RESULTS610EVENTTRACKINGHIST` | X | X | X | X |  | X | X |  |  |
| `RESULTS610EVENTTRACKINGHIST/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS610EVENTTRACKINGHIST/Details` | X | X | X | X |  | X | X |  |  |
| **RESULTS610EVENTTRACKINGHISTACTION** | | | | | | | | | |
| `RESULTS610EVENTTRACKINGHISTACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTS615EVENTTRACKDETACTION** | | | | | | | | | |
| `RESULTS615EVENTTRACKDETACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTS615EVENTTRACKDETACTION/Back` | X | X | X | X |  | X | X |  |  |
| `RESULTS615EVENTTRACKDETACTION/Details` | X | X | X | X |  | X | X |  |  |
| **RESULTS701REPORTACTION** | | | | | | | | | |
| `RESULTS701REPORTACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTSBATCHACTION** | | | | | | | | | |
| `RESULTSBATCHACTION` (PRIVILEGED_IND=Y) |  |  |  |  |  |  | X |  |  |
| **RESULTSDASHBOARDACTION** | | | | | | | | | |
| `RESULTSDASHBOARDACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTSDISPLAYIMAGEACTION** | | | | | | | | | |
| `RESULTSDISPLAYIMAGEACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTSOPENINGSINDEX** | | | | | | | | | |
| `RESULTSOPENINGSINDEX` |  |  | X | X |  | X | X |  |  |
| **RESULTSOPENINGSINDEXACTION** | | | | | | | | | |
| `RESULTSOPENINGSINDEXACTION` | X | X | X | X |  | X | X |  |  |
| `RESULTSOPENINGSINDEXACTION/Back` | X | X | X | X |  | X | X |  |  |
| **RESULTSOPENINGSTOPACTION** | | | | | | | | | |
| `RESULTSOPENINGSTOPACTION` | X | X | X | X |  | X | X |  |  |
| **RESULTS_108_FRPA_APP** | | | | | | | | | |
| `RESULTS_108_FRPA_APP.GET_ATTACHMENT_BLOB` |  |  |  | X |  | X | X | X | X |
| `RESULTS_108_FRPA_APP.GET_SILV_APP` | X |  | X | X |  | X | X | X | X |
| `RESULTS_108_FRPA_APP.REMOVE_ATTACHMENT` |  |  |  | X |  | X | X | X | X |
| `RESULTS_108_FRPA_APP.SAVE_ATTACHMENT` |  |  |  | X |  | X | X | X | X |
| **RESULTS_310_STOCKING_STDS** | | | | | | | | | |
| `RESULTS_310_STOCKING_STDS.GET_SU_LIST` | X | X | X | X |  | X | X |  |  |
| **RESULTS_313_STOCKING_STD_HIS** | | | | | | | | | |
| `RESULTS_313_STOCKING_STD_HIS.GET` | X | X | X | X |  | X | X |  |  |
| **RESULTS_314_STCKNG_STD_HIS_DET** | | | | | | | | | |
| `RESULTS_314_STCKNG_STD_HIS_DET.GET` | X | X | X | X |  | X | X |  |  |
| **RESULTS_317_MNT_ACT_RSLTS** | | | | | | | | | |
| `RESULTS_317_MNT_ACT_RSLTS.GET` | X | X | X | X | X | X | X | X | X |
| `RESULTS_317_MNT_ACT_RSLTS.REMOVE` |  |  | X | X |  | X | X |  |  |
| `RESULTS_317_MNT_ACT_RSLTS.SAVE` |  |  | X | X |  | X | X |  |  |
| **RESULTS_320_FOREST_COV_SUMM** | | | | | | | | | |
| `RESULTS_320_FOREST_COV_SUMM.REMOVE_FC_WITH_LAYERS` |  |  | X | X |  | X | X |  |  |
| `RESULTS_320_FOREST_COV_SUMM.REMOVE_FOREST_COVER` |  |  | X | X |  | X | X |  |  |
| **RESULTS_505_STDS_PROPOSAL** | | | | | | | | | |
| `RESULTS_505_STDS_PROPOSAL.APPROVE` |  |  |  |  |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.COPY` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.GET` | X | X | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.GET_ATTACHMENT_BLOB` | X | X | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.REJECT` |  |  |  |  |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.REMOVE` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.REMOVE_ATTACHMENT` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.REMOVE_BGC_ITEM` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.SAVE` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.SAVE_ATTACHMENT` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.SAVE_BGC_ITEM` |  |  | X | X |  | X | X |  |  |
| `RESULTS_505_STDS_PROPOSAL.SUBMIT` |  |  | X | X |  | X | X |  |  |
| **RESULTS_520_PROJECT_SEARCH** | | | | | | | | | |
| `RESULTS_520_PROJECT_SEARCH.GET` |  |  |  |  |  |  | X | X | X |
| **RESULTS_521_OPENING_PROJ_LIST** | | | | | | | | | |
| `RESULTS_521_OPENING_PROJ_LIST.GET` |  |  |  |  |  |  | X | X | X |
| **RESULTS_525_MAINTAIN_PROJECTS** | | | | | | | | | |
| `RESULTS_525_MAINTAIN_PROJECTS.GET` |  |  |  |  |  |  | X | X | X |
| `RESULTS_525_MAINTAIN_PROJECTS.REMOVE` |  |  |  |  |  |  | X |  | X |
| `RESULTS_525_MAINTAIN_PROJECTS.REMOVE_ITEM` |  |  |  |  |  |  | X |  | X |
| `RESULTS_525_MAINTAIN_PROJECTS.SAVE` |  |  |  |  |  |  | X |  | X |
| `RESULTS_525_MAINTAIN_PROJECTS.SAVE_ITEM` |  |  |  |  |  |  | X |  | X |
| **RESULTS_530_TREATMENT_REGIME** | | | | | | | | | |
| `RESULTS_530_TREATMENT_REGIME.GET` | X | X | X | X |  | X | X |  |  |
| `RESULTS_530_TREATMENT_REGIME.REMOVE` |  |  | X | X |  | X | X |  |  |
| `RESULTS_530_TREATMENT_REGIME.SAVE` |  |  | X | X |  | X | X |  |  |
| **RESULTS_531_TRMT_REG_ACT** | | | | | | | | | |
| `RESULTS_531_TRMT_REG_ACT.COPY` |  |  | X | X |  | X | X |  |  |
| `RESULTS_531_TRMT_REG_ACT.GET` | X | X | X | X |  | X | X |  |  |
| `RESULTS_531_TRMT_REG_ACT.REMOVE_ITEM` |  |  | X | X |  | X | X |  |  |
| `RESULTS_531_TRMT_REG_ACT.SAVE` |  |  | X | X |  | X | X |  |  |
| **RESULTS_FSP_AMD_NUM** | | | | | | | | | |
| `RESULTS_FSP_AMD_NUM` |  |  | X | X |  | X | X |  |  |
| **results_get_fsp_with_amd_list** | | | | | | | | | |
| `results_get_fsp_with_amd_list` |  |  | X | X |  | X | X |  |  |
| **RESULTS_GET_LATEST_IMAGE_ID** | | | | | | | | | |
| `RESULTS_GET_LATEST_IMAGE_ID` | X |  | X | X |  | X | X |  |  |
| **RESULTS_IS_CATEGORY_VIEWABLE** | | | | | | | | | |
| `RESULTS_IS_CATEGORY_VIEWABLE` |  |  | X | X |  | X | X |  |  |
| **RESULTS_IS_DEFAULT_STANDARDS** | | | | | | | | | |
| `RESULTS_IS_DEFAULT_STANDARDS` |  |  |  | X |  | X | X |  | X |
| **RESULTS_STANDARDS_LINKED_FSP** | | | | | | | | | |
| `RESULTS_STANDARDS_LINKED_FSP` |  |  |  | X |  | X | X | X | X |
| **SIL001TENURESEARCHACTION** | | | | | | | | | |
| `SIL001TENURESEARCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/Refresh` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/searchMgmt` | X | X | X | X |  | X | X |  |  |
| `SIL001TENURESEARCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **SIL002MARKSRCHACTION** | | | | | | | | | |
| `SIL002MARKSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL002MARKSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL002MARKSRCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `SIL002MARKSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL002MARKSRCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `SIL002MARKSRCHACTION/searchFile` | X | X | X | X |  | X | X |  |  |
| `SIL002MARKSRCHACTION/searchMgmt` | X | X | X | X |  | X | X |  |  |
| **SIL003CTBLKSHACTION** | | | | | | | | | |
| `SIL003CTBLKSHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/searchCPFile` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/searchFile` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/searchTM` | X | X | X | X |  | X | X |  |  |
| `SIL003CTBLKSHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **SIL004MGMTSRCHACTION** | | | | | | | | | |
| `SIL004MGMTSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL004MGMTSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL004MGMTSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL004MGMTSRCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **SIL21CLIENTSEARCH** | | | | | | | | | |
| `SIL21CLIENTSEARCH` | X | X | X | X |  | X | X |  |  |
| `SIL21CLIENTSEARCH/Back` | X | X | X | X |  | X | X |  |  |
| `SIL21CLIENTSEARCH/Clear` | X | X | X | X |  | X | X |  |  |
| `SIL21CLIENTSEARCH/Search` | X | X | X | X |  | X | X |  |  |
| `SIL21CLIENTSEARCH/Select` | X | X | X | X |  | X | X |  |  |
| **SIL35SILVSYSSRCHACTION** | | | | | | | | | |
| `SIL35SILVSYSSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL35SILVSYSSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL35SILVSYSSRCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **SIL52BGCSEARCHACTION** | | | | | | | | | |
| `SIL52BGCSEARCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL52BGCSEARCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL52BGCSEARCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL52BGCSEARCHACTION/searchSeries` | X | X | X | X |  | X | X |  |  |
| `SIL52BGCSEARCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **SIL56OPENTENSRCHACTION** | | | | | | | | | |
| `SIL56OPENTENSRCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL56OPENTENSRCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL56OPENTENSRCHACTION/Clear` | X | X | X | X |  | X | X |  |  |
| `SIL56OPENTENSRCHACTION/Details` | X | X | X | X |  | X | X |  |  |
| `SIL56OPENTENSRCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL56OPENTENSRCHACTION/searchClient` | X | X | X | X |  | X | X |  |  |
| **SIL67ACTIVITYCODESEARCHACTION** | | | | | | | | | |
| `SIL67ACTIVITYCODESEARCHACTION` | X | X | X | X |  | X | X |  |  |
| `SIL67ACTIVITYCODESEARCHACTION/Back` | X | X | X | X |  | X | X |  |  |
| `SIL67ACTIVITYCODESEARCHACTION/Search` | X | X | X | X |  | X | X |  |  |
| `SIL67ACTIVITYCODESEARCHACTION/Select` | X | X | X | X |  | X | X |  |  |
| **SIL99USERORGDEFAULTACTION** | | | | | | | | | |
| `SIL99USERORGDEFAULTACTION` |  |  | X | X |  | X | X |  |  |
| `SIL99USERORGDEFAULTACTION/Go` |  |  |  | X |  |  | X |  |  |
| `SIL99USERORGDEFAULTACTION/Save` |  |  | X | X |  | X | X |  |  |

Totals of ACTION_LNK rows per role: {'RESULTS_UPDATE': 641, 'RESULTS_VIEW_ONLY': 444, 'RESULTS_DECLARATION': 659, 'RESULTS_SYSTEM_ADMIN': 740, 'RESULTS_APPROVAL': 677, 'RESULTS_REPORTING': 441, 'RESULTS_PROJECT_UPDATE': 46, 'RESULTS_PROJECT_VIEW': 33, 'RESULTS_PREVIEW': 11}
