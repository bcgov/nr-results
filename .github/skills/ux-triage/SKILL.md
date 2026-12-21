---
name: ux-triage
description: Triage UX review epics (single-screen, multi-screen flows, or cross-cutting UI pattern epics) against Figma, companion pattern epics, handoff markdown docs, legacy specs, and the current codebase; run an iterative Markdown clarification loop with UX/PO; and draft or create right-sized dev issues from .github/ISSUE_TEMPLATE/. Use whenever asked to analyze a UX review epic, break down Figma or handoff findings into dev tickets, surface UX/dev questions, or size and sequence modernization work.
---

# UX triage

Turn a UX review epic into focused clarification questions and right-sized, implementation-ready GitHub issues without losing legacy parity or duplicating work that is already built.

Applies to any UX review epic: Search, Openings tabs, Projects, Submission, Admin, or cross-cutting UI pattern epics.

## 1. Sync check

Before reading code or specs, confirm the workspace is up to date so triage never runs on stale commits or misses recently merged sub-issues:

```bash
git status -s && git branch --show-current
git fetch origin main
git rev-list --left-right --count HEAD...origin/main
git log -n 5 --oneline
```

Compare `HEAD` against the refreshed `origin/main` and flag any local edits or stale commits before proceeding. If fetching is unavailable (e.g., offline), explicitly mark freshness as unverified.

## 2. Gather UX sources (graceful with partial inputs)

Collect every available UX source before inspecting the implementation:

1. **GitHub epic:** read the epic body, comments, and existing sub-issues (`gh issue view <epic> --comments` and `gh api --paginate repos/<owner>/<repo>/issues/<epic>/sub_issues --jq '.[] | {number, state, title}'`) so completed or in-flight work is accounted for.
2. **Attached specs and handoff docs:** download and read any attached `*-handoff*.md` or pattern markdown files linked in the epic or its comments. Note any **"Already built"** or **"Pending — build last"** sections.
3. **Figma frames and handoff notes:** when a Figma link and Figma MCP tools are available, inspect the linked frames, handoff note cards, and any `"Question for dev"` cards.
4. **Companion and pattern epics:** cross-check any linked or companion UX/pattern epics, shared Figma pages/components, attached specs, and repo docs (`docs/ui-conventions.md`, `docs/migration-plan.md`, `docs/legacy/`) **before** flagging a question, so items already answered in shared patterns are not asked twice.
5. **Partial inputs:** Figma links, handoff notes, or `.md` attachments are not always present or complete. Proceed using the available sources and explicitly list missing design specs in the clarification list rather than guessing.

## 3. Cross-check codebase, already-built state, and legacy rules

1. **Locate affected code:**
   - For a numbered screen, run `.github/skills/screen-review/scripts/find-screen.sh <screen>` (e.g. `305`, `301`, `SIL56`).
   - For cross-cutting or multi-screen epics, grep across `frontend/src/`, `frontend/e2e/`, and `backend/src/` for the shared components, routes, styles, and endpoints involved.
   - Delegate legacy parity checks to `.github/skills/screen-review/SKILL.md` and `.github/skills/legacy-trace/SKILL.md`. Read `docs/legacy/*.md` by heading line range only; never load a whole file.
2. **Audit what is already built:** inspect current files before sizing so scope and estimates reflect actual remaining gaps rather than re-scoping existing layout, persistence, validation, or component work.
3. **Audit all callers of shared components and panels:** grep every consumer of shared panels, modals, tables, or layout components (e.g. lookup modals, reused search/criteria panels, shared tab frames) to catch cross-screen side effects before proposing removals or API changes.
4. **Classify every unchecked item (`AGENTS.md`):**
   - **Design** (layout, Carbon components, spacing, casing, empty states, titles): follow `docs/ui-conventions.md`.
   - **Behaviour** (saved data, validations, rule messages, defaults, enablement, permissions, row order, pagination/sorting, navigation): must match legacy unless confirmed as a deliberate deviation and recorded in `docs/migration-plan.md` (`screen-review` §5). Do not settle open rulings in `docs/business-decisions.md` unilaterally.
