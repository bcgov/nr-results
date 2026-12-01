# FSPTS reference architecture (blueprint for nr-results-new)

This document describes how the modernised **FSPTS** app (`nr-fsp-new`, repo `bcgov/nr-fspts`) is built, so that the RESULTS modernisation can reuse the same patterns.

Every path below is relative to the root of `nr-fsp-new` unless stated otherwise. Backend Java paths use the prefix
`backend/src/main/java/ca/bc/gov/nrs/fsp/api/`, written here as **`$API/`**. Frontend source is `frontend/src/`, written as **`$FE/`**.

FSPTS's own docs are good and current. Read them alongside this one: `README.md`, `docs/architecture.md`,
`docs/roles-and-security.md`, `docs/database.md`, `docs/submissions.md`, `docs/upload-validation.md`,
`docs/virus-scanning.md`, `docs/reports.md`, `docs/notifications.md`, `docs/user-lookup-integration.md`,
`docs/permission-matrix.md`, `backend/README.md`, `frontend/README.md` and `frontend/e2e/README.md`.

---

## 0. The shape in one page

```
React 19 SPA (Vite 6, Carbon, oidc-client-ts)  --Bearer JWT-->  Spring Boot 3.5 API (Java 21, Undertow)  --JDBC/TCPS-->  Oracle THE schema
   served by Caddy + Coraza WAF                                    stateless OAuth2 resource server                          legacy PL/SQL packages (nr-mof-db)
   Caddy reverse-proxies /api/* to the backend Service             stored-procedure DAOs (no ORM, no migrations)
```

- **There is no app-owned database.** The API calls the legacy PL/SQL packages in the shared Oracle `THE` schema, and those packages own the data model, the business rules and the status transitions. There are no migrations, no ORM and no DB container. See `docs/database.md`.
- **Identity:** BC Gov SSO (Keycloak) **standard realm**, through the app's own CSS integration, with IDIR - MFA (`kc_idp_hint=azureidir`) and BCeID Business (`kc_idp_hint=bceidbusiness`). Roles are granted in **FAM** and arrive on the access token's `client_roles` claim.
- **Uploads** replaced ESF with a direct multipart upload to the API. Files are virus-scanned with ClamAV (clamd over raw TCP), parsed, validated and previewed, then persisted in a single transaction **as Oracle BLOBs via the legacy procs**. **There is no S3 or object storage anywhere in FSPTS** (see §4.6).
- **Deploy:** OpenShift **v1 Templates** (not Helm), applied with `bcgov/action-deployer-openshift` from GitHub Actions. PR previews go to the dev namespace, merges go to TEST and releases go to PROD. Images are on GHCR.
- Many patterns are ported from **nr-rept**, the sister app. Code comments often say "mirrors nr-rept".

---

## 1. Backend

### 1.1 Maven build: `backend/pom.xml`

- Parent `spring-boot-starter-parent` **3.5.16**, Java **21**. Coordinates are `ca.bc.gov.nrs.fsp.api:fsp-api:0.0.1-SNAPSHOT`.
- Property overrides:
  - `jackson-bom.version=2.21.8` (CVE fix)
  - `log4j2.version`, `guava 33.7.2-jre`, `lombok 1.18.30`
  - `mapstruct 1.5.3.Final`, `ojdbc 21.3.0.0`, `shedlock 5.16.0`

**Dependencies**

| Group | Artifacts | Notes |
|---|---|---|
| Web | `spring-boot-starter-web` **excluding tomcat** + `spring-boot-starter-undertow` + `undertow-core 2.4.0.Beta1` | Undertow is the server |
| Security | `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-oauth2-client` | The client starter is mostly unused; the resource server does the work |
| Data | `spring-boot-starter-jdbc`, `com.oracle.database.jdbc:ojdbc11:21.3.0.0` | JdbcTemplate only, no JPA |
| Misc starters | validation, cache (`@EnableCaching`), aop, mail, actuator | |
| Scheduling | `shedlock-spring`, `shedlock-provider-jdbc-template` (5.16.0) | Lock table is `THE.FSPTS_SHEDLOCK` |
| API docs | `springdoc-openapi-starter-webmvc-ui` **2.8.9** | |
| Metrics | `micrometer-registry-prometheus`, `micrometer-core` | |
| Mapping/util | `mapstruct`, `lombok`, `commons-lang3 3.20.0`, `commons-io 2.16.1`, `commons-csv 1.11.0`, `guava`, `classgraph`, `spring-retry` (`@EnableRetry`) | |
| Reports | `net.sf.jasperreports:jasperreports` **6.21.5** | Same engine/version as nr-rept |
| XML / geo | `jakarta.xml.bind-api 4.0.2`, `org.glassfish.jaxb:jaxb-runtime 4.0.5`, `org.locationtech.jts:jts-core 1.20.0`, `proj4j 1.4.0` + `proj4j-epsg 1.4.0` | Submission parsing; EPSG:4326 to EPSG:3005 reprojection |
| Test | `spring-boot-starter-test`, `spring-security-test`, `h2` (test), `junit-jupiter-params`, `junit-vintage-engine` | |

**Plugins**

- `jaxb-maven-plugin` (`org.jvnet.jaxb` 4.0.8) generates JAXB classes from `src/main/resources/schemas/fsp/MOF/mof-fsp.xsd` with `bindings.xjb` into the package `...submission.parser.generated`. It uses `<strict>false</strict>` and `-nv`, because the legacy MOF/GML 2.1.2 XSDs fail XSD 1.0 full schema checking. **RESULTS will need the same treatment for its own ESF XSDs.**
- The `coverage` profile is active by default. It sets compiler annotation processors (lombok, mapstruct-processor, spring-context-indexer), the failsafe `integration-test`/`verify` goals, and the JaCoCo `prepare-agent` and `report` goals.
- `pluginManagement` holds sonar-maven-plugin 5.8, jacoco 0.8.12, and surefire (`forkCount=1`, `reuseForks`, `useSystemClassLoader=false`).
- Repositories are Maven Central, `maven.xwiki.org/externals` and Spring milestones.

### 1.2 Package layout (`$API/`)

| Package | Contents | Pattern to copy |
|---|---|---|
| `FspApiResourceApplication.java` | `@SpringBootApplication @EnableCaching @EnableRetry`, a `ThreadPoolTaskScheduler(5)`, and a nested `WebSecurityConfiguration` holding the `SecurityFilterChain` | See §2.4 |
| `config/` | `FspSecurityConfig` (JwtDecoder + authorities converter), `FspApiMVCConfig` + `RequestResponseInterceptor` (request timing/log), `AsyncConfiguration` (`subscriberExecutor`, `@Profile("!test")`) | |
| `constants/v1/URL.java` | Every path constant. `BASE_URL = "/api/v1/fsp"`, with sub-paths like `/{fspId}/attachments` | One constants class per API version |
| `endpoint/v1/*Endpoint.java` | **Interfaces** carrying the `@RequestMapping`/`@GetMapping`, the OpenAPI annotations (`@Tag`, `@Operation`, `@ApiResponses`) and the `@PreAuthorize(FspAuthorities.X)` | The interface holds the contract and security; the controller implements it |
| `controller/v1/*Controller.java` | `@RestController` classes implementing the endpoint interfaces (`FspApiController`, `ClientApiController`, `BgcApiController`). `FspSubmissionController` and `FspReportController` are standalone `@RestController`s with their own annotations | |
| `service/v1/` | One thin service per domain (FspService, WorkflowService, AttachmentsService, StandardsService, InboxService, CodeListsService, VirusScanner, and others) | |
| `service/v1/report/` | `FspReportService`, `FspReportDefinition` (enum catalog), `FspReportParameterProvider`, `FspReportResult` | See §5.1 |
| `dao/v1/` | `XxxDao` **interfaces** (with nested `record Header/Row/Result`) + `dao/v1/impl/XxxDaoImpl` (`@Repository extends AbstractStoredProcedureDao`), `StoredProcedureException`, and `dao/v1/bean/*ArrayElement` records for Oracle VARRAY/STRUCT types | See §1.4 |
| `struct/v1/` | Request/response DTOs (Lombok `@Data @Builder`, or records), plus `PageableResponse<T>` (wire-compatible with Spring Data `Page` JSON: `{content, page:{size,number,totalElements,totalPages}}`) | |
| `security/` | `AuthorizedPartyValidator`, `FsptsRoleValidator`, `FamRoles`, `FsptsRoles`, `FsptsAuthoritiesConverter`, `FspAuthorities`, `FspAccessGuard` | See §2 |
| `util/` | `RequestUtil` (effective role, legacy role string, active-org client number, audit user), `JwtPrincipalUtil` (IDIR/BCeID claim normalisation), `AttachmentConstraints`, `JsonUtil`, `TransformUtil`, `UpperCase` | |
| `exception/` | `RestExceptionHandler`, `ProcErrorMessages`, `errors/ApiError`, `ApiSubError`, `ApiValidationError`, and the domain exceptions (`EntityNotFoundException`, `InvalidParameterException`, `ConflictFoundException`, `PreConditionFailedException`, `VirusDetectedException`, `ReportNotFoundException`, `ReportGenerationException`, `BusinessError`) | See §1.5 |
| `submission/` | `SubmissionValidationService`, `SubmissionPreview(Mapper)`, `SubmissionValidationResult/Error`; sub-packages `parser/`, `geojson/`, `validator/`, `persist/` | See §4 |
| `client/` | Outbound integrations: `ClamAvClient` (raw socket), `UserLookupClient` + `ClientCredentialsTokenSource` (RestClient + Keycloak client_credentials), `FomByFspClient` | |
| `notification/` | Email events, templates, designate digest scheduler | See §5.2 |
| `helpers/LogHelper.java` | Structured HTTP request/response logging via MDC `httpEvent` | |
| `adapter/CustomRequestBodyAdviceAdapter.java` | Captures the request payload into a request attribute for logging | |
| `mapper/` | MapStruct helpers (`LocalDateTimeMapper`, `StringMapper`, `UUIDMapper`) | |
| `validation/FspFieldRules.java` | Shared field-length rules | |
| `properties/ApplicationProperties.java` | Typed property holder | |

### 1.3 Configuration, profiles and properties

**Files**

