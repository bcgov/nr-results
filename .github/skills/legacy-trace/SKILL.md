---
name: legacy-trace
description: Trace legacy RESULTS behaviour to its source (Struts action, form, JSP, package map, Oracle PL/SQL) when docs/legacy is silent, ambiguous or disagrees with the port. Use for "what did legacy do", a disputed rule, or verifying a file:line citation.
---

# Legacy trace

Adapted from nr-silva's `legacy-results-exploration` skill.

## Start with the distilled specs

`docs/legacy/` was written from the sources below and already cites them. Look there first, read by heading
(see the `screen-review` finder for line numbers), and go to source only when:
- the spec is silent or ambiguous;
- the spec and the port disagree;
- a citation must be checked.

## Locate the source repositories

Legacy sources are reference material outside this repo. Never modify them, copy them in, or commit them.

1. Look next to this repository: the legacy web app at `../nr-results-legacy` (a clone of `bcgov-c/nr-results`,
   called `nr-results/` in the docs' citations) or `../nr-results`, and the DDL at `../nr-mof-db`.
2. If either is missing, ask the developer for its path. Do not scan the filesystem.
3. Ignore `../nr-results-brain`: its AGENTS.md describes a different, unbuilt architecture.

| Resource | Location (under the legacy repo, `source/ear/src/main/`) |
|---|---|
| Struts routes, action/form mapping | `webapp/WEB-INF/struts-config.xml` |
| Screen JSPs, client-side JS | `webapp/results<NNN>*.jsp`, `webapp/javascript/` |
| Actions / forms | `java/ca/bc/gov/mof/results/web/action/`, `.../web/form/` |
| Beans, package descriptors | `java/ca/bc/gov/mof/results/data/beans/`, `.../data/pkgdefinitions/` |
| Bean → package/procedure map | `webapp/WEB-INF/packagemap.xml` |
| Message texts | `resources/ApplicationResources.properties` (ported verbatim to `backend/.../messages/legacy.properties`) |
| WebADE grants | `database/dml/webade/RESULTS_action_lnk.sql` (repo root; ported to `security/webade-action-grants.csv`) |
| Oracle specs / bodies | `../nr-mof-db/scripts/THE/PACKAGES/`, `PACKAGE_BODIES/` (`V<version>__<NAME>.sql`, highest V is current) |
| Procedures, functions, triggers | `../nr-mof-db/scripts/THE/{PROCEDURES,FUNCTIONS,TRIGGERS}/` |
| Tables, views, types | `../nr-mof-db/scripts/THE/{TABLES,VIEWS,TYPES}/`. A "table" in SQL may be a view (`R__*_<NAME>.sql`), so read its FROM. |

Precedence when sources disagree (`docs/migration-plan.md`): nr-mof-db DDL and the 2023 production dump, then
`nr-results/database/ddl`, then tech specs.

## Trace

`JSP → Struts action → form/bean → packagemap.xml → pkgdefinition → Oracle routine → tables/triggers`

1. Find the screen in `struts-config.xml` and the JSP (`results<NNN>`), then the action (`Results<NNN>*Action`).
2. In the action, find the handler for the button and the `P_ACTION` it sets.
3. Resolve the bean in `packagemap.xml` to package and procedure, then confirm with the pkgdefinition.
4. Read the package body. Follow `MAINLINE`'s dispatch on `P_ACTION` to the local procedure, then only the tables,
   triggers and helpers that matter to the question.

Search with `rg` in these locations and read with line ranges. Never infer a package from a screen number alone.

## Report

- The call chain, with exact paths and `file:line` (e.g. `Results305MultiTenureForm.java:393-401`,
  `V9.00799__RESULTS_305_MULTI_TENURE.sql` body lines). This is the format the port's comments use.
- Verified behaviour, kept separate from inference. List anything unresolved.
- If the port differs, say whether a register row covers it (`docs/migration-plan.md`), or that one is needed
  (`screen-review` §5).