5. **Check cross-cutting impacts:**
   - Shared component or styling gaps (`frontend/src/components/`, `frontend/src/styles/`)
   - Backend API, DTO, validation, sorting, or pagination impacts (`backend/src/main/java/`)
   - Write, transaction, and state-sync impacts (dirty-form guards, optimistic-lock `revisionCount`, multi-step modal atomicity, status locks such as `RET`/`AMG`, summary-card refreshes)
   - Code-list label formatting assumptions (`code - description` vs. descriptions that already include the code)
   - RBAC and permission impacts (`backend/src/main/resources/security/webade-action-grants.csv`, `docs/rbac.md`, `docs/rbac-guide.md`)
   - Doc and register updates (`docs/ui-conventions.md`, `docs/migration-plan.md`)
6. **Detect contradictions:** report any disagreement across the epic checklist, Figma frames/notes, handoff `.md`, companion pattern epics, `docs/ui-conventions.md`, and `main`.

## 4. Iterative clarification loop

Do not finalize dev issues while genuine contradictions, missing UX specs, or open behaviour rulings remain:

1. **Produce a short, numbered Markdown question list** (channel-agnostic — ready to post in a GitHub epic comment or team chat). Include only genuine unresolved blockers or conflicts not already answered by companion specs; give concrete options and state what the current codebase or legacy spec does today.
2. **Support follow-up rounds:** when UX or PO asks for more context:
   - Pull exact legacy messages or rules from `docs/legacy/` or `backend/src/main/resources/messages/legacy.properties` (never paraphrase from memory).
   - Provide concrete step-by-step walkthroughs or live preview examples in the modernized app so reviewers can inspect current behaviour firsthand.
3. **Reconcile answers against the codebase:** once replies arrive, summarize every confirmed decision, check for any remaining gaps (shared callers, disabled-state helpers, backwards-compatible API defaults), and confirm readiness before drafting issues.

## 5. Size, sequence, and draft issues

Map each slice to `.github/ISSUE_TEMPLATE/`:

| Template | Use for | Title prefix |
|---|---|---|
| `.github/ISSUE_TEMPLATE/task.md` | Shared component/token foundations, app-shell fixes, doc/convention updates, tooling | `[TASK]:` |
| `.github/ISSUE_TEMPLATE/feature.md` | Cohesive user-facing screen or flow slices | `[FEATURE]:` |
| `.github/ISSUE_TEMPLATE/question.md` / `decision.md` | Only when a ruling remains unresolved and must be tracked separately | `[QUESTION]:` / `[DECISION]:` |

Apply these sizing and output rules:

- **Adapt granularity to team size:** for a single developer, prefer 1–3 clean sequential slices (e.g. shared foundation/shell → frontend UI/validation → full-stack API/table) instead of tiny micro-tickets or one monolithic PR; for parallel developers, split along non-overlapping files or layers.
- **Respect `"Pending — build last"`:** sequence unblocked quick wins first and place items with pending rules or copy last so delivery is not blocked.
- **Always include a summary table** alongside the drafts listing:
  1. **Recommended implementation order** and explicit dependencies (`Depends on #...`)
  2. **Fibonacci story-point estimate** (`1, 2, 3, 5, 8, 13`) grounded in the already-built audit
  3. **Stack involvement** (`Frontend only`, `Backend only`, or `Both Frontend + Backend`, plus doc updates)
- **Make each draft implementation-ready:** cite Figma node IDs / handoff sections when available (otherwise note which source is missing), exact affected file paths, legacy parity rules vs. deliberate deviations (`docs/migration-plan.md`), Given/When/Then acceptance criteria, and verification commands.

## 6. Create and link GitHub issues (only after user approval)

When the user approves the drafts and asks to create them:

1. **Write each body to a temporary `.md` file** and pass `--body-file` to avoid shell escaping issues with backticks or quotes.
2. **Handle labels safely:** check valid repository labels first (`gh label list`), or omit `--label` when the user prefers to assign labels and GitHub issue types manually — never assume a template label (such as `task`) exists.
3. **Create the issues:**
   ```bash
   gh issue create --repo <owner>/<repo> --title "<prefix>: <title>" --body-file <path>
   ```
4. **Link each issue as a sub-issue of the parent epic** and verify the links:
   ```bash
   id=$(gh api repos/<owner>/<repo>/issues/<issue-num> --jq .id)
   gh api -X POST repos/<owner>/<repo>/issues/<epic-num>/sub_issues -F sub_issue_id="$id"
   gh api --paginate repos/<owner>/<repo>/issues/<epic-num>/sub_issues --jq '.[].number'
   ```
5. **Report back** with a concise table of created issue numbers, titles, points, stack involvement, and URLs confirming every issue is linked under the parent epic.
