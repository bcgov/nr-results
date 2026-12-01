import {
  Button,
  Checkbox,
  InlineNotification,
  Link,
  Pagination,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
  Tile,
} from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import { useCallback, useEffect, useState, type FC, type FormEvent } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

import { NoSearchResults, isNoRecordsMessage } from '@/components/EmptyState/NoResults';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import ClientComboBox from '@/components/ClientComboBox';
import OpeningLookup from '@/components/search/OpeningLookup';
import StandardsLookup from '@/components/search/StandardsLookup';
import { useMe } from '@/context/me/useMe';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import { useCodeList } from '@/hooks/useCodeList';

import { StandardsPickerModal } from './standards';
import {
  EMPTY_CRITERIA,
  approveSelected,
  getInboxDefaults,
  itemOf,
  preApproveInboxItem,
  rejectInboxItem,
  runInboxAction,
  searchInbox,
  type InboxAction,
  type InboxActionResult,
  type InboxCriteria,
  type InboxDefaults,
  type InboxRow,
  type InboxSearchResult,
  type UiMessage,
} from './inboxApi';
import {
  ACCEPT_TEXT,
  APPROVE_AMENDMENT_TEXT,
  APPROVE_STANDARDS_TEXT,
  DELETE_TEXT,
  InboxConfirmModal,
  PreApproveModal,
  PreviewCommentModal,
  RejectReasonModal,
} from './InboxModals';

/**
 * RESULTS201 Inbox Search (docs/legacy/screens.md "RESULTS201 Inbox Search"; docs/inbox.md).
 *
 * Criteria, sort, Pre-Approved (bulk) mode, 100-row pages over the whole result as legacy's pager, the row
 * buttons with the legacy confirmations and popups, and Approve Selected. Every action re-runs the last search,
 * as legacy did. Criteria and results persist for the browser tab.
 *
 * Legacy JavaScript defects fixed: Accept posts Accept (legacy's popup posted "Approve", a no-op); Pre-Approve
 * works (legacy's setPreapprovePopup raised a ReferenceError and skipped row 0); popups are modals, not
 * window.open / showModalDialog; Approve Selected sends the selected rows themselves (legacy computed indexes
 * from the form position, wrong after page 1).
 */

export const PAGE_SIZE = 100;
const ACTION = 'RESULTS201INBOXSRCHACTION';
export const PERSIST_KEY = 'results:inboxSearch';

/** Hard-coded legacy status options (APP is refused by the noApp validator). */
const STATUSES: [string, string][] = [
  ['', ''],
  ['AMG', 'AMG Amalgamate'],
  ['AMD', 'AMD Amended'],
  ['DFT', 'DFT Draft'],
  ['SUB', 'SUB Submitted'],
  ['RELIEF', 'RELIEF Relief'],
];

interface SavedState {
  criteria: InboxCriteria;
  searched: InboxCriteria | null;
  clientName: string;
  result: InboxSearchResult | null;
  page: number;
}

function loadState(): SavedState | null {
  try {
    const raw = sessionStorage.getItem(PERSIST_KEY);
    return raw ? (JSON.parse(raw) as SavedState) : null;
  } catch {
    return null;
  }
}

const rowKey = (r: InboxRow, i: number) =>
  `${r.inboxType}-${r.openingId ?? ''}-${r.standardsId}-${r.reliefApplicationId ?? ''}-${r.clientDesc}-${i}`;

/** Details routing (Results201InboxSrchAction "Details"); null when the target screen is not ported. */
export function detailsPath(r: InboxRow): string | null {
  switch (r.inboxType) {
    case 'Amendment':
      return r.openingId ? `/openings/${r.openingId}/stocking-standards` : null;
    case 'Amalgamate':
      return r.amalgamationId ? `/inbox/amalgamations/${r.amalgamationId}` : null;
    case 'Relief':
      return r.openingId && r.reliefApplicationId
        ? `/submission/frpa-108?openingId=${r.openingId}&applicationId=${r.reliefApplicationId}`
        : null;
    case 'Opening':
      return r.openingId && (r.status === 'SUB' || r.status === 'DFT')
        ? `/openings/${r.openingId}/inquiry`
        : null;
    case 'Standards':
      // SUB -> RESULTS205; DFT -> RESULTS505.
      if (!r.standardsId) return null;
      if (r.status === 'SUB') return `/inbox/standards/${r.standardsId}`;
      return r.status === 'DFT' ? `/standards/${r.standardsId}` : null;
    default:
      return null;
  }
}

