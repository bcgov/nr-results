# UI conventions

Every screen follows the same patterns as the search screens and nr-fta. Use the shared pieces below instead of
per-screen grids, read-only fields and headings.

## Page frame

- Menu screens without their own search header use `pages/PageLayout` (`title`, optional `breadcrumb`,
  `subtitle` and `actions`): 32px regular title, Carbon tokens, no box around the body. The search screens'
  own header (`.results-search__header`) has the same size and position.
- Page titles are plain names ("Annual Silviculture Accomplishments"), without legacy screen codes.
- **Opening shell frame** (`pages/opening/OpeningLayout`, shared by all 9 opening tabs; Figma `Inquiry-01` / `Inquiry-03`):
  - Breadcrumb `Opening search / Opening {ID}` (`Opening search` → `/search/openings`), title `Opening {ID}`, and top-right **Download report** + chevron **Actions menu** combo button (`OpeningHeaderActions`, omitted on `/openings` before an opening loads). **Save changes** (`primary`, `Save` icon, far right) appears only on the `Opening inquiry` tab.
  - Persistent low-contrast info `InlineNotification` banners (`RET` / `AMG`) and closable header error/warning notifications sit directly under the page title above the summary card.
  - Summary card (`TombstoneHeader`): white bordered card (`--cds-layer-02`, `1px solid var(--cds-border-subtle-01)`) with filled `size="sm"` inputs (`--cds-field-01`), read-only name-only `StatusTag`, `ClearableDropdown` (`"Choose an option"`), `ClientComboBox`, `Opening ID` + bordered tertiary `sm` lookup (`"Search an opening ID"`), `MapsheetKeyField`, 4-column read-only areas (`—` empty fallback with `"No value"`), and left-aligned `Clear` (`tertiary`) + `Go` (`primary`).
  - Contained tabs (`OpeningTabBar`, sentence-case labels) connect directly with zero gap to the grey `--cds-layer-01` `.results-opening__tab-body` surface; modernized tabs group fields into white cards (`--cds-layer-02`) with grey filled `size="sm"` inputs.

## Text and casing

- **Sentence case** for all UI text: page titles, field labels, buttons, tabs, table headers, side navigation, and messages (Carbon content guidance).
- Keep as-is: acronyms and IDs (`ID`, `BGC`, `RESULTS`, `FRPA`), and code-table values (e.g. `FTML - Forest Tenure`, status codes).

## Sections

```tsx
<section className="results-section">
  <div className="results-section__header">
    <h2 className="results-section__title">Stocking Standards</h2>
    <div className="results-section__actions">{/* paging, links, buttons */}</div>
  </div>
  …
</section>
```

- `results-section__title`: 20px regular. Every opening tab starts with one (its tab name).
- `results-section__subtitle`: 16px semibold, for a group inside a section ("Pre-Harvest Stand Label").
- No other heading sizes inside a screen (no bold 28px headings, no grey title bands).

## Forms

- Fields go in `.results-form-grid`: 1, 2 or 4 equal columns (as the search criteria). Use
  `results-form-grid__wide` (2 columns), `__full` (all columns) and `__row-start` (new row) where a field needs it.
- A field with a lookup magnifier, or a field with a narrow companion (client + location), goes in one
  `.results-field-with-lookup` cell so the icon never sits on a row of its own.