| File | Purpose |
|---|---|
| `backend/src/main/resources/application.properties` | The baseline used in-cluster. Every value is an `${ENV_VAR:default}` |
| `backend/src/main/resources/application-local.properties` | **Gitignored.** Local DB credentials, Keycloak client id, user-lookup service-account secret, fail-open ClamAV, mail off, debug logging |
| `backend/src/test/resources/application.properties` | Tests: H2 in Oracle mode, dummy issuer `https://bc.ca`, `fsp.keycloak.client-id=fsp-test-client`, localhost SMTP |
| `backend/.env.example` | Partly stale: still mentions Cognito. Use the OpenShift template as the real list of env vars |

The OpenShift deployment sets `SPRING_PROFILES_ACTIVE=oracle`, and compose sets `local,oracle`. There is **no `application-oracle.properties`**, so `oracle` is a vestigial profile name inherited from nr-rept.

**Key property groups in `application.properties`** (copy them, then rename the `fsp.*` prefix to `results.*`):

- **Datasource (Oracle over TCPS):**
  ```properties
  spring.datasource.url=jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=TCPS)(HOST=${DATABASE_HOST})(PORT=${DATABASE_PORT:1543}))(CONNECT_DATA=(SERVICE_NAME=${DATABASE_SERVICE_NAME})(SERVER=DEDICATED)))
  spring.datasource.hikari.data-source-properties.javax.net.ssl.trustStoreType=JKS
  spring.datasource.hikari.data-source-properties.javax.net.ssl.trustStore=/cert/jssecacerts
  spring.datasource.hikari.data-source-properties.javax.net.ssl.trustStorePassword=${KEYSTORE_SECRET}
  spring.datasource.hikari.maximum-pool-size=10
  spring.datasource.hikari.minimum-idle=1          # see comment: avoids ORA-02391 SESSIONS_PER_USER from idle PR pods
  spring.datasource.hikari.max-lifetime=1800000    # 30 min; 2 min caused ~28k logons/2 days on TEST
  spring.datasource.hikari.connection-init-sql=ALTER SESSION SET NLS_NUMERIC_CHARACTERS = '.,' NLS_DATE_FORMAT = 'YYYY-MM-DD'
  ```
  The `connection-init-sql` line matters: the legacy PL/SQL does implicit DATE/VARCHAR conversions and expects ISO dates and `.` as the decimal separator. **RESULTS PL/SQL will almost certainly need the same.**
- **Truststore, not wallet.** There is no Oracle wallet. A JKS truststore (`/cert/jssecacerts`) is built at pod start by an **init container**, `ghcr.io/bcgov/nr-forest-client/common:prod`, using the env vars `ORACLEDB_HOST`, `ORACLEDB_PORT=1543` and `ORACLEDB_SECRET`. The truststore lives on a per-zone PVC `${NAME}-backend-api-cert-${ZONE}` (netapp-file-standard, RWX, 50Mi). Locally none is needed: FSPTS's gitignored `application-local.properties` overrides `spring.datasource.url` with plain TCP (`jdbc:oracle:thin:@//<host>:1521/<service>`).
- **Security:** `spring.security.oauth2.resourceserver.jwt.issuer-uri=${KEYCLOAK_ISSUER_URI}`, `jwk-set-uri=${KEYCLOAK_ISSUER_URI}/protocol/openid-connect/certs`, `fsp.keycloak.client-id=${KEYCLOAK_CLIENT_ID}` (required, checked as `azp`).
- **Integrations:** `fsp.user-lookup.*` (base-url, token-url, client-id, client-secret, scope), `fsp.fom.base-url`, `fsp.clamav.*` (enabled, host, port, fail-open, connect-timeout 5s, read-timeout 30s, chunk-size 8192).
- **Mail:** `spring.mail.host=${SMTP_HOST:apps.smtp.gov.bc.ca}`, port 25, no auth or STARTTLS (source-IP allow-listed relay). Also `fsp.mail.from`, `fsp.mail.send-enabled=${EMAIL_SEND_ENABLED:true}` and `fsp.mail.revert-standards-inbox`.
- **Scheduler:** `fsp.notification.designate.enabled=${FSP_DESIGNATE_BATCH_ENABLED:false}`, `.cron` (6-field), `.zone=America/Vancouver`.
- **Feature flags:** `fsp.search.direct` and `fsp.fdu.direct`. Each lets a slow or buggy proc be bypassed with direct SQL, and switched back via env for an instant rollback.
- **Upload limits:** `spring.servlet.multipart.max-file-size=100MB`, `max-request-size=500MB`, `server.undertow.max-http-post-size=524288000` (plus Tomcat equivalents, as a safeguard).
- **Misc:** `spring.jackson.deserialization.fail-on-unknown-properties=true`, `spring.jmx.enabled=false`, `springdoc.swagger-ui.tagsSorter/operations-sorter=alpha`.
- **Actuator:** `management.endpoints.web.exposure.include=health,prometheus`.

### 1.4 The DAO pattern (stored procedures)

The core class is `$API/dao/v1/AbstractStoredProcedureDao.java`. Copy it nearly verbatim and change `SCHEMA` and the VARRAY/STRUCT type names.

- The constructor takes a `JdbcTemplate`. `SCHEMA = "THE"`, and Oracle object types are named constants (`THE.FSP_ORG_UNIT_VARRAY`, and so on).
- `callSql(pkg, proc, n)` builds `"{call PKG.PROC(?,?,...)}"`.
- `executeCall(sql, setter, extractor)` runs `jdbcTemplate.execute(ConnectionCallback)`, then `prepareCall`, then `setFetchSize(500)` *before* execute. That fetch size also applies to OUT REF CURSORs; the default prefetch of 10 is painful over VPN. It logs a per-call timing breakdown (exec ms vs extract ms) at DEBUG and WARNs for calls over 5 s.
- `throwIfError(pkg, proc, pErrorMessage)` handles the legacy severity trailer: `:~E` throws `StoredProcedureException`, `:~W`/`:~I` are logged and ignored, and a message with no marker throws.
- The helpers are:
  - `setInOutString(cs, idx, value)`: set the value or a NULL VARCHAR, and register OUT
  - `registerOutCursor(cs, idx)`: `OracleTypes.CURSOR`
  - `setInOutOrgUnits/Licensees`: build Oracle ARRAY-of-STRUCT via `OracleConnection.createStruct/createOracleArray`
  - `readOrgUnits/readLicensees`: read the OUT array
  - `readCursor(cs, idx, rowReader[, maxRows])`: drain a REF CURSOR **by position**; `maxRows` stops early, so asking for page+1 rows tells you whether there is a next page
- Example to copy:
  - Interface: `$API/dao/v1/Fsp800HistoryDao.java`. It holds `PACKAGE_NAME`/`PROCEDURE_NAME` constants, nested `record Header(...)`, `record Row(...)` and `record Result(header, rows)`, and a `mainline(...)` signature mirroring the proc's positional params.
  - Implementation: `$API/dao/v1/impl/Fsp800HistoryDaoImpl.java`. It is a `@Repository`, with a static `CALL = callSql(...)` and positional binds 1..18. It reads cursor 17, rebuilds the Header from the INOUT params, and finishes with `throwIfError`.
- **Direct-SQL DAOs** (`FspSearchDirectDaoImpl`, `Fsp501StdsSrchDirectDaoImpl`, `Fsp600MapDirectDaoImpl`) sit alongside the proc DAOs when a proc is too slow. They have `*BuildSqlTest` unit tests and a parity IT (`backend/src/test/java/.../dao/v1/FspSearchProcParityIT.java`, gated by `@EnabledIfEnvironmentVariable(RUN_SEARCH_PARITY=true)`) that diffs proc and direct results row-sets.
- **Proc gotchas** are recorded in `docs/database.md` and apply equally to RESULTS:
  - `P_ACTION` dispatch through `MAINLINE`; some procs expect `GET`, not `FETCH`.
  - A SAVE needs the **full record**, not a sparse diff (GET, overlay the changes, then SAVE).
  - `p_user_role` and `p_user_client_number` must always be passed.
  - Cursors are read by position.
  - A missing amendment number produces `NO_DATA_FOUND`.
- Transactions use plain `@Transactional` on services (51 usages). For example, `SubmissionPersistenceService.persist` is a single transaction, and so is extension request + attachments.

### 1.5 Error handling

- `$API/exception/RestExceptionHandler.java` is a `@ControllerAdvice @Order(HIGHEST_PRECEDENCE)` and extends `ResponseEntityExceptionHandler`.
  - `StoredProcedureException` → `ProcErrorMessages.mostSpecificMatchedCode(oracleMsg)` (longest substring match) → curated `HttpStatus` + message. An unknown code gives **500 with a generic message**; the raw ORA text is only logged.
  - `DataAccessException` → generic 500, so SQL is never leaked.
  - `IllegalArgumentException` / `InvalidParameterException` → 400; `EntityNotFoundException` → 404; `ConflictFoundException` → 409; `PreConditionFailedException` → 412.
  - `VirusDetectedException` → 422.
  - `MethodArgumentNotValid` → 400 with `subErrors`.
  - Multipart and size errors are deliberately left to the parent handler, which returns `ProblemDetail`. The comment explains that re-declaring them causes ambiguous-handler boot failures.
- `$API/exception/errors/ApiError.java` has the shape `{status, timestamp "dd-MM-yyyy hh:mm:ss", message, debugMessage, subErrors[]}` with `@JsonInclude(NON_NULL)`.
- `$API/exception/ProcErrorMessages.java` is the **single source of truth** mapping proc codes to `Info(HttpStatus, message)`. Messages must be **≤ 240 characters**, enforced by `ProcErrorMessagesTest`, because the frontend replaces longer messages with a generic one. Example: `fsp.web.error.no_access_right` → 403.

### 1.6 OpenAPI

- springdoc 2.8.9. Swagger UI is at `/swagger-ui` and specs at `/v3/api-docs`, both `permitAll` in the filter chain.
- The annotations live on the **endpoint interfaces** (`@Tag`, `@Operation(summary=...)`, `@ApiResponses`).

### 1.7 Logging

