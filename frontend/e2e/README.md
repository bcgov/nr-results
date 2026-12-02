# RESULTS end-to-end tests

Playwright drives the real SPA against a deployed backend (auth, Oracle `THE`
schema, FAM). Adapted from nr-fsp-new (FSPTS). Four projects:

| Project | Specs | Credentials | Writes |
|---------|-------|-------------|--------|
| `public` | `public/` | none | none |
| `setup` | `auth.setup.ts` | IDIR test account | none (signs in, saves `e2e/.auth/`) |
| `chromium` | `signed-in/` | IDIR, via `setup` | **none** (read-only smoke) |
| `writes` | `writes/` | IDIR, via `setup` | opt-in, self-cleaning (`E2E_ALLOW_WRITES=true`) |

`Google Chrome`, `firefox`, `safari` and `Microsoft Edge` run the same specs as
`chromium` in other browsers.

## Running

`E2E_BASE_URL` is required by every project (there is no default; failing fast
beats a stale URL).

```bash
cd frontend
npx playwright install --with-deps chromium
export E2E_BASE_URL=https://<test slot host>      # or http://localhost:3000

# Signed-out smoke (CI runs this after every deploy)
npx playwright test --project=public

# Sign in once. Programmatic when E2E_IDIR_USER / E2E_IDIR_PASSWORD /
# E2E_IDIR_TOTP_SECRET are set, otherwise a headed browser waits for you.
npm run e2e:login                                  # = playwright test --project=setup --headed

# Signed-in read-only smoke of every ported screen
npx playwright test --project=chromium             # = npm run e2e

# Opt-in write flows (see "Write project" below)
E2E_ALLOW_WRITES=true E2E_WRITE_OPENING_ID=<test opening> npx playwright test --project=writes

# List what would run, no browser or credentials needed
npx playwright test --list
npm run e2e:report                                 # open the last HTML report
```

`setup` reuses `e2e/.auth/user.json` + `session-storage.json` when both exist;
the BC Gov SSO refresh token lasts 30 minutes, so re-run `npm run e2e:login`
when tests start bouncing to the login page or getting 401s. In CI
(`.github/workflows/reusable-tests.yml`) the `chromium` project runs after
`public` whenever `E2E_IDIR_USER` is configured.

## Signed-in smoke (`chromium`, read-only)

Every test opens a screen, asserts its key headings/fields/tables, and checks
that no Carbon error notification and no "Not yet available" placeholder is
shown. A shared fixture (`helpers/smoke.ts`) also fails a test on any uncaught
page error or any 5xx/401 API response. Only Search / Go / Details / History /
tab and link navigation are used: no Save, Submit, Approve or Delete.

**Role awareness.** The side nav only offers screens the signed-in role may
enter (`src/routes/routePaths.ts`). For menu screens the test asserts the
forbidden page shows exactly when the menu entry is missing, then skips the rest
(annotation `forbidden`). Opening tabs do the same against the tab bar (a
disabled tab must be refused by the route guard). Sub-checks that find no data
(no activity rows, an empty inbox, ...) are recorded as `no-data` annotations
in the report instead of failing.

