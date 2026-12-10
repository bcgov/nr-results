# frontend/AGENTS.md

React 19 + TypeScript (strict) + Vite + Carbon SPA. Each screen reproduces a legacy RESULTS screen. Root rules:
[../AGENTS.md](../AGENTS.md). Visual rules: [docs/ui-conventions.md](../docs/ui-conventions.md). Read it before any UI change.

## Where things go
- A screen lives in `src/pages/<area>/<feature>/`:
  - `<Name>Screen.tsx` (or `*Tab.tsx` / `*Page.tsx` + `*Panel.tsx` for searches)
  - `<name>Api.ts`: types and fetch calls
  - `<Name>Screen.scss`: only what is particular to the screen
  - `<Name>Screen.test.tsx`
  - Search services shared with lookups live in `src/services/`.
- Navigation:
  - menu screens: `routes/routePaths.ts` (`NAV`, each leaf gated by its legacy entry `action`)
  - opening tabs: `routes/openingTabs.ts` + `pages/opening/tabScreens.ts`
  - sub-routes: the area's `*Routes.tsx`
- Shared UI:
  - `components/`: `ReadOnlyField`, `Modal`, `ConfirmationModal`, `core/DestructiveModal`, `EmptyState/NoResults`, `ClientComboBox`, `ScreenUnavailable`
  - `components/search/`: lookups, `RuleErrorNotification`, `SearchResultsTable`, `usePagedSearch`
  - styles: `styles/_forms|_search|_tables|_opening|_dialogs.scss`
- Imports use the `@/` alias for `src/`. Prettier: single quotes, trailing commas, width 100.

## Patterns every screen follows
- **API calls:** `apiFetch(path, init)` (native fetch with the bearer token). On `!res.ok`, `throw await toRuleFailure(res, '<fallback text>')`.
  There is no Axios, react-query or generated client; follow the root rule on fetch.
- **Gating:**
  - export the legacy action constants: `export const SCREEN = 'RESULTS305MULTITENUREACTION'`, `SAVE = \`${SCREEN}/Save\``
  - a button is enabled when `useMe().can(action)`; opening tabs also need `useOpening().saveEnabled(SAVE)`, plus the
    screen's status locks (legacy `getSaveEnabled`)
  - the server re-checks everything, so UI gating is for display only
- **Opening tabs:**
  - send `keyCheck()` with every write; call `reload()` after a successful write
  - mark edit forms with `useDirtyForm(id, dirty)` and wrap Save in `confirmDiscard(...)`
- **Errors:**
  - a failed request: `RuleErrorNotification failure={...}` and `fieldError(failure, 'field')` for `invalidText`
  - otherwise snackbars via `useErrorToast` / `useMessageToasts` (`context/notification`)
- **Legacy texts are verbatim.** Success and confirm texts are exported constants (`SAVE_SUCCESS = 'Save successful.'`)
  so tests import them. Rule messages come from the server; never reword them in the UI.
- **Comments say which legacy piece the code mirrors** (`legacy clearSaveBean`, `pg:pager maxPageItems="4"`). Keep them when you edit.
- Code lists: `useCodeList('<legacy lookup code>')`. Colours: Carbon tokens only.

## Tests
- `npm run typecheck && npm run lint && npm run test:unit` (Vitest, jsdom, globals).
  One folder: `npx vitest run --mode test src/pages/opening/tenure`.
- Screen tests:
  - mock the screen's `*Api.ts` with `vi.mock('./xApi', ...)`
  - render inside the contexts the screen uses (`MeContext`, `OpeningContext`, `NotificationProvider`, `UnsavedChangesProvider`)
  - assert with the exported constants
- E2E ([e2e/README.md](e2e/README.md)):
  - `mocked/` forges users and answers every API call in the browser. An unlisted write fails the spec, so update its
    mocks when a screen's requests change.
  - `role-access.spec.ts` is written by hand on purpose.
  - `signed-in/` asserts headings and fields against the real API (read-only).
  - Never name environment data (ids, clients) in specs.