- Console pattern: `%d | [%5p] | [%t] | [%logger{36}] | [msg %X{httpEvent}] | ex`, with CR/LF/quotes stripped by `%replace` (log-injection safe).
- There is also a JSON file pattern (`logging.pattern.file`) written to `/logs/app.log` (an emptyDir), with 5MB rolling and max-history 1.
- `RequestResponseInterceptor` and `LogHelper.logServerHttpReqResponseDetails` put a JSON `httpEvent` (method, URL, status, duration, correlation id, remote address, payload) into the MDC and log one line per request. The `correlationID` header is echoed back.
- Levels are set by env: `APP_LOG_LEVEL` for `ca.bc.gov.nrs.fsp.api`, and `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY/WEB/BOOT_AUTOCONFIGURE` through relaxed binding.
- The timezone comes from the `TZ=America/Vancouver` env var on the Deployment. Do **not** set `-Duser.timezone`.
- Filenames supplied by clients have control characters stripped before logging (see `VirusScanner`).

### 1.8 Health, actuator and metrics

- `/actuator/health` and `/actuator/prometheus` are the only anonymous management endpoints (`FspApiResourceApplication.WebSecurityConfiguration`).
- Pod annotations are `prometheus.io/scrape: 'true'`, `path /actuator/prometheus`, `port 8080`.
- Probes:
  - liveness is `httpGet /actuator/health` (initialDelay 300 s, period 30, failureThreshold 5)
  - readiness is `tcpSocket 8080` (initialDelay 30, failureThreshold 20)
- The Dockerfile `HEALTHCHECK` uses busybox `wget`.
- At startup, `VirusScanner` PINGs clamd and `FspReportService` pre-compiles the JRXMLs; both log warnings rather than failing boot.

### 1.9 Testing setup

- `backend/src/test/resources/application.properties` uses H2 in Oracle mode, so the context boots without Oracle.
- **Controller and security tests:** `backend/src/test/java/.../controller/v1/FspApiControllerTest.java` uses `@SpringBootTest @AutoConfigureMockMvc`, with `@MockitoBean` on **every** service, and `.with(jwt())` or `jwt().authorities(new SimpleGrantedAuthority("ROLE_FSPTS_X"))` to test role gates.
- **Security unit tests:** `security/*Test` (FamRoles parsing, the authorities converter, the azp validator, FspAccessGuard).
- **Submission tests:** `submission/validator/*Test`, `SubmissionValidationServiceTest`, and `persist/*Test`, using fixtures in `backend/src/test/resources/fixtures/submissions/` (valid XML, ESF-wrapped XML, GeoJSON, malformed, missing children, over-length).
- **Service tests:** `service/v1/*Test` use Mockito.
- Integration tests are named `*IT` and run by failsafe; DB-backed ITs are env-gated.
- CI runs `mvn -B -DskipITs verify` (`.github/workflows/analysis.yml`) plus SonarCloud when `SONAR_TOKEN` is set.

---

## 2. Session management, authentication and authorisation

### 2.1 End-to-end OIDC flow

1. The Landing page (`$FE/pages/LandingPage.tsx`) has IDIR and BCeID buttons. They call `useAuth().login('idir'|'bceid')`, which calls `getUserManager().signinRedirect({ extraQueryParams: { kc_idp_hint: 'azureidir' | 'bceidbusiness' } })` (`$FE/context/auth/AuthProvider.tsx`, `$FE/services/keycloak.ts` `KC_IDP_HINTS`).
2. Keycloak (standard realm) authenticates and redirects to `<origin><base>/authCallback`. In `$FE/App.tsx`, `isAuthCallback()` is checked *before* routing and renders `$FE/pages/AuthCallback.tsx`. That page calls `completeLogin()` (`signinRedirectCallback()`) and then reloads to `/`.
3. `/` redirects to `defaultRouteForUser(user)`: internal roles go to `/search`, client-tied roles to `/submission-history`.
4. Every API call goes through `$FE/services/apiFetch.ts`:
   - `ensureSessionFresh()` renews the session or signs out if the refresh token is dead.
   - `getFreshAccessToken()` attaches `Authorization: Bearer`.
   - `X-FSPTS-Active-Org-Client-Number` is added when an org has been picked.
5. The API validates the JWT (§2.4), maps roles to a single authority (§2.5), runs `@PreAuthorize` (§2.6) and then the per-record fence (§2.7).

Registration requirements on the CSS integration:

- The redirect URIs `<origin>/authCallback` and `<origin>` must be registered **for every hostname**, including each PR-preview slot (§6.5) and `http://localhost:3000`.
- The access token must carry the IDIR/BCeID claim mappers (`idir_username`, `bceid_username`, `*_user_guid`, `identity_provider`, `display_name`, `client_roles`).

### 2.2 Frontend oidc-client-ts setup: `$FE/services/keycloak.ts`

`UserManagerSettings`:

| Setting | Value | Why |
|---|---|---|
| `authority` | `env.VITE_KEYCLOAK_URL` (realm issuer, e.g. `https://test.loginproxy.gov.bc.ca/auth/realms/standard`) | Endpoints come from discovery |
| `client_id` | `env.VITE_KEYCLOAK_CLIENT_ID` | Public client (PKCE), no secret |
| `redirect_uri` | `${origin}${VITE_BASE_PATH}/authCallback` | |
| `post_logout_redirect_uri` | `${origin}${VITE_BASE_PATH}` | |
| `response_type` / `scope` | `code` / `openid profile email` | Authorization Code + PKCE |
| `userStore`, `stateStore` | `WebStorageStateStore({ store: window.sessionStorage })` | Tokens survive a reload but not closing the tab; deliberately not localStorage |
| `automaticSilentRenew` | **false** | No background polling, so an idle tab times out |
| `loadUserInfo` | false | Every claim needed is on the access token |

Other details:

- **The UserManager is created lazily.** `getUserManager()` builds it on first use, because `window.config` (runtime env) may not be loaded when the module is imported.
- **Renewal:** `RENEW_WHEN_SECONDS_LEFT = 60`. Access tokens last 5 minutes and refresh tokens 30 (realm settings).
  - `needsRenewal(user)`
  - `loadStoredUser(manager)`: used at bootstrap; renews only if a user is stored, which avoids the hidden-iframe 10 s hang
  - `ensureFreshUser(manager)`: a no-op unless the token is near expiry
  - `forceRenew(manager)`: always calls `signinSilent()`, which rotates the refresh token (used by "Stay logged in")
- **Single-flight renewal:** `AuthProvider.ensureFreshToken` keeps the in-flight promise in a `useRef`. Concurrent callers share one `signinSilent`, because racing refresh-token rotations kills the session.
- **Logout** (`signOutEverywhere`):
  1. Reads `id_token` *before* `removeUser()`.
  2. Builds the Keycloak end-session URL with `client_id`, `post_logout_redirect_uri` and `id_token_hint`.
  3. Redirects through **Siteminder `logoff.cgi?retnow=1&returl=<encoded keycloak logout>`** (`logon7.gov.bc.ca` for the prod realm, `logontest7.gov.bc.ca` otherwise, chosen in `siteminderLogoffUrl()`).

  The Siteminder hop is required for BCeID: without it Siteminder keeps its own session, and the next login skips the password prompt. If the redirect fails, the code falls back to removing the user locally and going to `/`.
- `$FE/context/auth/refreshSession.ts` `ensureSessionFresh()` is called by `apiFetch`. When renewal throws (refresh token expired), it calls `signOutEverywhere()`.

### 2.3 Idle timeout: `$FE/components/SessionTimeout/index.tsx` (+ `SessionTimeout.scss`)

- The component is mounted in `App.tsx` whenever `isLoggedIn`, including the no-role and org-picker states.
- Timings:
  - `IDLE_TIMEOUT_MS = 25 min` and `WARNING_BEFORE_MS = 5 min`, so the warning appears at 20 minutes idle and logout happens at 25.
  - The countdown turns red at 30 s.
  - 25 minutes sits under the 30-minute refresh token, so "Stay logged in" always has a live refresh token.
- Activity events are `mousemove`, `mousedown`, `keydown`, `scroll`, `touchstart` and `wheel`:
  - They reset the idle clock (throttled to once per second).
  - They call `ensureFreshToken()` (throttled to once per minute), which keeps an active user who isn't calling the API from coming back to a dead token.
- The dialog is a real `role="alertdialog"` rendered through a portal:
  - It has no close X, ignores ESC, and traps focus.
  - The countdown text is written through refs, so the component does not re-render every tick.
  - It recomputes from an absolute timestamp, so laptop sleep is handled.
- Buttons:
  - "Stay logged in" calls `forceRefreshSession()` and shows a success toast.
  - "Log out" calls `logout()`.
  - When the timer expires, the component sets `sessionStorage['fspts.sessionExpired']='1'` so the Landing page can show the "session expired" notice after the redirect.
- **It is inert under `navigator.webdriver`** (Playwright), so e2e runs don't rotate the shared refresh token.

### 2.4 Backend resource server

- **Filter chain** (`$API/FspApiResourceApplication.java`, nested `WebSecurityConfiguration`, `@EnableMethodSecurity`):
  - CSRF is disabled (stateless bearer tokens; the comment explains why).
  - `permitAll` applies to `/v3/api-docs/**`, `/swagger-ui/**`, `/actuator/health` and `/actuator/prometheus`; everything else is `authenticated()`.
  - `SessionCreationPolicy.STATELESS`.
  - `oauth2ResourceServer.jwt(withDefaults())`.
- **JwtDecoder** (`$API/config/FspSecurityConfig.java`):
  - It builds a Nimbus decoder with a **caching JWKS source**: `JWKSourceBuilder.create(url, retriever).retrying(true).refreshAheadCache(true)`, with 10 s connect, 15 s read and a 50 KB limit. Spring's default does not cache, which caused intermittent 401s.
  - The JWS algorithm is RS256.
  - Validators (`DelegatingOAuth2TokenValidator`):
    1. `JwtValidators.createDefaultWithIssuer(issuer)` checks issuer and expiry.
    2. `$API/security/AuthorizedPartyValidator` checks that `azp` equals `fsp.keycloak.client-id`. It **refuses to start if the client id is blank**, because the realm is shared and the issuer alone accepts any app's token.
    3. `$API/security/FsptsRoleValidator` requires at least one recognised FSPTS role; otherwise the result is `insufficient_scope`.
