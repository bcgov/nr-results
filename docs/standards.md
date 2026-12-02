# Standards regimes (RESULTS501 / 505 / 205 / 206)

Spec: [legacy/screens.md](legacy/screens.md) "S505 Standards Proposal", "RESULTS205 Standards Proposal", "S501";
[legacy/plsql-catalog.md](legacy/plsql-catalog.md) `RESULTS_505_STDS_PROPOSAL`, `RESULTS_505_SUB_LAYERS`,
`RESULTS_505_SUB_SPECIES`, `RESULTS_COPY_STND_LAYER` (copy_layers_505); [legacy/business-rules-java.md](legacy/business-rules-java.md)
4.5 (StandardsButtonManager) and "Results505" T1-T52.

## Screens and routes

| Route | Screen | Entered from |
|---|---|---|
| `/standards/new` | RESULTS505, new regime | 501 Add New, 205 Add New |
| `/standards/:regimeId` | RESULTS505 editor | 501 Details (DFT, no FSP), 205 Edit (sysadmin), Copy, inbox Details of a DFT Standards row |
| `/standards/:regimeId/review` | RESULTS205 with Copy / Save of the dates | 501 Details (FSP-linked or not DFT) |
| `/inbox/standards/:regimeId` | RESULTS205 approval | inbox Details of a SUB Standards row |

Back follows the navigation state `from` (`inbox`, `search`, `admin`, `eventTracking`, `review`).

## Backend (`api/standards/`)

| Class | Role |
|---|---|
| `StandardsRegimeReader` / `StandardsRegimeDao` | GET (header, org units, clients, attachments, BGC, layer, species), APPROVE / REJECT / SUBMIT SQL |
| `StandardsRegimeButtons` | `StandardsButtonManager`, pure: every 205 and 505 enablement rule |
| `StandardsRegimeDecisions` | APPROVE, REJECT, SUBMIT with audit (also the inbox contract) |
| `Std505Service` / `Std505Dao` / `Std505Rules` | RESULTS505 actions, their writes, the form validators |
| `Std205Service` / `Std205ReviewService` | RESULTS205 from the inbox / from RESULTS501 |

Endpoints are under `/api/v1/results/standards-regimes` (`Std505Controller`, `Std205Controller`). Each needs the
legacy button action and, where StandardsDataManager called the package, the `RESULTS_505_STDS_PROPOSAL.*` DB
action; the button rule is then checked by the service (422 `results.standards.*.notAllowed`).

Every child edit (layer, species, BGC, attachment change / delete, convert) bumps the regime revision
(`UPDATE_AUDIT_INFO`) with the revision the screen showed, so a stale screen gets "record modified". Audit events are
written only when the regime is not DFT (Copy Layers: only APP), with the status as action code; SUBMIT writes `SUB`.
Attachments live in object storage under the row's GUID (as RESULTS108/401): new objects before the row, deleted
objects after the commit.

SQL is unverified against Oracle.
