# Event tracking (RESULTS610 / RESULTS615)

Read-only screens over the audit trail the app writes (docs/audit.md). Specs:
[legacy/screens.md "E610", "E615"](legacy/screens.md) and
[legacy/plsql-catalog.md "RESULTS_610_EVENT_TRACK_HIST", "RESULTS_615_EVENT_TRACK_DET"](legacy/plsql-catalog.md).
The packages are not called; `backend/.../eventtracking/` runs their table SQL.

## API (`/api/v1/results/event-tracking`)

| Endpoint | Gate | Legacy |
|---|---|---|
| `GET /openings/{openingId}/events` | `RESULTS610EVENTTRACKHISTACTION` | 610 type O |
| `GET /standards/{standardsId}/events` | `RESULTS610EVENTTRACKHISTACTION` | 610 type S |
| `GET /openings/{openingId}/events/description?auditEventId=\|stockingEventHistoryId=` | `RESULTS610EVENTTRACKHISTDESCRACTION` | Event Description popup |
| `GET /standards/{standardsId}/events/description?auditEventId=` | `RESULTS610EVENTTRACKHISTDESCRACTION` | Event Description popup |
| `GET /openings/{openingId}/events/{eventId}` | `RESULTS615EVENTTRACKDETACTION` | 615 type O |
| `GET /standards/{standardsId}/events/{eventId}` | `RESULTS615EVENTTRACKDETACTION` | 615 type S |

Opening endpoints apply the tombstone view rules (`TombstoneService.requireViewable`). Standards
regimes have no view restriction (legacy had none).

- 610 list: audit events plus `STOCKING_EVENT_HISTORY` rows (type O), newest first; the list returns
  the first 50 characters of a longer description with `descriptionTruncated`, and the popup endpoint
  returns the full text.
- 615 column labels come from `results.column.<TABLE>.<COLUMN>` in `messages/legacy.properties` (all
  313 legacy keys), else the raw column name. Columns audited today without a key (most
  `STANDARDS_REGIME*` columns, `GEOMETRY`, some ATU / OPENING columns) show the raw name, as legacy did.
  Geometry changes show as column `GEOMETRY`, old/new `Spatial`; `RESULTS_AUDIT_GEOMETRY` snapshots are
  not shown, as in legacy.

## Frontend (`frontend/src/pages/eventTracking/`)

- `/event-tracking/history?type=O&openingId=` or `?type=S&standardsId=` (`standardsRegimeId` also
  accepted): RESULTS610. Event links: RESULTS314 (`/openings/:id/stocking-standards/history/:sehId`)
  for stocking event history rows, else RESULTS615.
- `/event-tracking/history/details?type=..&openingId|standardsId=..&eventId=`: RESULTS615.
- `/event-tracking/openings`: Event Tracking > Opening Tenure Search (the SIL56 panel; row History).
- Back returns to the previous in-app page, else to the opening (type O) or Standards Search (type S).
- Entry points: tombstone History, SIL56 / RESULTS501 row History, the inbox Type link, RESULTS108
  History, the submission e-mail link (`MailNotifier`).

## Differences from legacy

- 615 type O checks that the event belongs to the opening (legacy read the audit detail by event id
  alone).
- 615 type O shows the event date / description / amendment even when the opening has no
  prime-licence client (legacy left the whole header blank) and reports several clients in a tier as
  the "Multiple records" message (legacy raised an unhandled TOO_MANY_ROWS).
- 615 shows "No records found." for an empty trail (legacy lost the message).
- Lists have id tie-breakers so that pages are stable.