- `JwtAuthenticationConverter` uses `FsptsAuthoritiesConverter`.
- There is no CORS config. Requests are same-origin through Caddy (and through the Vite proxy in dev).

### 2.5 Role and claim mapping (FAM → Keycloak → app)

- **Where roles come from** (`$API/security/FamRoles.java`, mirrored in `$FE/context/auth/authUtils.ts`): the `client_roles` claim (CSS). If that is empty, the code falls back to `resource_access.<azp>.roles` (stock Keycloak). FAM bookkeeping roles starting with `FAM:` (for example `FAM:EXPIRES:2026-09-30:...`) are **dropped**.
- **FAM scope grammar.** A scoped grant is written into the role name, e.g. `FSPTS_SUBMITTER_FOREST_CLIENT-00012345` or `FSPTS_REVIEWER_DISTRICT-DCC_FOREST_CLIENT-0001`. `FamRoles.parse` peels suffixes from the right: everything after the last `-` is the value, and the text before it must end in `_FOREST_CLIENT`, `_DISTRICT` or `_REGION` (longest first). It never splits on `_`. This mirrors nr-fam's `CssRoleNaming.parse`.
- **Canonical roles** (`$API/security/FsptsRoles.java`, `$FE/context/auth/types.ts` `AVAILABLE_ROLES`):
  - The six roles are `FSPTS_ADMINISTRATOR`, `FSPTS_DECISION_MAKER`, `FSPTS_REVIEWER`, `FSPTS_VIEW_ALL`, `FSPTS_SUBMITTER` and `FSPTS_VIEW_ONLY`.
  - `canonicalRoleFor` matches when the base equals a role or starts with `role + "_"`, so org-named legacy roles like `FSPTS_ADMINISTRATOR_DPG` also work.
  - `clientNumberFor` returns an 8-digit `FOREST_CLIENT` scope.
- **No role stacking: one effective role.** Precedence is `ADMIN > DM > REVIEWER > VIEW_ALL > SUBMITTER > VIEW_ONLY`.
  - `FsptsAuthoritiesConverter` emits exactly one `ROLE_FSPTS_<effective>`.
  - `$API/util/RequestUtil.getEffectiveRole()`:
    - If the user holds an internal role, that role wins.
    - Otherwise the user is client-tied, and the role is the highest one held **for the active-org client**, falling back to the highest client-tied role.
  - The frontend mirror is `authUtils.highestRole()`. `parseToken()` sets `user.roles = [effective]` and keeps `user.privileges` as a `{role: clientNumbers[] | null}` map.
- **IDIR vs BCeID** (`$API/util/JwtPrincipalUtil.java`, `$FE/context/auth/authUtils.ts parseIdpProvider`):
  - The provider comes from `identity_provider`, falling back to the `preferred_username` suffix `@azureidir`. `azureidir`/`idir` become `IDIR`; `bceidbusiness`/`bceidboth`/`bceidbasic` become `BCEID`.
  - The username is `idir_username`, else `bceid_username`, else the upper-cased `*_user_guid`.
  - The audit user id is `IDIR\JSMITH` or `BCEID\user`, truncated to 30 characters for the legacy `VARCHAR2(30)` audit columns (`RequestUtil.getCurrentAuditUserId`).
- **Org / client-number scoping:**
  - Header `X-FSPTS-Active-Org-Client-Number` is set by `apiFetch` from `sessionStorage['fsp:activeOrgClientNumber']` (`$FE/context/org/OrgProvider.tsx`, `useOrg.getActiveOrgClientNumber()`).
  - `RequestUtil.getCurrentClientNumber()` accepts the header **only if it is 8 digits and one of the token's own client scopes**. Otherwise it uses the first client in the token, or `""`.
  - **Multi-org BCeID users** get `needsOrgSelection` from `OrgProvider`. `App.tsx` then collapses every route to `/org-select` (`$FE/pages/OrgSelectionPage.tsx`). The `?activeOrg=` query param is adopted for new-tab handoffs and re-validated against the token's orgs.
- **Legacy proc role string:** `RequestUtil.getCurrentLegacyRoles()` returns `"FSP_<ROLE>,"` (`FSPTS_` replaced by `FSP_`, trailing comma). This is the format the legacy `SilUser.setUser_roles()` produced and that the procs `INSTR` against. **RESULTS procs will expect their own legacy role names, so find the RESULTS equivalent of the legacy `SilUser` role string.**

### 2.6 Capability matrix (`@PreAuthorize`)

- `$API/security/FspAuthorities.java` holds string constants used as `@PreAuthorize(FspAuthorities.X)` on endpoint interface methods:
  - `CONTENT_EDIT = "hasAnyRole('FSPTS_ADMINISTRATOR','FSPTS_SUBMITTER')"`
  - `ATTACHMENT_EDIT` (adds DM and Reviewer)
  - `WORKFLOW_DECISION` (Admin, DM, Reviewer)
  - `ADMINISTRATOR`
- **GETs carry no `@PreAuthorize`.** Any authenticated user with an FSPTS role can read, and visibility is enforced by the procs and fences.
- Finer per-action and per-status rules live in services, failing closed. For example, `WorkflowService.submitAction` lets a Reviewer use only `SAVE_REVIEW` while the plan is `SUB`.

### 2.7 Per-record ownership and status fence

- `$API/security/FspAccessGuard.java` is a `@Component` using `JdbcTemplate`:
  - `assertWritable(fspId, amendment)` calls `SELECT the.fsp_tombstone.user_may_access(?,?,?,?) FROM dual` with the client number and legacy role. A result of `'N'`, or any error, throws `StoredProcedureException("fsp.web.error.no_access_right")`, which maps to 403. It **fails closed**.
  - `assertContentEditable` adds a status check (Admin in any status; Submitter only in `DFT`).
  - `assertAttachmentEditable(fspId, amd, typeCode)` covers the attachment matrix and narrow carve-outs.
  - Non-throwing `canEditAttachments` is used to project UI flags.
- **For RESULTS:** find the legacy equivalent of `user_may_access` (opening/submission ownership by client), wrap it in a `ResultsAccessGuard`, and call it at the top of every write.

### 2.8 Frontend gating

- **Nav:** `$FE/routes/routePaths.ts` is a declarative `NAV: MenuItem[]` (leaf or parent with children, `roles?: string[]`, Carbon icon), filtered by `getMenuEntries(user.roles)`. It is rendered by `$FE/components/Layout/LayoutSideNav/index.tsx`.
- **Route guard:**
  - `$FE/routes/access.ts` `PAGE_ROLES` lists prefixes and their allowed roles; `isPathAllowedForUser(user, pathname)` checks them.
  - In `App.tsx`, `<RoleGuarded>` renders `ForbiddenPage` inside the Layout when the check fails.
  - Unknown paths redirect to `defaultRouteForUser`.
- **App states in `App.tsx`:**
  1. `/authCallback`
  2. `isLoading` (a blank `aria-busy` div)
  3. Logged in with no role: every route goes to `UnauthorizedPage`
  4. Logged in with `needsOrgSelection`: every route goes to `/org-select`
  5. Logged in: the full route table
  6. Logged out: every route goes to `LandingPage`
- **Capability predicates in `access.ts`:** `isAdministrator`, `canEditFspContent`, `canActionWorkflow`, `canEditFsp(user, status)`, `canEditAttachments`, `canAttachDecisionLetter`, `canSeeWorkflowTab` and `defaultRouteForUser`. Rule: *update `FspAuthorities.java` and `access.ts` together.*
- **e2e enforcement:** `frontend/e2e/reviewer-enforcement.spec.ts` decodes the role from the bearer token and asserts that a direct write is either 403 or allowed.

### 2.9 FAM and other identity integrations

- **FAM is the role-granting authority only.** Roles flow into Keycloak `client_roles` and the app reads them from the token. The app makes **no runtime calls to the FAM API**. (The README links to `docs/fam-integration.md`, but that file no longer exists; it was replaced by `docs/user-lookup-integration.md`.)
- **User directory:** `nr-user-lookup-api` is used for IDIR search and IDIR-to-email lookups (`$API/client/UserLookupClient.java`).
  - Every call uses the app's own Keycloak **client_credentials** token from the **forests realm** (`$API/client/ClientCredentialsTokenSource.java`, cached until about 60 s before expiry). The user's token is never forwarded.
  - The service-account client is created idempotently at deploy time by `.github/scripts/ensure-keycloak-service-account.sh`, run from `reusable-deploy.yml` with `vars.KEYCLOAK_SA_ISSUER_URI` and secrets `KEYCLOAK_SA_CLIENT_ID/SECRET`.
  - Lookups are best-effort: an error returns an empty result.

---

## 3. Frontend

### 3.1 `frontend/package.json`

| Kind | Packages |
|---|---|
| Runtime deps | `react` / `react-dom` ^19.2.5, `react-router-dom` ^7.18.2, `@carbon/react` ^1.105.0, `@carbon/icons-react` ^11.64.0, `@carbon/pictograms-react` ^11.107.0, `oidc-client-ts` ^3.5.0, `jose` ^5.9.6, `leaflet` ^1.9.4 + `react-leaflet` ^5.0.0 + `@react-leaflet/core` ^3.0.0 |
| Dev deps | `vite` ^6.4.5, `@vitejs/plugin-react` ^4.3.4, `typescript` ^5.6, `sass` ^1.89, `@playwright/test` ^1.64.1, `@types/*` |
| Not used | **No react-query/TanStack, no axios, no state library (Redux/Zustand), no ESLint, no Vitest/Jest, no `@bcgov-nr/nr-theme`** (the theme was inlined) |
| Scripts | `dev`/`start` (vite), `typecheck` (`tsc --noEmit -p tsconfig.app.json`), `build`, `deploy` (`npm ci && vite build`, used by the Dockerfile), `preview`, `e2e`, `e2e:login`, `e2e:ui`, `e2e:all-browsers`, `e2e:report`. `lint`/`test`/`test:ci`/`test:coverage` are **placeholder echoes** |

Other build files:

- `frontend/vite.config.ts`: `@` alias to `src`, `base: VITE_BASE_PATH`, sass `includePaths: ['node_modules']`, dev server on 3000 with a `/api` proxy to `VITE_DEV_BACKEND_TARGET` (default `http://localhost:8080`), and configurable HMR host/port/protocol for compose.
- `frontend/tsconfig.app.json`: ES2022, `moduleResolution: bundler`, `jsx: react-jsx`, **`strict: false`**, `paths @/*`. There are also `tsconfig.e2e.json` and `tsconfig.node.json`.

