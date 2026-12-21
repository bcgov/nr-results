# RESULTS — Reporting Silviculture Updates and Land Status Tracking System
Demo

The modernized RESULTS application. It replaces the legacy RESULTS web app (`nr-results`,
Struts/WebADE): licensees and ministry staff record openings, stocking standards, silviculture
activities, forest cover and milestones. RESULTS XML data files are still submitted through ESF
and processed by its `nr-resultsvc` agents (business decision, December 2026); the app's Data
Submission menu links to ESF (`VITE_ESF_URL`).

The application must behave like legacy RESULTS. The legacy behaviour is specified in
[`docs/legacy/`](docs/legacy), and the plan, decisions and porting order are in
[`docs/migration-plan.md`](docs/migration-plan.md).

## Architecture

```
React SPA (Vite, Carbon)  ── Bearer JWT ──▶  Spring Boot API (Java 21)  ── JDBC/TCPS ──▶  Oracle THE schema
served by Caddy + Coraza       Keycloak         stateless resource server       tables, read and written directly
                               (IDIR / BCeID)        │
                                                     └── BC Gov object storage (S3-compatible), ClamAV
```

- **Frontend** (`frontend/`): React 19, TypeScript (strict), Carbon with the BC Gov theme,
  oidc-client-ts against BC Gov SSO (IDIR - MFA and BCeID Business). Same shell, session handling
  and design system as `nr-fsp-new` (FSPTS).
- **Backend** (`backend/`): Spring Boot 4.1 (Tomcat, Jackson 3), OAuth2 resource server, `NamedParameterJdbcTemplate`
  straight against the `THE` tables. The legacy PL/SQL packages are **not** called; their logic is
  re-implemented from [`docs/legacy/plsql-catalog.md`](docs/legacy/plsql-catalog.md).
- **Authorization** mirrors legacy WebADE: FAM roles with the legacy role names, and every screen
  and button checked against the ported `ACTION_LNK` matrix, plus legacy opening ownership rules.
- **Storage**: BC Gov object storage, following `nr-fta`
  ([`docs/reference/object-storage.md`](docs/reference/object-storage.md)).
- **Deploy**: OpenShift templates from GitHub Actions. PR → dev preview, merge → TEST,
  release → PROD.

## Run locally

Prerequisites: BC Gov VPN, Docker, Java 21 and Node 24 (for native runs).

1. `cp backend/src/main/resources/application-local.properties.example backend/src/main/resources/application-local.properties` and fill it in
   (Oracle on the plain TCP port 1521, Keycloak client id). No truststore is needed locally; TCPS is OpenShift only.
2. `cp frontend/.env.example frontend/.env` and set `VITE_KEYCLOAK_CLIENT_ID`.
3. `docker compose up`, then open <http://localhost:3000>. API docs: <http://localhost:8080/swagger-ui/index.html>.

Natively: `cd backend && SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run` and
`cd frontend && npm ci && npm run dev`.

## Test

| | Command |
|---|---|
| Backend | `cd backend && ./mvnw -B -DskipITs verify` |
| Frontend | `cd frontend && npm run typecheck && npm run lint && npm run test:unit && npm run build` |
| E2E (signed out) | `cd frontend && E2E_BASE_URL=http://localhost:3000 npx playwright test --project=public` |

## Documentation

| Doc | Covers |
|---|---|
| [docs/migration-plan.md](docs/migration-plan.md) | Decisions, porting conventions, port order, legacy-defect decision register, open questions |
| [docs/legacy/screens.md](docs/legacy/screens.md) | Legacy screens, fields, validations, WebADE role × action matrix |
| [docs/legacy/business-rules-java.md](docs/legacy/business-rules-java.md) | Legacy Java rules |
| [docs/legacy/plsql-catalog.md](docs/legacy/plsql-catalog.md) | Legacy PL/SQL as table-level specs, triggers, audit |
| [docs/legacy/esf-submissions.md](docs/legacy/esf-submissions.md) | ESF submission rules and XML-to-table mapping |
| [docs/reference/fspts-architecture.md](docs/reference/fspts-architecture.md) | The FSPTS blueprint |
| [docs/reference/object-storage.md](docs/reference/object-storage.md) | Object storage |
| [docs/reports.md](docs/reports.md) | Reports (in-process JasperReports replacing JCRS) |
| [AGENTS.md](AGENTS.md) | Repository facts for automated assistants (plus [backend/AGENTS.md](backend/AGENTS.md), [frontend/AGENTS.md](frontend/AGENTS.md); skills in [.github/skills/](.github/skills)) |

## License

Apache 2.0 — see [LICENSE](LICENSE).