| Spec | Screens |
|------|---------|
| `searches.spec.ts` | SIL56, RESULTS105, 110, 120, 125, 501, 520 (+ 525 via Details), SIL21, SIL35, SIL52, SIL67; SIL56 and 501 open a Details row |
| `opening.spec.ts` | Openings criteria + Go; tabs: 301 Inquiry, 130/131 comments, 305 Multi-Tenure, 310 + 313/314 SU history, 315 + 316 disturbance + 317 activity detail, 521 Projects, 320 + 321 detail + 329 history, 325 Milestones, 330 Land Status, 401 Attachments; tab bar vs. route guard for all nine tabs |
| `maps.spec.ts` | 335 Site Plan, 336 Forest Cover, 342 overlay, 337 Activity (from an activity row's Map link): title, header fields and map container (or "No spatial data"); tiles are not waited for |
| `inbox.spec.ts` | 201 Inbox Search; 205 Standards Proposal and 210 Amalgamation from the first matching row (or the ids below) |
| `submissions.spec.ts` | 108, 341, 345 (criteria render, nothing loaded), XML submission list and a detail |
| `admin.spec.ts` | 501 Standards Admin -> 505/205, 510 Activity Maintenance (Go), 515 District Options (Go), 530 list (Go) -> 531 details |
| `event-tracking.spec.ts` | Event Tracking SIL56 -> History -> 610 -> 615 (or 314), Event Tracking Standards Search -> 610 |
| `projects-reports.spec.ts` | 525 Maintain Project, Reports |

### Environment variables (all optional)

| Variable | Used for | Default when unset |
|----------|----------|--------------------|
| `E2E_OPENING_ID` | Opening shell, tabs, maps, opening-id searches, event tracking | **Discovered**: SIL56 search, Date Type = Disturbance, From = `E2E_DISCOVERY_FROM`, user's default org unit; first row's Details |
| `E2E_DISCOVERY_FROM` | Discovery search start date (YYYY-MM-DD) | two years ago |
| `E2E_CLIENT_NUMBER` | SIL21 Client Search (legacy answers zero rows with an error, so it must exist) | `00001271` |
| `E2E_BGC_ZONE` | SIL52 BGC search | `IDF` |
| `E2E_STANDARDS_ID` | 501 search / 505 details | Default Standards Indicator = Yes, first Details row |
| `E2E_PROJECT_ID` | 520 search, 525 | Org Unit + Project Status defaults (or first options) |
| `E2E_INBOX_STANDARDS_ID` | 205 opened directly | first inbox `Standards` row with Details |
| `E2E_AMALGAMATION_ID` | 210 opened directly | first inbox `Amalgamate` row with Details |
| `E2E_XML_SUBMISSION_ID` | XML submission detail | first row of the list |

Selects with no default (Base on SIL67/510, Org Unit on 201/530, District on
515) take their first option. Searches clear their saved criteria per page
load (`results:*Search*` sessionStorage keys), so results never leak between tests.

## Write project (`writes`, opt-in)

Every spec skips unless `E2E_ALLOW_WRITES=true`. It needs an account that may
update the target opening.

| Spec | Needs | Data touched | Cleanup |
|------|-------|--------------|---------|
| `comments-attachments.spec.ts` comment | `E2E_WRITE_OPENING_ID` (never discovered), optional `E2E_COMMENT_TYPE` (default: first type other than STOCKING) | inserts one `SILVICULTURE_COMMENT` row ("E2E e2e-<suffix>") plus its `OPENING_COMMENT_LINK` row | deletes both in the same test; neither table is audited (no audit rows), only the id sequence advances |
| `comments-attachments.spec.ts` attachment | `E2E_WRITE_OPENING_ID` | uploads a ~40-byte `e2e-<suffix>.txt` (virus-scanned), one `THE.OPENING_ATTACHMENT` row + one object-storage object | deletes the row; the object is removed after the delete commits; not audited |
| `xml-validation.spec.ts` schema rejection | nothing | none: a `<notResults/>` file is refused with 422 before anything is stored | n/a |
| `xml-validation.spec.ts` validation only | `E2E_XML_FILE` (a valid RESULTS XML the account may submit for: its client/district must match the account's grants) | no `THE` table changes (each opening is rolled back), but it takes a submission id, stores the submission record and original file in object storage (`xml-submissions/<id>/...`), lists as "(validation only)" in XML Submission and may e-mail the submitter | none possible from the UI; the record is labelled validation only |

If a write test fails between add and delete, find the leftover by its
`e2e-<base36 time>-<rand>` suffix (comment text / attachment description and
file name) on `E2E_WRITE_OPENING_ID` and delete it from the opening's Comments
or Attachments screen.

The upload flows need a reachable virus scanner (or a fail-open backend);
otherwise the upload answers "Virus scan unavailable" and the test fails.

## Auth mechanics (carried over from FSPTS)

- `auth.setup.ts` signs in through the standard realm's **IDIR - MFA**
  integration. With `E2E_IDIR_TOTP_SECRET` it answers the Entra MFA prompt with
  a TOTP code (`totp.ts`), per the bcgov sso-docs "automating MFA" guide. The
  secret is the base32 key from My Sign-Ins -> Add sign-in method -> Microsoft
  Authenticator -> "Set up a different authentication app" -> "Can't scan QR code?".
- oidc-client-ts keeps the tokens in sessionStorage, which Playwright's
  `storageState` does not capture; `fixtures.ts` restores the saved snapshot
  before each test and writes the rotated tokens back after it. That is why the
  suite runs serially (`workers: 1`): parallel contexts would race the rotating
  refresh token.
- Traces are off in CI and setup never records traces or screenshots: a trace
  embeds the storage state (tokens) and typed values (password), and CI uploads
  the report from a public repo.
