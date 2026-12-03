# RESULTS end-to-end tests

Playwright drives the real SPA. Modelled on nr-fta and nr-fsp-new: a signed-out
smoke, a signed-in read-only smoke against the real API, and (as nr-fta's
role checks) forged users against a mocked API. **Nothing here names
environment data**: no opening, client, project or regime id, and no variable
to supply one. Real-API specs find their records through the UI and skip when
the environment has none; mocked specs make up every row.

| Project    | Specs           | Needs             | Backend                   | Writes                              |
| ---------- | --------------- | ----------------- | ------------------------- | ----------------------------------- |
| `public`   | `public/`       | nothing           | real (SPA only)           | none                                |
| `mocked`   | `mocked/`       | nothing           | **mocked** in the browser | mocked only                         |
| `setup`    | `auth.setup.ts` | IDIR test account | real                      | none (signs in, saves `e2e/.auth/`) |
| `chromium` | `signed-in/`    | IDIR, via `setup` | real                      | **refused**                         |

`Google Chrome`, `firefox`, `safari` and `Microsoft Edge` run the `signed-in/`
specs in other browsers.

## Running

`E2E_BASE_URL` is required by every project (no default: failing fast beats a
stale URL).

```bash
cd frontend
npx playwright install --with-deps chromium
export E2E_BASE_URL=http://localhost:3000          # or a deployed slot

npx playwright test --project=public               # signed-out smoke
npm run e2e:mocked                                 # every role, reports, searches, write flows

npm run e2e:login                                  # sign in once (see below)
npm run e2e                                        # signed-in smoke against the real API

npx playwright test --list                         # what would run; no browser or credentials
npm run e2e:report                                 # open the last HTML report
```

CI (`.github/workflows/reusable-tests.yml`) runs `public` and `mocked` after
every deploy, and `chromium` too when `E2E_IDIR_USER` is configured.

## Mocked project (`mocked/`)

`helpers/mockSession.ts` signs a browser context in as any user, with no
identity provider and no backend: every sessionStorage read of the
oidc-client-ts user (`oidc.user:*`) returns a forged one, and every `/api/`
call is answered in the browser by `helpers/mockApi.ts`. Other origins (the
realm, map tiles, fonts) are aborted, so the forged token never leaves the
page. `GET /v1/results/me` is built from the backend's own
`security/webade-action-grants.csv` (`helpers/grants.ts`), so a forged role is
granted exactly the legacy actions the server would grant it.

Each spec states the answers it relies on (`MockApi`: `'<METHOD> <path>'` →
body, function of the request, `reply(status, json)`, `ruleFailure(message,
field)` or `file(...)`). An unlisted GET answers 404 and an unlisted write 405,
so a screen sending a write the spec did not expect fails it.

| Spec                     | Covers                                                                                                                                                                                                                                                                                    |
| ------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `role-access.spec.ts`    | All nine roles: the exact menu, the route guard on every menu page, the opening tabs, `/` landing; no role / another app's role / a FAM marker only; signed out; licensees (no Reports; several clients → client picker); roles adding up                                                 |
| `reports.spec.ts`        | Catalog by group; empty and failed catalog; picking a report scrolls to and focuses its criteria; `?report=`; prompts by type with legacy defaults; the required-prompt check (no request); the run request, spinner and download; format choice; an API prompt error on its field; Clear |
| `searches.spec.ts`       | Every search screen: criteria and defaults, the request sent, rows and the empty state, legacy criteria rules, API rule failures, Clear, paging, Details navigation                                                                                                                       |
| `opening-writes.spec.ts` | Opening comments (add, edit, delete, rule failure), attachments (upload, delete), Opening Inquiry save; read-only roles not offered the buttons                                                                                                                                           |

The expectations in `role-access.spec.ts` are written out by hand, not derived
from `routes/routePaths.ts` or the grants, so changing who may do what takes
two edits, on purpose. What the server itself refuses is the backend
controller tests' job; these prove what each user is shown and what each screen
sends.

## Signed-in project (`signed-in/`, real API, read-only)

Every test opens a screen and asserts its headings, fields and tables, with no
Carbon error notification and no "Not yet available" placeholder.
`helpers/smoke.ts` holds every test to:

- **No writes.** The suite shares the environment's database with everyone and
  names no record it could safely change. Any non-GET API call is aborted and
  fails the test, except the POSTs that only read: the searches, tombstone
  lookups, the amalgamation selection checks and a report run.