/**
 * Type link (Results201InboxSrchAction "History"): RESULTS610 for the standards regime (type S) on
 * standards rows, else for the opening (type O). Null when the row has no id to show.
 */
export function historyPath(r: InboxRow): string | null {
  if (r.inboxType === 'Standards') {
    return r.standardsId ? `/event-tracking/history?type=S&standardsId=${r.standardsId}` : null;
  }
  return r.openingId ? `/event-tracking/history?type=O&openingId=${r.openingId}` : null;
}

type Pending =
  | { kind: 'accept' | 'approve' | 'delete'; row: InboxRow }
  | { kind: 'reject' | 'preApprove'; row: InboxRow };

const InboxSearchScreen: FC = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const { can } = useMe();
  const saved = loadState();

  const [criteria, setCriteria] = useState<InboxCriteria>(saved?.criteria ?? EMPTY_CRITERIA);
  const [searched, setSearched] = useState<InboxCriteria | null>(saved?.searched ?? null);
  const [clientName, setClientName] = useState(saved?.clientName ?? '');
  const [result, setResult] = useState<InboxSearchResult | null>(saved?.result ?? null);
  const [page, setPage] = useState(saved?.page ?? 0);
  const [defaults, setDefaults] = useState<InboxDefaults | null>(null);
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);
  const [notices, setNotices] = useState<UiMessage[]>(() => {
    const m = (location.state as { message?: string } | null)?.message;
    return m ? [{ kind: 'INFO', text: m }] : [];
  });
  // ERROR notices go to the snackbar; the rest stay inline, each closable. Closing one hides it
  // without changing `notices`, so the snackbar is not raised again.
  const inlineNotices = useMessageToasts(notices);
  const [closedNotices, setClosedNotices] = useState<ReadonlySet<UiMessage>>(() => new Set());
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [pending, setPending] = useState<Pending | null>(null);
  const [commentRip, setCommentRip] = useState<string | null>(null);
  const [standardsOpening, setStandardsOpening] = useState<number | null>(null);

  const orgUnits = useCodeList('sil.lookup.orgunit');

  useEffect(() => {
    let cancelled = false;
    getInboxDefaults()
      .then((d) => {
        if (cancelled) return;
        setDefaults(d);
        if (!saved) {
          setCriteria((c) => ({
            ...c,
            orgUnitNo: d.orgUnitNo,
            clientNumber: d.clientNumber,
            sortBy: d.sortBy,
          }));
          setClientName(d.clientName);
        }
      })
      .catch((e: unknown) => {
        if (!cancelled) setFailure(e instanceof Error ? e : new Error('Unable to load the inbox.'));
      });
    return () => {
      cancelled = true;
    };
    // Only on first render: `saved` is read once.
  }, []);

  // A message handed back by 205 / 210 (navigate('/inbox', { state: { message } })): shown once.
  useEffect(() => {
    if ((location.state as { message?: string } | null)?.message) {
      navigate(location.pathname, { replace: true, state: null });
    }
  }, []);

  useEffect(() => {
    const state: SavedState = { criteria, searched, clientName, result, page };
    try {
      sessionStorage.setItem(PERSIST_KEY, JSON.stringify(state));
    } catch {
      // storage unavailable: nothing persisted
    }
  }, [criteria, searched, clientName, result, page]);

  const set = <K extends keyof InboxCriteria>(key: K, value: InboxCriteria[K]) =>
    setCriteria((c) => ({ ...c, [key]: value }));

  const run = useCallback(async (c: InboxCriteria, keepPage = false): Promise<void> => {
    setLoading(true);
    setFailure(null);
    try {
      const r = await searchInbox(c);
      setResult(r);
      setSearched(c);
      setClientName(r.clientName);
      setSelected(new Set());
      setPage((p) => (keepPage && p * PAGE_SIZE < r.rows.length ? p : 0));
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The search could not be completed.'));
      setResult(null);
    } finally {
      setLoading(false);
    }
  }, []);

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    setNotices([]);
    void run(criteria);
  };

  const handleClear = () => {
    setCriteria({
      ...EMPTY_CRITERIA,
      orgUnitNo: defaults?.orgUnitNo ?? '',
      clientNumber: defaults?.clientNumber ?? '',
      sortBy: defaults?.sortBy ?? 'T',
    });
    setClientName(defaults?.clientName ?? '');
    setResult(null);
    setSearched(null);
    setPage(0);
    setFailure(null);
    setNotices([]);
  };

  /** Runs an action, then re-runs the last search (legacy handleGet after every action). */
  const act = async (work: () => Promise<InboxActionResult>) => {
    setFailure(null);
    setNotices([]);
    setLoading(true);
    try {
      const r = await work();
      setNotices(r.messages);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The action could not be completed.'));
    } finally {
      setLoading(false);
    }
    if (searched) await run(searched, true);
  };

  const simple = (action: InboxAction, row: InboxRow) =>
    void act(() => runInboxAction(action, itemOf(row)));

  const clientLocked = defaults?.clientLocked ?? true;
  const rows = result?.rows ?? [];
  const pageRows = rows.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const bulk = result?.bulkApproveVisible ?? false;
  const bulkEnabled = result?.approveSelectedEnabled ?? false;
  const keys = rows.map(rowKey);
  const checkable = rows
    .map((r, i) => (r.actions.approveCheckboxVisible ? keys[i] : null))
    .filter((k): k is string => k !== null);

  const renderButtons = (r: InboxRow) => {
    const a = r.actions;
    const details = detailsPath(r);
    return (
      <div className="results-search__row-actions">
        <Button
          kind="ghost"
          size="sm"
          disabled={!a.detailsEnabled || !details}
          title={details ? undefined : 'Not yet available'}
          onClick={() => details && navigate(details, { state: { from: 'inbox' } })}
        >
          Details
        </Button>
        {a.submitVisible && (
          <Button
            kind="ghost"
            size="sm"
            disabled={!a.submitEnabled || loading}
            onClick={() => simple('submit', r)}
          >
            Submit
          </Button>
        )}
        {a.acceptVisible && (
          <Button
            kind="ghost"
            size="sm"
            disabled={!a.acceptEnabled || loading}
            onClick={() => setPending({ kind: 'accept', row: r })}
          >
            Accept
          </Button>
        )}
        {a.approveVisible && (
          <Button
            kind="ghost"
            size="sm"
            disabled={!a.approveEnabled || loading}
            onClick={() => setPending({ kind: 'approve', row: r })}
          >
            Approve
          </Button>
        )}
        {a.preApproveVisible && (
          <Button
            kind="ghost"
            size="sm"
            disabled={!a.preApproveEnabled || loading}
            onClick={() => setPending({ kind: 'preApprove', row: r })}
          >
            Pre-Approve
          </Button>
        )}
        {a.notApproveVisible && (
          <Button
            kind="ghost"
            size="sm"
            disabled={!a.notApproveEnabled || loading}
            onClick={() => setPending({ kind: 'reject', row: r })}
          >
            Not Approve
          </Button>
        )}
        {a.deleteVisible && (
          <Button
            kind="ghost"
            size="sm"
            disabled={!a.deleteEnabled || loading}
            onClick={() => setPending({ kind: 'delete', row: r })}
          >
            Delete
          </Button>
        )}
      </div>
    );
  };

  return (
    <div className="results-search-page">
      <div className="results-search__header">
        <div>
          <h1>Inbox Search</h1>
          <p className="results-search__subtitle">
            Draft openings, amendments, amalgamations, relief applications and standards proposals
            awaiting action.
          </p>
        </div>
      </div>

      {inlineNotices.map((m, i) =>
        closedNotices.has(m) ? null : (
          <InlineNotification
            key={`${m.text}-${i}`}
            kind={m.kind === 'ERROR' ? 'error' : 'info'}
            lowContrast
            title={m.text}
            onClose={() => setClosedNotices((c) => new Set(c).add(m))}
          />
        ),
      )}

      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={handleSubmit} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="ib-orgUnit"
              labelText="Org Unit"
              value={criteria.orgUnitNo}
              onChange={(e) => set('orgUnitNo', e.target.value)}
              invalid={!!fieldError(failure, 'orgUnitNo')}
              invalidText={fieldError(failure, 'orgUnitNo')}
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>

            <fieldset className="results-search__opening">
              <legend className="cds--label">Opening</legend>
              <div className="results-search__opening-parts">
                {(
                  [
                    ['openingNumber1', 4, 'Mapsheet grid and letter'],
                    ['openingNumber2', 3, 'Mapsheet square'],
                    ['openingNumber3', 3, 'Quadrant.subquadrant'],
                    ['openingNumber4', 4, 'Opening number'],
                  ] as const
                ).map(([key, max, aria]) => (
                  <TextInput
                    key={key}
                    id={`ib-${key}`}
                    labelText=""
                    hideLabel
                    aria-label={aria}
                    value={criteria[key]}
                    onChange={(e) => set(key, e.target.value)}
                    maxLength={max}
                  />
                ))}
              </div>
            </fieldset>

            <TextInput
              id="ib-openingId"
              labelText="Opening Id"
              value={criteria.openingId}
              onChange={(e) => set('openingId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!fieldError(failure, 'openingId')}
              invalidText={fieldError(failure, 'openingId')}
            />
            <TextInput
              id="ib-licenseeOpeningId"
              labelText="Licensee Opening Id"
              value={criteria.licenseeOpeningId}
              onChange={(e) => set('licenseeOpeningId', e.target.value)}
              maxLength={30}
            />

            {/* One type-ahead field for Client and Client Locn (ClientComboBox) in place of legacy's
                client box, SIL21 magnifier and location box. A licensee may only take their own
                client back (processClientSearchResults), so another client is put back. */}
            <ClientComboBox
              id="ib-client"
              clientNumber={criteria.clientNumber}
              clientLocnCode={criteria.clientLocnCode}
              clientName={clientName}
              invalid={
                !!fieldError(failure, 'clientNumber') || !!fieldError(failure, 'clientLocnCode')
              }
              invalidText={
                fieldError(failure, 'clientNumber') ?? fieldError(failure, 'clientLocnCode')
              }
              onChange={(next) => {
                if (clientLocked && next.clientNumber !== defaults?.clientNumber) {
                  set('clientNumber', defaults?.clientNumber ?? '');
                  set('clientLocnCode', '');
                  setClientName(defaults?.clientName ?? '');
                  return;
                }
                set('clientNumber', next.clientNumber);
                set('clientLocnCode', next.clientLocnCode);
                setClientName(next.clientName);
              }}
            />

            <TextInput
              id="ib-licence"
              labelText="Licence No"
              value={criteria.licenceNo}
              onChange={(e) => set('licenceNo', e.target.value)}
              maxLength={6}
            />
            <TextInput
              id="ib-cp"
              labelText="CP"
              value={criteria.cuttingPermitId}
              onChange={(e) => set('cuttingPermitId', e.target.value)}
              maxLength={3}
            />
            <TextInput
              id="ib-tm"
              labelText="Timber Mark"
              value={criteria.timberMark}
              onChange={(e) => set('timberMark', e.target.value)}
              maxLength={6}
            />
            <div className="results-search__with-lookup">
              <TextInput
                id="ib-cb"
                labelText="Cut Block"
                value={criteria.cutBlockId}
                onChange={(e) => set('cutBlockId', e.target.value)}
                maxLength={10}
              />
              {/* searchTenure (SIL56): fills licence, CP, TM and block. */}
              <OpeningLookup
                label="Search for a tenure"
                onSelect={(row) =>
                  setCriteria((c) => ({
                    ...c,
                    licenceNo: row.forestFileId ?? '',
                    cuttingPermitId: row.cuttingPermitId ?? '',
                    timberMark: row.timberMark ?? '',
                    cutBlockId: row.cutBlockId ?? '',
                  }))
                }
              />
            </div>

            <Select
              id="ib-status"
              labelText="Status"
              value={criteria.statusCode}
              onChange={(e) => set('statusCode', e.target.value)}
              invalid={!!fieldError(failure, 'statusCode')}
              invalidText={fieldError(failure, 'statusCode')}
            >
              {STATUSES.map(([v, t]) => (
                <SelectItem key={v} value={v} text={t} />
              ))}
            </Select>
            <TextInput
              id="ib-xml"
              labelText="XML File Name"
              value={criteria.xmlFileName}
              onChange={(e) => set('xmlFileName', e.target.value)}
              maxLength={50}
            />
            <div className="results-search__with-lookup">
              <TextInput
                id="ib-standardsId"
                labelText="Standards ID"
                value={criteria.standardsId}
                onChange={(e) => set('standardsId', e.target.value)}
                maxLength={10}
                inputMode="numeric"
                invalid={!!fieldError(failure, 'standardsId')}
                invalidText={fieldError(failure, 'standardsId')}
              />
              <StandardsLookup
                onSelect={(row) => set('standardsId', String(row.standardsRegimeId))}
              />
            </div>

            <RadioButtonGroup
              legendText="Sort By"
              name="ib-sortBy"
              valueSelected={criteria.sortBy}
              onChange={(v) => set('sortBy', v as 'T' | 'S')}
            >
              <RadioButton id="ib-sort-t" labelText="Type" value="T" />
              <RadioButton id="ib-sort-s" labelText="Submitted Date" value="S" />
            </RadioButtonGroup>
            <Checkbox
              id="ib-preapproved"
              labelText="Pre-Approved"
              checked={criteria.preapproved}
              onChange={(_, { checked }) => set('preapproved', checked)}
            />
          </div>

          <RuleErrorNotification failure={failure} />

          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={handleClear}
              disabled={loading}
            >
              Clear
            </Button>
            <Button
              type="submit"
              size="md"
              disabled={loading || !can(`${ACTION}/Search`)}
              renderIcon={SearchIcon}
            >
              {loading ? 'Searching...' : 'Search'}
            </Button>
          </div>
        </form>
      </Tile>

      {result && (
        <div className="results-search__results-fullbleed">
          <div className="results-search__results">
            {/* An empty search shows the empty state, so the legacy "No records found." is not repeated. */}
            {result.messages
              .filter((m) => rows.length > 0 || !isNoRecordsMessage(m.text))
              .map((m) => (
                <InlineNotification
                  key={m.text}
                  kind="info"
                  lowContrast
                  hideCloseButton
                  title={m.text}
                />
              ))}
            {rows.length === 0 && <NoSearchResults />}
            {rows.length > 0 && (
              <>
                <div className="results-search__results-header">
                  <span className="results-search__results-count">
                    {rows.length.toLocaleString()} rows returned
                  </span>
                  {bulk && (
                    <div className="results-search__row-actions">
                      <Button
                        kind="ghost"
                        size="sm"
                        disabled={!bulkEnabled || loading}
                        onClick={() => setSelected(new Set(checkable))}
                      >
                        Select All
                      </Button>
                      <Button
                        kind="ghost"
                        size="sm"
                        disabled={!bulkEnabled || loading}
                        onClick={() => setSelected(new Set())}
                      >
                        Deselect All
                      </Button>
                      <Button
                        size="sm"
                        disabled={!bulkEnabled || loading || selected.size === 0}
                        onClick={() => {
                          const items = rows.filter((_, i) => selected.has(keys[i])).map(itemOf);
                          void act(() => approveSelected(items));
                        }}
                      >
                        Approve Selected
                      </Button>
                    </div>
                  )}
                </div>
                <div className="results-search__table-container">
                  <TableContainer>
                    <Table size="md">
                      <TableHead>
                        <TableRow>
                          {bulk && <TableHeader>Approve</TableHeader>}
                          <TableHeader>Type</TableHeader>
                          <TableHeader>Opening ID</TableHeader>
                          <TableHeader>Licence</TableHeader>
                          <TableHeader>Cutting Permit</TableHeader>
                          <TableHeader>Timber Mark</TableHeader>
                          <TableHeader>Cut Block</TableHeader>
                          <TableHeader>Client &amp; Locn</TableHeader>
                          <TableHeader>Status</TableHeader>
                          {bulk && <TableHeader>Cmt</TableHeader>}
                          <TableHeader>Submit Date</TableHeader>
                          <TableHeader>Standards ID</TableHeader>
                          <TableHeader />
                        </TableRow>
                      </TableHead>
                      <TableBody>
                        {pageRows.map((r, j) => {
                          const k = keys[page * PAGE_SIZE + j];
                          return (
                            <TableRow key={k}>
                              {bulk && (
                                <TableCell>
                                  {r.actions.approveCheckboxVisible && (
                                    <Checkbox
                                      id={`ib-sel-${k}`}
                                      labelText=""
                                      hideLabel
                                      aria-label={`Approve ${r.inboxType} ${r.openingId ?? r.standardsId}`}
                                      disabled={!r.actions.approveCheckboxEnabled}
                                      checked={selected.has(k)}
                                      onChange={(_, { checked }) =>
                                        setSelected((s) => {
                                          const n = new Set(s);
                                          if (checked) n.add(k);
                                          else n.delete(k);
                                          return n;
                                        })
                                      }
                                    />
                                  )}
                                </TableCell>
                              )}
                              {/* Type link -> History: RESULTS610 type S for standards rows, else type O. */}
                              <TableCell>
                                {historyPath(r) && r.actions.historyEnabled ? (
                                  <Link
                                    href="#"
                                    onClick={(e) => {
                                      e.preventDefault();
                                      const path = historyPath(r);
                                      if (path) navigate(path);
                                    }}
                                  >
                                    {r.inboxType}
                                  </Link>
                                ) : (
                                  r.inboxType
                                )}
                              </TableCell>
                              <TableCell>{r.openingId ?? ''}</TableCell>
                              <TableCell>{r.licence}</TableCell>
                              <TableCell>{r.cp}</TableCell>
                              <TableCell>{r.tm}</TableCell>
                              <TableCell>{r.cb}</TableCell>
                              <TableCell>{r.clientDesc}</TableCell>
                              <TableCell>{r.status}</TableCell>
                              {bulk && (
                                <TableCell>
                                  {r.previewCommentInd === 'Yes' && r.ripId ? (
                                    <Link
                                      href="#"
                                      onClick={(e) => {
                                        e.preventDefault();
                                        setCommentRip(r.ripId);
                                      }}
                                    >
                                      Yes
                                    </Link>
                                  ) : (
                                    'No'
                                  )}
                                </TableCell>
                              )}
                              <TableCell>{r.submit}</TableCell>
                              <TableCell>
                                {r.multiSsuInd === 'Y' && r.openingId ? (
                                  <Link
                                    href="#"
                                    onClick={(e) => {
                                      e.preventDefault();
                                      setStandardsOpening(r.openingId);
                                    }}
                                  >
                                    {r.standardsId}&nbsp;(+)
                                  </Link>
                                ) : (
                                  r.standardsId
                                )}
                              </TableCell>
                              <TableCell>{renderButtons(r)}</TableCell>
                            </TableRow>
                          );
                        })}
                      </TableBody>
                    </Table>
                  </TableContainer>
                </div>
                <Pagination
                  page={page + 1}
                  pageSize={PAGE_SIZE}
                  pageSizes={[PAGE_SIZE]}
                  totalItems={rows.length}
                  onChange={({ page: p }) => setPage(p - 1)}
                  size="md"
                />
              </>
            )}
          </div>
        </div>
      )}

      <InboxConfirmModal
        open={pending?.kind === 'accept'}
        heading="Accept Confirmation"
        text={ACCEPT_TEXT}
        yesLabel="Accept"
        noLabel="Don't Accept"
        onClose={() => setPending(null)}
        onYes={() => {
          const row = pending!.row;
          setPending(null);
          simple('accept', row);
        }}
      />
      <InboxConfirmModal
        open={pending?.kind === 'approve'}
        heading="Approve Confirmation"
        text={
          pending?.row.inboxType === 'Standards' ? APPROVE_STANDARDS_TEXT : APPROVE_AMENDMENT_TEXT
        }
        yesLabel="Yes"
        noLabel="No"
        onClose={() => setPending(null)}
        onYes={() => {
          const row = pending!.row;
          setPending(null);
          simple('approve', row);
        }}
      />
      <InboxConfirmModal
        open={pending?.kind === 'delete'}
        heading="Delete"
        text={DELETE_TEXT}
        yesLabel="OK"
        noLabel="Cancel"
        danger
        onClose={() => setPending(null)}
        onYes={() => {
          const row = pending!.row;
          setPending(null);
          simple('delete', row);
        }}
      />
      <RejectReasonModal
        open={pending?.kind === 'reject'}
        onClose={() => setPending(null)}
        onSave={(reason) => {
          const row = pending!.row;
          setPending(null);
          void act(() => rejectInboxItem(itemOf(row), reason));
        }}
      />
      <PreApproveModal
        open={pending?.kind === 'preApprove'}
        onClose={() => setPending(null)}
        onYes={(comment) => {
          const row = pending!.row;
          setPending(null);
          void act(() => preApproveInboxItem(itemOf(row), comment));
        }}
      />
      <PreviewCommentModal ripId={commentRip} onClose={() => setCommentRip(null)} />
      <StandardsPickerModal
        open={standardsOpening !== null}
        openingId={standardsOpening}
        onClose={() => setStandardsOpening(null)}
      />
    </div>
  );
};

export default InboxSearchScreen;
