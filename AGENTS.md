# AGENTS.md

Repository facts for automated coding assistants. Teams may edit or remove this file.

## Layout
- `backend/` (Spring Boot 4.1 on Tomcat, Java 21, Maven wrapper), `frontend/` (Vite, React 19, Carbon, Caddy). Modelled on `nr-fsp-new` (FSPTS), moved to Boot 4 as `nr-hbs` did; see `docs/reference/fspts-architecture.md`
- No app-owned database or migrations: the backend reads and writes the shared Oracle `THE` schema tables directly (no legacy PL/SQL packages); DDL lives in `nr-mof-db`
- OpenShift templates (not Helm): `backend/openshift.deploy.yml`, `frontend/openshift.deploy.yml`, `frontend/openshift.route.yml`
- Workflows: `.github/workflows/` (deploys via `reusable-deploy.yml` with `secrets: inherit`, tests via `reusable-tests.yml`); PR → dev preview, merge → TEST, release → PROD
- Role-based access: `docs/rbac.md` maps every role to its screens, buttons and rules. Update it in the same change as `webade-action-grants.csv`, an `@PreAuthorize` gate, a frontend gate or an access rule. `docs/rbac-guide.md` is its plain-language version for business areas; update it too when what a role can do changes. A drift test against the grants CSV is pending (with the FAM `_CLIENT`/`_HQ` role mapping)
- Legacy behaviour specs: `docs/legacy/` (screens, Java rules, PL/SQL-to-table specs, ESF submissions). New code must match them; cite the section in comments
- HTTP requests: Prefer native `fetch` over Axios for new HTTP requests; use Axios only when native fetch is insufficient (e.g. upload progress tracking, complex interceptors).

## Build, test, run
- Full stack locally: `docker compose up` (needs BC Gov VPN and `backend/src/main/resources/application-local.properties`; profile `caddy` for the prod-like frontend)
- Backend (`cd backend`): `./mvnw -B -DskipITs verify` (unit + MockMvc tests on H2); `*IT` tests need Oracle
- Frontend (`cd frontend`): `npm ci`, `npm run typecheck`, `npm run lint`, `npm run test:unit`, `npm run build`; e2e: `npx playwright install --with-deps chromium`, then `E2E_BASE_URL=... npx playwright test --project=public --project=mocked` (no credentials: `mocked` forges users against a mocked API); `--project=chromium` is the signed-in read-only smoke and needs the IDIR test account. E2E specs never name environment data (`frontend/e2e/README.md`)
- Deploys to OpenShift run from GitHub Actions (PR open, merge, release), not from a workstation

## Shared actions
- Uses bcgov shared actions and workflows (`bcgov/action-*`, `bcgov/actions/*`, `bcgov/actions-openshift/*`, `bcgov/quickstart-openshift-helpers`). Use them as provided; don't copy or fork them.
- Never pin `@main`. Pin bcgov shared actions to a published release SHA with a `# vX.Y.Z` comment.
- Vanity Route TLS (`bcgov/actions-openshift/cert-keeper`) is strictly managed via the standalone workflow `.github/workflows/cert-keeper.yml` (daily schedule and `workflow_dispatch`, runs only when `vars.ROUTE_HOST` is set, uses the `prod` environment). Never embed `cert-keeper` into `pr-open.yml`, `merge.yml`, `release.yml`, or continuous deployment pipelines.

## Settings
- Automated agents must not change repository or organization settings. Settings changes are made by a person on the team with the setup scripts in `scripts/`; agents may run them only without `--apply`, which previews.
- After a repository is created from the template, suggest running `scripts/setup.sh`.