- Client fields are one type-ahead, `components/ClientComboBox` (nr-fta's, as nr-fsp-new): type 3+ characters
  of a client number or name and pick a client (and location) from `client-search/suggest`. It replaces legacy's
  separate client number / location boxes and the SIL21 magnifier lookup. `withLocation={false}` where the
  criterion is the client number only. A licensee only gets their own clients from the server.
- A narrow companion field (e.g. a short code beside its field) gets `results-field-with-lookup__narrow`.
- Read-only values use `components/ReadOnlyField` (`label`, value as children; `compact` outside a form grid).
  Its label matches the Carbon input labels and its value row is as tall as an input.
- Labels have no trailing colon.
- **Button placement** (aligned with #15 and Carbon Form guidance):
  - **In-page forms** (search, edit, create on a page): action buttons sit below the form, **left-aligned** (`Clear all` / `Cancel` as `tertiary`, then `Search` / `Save` as `primary`), keeping actions in line with the form controls.
  - **Modals, side panels, and wizards**: action buttons sit in the footer, **right-aligned** with the primary button last (`.results-dialog__actions`).
  - **Page-level actions** (e.g. `Add activity`, `Download report`, `Save changes` in the page/section header): **top right**, with one primary button per area.
  - Legacy-ported screens not yet reviewed still use right-aligned `.results-form-actions`, inline entry-row buttons (`results-form-actions--inline`), and legacy "Go" headers (`results-tombstone__actions`: secondary buttons first, then Clear, then Go) until modernized screen by screen. Buttons inside a table row and the `>>`/`<<` list-transfer controls are not action rows.
- A criteria panel at the top of a screen (legacy "Go" header) is a grey `Tile` holding a `.results-form-grid`,
  as the search screens and the opening tombstone. Inputs keep Carbon's default (filled) look.

## Tables

- Carbon `DataTable`/`Table`; global styling in `styles/_tables.scss`. Paging and the row count sit in the
  section header's actions, not in a separate row.
- A table that can be wider than the column goes in `.results-table-scroll` (scrolls sideways).
- Empty results use the nr-fsp-new empty state (`components/EmptyState/NoResults.tsx`), never a blue info bar or a
  table with only its header row:
  - a search with no matches: `<NoSearchResults />`;
  - an empty list: `<NoRecords body="…" />` with a line saying what is missing; `compact` when the list is one
    section of a larger screen or sits in a modal.
  - The server's legacy "No records found." is not repeated beside the empty state (`isNoRecordsMessage`).
- A screen that cannot show anything (no permission, unknown id) uses `components/ScreenUnavailable`: the message in
  the error snackbar and a placeholder in the page, so it is not blank after the snackbar is closed.

## Dialogs

- As nr-fta: `components/Modal` with `passiveModal`, `className="results-dialog"` and the button pair LAST in the
  body, in `results-dialog__actions` (Cancel as `tertiary`, then the primary or `danger`), right-aligned, default
  button size. Never Carbon's footer buttons (`primaryButtonText` / `secondaryButtonText`).
- Fields in a dialog: `results-dialog__grid` (2 columns, `results-dialog__full` spans both) or `results-dialog__pair`.
- Yes/no confirms: `components/ConfirmationModal`; deletes: `components/core/DestructiveModal`.
- Styles: `styles/_dialogs.scss`.

## Messages

- **Inline-above-form error notification** (modernized search screens, aligned with #15 and #25):
  - Show missing-criteria and general/non-field errors in a closable Carbon `InlineNotification` (`kind="error"`, `role="alert"`, low contrast) placed above the form inside the criteria area rather than as a top-right toast.
  - Move focus to the notification on failure; dismiss it via `×` or automatically when any criteria field changes.
  - Field-level validation errors stay inline under the specific field (`invalid` / `invalidText`), moving focus to the first invalid field on submit without duplicating field-only errors in a top notification or toast.
- Error alerts on legacy-ported screens not yet reviewed are snackbars (Carbon toast, top right, stays until closed), as in nr-fta and nr-fsp-new:
  - a failed request: `RuleErrorNotification failure={…}` (legacy rule messages one per line) or
    `useErrorToast(error)`;
  - a legacy message list after a save: `const shown = useMessageToasts(messages)` puts the ERROR messages in the
    snackbar and returns the rest to show inline;
  - anything else: `useNotification().display({ kind: 'error', title, subtitle, timeout: 0 })`.
- Stay inline: errors inside a modal (`RuleErrorNotification … inline`), field messages (`invalidText`),
  confirmations, warnings, "No records found.", and a record's own status (e.g. a submission's outcome).
- The snackbar is cleared when the user changes page (`NotificationRouteReset`) or when the error is fixed.

## Styles

- Shared: `styles/_forms.scss`, `_search.scss`, `_tables.scss`, `_opening.scss`.
- A screen's own `.scss` holds only what is particular to that screen. Colours are Carbon tokens
  (`var(--cds-…)`), never fixed hex, so both themes work.
