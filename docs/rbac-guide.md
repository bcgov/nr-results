# RESULTS roles: a guide for business areas, role administrators and the help desk

This guide explains, in plain language, what each RESULTS role lets a person do, which role to give someone, what
has changed from old RESULTS, and what the business still needs to decide.

It is written for:

- **business area leads and the product owner**, who decide who should be able to do what;
- **FAM delegated administrators**, who grant RESULTS roles to users;
- **the help desk**, who answer "why can't I…?" questions.

The full technical detail (every screen, every button, every rule) is in [rbac.md](rbac.md). This guide is a
summary of it. If the two ever disagree, rbac.md is right and this guide needs fixing.

## Contents

1. [How access works](#1-how-access-works)
2. [The roles](#2-the-roles)
3. [What each role can do](#3-what-each-role-can-do)
4. [Which role should I grant?](#4-which-role-should-i-grant)
5. [What is different from old RESULTS](#5-what-is-different-from-old-results)
6. [Help desk: "Why can't I…?"](#6-help-desk-why-cant-i)
7. [Decisions needed from the business](#7-decisions-needed-from-the-business)
8. [Words used in this guide](#8-words-used-in-this-guide)

## 1. How access works

Three things decide whether a person can do something in RESULTS:

```mermaid
flowchart LR
  R["Their role"] --> W["What they can do<br/>(which screens and buttons)"]
  O["Their organisation<br/>(district or forest client)"] --> Wh["Which records they can see and change"]
  S["The record's status<br/>(draft, submitted, approved, retired…)"] --> N["Whether it can be changed right now"]
```

1. **Their role** decides what they can do: which screens they can open and which buttons they can press. Roles are
   granted in FAM (the government's Forest Access Management system).
2. **Their organisation** decides which records. A role is always granted for a district (ministry staff), for a
   forest client (licensee staff), or for the whole province (headquarters staff). For example, a District Data
   Entry user in one district can't change openings in another district, and a licensee can only change their own
   company's openings.
3. **The record's status** decides whether it can be changed right now. For example, a retired opening can't be
   changed, and an amendment waiting for approval can't be edited.

A few more points:

- **One role is usually enough.** The main roles build on each other: Data Entry can do everything Reporting can,
  Forest Professional everything Data Entry can, and so on. Give a person the single highest role they need.
- **Two roles are add-ons:** District Preview and the two project roles. They are always granted **together with**
  a main role.
- **Licensee staff with several forest clients** choose which client they are working for after they sign in.
  They only see and change that client's records until they switch.

## 2. The roles

There are 15 RESULTS roles in FAM. Nine of them have the same names as in old RESULTS. The other six are copies of
four of those roles, one for each kind of user (district, licensee or headquarters), because FAM fixes the
organisation type when a role is created.

> **Six roles are not available yet.** The six Licensee and HQ roles marked *Not available yet* below exist in FAM,
> but RESULTS does not recognise them yet. A person who holds only one of them sees a "no access" page. Until they
> are available, licensees are given the district-named role with their forest client instead (see
> [section 4](#4-which-role-should-i-grant)).

The roles are listed from the least to the most access.

### View Only

Look at RESULTS without changing anything.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_VIEW_ONLY` | District View Only | Ministry district staff | Every opening | Available |
| `RESULTS_VIEW_ONLY_CLIENT` | Licensee View Only | Licensee staff | Their forest client's openings | *Not available yet* |
| `RESULTS_VIEW_ONLY_HQ` | HQ View Only | Headquarters staff | Every opening | *Not available yet* |

- **Can:** search for openings, activities and standards; open every tab of an opening; view maps, history,
  the inbox, standards regimes and treatment regimes; run reports (ministry staff only).
- **Can't:** change anything.

### Reporting

The same as View Only, for people who also run reports.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_REPORTING` | District Reporting | Ministry district staff | Every opening | Available |
| `RESULTS_REPORTING_CLIENT` | Licensee Reporting | Licensee staff | Their forest client's openings | *Not available yet* |
| `RESULTS_REPORTING_HQ` | HQ Reporting | Headquarters staff | Every opening | *Not available yet* |

- **Can:** everything View Only can.
- **Can't:** change anything.
- **Note:** in practice Reporting and View Only allow the same things today, because every ministry user with a
  RESULTS role can run reports. Licensee staff can't run reports at all (see
  [decision 5](#7-decisions-needed-from-the-business)).

### Data Entry

Enter and maintain opening information.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_UPDATE` | District Data Entry | Ministry district staff | Change: their district's openings | Available |
| `RESULTS_UPDATE_CLIENT` | Licensee Data Entry | Licensee staff | Change: their forest client's openings | *Not available yet* |

- **Can:** everything View Only can, plus create openings; change opening details, tenures, stocking standards,
  activities, disturbances and forest cover; add comments and attachments; request amendments and submit them for
  approval; accept or delete new submissions in the inbox; create and submit standards regimes; amalgamate
  openings; report annual silviculture accomplishments; maintain treatment regimes (ministry staff only).
- **Can't:** declare milestones; prepare s.108 relief applications (the buttons show but are greyed out); approve
  anything; retire or delete openings.

### Forest Professional

For registered forest professionals who sign off on milestones.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_DECLARATION` | Forest Professional | Ministry district staff | Change: their district's openings | Available |
| `RESULTS_DECLARATION_CLIENT` | Licensee Forest Professional | Licensee staff | Change: their forest client's openings | *Not available yet* |

- **Can:** everything Data Entry can, plus declare and undeclare milestones (such as free growing), and prepare and
  submit s.108 relief applications with their attachments.
- **Can't:** approve anything; retire or delete openings.

### District Preview (add-on)

For district staff who review submissions and recommend them to the approver.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_PREVIEW` | District Preview | Ministry district staff | Their district's submissions | Available |

- **Can:** pre-approve (recommend) or not approve submitted amendments, standards regimes, amalgamations and s.108
  relief applications in their district, with a comment for the approver.
- **Can't:** do anything else on its own, not even open the inbox. **Always grant it with a main role** (usually
  District View Only, Reporting, Data Entry or Forest Professional). Pre-approving is switched off for anyone who
  is also an Approver or Administrator.

### District Approver

For district managers and their delegates who make approval decisions.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_APPROVAL` | District Approver | Ministry district staff | Approve and change: their district's items | Available |

- **Can:** everything Forest Professional can, plus approve or not approve amendments, standards regimes,
  amalgamations and s.108 relief applications (one at a time, or all pre-approved items at once); retire and
  delete openings in their district; set the district's default standards options.
- **Can't:** act outside their district; edit an approved standards regime; maintain activity codes or projects.

### Administrator

For the RESULTS business administrators at headquarters.

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_SYSTEM_ADMIN` | Administrator | Headquarters staff | Every opening, every district | Available, but see [decision 1](#7-decisions-needed-from-the-business) |

- **Can:** everything, in every district: everything an Approver can do, plus edit approved standards regimes,
  delete forest cover, maintain activity codes, and view and maintain silviculture projects.
- **Can't:** pre-approve (an Administrator approves directly).

### Project Viewer and Project Manager (add-ons)

For staff working on silviculture projects (contracts for planting, surveys and other treatments).

| FAM role | Name in FAM | For | Records | Status |
|---|---|---|---|---|
| `RESULTS_PROJECT_VIEW` | Project Viewer | Anyone who needs to see projects | Every project | Available |
| `RESULTS_PROJECT_UPDATE` | Project Manager | Staff who run projects | Every project; district staff change their district's | Available |

- **Project Viewer can:** search projects and view project details and the projects on an opening.
- **Project Manager can:** also create and change projects, and link activities on an opening to a project (this
  also needs Data Entry or higher, to change the activity).
- **Always grant with a main role.** The project roles don't open any opening screens on their own.

## 3. What each role can do

✓ = the role can do this. — = it can't. A small number after a tick points to a [note](#notes) with conditions.

Read the table by role name, not FAM code: the Licensee and HQ versions of a role can do exactly what the district
version can, but only for their own forest client (Licensee) or with read-only access to every organisation (HQ).

Preview and the project roles are add-ons, so their columns show only what they **add** to a person's main role.

<!-- tasks:start -->
### Find and view

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Search for openings | ✓¹ | ✓¹ | ✓¹ | ✓¹ | — | ✓¹ | ✓¹ | — | — |
| Search for activities, standards units and objectives | ✓¹ | ✓¹ | ✓¹ | ✓¹ | — | ✓¹ | ✓¹ | — | — |
| Look up codes (clients, tenures, cut blocks, activity codes, BGC zones) | ✓ | ✓ | ✓ | ✓ | — | ✓ | ✓ | — | — |
| View an opening and all its tabs | ✓² | ✓² | ✓² | ✓² | — | ✓² | ✓² | — | — |
| View opening maps | ✓² | ✓² | ✓² | ✓² | — | ✓² | ✓² | — | — |
| View the history of an opening (event tracking) | ✓² | ✓² | ✓² | ✓² | — | ✓² | ✓² | — | — |
| Search the inbox (submitted items) | ✓¹ | ✓¹ | ✓¹ | ✓¹ | — | ✓¹ | ✓¹ | — | — |
| Search standards regimes | ✓¹ | ✓¹ | ✓¹ | ✓¹ | — | ✓¹ | ✓¹ | — | — |
| Print the Opening Summary report | ✓² | ✓² | ✓² | ✓² | — | ✓² | ✓² | — | — |
| Run reports from the Reports menu | ✓³ | ✓³ | ✓³ | ✓³ | — | ✓³ | ✓³ | — | — |

### Openings

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Create a new opening | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Change opening details | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Change the tenures on an opening | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Add or change comments | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Add or remove attachments | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Amalgamate openings (submit for approval) | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Retire an opening | — | — | — | — | — | ✓⁵ | ✓⁵ | — | — |
| Delete an opening | — | — | — | — | — | ✓⁵ | ✓⁵ | — | — |

### Stocking standards on an opening

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Correct stocking standards, or record an approved variation | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Request an amendment and submit it for approval | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |

### Activities, forest cover and milestones

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Add, change or delete activities and disturbances | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Link an activity to a silviculture project | — | — | — | — | — | — | ✓ | — | ✓⁶ |
| Add or change forest cover | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Delete forest cover | — | — | — | — | — | — | ✓⁴ | — | — |
| Declare or undeclare milestones (such as free growing) | — | — | — | ✓⁷ | — | ✓⁷ | ✓⁷ | — | — |
| Report annual silviculture accomplishments | — | — | ✓⁸ | ✓⁸ | — | ✓⁸ | ✓ | — | — |

### Inbox and approvals

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Accept a new opening submission | — | — | ✓⁹ | ✓⁹ | — | ✓⁹ | ✓ | — | — |
| Delete a draft submission | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Submit an amendment or standards regime for approval | — | — | ✓⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |
| Pre-approve an item (recommend it to the approver) | — | — | — | — | ✓¹⁰ | — | — | — | — |
| Approve an item | — | — | — | — | — | ✓¹¹ | ✓ | — | — |
| Approve several pre-approved items at once | — | — | — | — | — | ✓¹¹ | ✓ | — | — |
| Not approve (send back) an item | — | — | — | — | ✓¹¹ | ✓¹¹ | ✓ | — | — |

### Standards regimes

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Create, copy or change a draft standards regime and submit it | — | — | ✓¹² | ✓¹² | — | ✓¹² | ✓¹² | — | — |
| Edit an approved standards regime | — | — | — | — | — | — | ✓ | — | — |
| Set the district's default standards options | — | — | — | — | — | ✓¹³ | ✓ | — | — |

### s.108 relief applications

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Prepare and submit a s.108 relief application, with attachments | — | — | —¹⁴ | ✓⁴ | — | ✓⁴ | ✓⁴ | — | — |

### Treatment regimes

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| View treatment regimes | ✓ | ✓ | ✓ | ✓ | — | ✓ | ✓ | — | — |
| Create or change treatment regimes | — | — | ✓¹⁵ | ✓¹⁵ | — | ✓¹⁵ | ✓ | — | — |

### Silviculture projects

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| View projects | — | — | — | — | — | — | ✓ | ✓¹⁶ | ✓¹⁶ |
| Create or change projects | — | — | — | — | — | — | ✓ | — | ✓¹⁶ |

### Administration

| Task | View Only | Reporting | Data Entry | Forest Professional | Preview | Approver | Administrator | Project Viewer | Project Manager |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Maintain activity codes | — | — | — | — | — | — | ✓ | — | — |
<!-- tasks:end -->

### Notes

1. Licensee staff only find their own forest client's records. Ministry staff find everything.
2. Only openings the person may see. Ministry staff see every opening. Licensee staff see their own forest client's
   openings, plus openings in a few special categories that everyone may see. Opening event history (`History`) is opened from **Event Tracking > Openings** rather than **Search > Openings**, and `Details` is disabled in the opening lookup launched from Opening Inquiry.
3. Ministry staff (IDIR sign-in) only. Licensee staff (BCeID sign-in) can't run these reports, because the reports
   show every client's data.
4. Only on openings the person's organisation may change: licensee staff on their forest client's openings, district
   staff on their district's openings (plus a few special categories of opening that anyone with the role may
   change). The record's status must also allow it; for example, nothing on a retired opening or one being
   amalgamated can be changed. The Administrator may change every opening, but see
   [decision 1](#7-decisions-needed-from-the-business).
5. Approver: only openings in their own district. Not on retired openings or openings being amalgamated. Delete
   also needs an opening with no active cut blocks, forest cover, activities or declared milestones.
6. Project Manager links the project; changing the activity also needs Data Entry or higher.
7. Only on approved or free-growing openings the person may change (note 4). A Forest Professional can't change or
   undeclare a milestone declared for a different forest client. RESULTS asks the person to confirm they are
   authorised before the first declaration in a session.
8. District staff: licences in their district. Licensee staff: their own forest client's licences. The
   Administrator: any licence.
9. Only items in the person's own district. The Administrator: any district.
10. Only items in the person's own district, only if they are not also an Approver or Administrator, and only once
    per item. Preview is an add-on: the person also needs a main role to open the inbox.
11. Only items in the person's own district.
12. Only regimes that belong to the person's district or forest client, or new ones. Regimes linked to a Forest
    Stewardship Plan can only be changed by the Administrator or timber sales office staff.
13. Own district only. The Administrator chooses any district.
14. The buttons show but are greyed out, as in old RESULTS. A Forest Professional or higher is needed (see
    [decision 6](#7-decisions-needed-from-the-business)).
15. Ministry staff only; district staff only in their own district. Licensee staff can't.
16. Project roles see projects in every organisation. District staff can change only the projects in their own
    district.

## 4. Which role should I grant?

Start with who the person is, then what they need to do. Give the **one** main role that covers the most they need
to do, and add Preview or a project role only if needed.

```mermaid
flowchart TD
  Start(["Who is the person?"]) --> Lic["Licensee staff<br/>(BCeID sign-in)"]
  Start --> Dist["Ministry district staff<br/>(IDIR sign-in)"]
  Start --> HQ["Ministry headquarters staff<br/>(IDIR sign-in)"]

  Lic --> L1{"What do they need?"}
  L1 -- "Look only" --> LVO["Licensee View Only *"]
  L1 -- "Enter data" --> LUP["Licensee Data Entry *"]
  L1 -- "Declare milestones,<br/>s.108 applications" --> LDE["Licensee Forest Professional *"]

  Dist --> D1{"What do they need?"}
  D1 -- "Look only" --> DVO["District View Only"]
  D1 -- "Look and run reports" --> DRP["District Reporting"]
  D1 -- "Enter data" --> DUP["District Data Entry"]
  D1 -- "Declare milestones,<br/>s.108 applications" --> DDE["Forest Professional"]
  D1 -- "Approve" --> DAP["District Approver"]
  D1 -- "Recommend to the approver" --> DPR["District Preview<br/>+ a main role"]

  HQ --> H1{"What do they need?"}
  H1 -- "Look only" --> HVO["HQ View Only *"]
  H1 -- "Look and run reports" --> HRP["HQ Reporting *"]
  H1 -- "Run RESULTS" --> SA["Administrator"]
```

\* *Not available yet.* Until it is, grant the district-named role (for example `RESULTS_UPDATE`) with the
licensee's forest client, or ask the RESULTS team for headquarters users.

Add-ons, granted **with** a main role:

- **District Preview**: district staff who pre-approve submissions for the approver.
- **Project Viewer** / **Project Manager**: staff who view or run silviculture projects.

The same guidance as a table:

| The person is… | and needs to… | Grant | Organisation to choose in FAM |
|---|---|---|---|
| Licensee staff | look only | Licensee View Only * | Each forest client they work for |
| Licensee staff | enter data | Licensee Data Entry * | Each forest client they work for |
| Licensee staff | declare milestones or prepare s.108 applications | Licensee Forest Professional * | Each forest client they work for |
| District staff | look only | District View Only | Their district |
| District staff | look and run reports | District Reporting | Their district |
| District staff | enter data | District Data Entry | Their district |
| District staff | declare milestones or prepare s.108 applications | Forest Professional | Their district |
| District staff | pre-approve for the approver | District Preview, plus one main role above | Their district |
| District manager or delegate | approve | District Approver | Their district |
| Headquarters staff | look only | HQ View Only * | None |
| Headquarters staff | look and run reports | HQ Reporting * | None |
| Headquarters business administrator | run RESULTS | Administrator | None |
| Anyone above | view silviculture projects | add Project Viewer | None |
| Anyone above | run silviculture projects | add Project Manager | None |

Things to avoid:

- **Licensees can't be Approvers, Preview or Administrators.** These roles are for ministry staff.
- **Don't give someone both Approver and Preview.** An Approver can't pre-approve, so Preview adds nothing.
- **Don't give an Administrator the Approver role as well.** It limits them to one district for retiring and
  deleting openings (see [decision 6](#7-decisions-needed-from-the-business)).
- **Headquarters staff who need to enter data, declare or approve** have no headquarters role for it yet (see
  [decisions 2 and 3](#7-decisions-needed-from-the-business)).

## 5. What is different from old RESULTS

Each role can do the same things as in old RESULTS: the new system copies old RESULTS' permissions. The
differences people will notice are listed here.

| What | Old RESULTS | New RESULTS |
|---|---|---|
| Where roles are granted | WebADE | FAM. The organisation is part of the role granted. |
| Number of roles | 9 | 15 (6 of them not available yet; see [section 2](#2-the-roles)) |
| Licensee opening search by number | A licensee could open any opening by typing its number | Licensees only find their own forest client's openings, however they search |
| Add New on the standards search | View Only and Reporting users could press it | Hidden for them, as old RESULTS' permissions intended |
| Reports | A separate reporting system | Inside RESULTS, for ministry staff (IDIR) only |
| Rules checked when saving | Many rules only greyed out buttons | The same rules are also checked when saving. If something changed in the meantime (for example, the opening's status), the save is refused with a message |
| Comments | Could be added to any opening the person could see | Only on openings the person may change, like every other change (to confirm: [decision 6](#7-decisions-needed-from-the-business)) |
| Region-level access | Some users had a region as their organisation | No region roles. Users are district, licensee or headquarters |
| Opening search `History` & lookup `Details` | Opening search offered `History`; opening lookup from Opening Inquiry still offered `Details` | `History` is shown only on **Event Tracking > Openings** (omitted from **Search > Openings**); `Details` is disabled when launching the opening lookup from Opening Inquiry |
| Opening header Actions menu & post-delete redirect | Actions sat on the summary card or bottom of Opening Inquiry (`SP Map`, `History`, `Add`, `Delete`, `Retire`) and unauthorized clicks could raise errors; deleting cleared `/openings` | `Download report`, `Site plan map`, `History`, `Create an opening`, `Delete`, and `Retire` live in the shared header combo/Actions menu on all 9 tabs; actions a role cannot use or that do not apply to the opening status are hidden (never disabled); deleting redirects to **Opening search** |

## 6. Help desk: "Why can't I…?"

First check the person's roles and organisations in FAM, then look up the task in
[section 3](#3-what-each-role-can-do).

| The person says… | Likely reason | What to do |
|---|---|---|
| "I get a 'no access' page after signing in" | They have no RESULTS role, or only one of the six roles that are *not available yet* | Grant the right role ([section 4](#4-which-role-should-i-grant)). For licensees, use the district-named role with their forest client for now |
| "I'm asked to pick an organisation" | They hold roles for more than one forest client | Pick the client they are working for. They can switch later |
| "I can't find an opening" or "It belongs to another licensee" | The opening belongs to a different forest client, or they picked the wrong client | Check the opening's client and the client they picked |
| "The button is missing" | Their role can't do this | Check the task in [section 3](#3-what-each-role-can-do); grant a higher role if appropriate |
| "The button is greyed out" | The opening is in another district or belongs to another client, or its status doesn't allow the change (for example, retired, submitted or being amalgamated) | Check the opening's district, client and status |
| "I pressed Save and got an error" | Someone else changed the record, its status changed, or it is outside their organisation | Refresh the page and try again. If it persists, check their organisation |
| "I can't run reports" | They signed in with BCeID (licensee) | Reports are for ministry staff only |
| "I can't pre-approve" | They are also an Approver or Administrator, the item is in another district, it is already pre-approved, or they don't have District Preview | Check their roles and the item's district |
| "Save and Submit on the s.108 application are greyed out" | They are Data Entry | A Forest Professional or higher is needed |
| "I can't see projects" | They have no project role | Add Project Viewer or Project Manager |
| "As Administrator, I can't save changes to a district's opening" | A known issue ([decision 1](#7-decisions-needed-from-the-business)) | Report it to the RESULTS team |

## 7. Decisions needed from the business

The new system copies old RESULTS, including some odd behaviour. These are the points the business needs to
confirm or decide. Each has a recommendation.

1. **Administrator and district openings.** Today, RESULTS refuses an Administrator's changes to most district
   openings, because an Administrator has no district and the "may this person change this opening?" check needs
   one. In old RESULTS, Administrators had a headquarters organisation, so this worked. *Recommendation: the
   Administrator may change every opening, as before. The RESULTS team will fix this.*
2. **Headquarters staff who enter data or declare milestones.** Old RESULTS allowed Data Entry and Forest
   Professional without an organisation (headquarters). No headquarters version of these roles was created in FAM.
   *Decision: are there any such users? If so, HQ versions will be added.*
3. **Headquarters approvers.** District Approver and District Preview need a district. *Decision: are there any
   headquarters approvers who aren't Administrators? If so, how should they be set up?*
4. **No region-level access.** Region-level users would be treated like headquarters users. *Decision: confirm no
   region-level roles are needed.*
5. **Licensee Reporting and reports.** Reports are for ministry staff only, so Licensee Reporting can do no more
   than Licensee View Only, although the FAM descriptions of the licensee roles mention reports. *Decision: keep
   Licensee Reporting (and fix the descriptions), drop it, or ask for reports that licensees may run on their own
   data.*
6. **Old behaviour kept on purpose.** Confirm each one is still wanted:
   - Data Entry sees the s.108 relief Save and Submit buttons, but they are greyed out. *Keep, or let Data Entry
     prepare applications?*
   - An Administrator who also holds Approver is limited to their own district when retiring or deleting.
     *Recommendation: don't grant both roles; the code can be changed if needed.*
   - View Only and Reporting no longer see Add New on the standards search. *Recommendation: confirm.*
   - Comments can only be added to openings the person may change. *Recommendation: confirm.*
   - District Preview can also not approve (send back) items, not only pre-approve them. *Recommendation:
     confirm.*
   - View Only shows a few buttons that look like changes (for example, Amendment Request on stocking standards),
     but nothing can be saved. *Keep, or hide them?*
   - Data Entry can't use the client lookup on the activity screens, although Reporting can. *Keep as is, or add
     it?*
7. **New messages.** Some refusals now show new message texts (for example, when a required note is missing on a
   milestone). *Decision: confirm the wording.* The list is in the [migration plan](migration-plan.md)
   (security rows S9 to S18).

Also being checked by the RESULTS team (no decision needed): that the copy of old RESULTS' permissions matches
production before go-live.

## 8. Words used in this guide

| Word | Meaning |
|---|---|
| Amalgamation | Combining several openings into one new opening |
| Amendment | A requested change to an opening's approved stocking standards, which needs approval |
| BCeID / IDIR | The sign-ins for licensee staff (BCeID) and government staff (IDIR) |
| FAM | Forest Access Management, where RESULTS roles are granted |
| Forest client | A licensee company, identified by its client number |
| Inbox | The list of submitted items waiting to be accepted, pre-approved or approved |
| Milestone | A stage an opening must reach, such as regeneration or free growing, declared by a forest professional |
| Opening | An area harvested or disturbed that must be reforested, tracked in RESULTS |
| Pre-approve | A district reviewer's recommendation to the approver |
| s.108 relief application | A request under section 108 of the Forest and Range Practices Act for relief from reforestation obligations after a natural disturbance |
| Standards regime | A reusable set of stocking standards (which trees, how many) that openings use |
| Status | Where a record is in its life: draft, submitted, approved, retired and so on |
| Treatment regime | A planned set of silviculture treatments that can be copied to openings |

## Keeping this guide current

When a change to RESULTS changes what a role can do, update [rbac.md](rbac.md) and this guide in the same pull
request. An automated check of the task tables in section 3 against the permission list is planned with the
[rbac.md drift test](rbac.md#11-follow-ups).