### 3.2 Folder layout (`$FE/`)

```
main.tsx            providers: AuthProvider > OrgProvider > ThemeProvider > NotificationProvider > App
App.tsx             BrowserRouter + state machine + route table (see §2.8)
env.ts              export const env = { ...import.meta.env, ...window.config }  (runtime wins)
index.scss          @use './styles'
components/         Layout/ (shell), SessionTimeout, Modal, core/DestructiveModal, ConfirmationModal,
                    DragDropFileInput, EmptyState, StatusTag, UserName, UserSearchModal, ClientSearchModal,
                    DistrictPickerModal, FduMap (Leaflet), many domain modals
context/            auth/ (AuthContext, AuthProvider, authUtils, refreshSession, types, useAuth)
                    org/ (OrgContext, OrgProvider, useOrg)  theme/  notification/  layout/
hooks/              useAttachmentViewer, useAutoFocusOnOpen, useUserName
lib/                attachmentConstraints.ts, errorMessage.ts (safeErrorMessage), attachmentCategories.ts, userNameStore.ts
pages/              one file/folder per screen; FspInformation/ (tabs/ sub-folder); JcrsReports/
routes/             routePaths.ts (nav model), access.ts (capabilities + route guard)
services/           apiFetch.ts + one typed module per domain (fspSearch, fspSubmissions, reports, clientSearch, bgcSearch, standardsSearch, keycloak)
styles/             index.scss, _overrides.scss (Carbon theme + BC tokens), _tables.scss, default-grid.scss, bcgov/*
utils/              download.ts (triggerBrowserDownload, openBlobInNewTab, openAppRouteInNewTab), formatDate.ts
```

### 3.3 Routing

- `react-router-dom` v7 with `BrowserRouter` and `<Routes>` declared inline in `$FE/App.tsx` (not a data router).
- `withLayout(<Page/>)` wraps pages in the Carbon shell, and `guarded(...)` applies the role guard.
- Chrome-free pages are `/fsp/map`, `/org-select`, Landing and Unauthorized.
- Detail screens use query params (`/fsp/information?fspId=…&amendmentNumber=…`) and Carbon `Tabs` instead of nested routes.
- Caddy rewrites unknown non-`/api` paths to `/index.html` for SPA deep links.

### 3.4 API client

- **Native `fetch` only**, consistent with the nr-results-new `AGENTS.md` rule. Everything goes through `$FE/services/apiFetch.ts`:
  - `apiFetch(path, init)`: ensures a fresh session, adds Bearer and `Accept: application/json` and the active-org header, and prefixes `env.VITE_API_BASE_URL` (default `/api`). Callers pass paths like `/v1/fsp/search`, so `/api/v1/fsp/search` reaches the backend unchanged.
  - `readErrorMessage(res)`:
    - A 413 gets a fixed "upload too large" message, since the WAF returns no body.
    - Otherwise it reads `detail` (ProblemDetail), then `message` (ApiError), then `title`, and runs the result through `safeErrorMessage`.
- **Domain service modules** (e.g. `$FE/services/fspSubmissions.ts`) declare TS interfaces mirroring the backend DTOs and return typed results or discriminated unions (`{kind:'created'|'invalid'|'error'}`). Multipart uploads use `FormData` and leave `Content-Type` unset.
- **Binary downloads:** `$FE/services/reports.ts` calls `fetch` directly with the token (accepting `application/octet-stream`), parses the filename from `Content-Disposition`, and saves it with `utils/download.ts`.
- **No caching layer.** Pages use `useState`/`useEffect`. Search pages keep form, results and paging in `sessionStorage` so Back works (`$FE/pages/SearchPage.tsx`). Code lists are fetched on mount.

### 3.5 State

React context only:

- `AuthContext`: user, isLoggedIn, isLoading, login, logout, userToken, ensureFreshToken, forceRefreshSession, completeLogin
- `OrgContext`: active org, needsOrgSelection, setter
- `ThemeContext`: theme, setTheme, toggleTheme; persisted in `localStorage['fsp.theme']` and written to `document.documentElement.dataset.carbonTheme`
- `NotificationContext`: `display({kind,title,subtitle,timeout})`
- `LayoutContext`: side-nav expanded state

### 3.6 Design system

- **Carbon v11 (`@carbon/react`) with BC Gov tokens inlined** under `$FE/styles/bcgov/`:
  - `_colors.scss` (palette), `_fonts.scss` (BC Sans; `light` aliased to 400)
  - `_light-/_dark-buttons.scss`, `-tags.scss`, `-notifications.scss` (component token overrides)
  - These were copied from `@bcgov-nr/nr-theme` 1.8.9, which was then dropped.
  - Font files are in `frontend/public/fonts/*.otf`.
- `$FE/styles/_overrides.scss` (about 1300 lines):
  - configures `@carbon/type` with the BC font families and weights
  - sets theme `white`/`g100` via `@carbon/react/scss/theme`
  - merges button, tag and notification token overrides under `:root[data-carbon-theme='white']` (and the dark theme)
  - sets up the flex grid and global component overrides (radius, header brand background, side-nav icons)
- `$FE/styles/index.scss` adds `.bordered-table` for DataTables and the toast slide-in/out animation (`.cds--toast-notification` fixed top-right, z-index 12000). `_tables.scss` and `default-grid.scss` add table and grid utilities.
- **Theming:** `ThemeProvider` wraps the app in Carbon `<Theme theme=...>`, with a toggle in `components/Layout/ThemeToggle`.
- **Layout shell** (`$FE/components/Layout/`):
  - `index.tsx`: `LayoutProvider` + `HeaderContainer render={LayoutHeader}` + `<Content>`, with a `.bc-layout--nav-open` class that pushes content right
  - `LayoutHeader`: Carbon `Header`, `SkipToContent`, `HeaderMenuButton`, `HeaderName prefix="FSPTS"` linked to the default route, `LayoutHeaderGlobalBar` (actions), `LayoutHeaderPanel` + `HeaderPanelProfile` (avatar, name, active org, theme toggle, Logout), and `LayoutSideNav` (driven by `routePaths.ts`)
  - `navIcons.tsx`: Carbon icon components for the nav entries
- **Page template:** `$FE/pages/PageLayout.tsx` (`<main id="main-content">` with an `h1` title and body) plus `PageLayout.css`. Most pages render a header, a filter form (Carbon `TextInput`/`Dropdown`/`ComboBox`/`DatePicker`), and a results `DataTable` with `DataTableSkeleton`, `Pagination` and `EmptyState`.
- **Data tables:** Carbon `DataTable` (`useZebraStyles`) inside `.bordered-table`; pagination comes from the backend `PageableResponse`; `EmptyState` covers no results.
- **Notifications:** `$FE/context/notification/NotificationProvider.tsx`, a single Carbon `ToastNotification`.
  - Error and warning toasts are **sticky** (`timeout=0`), and their subtitle goes through `safeErrorMessage`.
  - Success and info toasts auto-dismiss.
  - Inline `InlineNotification` is used on forms and pages.
- **Error sanitising:** `$FE/lib/errorMessage.ts` `isTechnicalError` / `safeErrorMessage` replace anything over 240 characters, anything containing a newline, and anything matching ORA-, SQL, stack-trace or Spring-JSON patterns with "Please try again later."

### 3.7 Reusable components worth copying (as is or lightly renamed)

| Component / module | Path | Notes |
|---|---|---|
| Auth stack | `$FE/services/keycloak.ts`, `$FE/context/auth/*` | Rename the roles in `types.ts` and adjust the role prefix in `authUtils.ts` |
| Org picker | `$FE/context/org/*`, `$FE/pages/OrgSelectionPage.tsx` | Needed if RESULTS has BCeID multi-client users |
| Session timeout | `$FE/components/SessionTimeout/*` | Change the `fspts.sessionExpired` key |
| API wrapper | `$FE/services/apiFetch.ts`, `$FE/lib/errorMessage.ts` | Rename the active-org header |
| Env merge | `$FE/env.ts`, `frontend/public/config.js`, `frontend/docker-entrypoint.sh`, `frontend/index.html` (`<script src="/config.js">` before the bundle) | |
| Shell | `$FE/components/Layout/**`, `$FE/context/layout/*`, `$FE/context/theme/*` | |
| Nav and access | `$FE/routes/routePaths.ts`, `$FE/routes/access.ts`, the `RoleGuarded` pattern in `App.tsx` | |
| Pages | `$FE/pages/LandingPage.tsx` (+ `.scss`), `AuthCallback.tsx`, `UnauthorizedPage.tsx`, `ForbiddenPage.tsx`, `PageLayout.tsx` | |
| Notifications | `$FE/context/notification/*` + the toast CSS in `$FE/styles/index.scss` | |
| Modals | `$FE/components/Modal` (Carbon wrapper), `components/core/DestructiveModal`, `components/ConfirmationModal` | |
| Uploads | `$FE/components/DragDropFileInput` (single or multiple, accept list, invalid state), `$FE/lib/attachmentConstraints.ts` | |
| Misc | `$FE/components/EmptyState`, `StatusTag`, `UserName` + `hooks/useUserName` + `lib/userNameStore.ts` (batch id-to-name resolver), `UserSearchModal`, `ClientSearchModal`, `utils/download.ts`, `utils/formatDate.ts`, `hooks/useAutoFocusOnOpen.ts` | |
| Map | `$FE/components/FduMap` (Leaflet + `SldWmsTileLayer`) and the backend `FduGeometryGeoJsonService` (Albers to WGS84 GeoJSON) | Relevant for RESULTS openings and cut blocks |
| Styles | `$FE/styles/**` entirely | |

---

## 4. Upload pipeline (ESF replacement)

### 4.1 What was replaced

ESF (the Electronic Submission Framework) queued XML on `MOF_QUEUES.ESF_STATUS_Q`, and an agent fed it to the legacy app. FSPTS replaced this with **synchronous multipart upload** endpoints, `POST /api/v1/fsp/submissions/validate` (dry run) and `POST /api/v1/fsp/submissions` (persist). See `docs/submissions.md#background-bringing-esf-in-house`.