- **No 5xx, 401 or 403** from the API (a 403 means a screen offered what the
  server refuses), and **no uncaught page error**.

Records are found, not named: an opening is the first row of an SIL56 search
on disturbance date in the last two years (`helpers/opening.ts`); a standards
regime, project or inbox item is the first row of its search. When a search
finds nothing, the test that needed it **skips** with the reason; a sub-check
with no data is recorded as a `no-data` annotation. Read the skip count: a skip
is a gap in that run's coverage, not a pass.

**Role awareness.** The menu offers only what the signed-in role may enter. For
menu screens a test asserts the forbidden page shows exactly when the entry is
missing, then skips (annotation `forbidden`); opening tabs do the same against
the tab bar.

| Spec                       | Screens                                                                                                                                                       |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `navigation.spec.ts`       | The account has a role; every offered menu entry opens its page by clicking it, the rest are refused; unknown addresses land on the role's first screen       |
| `searches.spec.ts`         | SIL56, RESULTS105, 110, 120, 125, 501, 520, SIL21, SIL35, SIL52, SIL67 run with criteria that match in any environment; SIL56, 501 and 520 open a Details row |
| `opening.spec.ts`          | Openings criteria + Go; tabs 301, 130/131, 305, 310 + 313/314, 315 + 316/317, 521, 320 + 321/329, 325, 330, 401; tab bar vs. route guard for all nine tabs    |
| `maps.spec.ts`             | 335, 336, 342, 337: title, header fields and map container (tiles are not waited for)                                                                         |
| `inbox.spec.ts`            | 201 Inbox Search; 205 and 210 from the first matching row                                                                                                     |
| `submissions.spec.ts`      | 108, 341, 345 criteria                                                                                                                                        |
| `admin.spec.ts`            | 501 Standards Admin → 505/205, 510, 515, 530 → 531                                                                                                            |
| `event-tracking.spec.ts`   | SIL56 → History → 610 → 615 (or 314); Standards Search → 610                                                                                                  |
| `projects-reports.spec.ts` | 525 Maintain Project; every report in the catalog opens and loads its prompt choices; the required-prompt check (no run)                                      |

Searches clear their saved criteria per page load (`results:*Search*`
sessionStorage keys), so results never leak between tests.

## The test user

The signed-in project uses whatever single role the IDIR test account holds in
FAM for the environment; it adapts to it (see role awareness). The broadest
coverage comes from `RESULTS_SYSTEM_ADMIN` plus `RESULTS_PROJECT_UPDATE`. Every
other role is covered by the mocked project.

## Auth mechanics (from FSPTS)

- `auth.setup.ts` signs in through the standard realm's **IDIR - MFA**
  integration. With `E2E_IDIR_USER`, `E2E_IDIR_PASSWORD` and
  `E2E_IDIR_TOTP_SECRET` set it signs in on its own, answering the Entra MFA
  prompt with a TOTP code (`totp.ts`), per the bcgov sso-docs "automating MFA"
  guide; otherwise a headed browser waits for you. The secret is the base32 key
  from My Sign-Ins → Add sign-in method → Microsoft Authenticator → "Set up a
  different authentication app" → "Can't scan QR code?". Keep it in a masked
  secret, never in the repo.
- oidc-client-ts keeps the tokens in sessionStorage, which Playwright's
  `storageState` does not capture; `fixtures.ts` restores the saved snapshot
  before each test and writes the rotated tokens back after it. That is why the
  suite runs serially (`workers: 1`): parallel contexts would race the rotating
  refresh token. Re-run `npm run e2e:login` when tests bounce to the login page
  or get 401s (the refresh token lasts 30 minutes).
- Traces are off in CI and `setup` never records traces or screenshots: a trace
  embeds the storage state (tokens) and typed values (password), and CI uploads
  the report from a public repo.

## Helpers

- `utils.ts`: `baseURL`, the two storage-state paths, `gotoProtected`
  (navigate and wait for the header, with a diagnostic dump on timeout).
- `helpers/nav.ts`: `PAGES`, every menu page with its path, nav id, section and
  heading. Mirrors `NAV` in `src/routes/routePaths.ts`; keep the two in step.
- `helpers/smoke.ts`: the signed-in guards and screen helpers (`enterOrSkip`,
  `runSearch`, `expectNoErrors`, ...).
- `helpers/opening.ts`: finding an opening through SIL56.
- `helpers/mockSession.ts`, `helpers/mockApi.ts`, `helpers/grants.ts`: the
  mocked project (above).
