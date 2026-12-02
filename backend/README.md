# RESULTS API (backend)

Spring Boot 4.1 / Java 21 stateless OAuth2 resource server. It reads and writes the shared
Oracle `THE` schema tables directly; the legacy RESULTS PL/SQL packages are not called.

## Layout (`src/main/java/ca/bc/gov/nrs/results/api/`)

| Package | Contents |
|---|---|
| `config/` | JWT decoder (cached JWKS, issuer + `azp` + role validators), MVC/logging config |
| `security/` | Role model (`ResultsRoles`, legacy hierarchy), FAM role parsing, authorities converter, **WebADE action matrix** (`WebadeActions`, bean `@webade`), legacy user context (`UserContext`), opening access rules (`OpeningAccessRules` / `ResultsAccessGuard`) |
| `controller/v1/` | REST controllers under `/api/v1/results` |
| `dao/` | Table-level SQL (each method cites the legacy routine it replaces) |
| `exception/` | `BusinessRuleException` / `RuleViolation` (legacy message keys), `RestExceptionHandler` |
| `client/`, `service/v1/` | ClamAV client and virus scanner |
| `util/` | Token claim helpers (`RequestUtil`, `JwtPrincipalUtil`) |
| `report/` | In-process JasperReports engine for the legacy JCRS reports: catalog, compile, fill, PDF/CSV export ([docs/reports.md](../docs/reports.md)) |

Resources: `messages/legacy.properties` is the legacy `ApplicationResources` bundle, verbatim;
`security/webade-action-grants.csv` is the legacy `ACTION_LNK` matrix; `reports/results/` holds the
report templates (`<ID>/report.json` + JRXML, `_shared/`, `_images/`), `fonts/` the Arial font extension.

## Authorization, in order

1. JWT valid for this app (`azp`) and carrying a RESULTS role.
2. `@PreAuthorize("@webade.can('<legacy action>')")`, the same screen/button action legacy WebADE checked.
3. `ResultsAccessGuard.assertCanUpdateOpening(...)` on every opening write (legacy `USER_CAN_UPDATE_OPENING`).
4. Screen status locks in the service.

## Run and test

```bash
./mvnw -B -DskipITs verify                                  # unit + MockMvc tests (H2, no Oracle)
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run         # needs VPN + application-local.properties
```

`*IT` tests run against Oracle and are skipped in CI.

### Reports

Adding a report (full contract in [docs/reports.md](../docs/reports.md)): put `<ID>/report.json`,
`<ID>.jrxml` and its subreports under `src/main/resources/reports/results/`, then

```bash
./mvnw -B test -Dtest=ReportTemplatesTest -Dbuild.dir=target-<you>    # compiles every JRXML, validates every report.json
RESULTS_IT_DB=true ./mvnw -B verify -Dit.test=<Id>OracleIT -Dtest=none \
  -Dsurefire.failIfNoSpecifiedTests=false -Dbuild.dir=target-<you>   # fills it on TEST (extends ReportOracleITSupport)
``` Configuration is entirely environment
variables; see `src/main/resources/application.properties` and `openshift.deploy.yml`.
