# backend/AGENTS.md

Spring Boot 4.1 / Java 21 API that re-implements legacy RESULTS (Struts actions + `THE` PL/SQL packages) against
the shared Oracle `THE` tables. Layout and run commands: [README.md](README.md). Root rules: [../AGENTS.md](../AGENTS.md).

## Where things go
- Controllers: `api/controller/v1/<Screen>Controller` under `URL.BASE_URL` (`/api/v1/results`). Javadoc names the
  legacy screen and Struts path. Each endpoint has one `@PreAuthorize`.
- Screen logic: `api/<area>/<feature>/`, e.g. `opening/tenure`, `opening/stocking/edit`, `search/opening`, `inbox`.
  Class names carry the legacy screen number where there are several: `Su311Service`, `Amd312Dao`, `Std505Rules`, `Proj520Controller`.
- DTOs are Java `record`s. SQL is `NamedParameterJdbcTemplate` in `*Dao` classes. No ORM, no PL/SQL calls (D2).
- Shared opening write helpers: `opening/write` (`docs/opening-writes.md`). Audit: `audit/` (`docs/audit.md`).

## Port rules (`docs/migration-plan.md` "Porting conventions")
- **Cite legacy on every rule.** Class and method javadoc name the legacy routine and lines, e.g.
  `ADD (body 192-348)` or `Results305MultiTenureForm.getSaveEnabled (form :393-401)`. Keep the citations when you edit.
- **Authorization order:**
  1. `@PreAuthorize("@webade.can('<STRUTSPATH>/<Button label>')")`, the exact legacy action from `security/webade-action-grants.csv`
  2. `OpeningWriteSupport.begin(...)` on every opening write (key-changed test + `USER_CAN_UPDATE_OPENING`)
  3. the screen's status locks, in the service
  4. reads call `TombstoneService.requireViewable` first, as legacy `GET` did
- **Write template order** (`docs/opening-writes.md` §3): `@Transactional` → `begin` → status lock → rules → lock row →
  audit event → `LockedWrite` (revision-checked) → audit details → `touchOpening` where legacy did → re-read and return.
- **Errors:** `throw new BusinessRuleException(RuleViolation.error|fieldError(key, args...))`, returned as 422.
  Keys and texts come from `messages/legacy.properties` (verbatim legacy, do not reword). New keys go in
  `messages/results.properties`.
- **Stale revisions** always throw (`record.modified*`) and roll back (R7). Never catch one and carry on.
- **Audit rows are written in Java** (D10/D11). Triggers stay silent, so never rely on a trigger for audit.
- Legacy quirks are kept unless the register says Fix/Change. A deliberate difference gets a register row and a
  comment citing its id (see `.github/skills/screen-review/SKILL.md` §5).

## Tests
- `./mvnw -B -DskipITs verify` (H2 + mocks, no Oracle). One class: `./mvnw -B test -Dtest=MultiTenureServiceTest`.
- Per screen, in `src/test/java/.../<same package>`:
  - `*ServiceTest` / `*RulesTest`: one test per legacy rule, named after the behaviour, e.g. `save_retiredOrAmalgamatedOpeningIsLocked`
  - `*ControllerTest`: `@SpringBootTest @AutoConfigureMockMvc` with `jwt().jwt(j -> j.claim("client_roles", ...))`, one gate check per role
- `*IT` tests need Oracle (`RESULTS_IT_DB=true`, VPN) and are skipped in CI: SQL check, legacy read/write parity, report
  fills ([docs/parity-testing.md](../docs/parity-testing.md)). SQL is not verified against Oracle in CI. After changing SQL,
  run `SqlCatalogTest` offline and list the SQL check for the team to run.
- Expected parity differences: `src/test/resources/parity/expected-differences.json`. Only cite register rows marked Fix, Fixed or Change.

## Don't
- Edit `security/webade-action-grants.csv` or `audit/trigger-columns.csv` by hand (both are generated from legacy).
- Add Flyway or other migrations, or change `THE` DDL (it lives in `nr-mof-db`).
