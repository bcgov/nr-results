---
name: screen-review
description: Review, redesign or fix ported RESULTS screens against their legacy behaviour. Use whenever a change touches a ported screen or its shared search/list components, including page titles or guidance text, labels, validation or rule messages (messages/legacy.properties), defaults, enablement or permissions, even when no screen number is given or the change spans many screens. Also use when given a legacy screen number (e.g. 305, 311, 201, SIL56), and to record a deliberate departure from legacy in the decision register.
---

# Screen review

Each screen was ported 1:1 from legacy RESULTS. The team now reviews it screen by screen and changes the design or
code. This skill covers gathering the context, reviewing the screen, and keeping every linked file in step.

## 1. Gather context

Run the finder first. It lists the screen's frontend and backend files, tests, e2e specs, legacy spec headings
with line numbers, register rows, parity rules, and WebADE actions with their roles:

```bash
.github/skills/screen-review/scripts/find-screen.sh 305      # or 311, 201, SIL56 ...
```

- Read each legacy section from its heading line to the next heading of the same level (view range). Never
  load `docs/legacy/*.md` whole: together they are about 24k lines.
- Shared pieces the finder does not list, because they don't name the screen number:
  - opening tabs: `docs/opening-writes.md`, `context/opening`, `api/opening/{tombstone,write}`
  - searches: `components/search`, `docs/legacy/screens.md` "0. Common mechanisms"
  - area docs: `docs/{activities,forest-cover,milestones,inbox,standards,projects,...}.md`
- Where the docs are silent or disagree with the code, use the `legacy-trace` skill (`.github/skills/legacy-trace/SKILL.md`).

## 2. Classify every change before making it

| Kind | Examples | What it needs |
|---|---|---|
| **Design** | Layout, Carbon component choice, grouping, spacing, empty states, toasts vs inline, page title, label casing | Follow `docs/ui-conventions.md`. No register row. |
| **Behaviour** (parity) | What is saved, validations, rule messages, defaults, enablement, who may do what, row order, navigation after an action | Match legacy, or record a deliberate deviation (§5). |

If it's unclear which kind a change is, say so and ask. Don't treat a behaviour change as design.

## 3. Review checklist

Check the screen against its legacy section and register rows:

- **Fields, columns, buttons**: match `screens.md` (names, order, maxlengths, read-only states, paging size).
- **Enablement (UI)**: each button is `can('<SCREEN>ACTION/<Label>')`. For an opening tab, also `useOpening().saveEnabled(...)`,
  plus the screen's status locks, as legacy `getSaveEnabled` did.
- **Server gates**: every endpoint has `@PreAuthorize("@webade.can('<exact legacy action>')")`. Opening writes go
  through `OpeningWriteSupport.begin` (key-changed test and write fence). The server enforces the status locks the UI applies.
- **Rules**: one service method per legacy rule, citing its source. Failures use the legacy message key
  (`messages/legacy.properties`, verbatim); new keys go in `messages/results.properties`.
- **Register rows**: each Fixed/Keep row for the screen is what the code does. List the open "Ask" rows.
- **UI conventions**: sections, form grid, dialogs, snackbars vs inline, `NoRecords`/`NoSearchResults`, Carbon tokens only.
- **Tests**: a unit test per rule, a MockMvc role-gate test per endpoint, a screen test (`*.test.tsx`), and mocked e2e for writes.

Report findings as a table: *Area | Finding | Legacy source (doc section or file:line) | Code (file:line) |
Kind (design / parity bug / deliberate deviation / open question)*. Separate what you verified from what you inferred.

## 4. Change in lockstep

| You changed | Also update |
|---|---|
| Screen UI | Its `*.test.tsx`. Signed-in smoke `frontend/e2e/signed-in/*` if headings, labels or fields it asserts changed. Mocked specs if what the screen sends changed. |
| Request/response shape | The screen's `*Api.ts`, the backend record, the controller test's `jsonPath`s, and the e2e mock answers (`frontend/e2e/mocked/*`, `helpers/`) |
| Who sees or may do what | `e2e/mocked/role-access.spec.ts` (written by hand, on purpose). Never edit `security/webade-action-grants.csv` (legacy data, regenerated). |
| SQL | Service/DAO tests. `SqlCatalogTest` (offline). The Oracle SQL check is listed for the team (`docs/parity-testing.md`). |
| Behaviour that a doc describes | The area doc (`docs/<area>.md`) and, for a departure, §5 |

## 5. Record a deliberate deviation

When the team decides the new app should behave differently from legacy:

1. Pick the next free id in the right series (R data/rules, S security, M messages, T transactions, U uploads):
   series=R # change to S, M, T or U for the other register series
   grep -oE "^\| ${series}[0-9]+" docs/migration-plan.md | tr -cd '0-9\n' | sort -n | tail -1
2. Add the row to its table in `docs/migration-plan.md` ("Decision register"):
   `| R86 | <legacy behaviour> | <legacy source> | **Fix** / **Change** / **Keep** (+ ✅ when done; "confirm"/"ask" if pending) |`.
3. If the business must rule on it, add an entry to `docs/business-decisions.md` under its audience.
4. If the legacy parity ITs would report it, add a rule to `backend/src/test/resources/parity/expected-differences.json`
   citing the register id. Only rows marked Fix, Fixed or Change may be cited; a unit test enforces this.
5. Cite the id in the code comment at the change (e.g. `// R86: ...`).

## 6. Validate

```bash
cd frontend && npm run typecheck && npm run lint && npx vitest run --mode test src/pages/<area>
cd backend && ./mvnw -B -DskipITs verify            # or -Dtest='<Class>Test' for the touched package
```

Mocked e2e needs a running SPA: `E2E_BASE_URL=... npx playwright test --project=mocked` (see `frontend/e2e/README.md`).