`$API/submission/parser/SubmissionEnvelopeStripper.java` accepts either a bare `<fsp:fspSubmission>` or a legacy `<esf:ESFSubmission>/<esf:submissionContent>` envelope, so old ESF files still upload. **RESULTS ESF submissions (RESULTS XML) can use the same pattern.**

### 4.2 Frontend upload UX: `$FE/pages/XmlSubmissionPage.tsx` (+ `.scss`) and `$FE/services/fspSubmissions.ts`

- A two-step wizard (**1. Upload → 2. Review**) with a custom stepper.
- Page-wide drag-and-drop on the Upload step. Picker hint `.xml,.json,.geojson`. Client checks reject a 0-byte file and anything over 50 MB.
- **It auto-validates on pick.** `validateSubmission(file)` posts to `/submissions/validate`, and 200 or 422 both return `SubmissionValidationResult {valid, errors[{path,code,message}], preview}`.
  - Errors appear in a table with Issue (a friendly label per code, e.g. `VIRUS_DETECTED` becomes "Virus detected"), File location and Detail. Xerces `cvc-…:` prefixes are stripped. The table can be **downloaded as CSV**.
  - The preview (plan header, dates, holders, districts, FDUs, standards) is rendered even when there are errors.
- The Review step shows the preview, and Submit calls `submitSubmission(file)` → `POST /submissions`:
  - 201 → the saved record; navigate to it
  - 422 → the errors are shown again
- Per-mode copy (initial / amendment / replacement / update) is keyed by the `actionCode` parsed in the preview.
- Attachment uploads elsewhere use `DragDropFileInput` and `validateAttachmentFile()` (`$FE/lib/attachmentConstraints.ts`, in lockstep with the backend `AttachmentConstraints`): allow-list `.pdf/.doc/.docx`, a filename of at most **50 UTF-8 bytes**, and at most 50 MB.

### 4.3 Backend pipeline: `$API/submission/`

```
controller (CONTENT_EDIT) → VirusScanner → detectFormat (first non-ws byte after BOM: '<' XML, '{' GeoJSON)
  → XML: EnvelopeStripper → hardened StAX/JAXB unmarshal with XSD attached (collect every violation w/ line:col)
  → GeoJSON: SubmissionGeoJsonParser → same JAXB tree (FSPSubmissionType)
  → GeometryValidator (per feature): SRS 3005/4326 (42102→3005) → GML→JTS (GmlGeometryConverter) → proj4j 4326→3005
       → JTS IsValidOp → GeometrySimplifier (DP 2.5 m, snap 0.001 m, retry topology-preserving)
  → 12 business validators (submission/validator/*), each mirroring a PL/SQL rule, using DAOs for lookups
  → SubmissionPreviewMapper → SubmissionValidationResult {valid, errors, preview}
  persist: SubmissionPersistenceService.persist (@Transactional) → SubmissionToFspRequestMapper → FSP_300 SAVE
       → FduPersistenceService (GeometryOrientationNormalizer: outer CCW, holes CW) → StandardsPersistenceService
       → SubmissionAttachmentService (FSP_400 CREATE_ATTACHMENT + SAVE_ATTACHMENT_CONTENT BLOB)
```

- **Errors are collected, not thrown.** Each is a `SubmissionValidationError {path, code, message}` and they all come back together in one 422. The exceptions are virus, format and envelope failures, which stop the pipeline immediately.
- **XML hardening:**
  - DOCTYPE is refused; external entities, external DTD loading and XInclude are off; secure processing is on; `ACCESS_EXTERNAL_DTD`/`STYLESHEET` are empty.
  - The StAX reader sets `SUPPORT_DTD=false`.
  - See `$API/submission/parser/SubmissionXmlParser.java` and `$API/submission/validator/SchemaValidator.java`.
- **XSDs are vendored** in `backend/src/main/resources/schemas/fsp/` (`MOF/mof-fsp.xsd`, `mof-base.xsd`, `mof-simpleTypes.xsd`, `esf-submission.xsd`, `GML-2.12/*`, `bindings.xjb`) and compiled to JAXB at build time (§1.1).
- **GeoJSON contract:** `docs/submission-geojson-spec.md` is the client-facing spec, a `FeatureCollection` with an `fsp` header member and features tagged with `fspEntityType`.
- **Size and type limits:**
  - Attachments: extension allow-list, 50 UTF-8 bytes for the name, 50 MB (`$API/util/AttachmentConstraints.java`, giving 400).
  - Submission file: no app-level cap; only the multipart limit (100 MB per part, 500 MB per request) applies.
  - The WAF (§6.3) streams multipart bodies past body inspection.
  - The Route has a `haproxy.router.openshift.io/timeout: 300s` annotation for large uploads.
- `docs/upload-validation.md` § "Gaps and recommendations" lists **known gaps** worth fixing up front in RESULTS:
  - no magic-byte check
  - submission-time attachments skip `AttachmentConstraints`
  - zero-byte attachments are accepted
  - `Content-Disposition` is not RFC 5987 encoded
  - no app-level submission size cap
  - the clamd `StreamMaxLength` (25 MB default) may be smaller than the 50 MB limit

### 4.4 Virus scanning (ClamAV)

- Code:
  - `$API/client/ClamAvClient.java`: raw TCP `zINSTREAM\0`, 8 KB length-prefixed chunks, `zPING\0`, connect timeout 5 s, read timeout 30 s
  - `$API/client/ScanResult.java`: CLEAN / INFECTED(signature) / ERROR(detail)
  - `$API/service/v1/VirusScanner.java`: the policy layer
- `check(bytes, filename)` returns `Optional<Rejection{code,message}>`, used by the submission flow so the rejection joins the 422 error list. `scanOrThrow` throws `VirusDetectedException` (422), used for attachments.
- Rejection codes are `VIRUS_DETECTED` (always rejected) and `VIRUS_SCAN_UNAVAILABLE` (rejected under fail-closed, the default; allowed and WARN-logged under `CLAMAV_FAIL_OPEN=true`, which is meant for local and PR previews).
- Every scan writes one greppable verdict line: `clamav scan: 'name' (N bytes) → CLEAN|INFECTED|UNAVAILABLE`.
- At startup it PINGs clamd and logs PONG (INFO) or no response (WARN).
- **Scanning happens before parsing or storage, on the full byte array.**
- Configuration: `CLAMAV_ENABLED`, `CLAMAV_HOST` (**required**, a GitHub secret, e.g. `clamav.<tools-ns>.svc.cluster.local`), `CLAMAV_PORT`, `CLAMAV_FAIL_OPEN`, and the timeouts.
- Networking:
  - The backend template ships a **permit-all egress** NetworkPolicy, `${NAME}-backend-${ZONE}-egress`.
  - The **ingress policy in the tools namespace** (`allow-<app-ns>-to-clamav`, `podSelector app.kubernetes.io/name: clamav`, TCP 3310) is applied **manually**; the manifest is in `docs/virus-scanning.md`.

### 4.5 Preview, then persist

- The flow is stateless. The browser keeps the `File`, the API validates it on `/validate`, and Submit re-uploads the same file to `/submissions`, which **re-runs the whole pipeline** before persisting.
- No server-side staging table, temp storage or upload token is used.
- Persistence is a single `@Transactional` method. Any proc error, DB trigger error (e.g. `MOF_SPATIAL_VALIDATION.VALIDATE` on insert into the geometry table) or `ORA-12899` rolls back everything, including attachments.

### 4.6 Storage

- **No S3, MinIO or object storage, and no AWS SDK, anywhere in nr-fsp-new.** Uploaded attachments are written as **Oracle BLOBs through the legacy attachment procs**: `FSP_400_ATTACHMENTS.CREATE_ATTACHMENT` + `SAVE_ATTACHMENT_CONTENT`, `FSP_302_EXTENSION_REQUEST.CREATE_ATTACHMENT`, and `FSP_550_STDS_PROPOSAL.ADD_ATTACHMENT/SAVE_ATTACHMENT`.
- Downloads stream the BLOB back (e.g. `GET /{fspId}/attachments/{id}/download` and `/standards/{regimeId}/attachments/{attachId}/content`).
- The submission XML or GeoJSON itself is **not stored as a file**; only the parsed data is persisted.
- Everything is read into heap (`MultipartFile.getBytes()`). That is why the backend pod is 1Gi with `MaxRAMPercentage=60`.
- **So there is no bucket layout or key naming to copy.** If RESULTS wants object storage (see §9), it is a new design decision.

---

## 5. Reports, notifications and schedulers

### 5.1 JasperReports (`docs/reports.md`)

- `$API/service/v1/report/FspReportService.java` compiles JRXML into a `ConcurrentHashMap` cache.
  - `@PostConstruct warmCompileCache()` pre-compiles everything and logs failures without aborting boot.
  - It fills against a **raw `Connection` from the `DataSource`**, so the SQL lives in the JRXML and bypasses the procs.
  - Export is PDF (`JasperExportManager`) or CSV (`JRCsvExporter`, main dataset only).
- `FspReportDefinition` is an enum whose `name()` is the JRXML base name in `classpath:reports/`, plus an API id. `FspReportParameterProvider` maps the request DTO to `p_*` params and injects `SUBREPORT_DIR`.
- Endpoint: `POST /api/v1/fsp/reports/{reportId}` (`$API/controller/v1/FspReportController.java`, DTOs in `$API/struct/v1/report/`). Errors are 404 for an unknown report and 502 for a generation failure. Reports have no `@PreAuthorize` because they are reads.
- Fonts: `backend/src/main/resources/jasperreports_extension.properties` + `fonts/times-new-roman.xml` (Liberation fonts).
- Templates are in `backend/src/main/resources/reports/*.jrxml`, plus `BC_Govt_Logo.png` and a header subreport.
- **Caveat:** legacy JRXMLs that reference `com.jaspersoft.jasperserver.api.*` must be scrubbed. `SUBREPORT_DIR` needs an *exploded* classpath, which the Dockerfile provides by unpacking the jar into `/app`.
- Frontend: `$FE/pages/JcrsReports/` (accordion of forms, catalog in `reportDefinitions.ts`, `ReportConfigForm.tsx`) and `$FE/services/reports.ts`.

### 5.2 Email (`docs/notifications.md`)

- Spring Mail goes to the internal relay `apps.smtp.gov.bc.ca:25` with no auth.
- Templates are plain-text `{{key}}` files in `backend/src/main/resources/notification/template/*.txt`, rendered by `$API/notification/EmailTemplateRenderer.java`. A missing key renders as empty and logs a WARN.
- **Transactional emails:** inside `@Transactional`, the service publishes a `WorkflowEmailEvent`, carrying everything needed because the security context is gone after commit. `EmailEventDispatcher` handles it with `@TransactionalEventListener(AFTER_COMMIT)` on the `emailExecutor` pool (2–4 threads, queue 50, `CallerRunsPolicy`; `$API/notification/NotificationConfig.java`). A rollback therefore means no email.
- **Global kill switch:** `EMAIL_SEND_ENABLED` (default true). When off, emails are rendered and logged ("would have sent") but never sent. This is checked at both send points.

### 5.3 Schedulers (ShedLock)

- `$API/notification/DesignateBatchScheduler.java`:
  - `@ConditionalOnProperty(fsp.notification.designate.enabled=true)`
  - `@Scheduled(cron=${...cron}, zone=${...zone})`
  - `@SchedulerLock(name="designateBatch", lockAtMostFor="PT29M", lockAtLeastFor="PT2M")`
  - The body is wrapped in try/catch so one bad run cannot kill the schedule.
- `NotificationConfig` has `@EnableScheduling @EnableAsync @EnableSchedulerLock(defaultLockAtMostFor="PT30M")`, plus a `JdbcTemplateLockProvider` on table **`THE.FSPTS_SHEDLOCK`** with `usingDbTime()` and `lockedBy=$HOSTNAME`. The DDL lives in nr-mof-db, not in this repo. RESULTS needs its own lock table, created by the DBAs (e.g. `THE.RESULTS_SHEDLOCK`).
- The digest is idempotent-ish: a failed send leaves its rows queued for the next tick.

---

## 6. Deployment

### 6.1 Dockerfiles

- **Backend** (`backend/Dockerfile`):
  - Build stage: `maven:3.9.9-amazoncorretto-21-alpine` runs `mvn package -DskipTests` and **unpacks the fat jar** into `BOOT-INF/lib`, `META-INF` and `BOOT-INF/classes`.
  - Run stage: `eclipse-temurin:21.0.9_10-jdk-alpine-3.23`, as a non-root user `spring`, with `/logs` created.
  - `ENTRYPOINT java -XX:InitialRAMPercentage=30 -XX:MaxRAMPercentage=60 -XX:+UseParallelGC -XX:MaxMetaspaceSize=200m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/temp -XX:+ExitOnOutOfMemoryError ... -cp app:app/lib/* <MainClass>`. The comments explain each sizing choice.
  - A `HEALTHCHECK` uses wget against `/actuator/health`.
- **Frontend** (`frontend/Dockerfile`):
  1. `node:24-slim` runs `npm run deploy` (npm ci + vite build).
  2. `caddy:2.11.7-builder` with `xcaddy build --with github.com/corazawaf/coraza-caddy/v2@v2.6.2`, then `setcap -r`.
  3. `alpine:3.23.4` with the custom caddy, `/srv` (dist), `Caddyfile`, `coraza.conf` and `docker-entrypoint.sh`. It runs as `USER 1001`, `/srv/config.js` is group-writable, and it exposes 3000 (app) and 3001 (health).

### 6.2 Runtime config injection (one image for every environment)

1. `frontend/docker-entrypoint.sh` writes `/srv/config.js` with `window.config = { VITE_KEYCLOAK_URL, VITE_KEYCLOAK_CLIENT_ID, VITE_BASE_PATH, VITE_API_BASE_URL, VITE_APP_NAME, VITE_FOM_PUBLIC_URL }` from env, JSON-escaped. It recreates `/tmp/coraza` and then `exec caddy`.
2. `frontend/index.html` loads `/config.js` before the bundle.
3. `$FE/env.ts` merges it over `import.meta.env`.
4. **Code must always read `env.X`, never `import.meta.env.X`, for per-environment values.**

Because the root filesystem is read-only, the frontend Deployment uses an `initContainer` `seed-srv` that runs `cp -r /srv/. /srv-rw/` into an emptyDir mounted at `/srv`, so the entrypoint can write `config.js`.

### 6.3 Caddyfile and WAF

- `frontend/Caddyfile`:
  - Global: `auto_https off`, `admin 0.0.0.0:3003`, `metrics`, `order coraza_waf first`.
  - `:3000` runs the Coraza WAF (`Include /etc/caddy/coraza.conf`), serves `root /srv`, `encode zstd gzip` and `file_server`, rewrites non-`/api` misses to `/index.html`, and proxies `reverse_proxy /api* {$BACKEND_URL}` (`http://${NAME}-backend-${ZONE}:8080`).
  - Security headers: CSP (`default-src 'self' https://*.gov.bc.ca`, `connect-src` includes `https://*.gov.bc.ca`, `img-src` includes the OSM/ArcGIS tile hosts), HSTS, `X-Frame-Options SAMEORIGIN`, `nosniff`, `Referrer-Policy same-origin`, COOP, `Cache-Control no-store`.
  - `:3001` serves `/health` returning `OK`.
- `frontend/coraza.conf`:
  - `SecRequestBodyLimit 157286400` (150 MB) and `SecRequestBodyNoFilesLimit 524288`.
  - **Rule 1010 turns off request-body access for `multipart/form-data`**, so large uploads stream through instead of being buffered. Buffering stalled until a 504 inside the 128Mi / 200m pod.
  - The rest is basic scanner, path and SQLi/XSS rules.

### 6.4 OpenShift templates

| File | Objects |
|---|---|
| `backend/openshift.deploy.yml` | `Deployment ${NAME}-backend-${ZONE}` (Recreate strategy; init container that builds the truststore; container env from params and `secretKeyRef`; readOnlyRootFilesystem; emptyDirs `/logs`, `/temp`, `/tmp`; PVC `/cert`; secret `tls-certs`), `Service` (8080, with a serving-cert annotation), `HorizontalPodAutoscaler` (CPU 200%, min = max replicas), `PersistentVolumeClaim` (keystore), `Secret ${NAME}-backend-secret-${ZONE}` (DATABASE_USER, DATABASE_PASSWORD, KEYSTORE_SECRET, USER_LOOKUP_CLIENT_SECRET), `NetworkPolicy` ingress (from the same-zone frontend pods plus the `policy-group: monitoring` namespace), `NetworkPolicy` egress (permit-all) |
| `frontend/openshift.deploy.yml` | `Deployment` (init `seed-srv`, ports 3000/3001, env including `BACKEND_URL` and the `VITE_*` params, requests 50m/64Mi and limits 200m/128Mi, probes on `/health:3001`), `Service` (3000), `NetworkPolicy` ingress from the `policy-group: ingress` namespace |
| `frontend/openshift.route.yml` | `Route ${NAME}-frontend-${ZONE}` with host `${NAME}-${SLOT}.apps.silver.devops.gov.bc.ca`, edge TLS, Redirect, and the `haproxy...timeout: 300s` annotation. Applied **only when target != prod** |
| `frontend/openshift.vanity-route.yml` | PROD custom host with TLS cert, key and CA passed as params from GitHub secrets |

- Naming convention: `${NAME}-{backend|frontend}-${ZONE}`, where ZONE is the PR number, `test` or `prod`.
- Labels: `app`, `app.kubernetes.io/name` and `app.kubernetes.io/instance=${ZONE}`. Cleanup is driven by these labels.
- Resources: backend 200m CPU request / 1000m limit and 1Gi memory with requests equal to limits (Guaranteed QoS). The template comments explain the quota arithmetic: PROD has a 4Gi namespace quota with 3 backend and 3 frontend pods.
- Every pod has `automountServiceAccountToken: false`, `runAsNonRoot`, dropped capabilities and a read-only root filesystem.
- **There are no ConfigMaps.** All configuration is template params turned into env vars, and secrets go into the single `Secret` object.
- **There is no `common/` template.** FSPTS dropped the quickstart's `openshift.init.yml`, `openshift.database.yml` and backup templates because the DB is external.

### 6.5 GitHub workflows (`.github/workflows/`)

| Workflow | Trigger | What it does |
|---|---|---|
| `pr-open.yml` | `pull_request` | `vars` job computes **`slot = PR % 50`** (legacy of Cognito's no-wildcard callbacks; with Keycloak you could register a wildcard or 50 URIs). `builds` matrix [backend, frontend] runs `bcgov/action-builder-ghcr@…# v4.4.0` (tags `<PR>`, `tag_fallback: latest`, triggers on path changes). `deploys` calls `reusable-deploy.yml` (environment `dev`, target `<PR>`). `tests` calls `reusable-tests.yml`. `results` uses `bcgov/actions/workflow-results` |
| `reusable-deploy.yml` | `workflow_call` | **backend** job: checkout, optional `ensure-keycloak-service-account.sh`, then `bcgov/action-deployer-openshift@…# v4.2.2` with `backend/openshift.deploy.yml` and `-p` params. Secrets are routed through **job/step `env` and `"$VAR"`** to get a single bash expansion, so `$` in passwords survives; `debug: false` on purpose so Secret stringData is not logged. **frontend** job: deploy the template, the default Route (non-prod) and the vanity Route (prod with `VANITY_HOST` set). Output `triggered` |
| `reusable-tests.yml` | `workflow_call` | Playwright chromium against `https://nr-fspts-<slot|target>.apps.silver.devops.gov.bc.ca`, with `E2E_IDIR_USER/PASSWORD/TOTP_SECRET`. The whole suite runs in a **5-attempt retry loop** and the HTML report is uploaded |
| `merge.yml` | push to main | `bcgov/action-get-pr` → deploy the PR's image tag to **TEST** (environment `test`, target `test`, 2+2 replicas) → e2e |
| `release.yml` | release published | `bcgov/actions/image-tracker` resolves the digest for the SHA and tags it with the release tag (`shrink/actions-docker-registry-tag`) → deploy to **PROD** (3+3 replicas) → `bcgov/actions-openshift/sysdig-monitor` → retag as `:prod` |
| `pr-close.yml` | PR closed | `bcgov/quickstart-openshift-helpers/.github/workflows/.pr-close.yml@…# v1.1.0` (label cleanup and image promotion), plus `bcgov/action-oc-runner` to delete the PR's NetworkPolicies |
| `pr-validate.yml` | PR edits | quickstart-helpers `.pr-validate.yml` (posts preview links) |
| `analysis.yml` | push, PR, weekly | Backend: setup-java 21 temurin + `mvn -B -DskipITs verify` + optional Sonar. Frontend: `bcgov/action-test-and-analyse` (`npm run lint`, `test:coverage`, both no-ops) + Sonar + dependency/supply scan. Trivy (continue-on-error) |
| `scheduled.yml` | weekly | Stale PRs and branches, purge PR deployments older than one week, SchemaSpy, ZAP |

- **GitHub Environments:** `dev`, `test` and `prod`.
  - Vars: `oc_server`, `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_CLIENT_ID`, `KEYCLOAK_SA_ISSUER_URI`, `CLAMAV_*`, `EMAIL_SEND_ENABLED`, `VITE_API_BASE_URL`, `VITE_FOM_PUBLIC_URL`, `VANITY_HOST`.
  - Secrets: `oc_namespace`, `oc_token`, `database_*`, `keystore_secret`, `KEYCLOAK_SA_CLIENT_ID/SECRET`, `USER_LOOKUP_BASE_URL`, `CLAMAV_HOST`, `FOM_API_URL`, the vanity TLS trio, `E2E_IDIR_*`, `SONAR_*` and `SYSDIG_API_TOKEN`.
  - **The same `KEYCLOAK_ISSUER_URI` and `KEYCLOAK_CLIENT_ID` variables feed both the backend and the frontend's `VITE_*` params**, so they cannot drift.
- `.github/scripts/ensure-keycloak-service-account.sh` idempotently creates the backend's service-account client in the **forests** realm and attaches the user-lookup scopes.
- `monitoring/alerts/*.json` holds the Sysdig alert definitions (crashloop, no pods, replicas, restarts).

### 6.6 Local development: `compose.yml`

- `backend` runs `maven:3.9.9-amazoncorretto-21-alpine` with `mvn -DskipTests spring-boot:run`, `SPRING_PROFILES_ACTIVE=local,oracle` and `TRUSTSTORE_PATH`. It mounts `./backend` and a `maven-cache` volume and has a healthcheck on `/actuator/health`. There is no hot reload.
- `frontend` runs `node:22-alpine` with `npm ci --ignore-scripts && npm run dev`, binding Vite to 0.0.0.0. `VITE_DEV_BACKEND_TARGET=http://backend:8080`, HMR is on localhost:3000, and there is an anonymous `node_modules` volume.
- `caddy` (profile `caddy`) builds `./frontend` and serves it on port 3005, for checking CSP and headers like production.
- **There is no DB container.** Developers need the BC Gov VPN to reach the shared Oracle, and the gitignored `application-local.properties` (plain-TCP URL on 1521, so no truststore).

---

## 7. Code conventions

- **Formatting:**
  - Frontend: `frontend/.prettierrc` (single quotes, semicolons, trailing commas, width 100, LF).
  - The root `.prettierrc.yml` sets `semi: false` and is left over from the template (it conflicts with the frontend file).
  - `.editorconfig` sets 2-space indents and LF.
  - Java uses 2-space indents throughout most files; some files use 4. There is no Checkstyle or Spotless.
- **Lint:** **none.** `eslint-base.config.mjs` is the unused template leftover, and `npm run lint` is a placeholder. `npm run typecheck` (`tsc`) is the real frontend gate, with `strict: false`.
- **Tests:**
  - Backend: JUnit 5 + Mockito + Spring MockMvc + `spring-security-test` `jwt()`, H2 for context boot, and JaCoCo + Sonar.
  - **Frontend has no unit tests.** Coverage comes from Playwright e2e only.
- **Playwright** (`frontend/playwright.config.ts`, `frontend/e2e/`):
  - `workers: 1`, `fullyParallel: false`, `maxFailures: 1`, 2 retries in CI, 30 s timeout.
  - The `setup` project (`e2e/auth.setup.ts`) logs in through IDIR programmatically, solving Entra MFA with **TOTP** generated from `E2E_IDIR_TOTP_SECRET` (`e2e/totp.ts`, following the bcgov sso-docs "automating-mfa-totp" guide).
  - Because tokens live in sessionStorage, setup saves both `e2e/.auth/user.json` (storageState) and `e2e/.auth/session-storage.json`, and `e2e/fixtures.ts` restores the sessionStorage.
  - Specs come in three kinds: real-backend smoke, live searches, lifecycle and enforcement; mocked UI specs (`inbox.spec.ts`, `search.spec.ts` with `page.route`); and helpers in `e2e/helpers/` (`tinyFiles.ts` generates byte-scale PDFs).
  - `E2E_BASE_URL` is required.
- **Comments:** the code is heavily commented with the reasons behind decisions, especially proc quirks and security. CONTRIBUTING asks contributors to keep those comments current.
- **Rule of thumb from CONTRIBUTING:** keep services thin, push business rules to the procs, add no ORM or migrations, gate every write with a capability plus the ownership fence, and mirror the rule in `access.ts`.
- Renovate uses `github>bcgov/renovate-config#2026.10.29`. Shared actions are pinned to SHAs with `# vX.Y.Z` comments, matching the nr-results-new `AGENTS.md`.

---

## 8. Mapping onto nr-results-new (current quickstart template)

| Concern | nr-results-new today (template) | FSPTS pattern to adopt |
|---|---|---|
| Backend | NestJS + Prisma + Flyway `migrations/` + Postgres in `common/openshift.database.yml` | Replace with a Spring Boot 3.5 / Java 21 Maven project (copy `backend/pom.xml`, `Dockerfile`, `openshift.deploy.yml`). Drop `migrations/`, the Prisma code and the Postgres/backup templates if RESULTS is also "legacy Oracle THE + procs" |
| DB in CI/PR | Per-PR Postgres via `common/openshift.database.yml` | No DB deploy; secrets point to the shared Oracle (dev/test DB per environment) |
| Frontend | Vite + React + Caddy | Keep Vite/Caddy; add Carbon, oidc-client-ts, the `src/` structure, runtime `config.js` and Coraza |
| Workflows | Quickstart `pr-open`/`merge`/`release`/`reusable-*` + **`cert-keeper.yml`** | Adapt FSPTS's `reusable-deploy.yml` (Oracle secrets, ClamAV, Keycloak SA), but **keep vanity TLS in `cert-keeper.yml`** (see §9) |
| Tests | `common/tests/` (integration/load), Vitest | FSPTS: Maven tests + Playwright with TOTP. Decide whether to keep the template's Vitest and ESLint |
| Settings | `scripts/setup*.sh` | FSPTS has no equivalent; keep the template's |

---

## 9. Decisions and discrepancies to resolve

1. **Vanity Route and TLS.** FSPTS embeds the vanity Route in `reusable-deploy.yml`, called from `release.yml`. The nr-results-new `AGENTS.md` **forbids** this: TLS must come only from `.github/workflows/cert-keeper.yml`. Do not copy FSPTS's vanity step or `openshift.vanity-route.yml` as is.
2. **The FSPTS docs disagree about PROD routes.** `docs/architecture.md` says PROD keeps both the default and the vanity Route. `frontend/openshift.route.yml` and `reusable-deploy.yml` say PROD gets **only** the vanity Route. Choose one for RESULTS.
3. **Object storage.** FSPTS stores attachments as Oracle BLOBs through procs and uses no S3. Decide whether RESULTS keeps BLOBs (to match the legacy RESULTS attachment tables and procs) or introduces S3. If S3, Axios may be justified for upload progress per `AGENTS.md`; FSPTS uses plain fetch with no progress bar.
4. **Data ownership.** Confirm that RESULTS also sits on the legacy Oracle `THE` schema with PL/SQL packages. If so, use the proc DAO pattern and **no ORM or migrations**. Also check the DB user's grants (FSPTS hit ORA-00942 on `FEATURE_CLASSES` and hard-coded the skeys as configuration), `SESSIONS_PER_USER`, and the NLS settings.
5. **Roles.** Define the RESULTS FAM roles (e.g. `RESULTS_*`), whether they are client-scoped (`_FOREST_CLIENT-nnnnnnnn`), the precedence order, the legacy proc role string (`"RESULTS_<ROLE>,"`?), and the legacy ownership function equivalent to `user_may_access`.
6. **CSS integration.** RESULTS needs its own client id (used as `azp`), IDIR - MFA and/or BCeID Business, redirect URIs for every slot, and claim mappers on the access token. Also decide the PR slot scheme: `% 50` is a Cognito leftover.
7. **ClamAV.** RESULTS needs a `CLAMAV_HOST` in the shared tools namespace, a manual ingress NetworkPolicy, and a clamd `StreamMaxLength` at or above the largest upload. Also decide whether PR previews fail open.
8. **Quality gates.** FSPTS has no ESLint and no frontend unit tests, and `strict: false`. The template ships ESLint, Vitest and Prettier, so decide whether to keep them; recommended: yes, with `strict: true`.
9. **Data fetching.** FSPTS uses plain `useEffect` + fetch with no cache. Consider TanStack Query for RESULTS, or stay consistent with FSPTS and nr-rept.
10. **Stale details not to copy:**
    - `backend/.env.example` (Cognito)
    - the `oracle` profile name (no file behind it)
    - `spring-boot-starter-oauth2-client` (unused)
    - `junit-vintage-engine`
    - `undertow-core 2.4.0.Beta1` (a beta)
    - `springdoc.version` 1.6.9 (unused property)
    - Cognito comments in `pr-open.yml` and `openshift.route.yml`
    - the README link to `docs/fam-integration.md` (missing)
    - the root `.prettierrc.yml` conflicting with `frontend/.prettierrc`
11. **Upload gaps** listed in `docs/upload-validation.md` (magic-byte checks, a server-side size cap, zero-byte files, the RFC 5987 filename header): build them into RESULTS from day one.
12. **The ShedLock table** (`THE.RESULTS_SHEDLOCK`?) and any other DDL must be requested from the DBAs or the nr-mof-db repo, since this repo owns no schema.
