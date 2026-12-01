import {
  Button,
  Checkbox,
  DataTable,
  DataTableSkeleton,
  InlineNotification,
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
import DateField from '@/components/DateField';
import { useNavigate } from 'react-router-dom';

import { isNoRecordsMessage, NoSearchResults } from '@/components/EmptyState/NoResults';
import ClientComboBox from '@/components/ClientComboBox';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import {
  EMPTY_CRITERIA,
  getOpeningSearchDefaults,
  searchOpenings,
  type OpeningSearchCriteria,
  type OpeningSearchDefaults,
  type OpeningSearchResult,
  type OpeningSearchRow,
} from '@/services/openingSearch';

/**
 * SIL56 Opening Tenure Search (docs/legacy/screens.md "SIL56").
 *
 * Fields, dropdown sources, defaults, validation messages, 50-row pages and
 * the Details / History row actions follow the legacy screen. Criteria and
 * results are kept for the browser tab, so returning to the screen shows
 * them again as legacy's session form did.
 */

const PAGE_SIZE = 50;
const ACTION = 'RESULTS56OPENTENSRCHACTION';

const DATE_TYPES: OpeningSearchCriteria['dateType'][] = [
  '',
  'Disturbance',
  'Regen Delay',
  'Free Growing',
  'Update',
];

const HEADERS = [
  { key: 'forestFileId', header: 'Licence Number' },
  { key: 'cuttingPermitId', header: 'CP' },
  { key: 'timberMark', header: 'Timber Mark' },
  { key: 'cutBlockId', header: 'Cut Block' },
  { key: 'opening', header: 'Opening' },
  { key: 'disturbanceGrossArea', header: 'Harvest Area(ha)' },
  { key: 'openCategoryCode', header: 'Category' },
  { key: 'openingStatusCode', header: 'Open Status' },
  { key: 'amendmentInd', header: 'Amend' },
  { key: 'openingId', header: 'Opening ID' },
  { key: 'licenseeOpeningId', header: 'Licensee Opening Ref ID' },
  { key: 'actions', header: '' },
];

interface SavedState {
  criteria: OpeningSearchCriteria;
  /** The criteria of the last search: paging re-runs these, as legacy's pager did. */
  searched: OpeningSearchCriteria | null;
  clientName: string;
  result: OpeningSearchResult | null;
  page: number;
}

function loadState(key: string | undefined): SavedState | null {
  if (!key) return null;
  try {
    const raw = sessionStorage.getItem(key);
    return raw ? (JSON.parse(raw) as SavedState) : null;
  } catch {
    return null;
  }
}

const label = (code: string, description: string) => `${code} - ${description}`;

interface PanelProps {
  /** Lookup mode (legacy searchTenure / searchBlock sub-search): rows offer Select. */
  onSelect?: (row: OpeningSearchRow) => void;
  /** Keep criteria and results for the tab (menu screen only). */
  persistKey?: string;
}

const OpeningSearchPanel: FC<PanelProps> = ({ onSelect, persistKey }) => {
  const navigate = useNavigate();
  const { can } = useMe();
  const saved = loadState(persistKey);

  const [criteria, setCriteria] = useState<OpeningSearchCriteria>(
    saved?.criteria ?? EMPTY_CRITERIA,
  );
  const [clientName, setClientName] = useState(saved?.clientName ?? '');
  const [defaults, setDefaults] = useState<OpeningSearchDefaults | null>(null);
  const [searched, setSearched] = useState<OpeningSearchCriteria | null>(saved?.searched ?? null);
  const [result, setResult] = useState<OpeningSearchResult | null>(saved?.result ?? null);
  const [page, setPage] = useState(saved?.page ?? 0);
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<ApiRuleFailure | Error | null>(null);

  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');
  const blockStatuses = useCodeList('sil.lookup.blockStatus');
  const categories = useCodeList('sil.lookup.openCategory');
  const statuses = useCodeList('sil.lookup.openingStatus');

  // Defaults (legacy setDefaults): applied on a fresh screen; also decide
  // whether the client number is locked (licensee users).
  useEffect(() => {
    let cancelled = false;
    getOpeningSearchDefaults()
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
        if (!cancelled) setFailure(e instanceof Error ? e : new Error('Unable to load defaults.'));
      });
    return () => {
      cancelled = true;
    };
    // Only on first render: `saved` is read once.
  }, []);

  useEffect(() => {
    if (!persistKey) return;
    const state: SavedState = { criteria, searched, clientName, result, page };
    sessionStorage.setItem(persistKey, JSON.stringify(state));
  }, [persistKey, criteria, searched, clientName, result, page]);

  const set = <K extends keyof OpeningSearchCriteria>(key: K, value: OpeningSearchCriteria[K]) =>
    setCriteria((c) => ({ ...c, [key]: value }));

  const run = useCallback(async (c: OpeningSearchCriteria, nextPage: number) => {
    setLoading(true);
    setFailure(null);
    try {
      const r = await searchOpenings(c, nextPage);
      setResult(r);
      setSearched(c);
      setPage(nextPage);
      setClientName(r.clientName);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The search could not be completed.'));
      setResult(null);
    } finally {
      setLoading(false);
    }
  }, []);

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    void run(criteria, 0);
  };

  // Legacy Clear: a new bean with defaults; the client location is not re-defaulted.
  const handleClear = () => {
    setCriteria({
      ...EMPTY_CRITERIA,
      orgUnitNo: defaults?.orgUnitNo ?? '',
      clientNumber: defaults?.clientNumber ?? '',
      sortBy: defaults?.sortBy ?? 'O',
    });
    setClientName(defaults?.clientName ?? '');
    setResult(null);
    setSearched(null);
    setPage(0);
    setFailure(null);
  };

  const fieldError = (field: string) =>
    failure instanceof ApiRuleFailure ? failure.forField(field) : undefined;
  const clientLocked = defaults?.clientLocked ?? true;

  const notices =
    result?.messages.filter((m) => !(result.totalElements === 0 && isNoRecordsMessage(m))) ?? [];

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={handleSubmit} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="os-orgUnit"
              labelText="Org Unit"
              value={criteria.orgUnitNo}
              onChange={(e) => set('orgUnitNo', e.target.value)}
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>

            {/* One type-ahead field for client and location (nr-fta / nr-fsp-new ClientComboBox) in
                place of legacy's client box, SIL21 magnifier and location box. A licensee keeps their
                own client (legacy disabled the box; Sil56 processClientSearchResults refused any other
                client), and the server only suggests their own clients. */}
            <ClientComboBox
              id="os-client"
              clientNumber={criteria.clientNumber}
              clientLocnCode={criteria.clientLocnCode}
              clientName={clientName}
              invalid={!!fieldError('clientNumber') || !!fieldError('clientLocnCode')}
              invalidText={fieldError('clientNumber') ?? fieldError('clientLocnCode')}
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
                    id={`os-${key}`}
                    labelText=""
                    hideLabel
                    aria-label={aria}
                    value={criteria[key]}
                    onChange={(e) => set(key, e.target.value)}
                    maxLength={max}
                    invalid={key === 'openingNumber1' && !!fieldError('openingNumber')}
                    invalidText={key === 'openingNumber1' ? fieldError('openingNumber') : undefined}
                  />
                ))}
              </div>
            </fieldset>

            <TextInput
              id="os-licence"
              labelText="Licence No"
              value={criteria.forestFileId}
              onChange={(e) => set('forestFileId', e.target.value)}
              maxLength={6}
            />
            <TextInput
              id="os-openingId"
              labelText="Opening Id"
              value={criteria.openingId}
              onChange={(e) => set('openingId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!fieldError('openingId')}
              invalidText={fieldError('openingId')}
            />
            <TextInput
              id="os-licenseeOpeningId"
              labelText="Licensee Opening Id"
              value={criteria.licenseeOpeningId}
              onChange={(e) => set('licenseeOpeningId', e.target.value)}
              maxLength={30}
            />
            <TextInput
              id="os-cp"
              labelText="CP"
              value={criteria.cuttingPermitId}
              onChange={(e) => set('cuttingPermitId', e.target.value)}
              maxLength={3}
            />
            <TextInput
              id="os-timberMark"
              labelText="Timber Mark"
              value={criteria.timberMark}
              onChange={(e) => set('timberMark', e.target.value)}
              maxLength={6}
            />
            <TextInput
              id="os-block"
              labelText="Block"
              value={criteria.cutBlockId}
              onChange={(e) => set('cutBlockId', e.target.value)}
              maxLength={10}
            />

            <Select
              id="os-blockStatus"
              labelText="Block Status"
              value={criteria.blockStatus}
              onChange={(e) => set('blockStatus', e.target.value)}
            >
              <SelectItem value="" text="" />
              {blockStatuses.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <Select
              id="os-category"
              labelText="Open Category"
              value={criteria.openCategoryCode}
              onChange={(e) => set('openCategoryCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {categories.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <Select
              id="os-status"
              labelText="Status"
              value={criteria.openingStatusCode}
              onChange={(e) => set('openingStatusCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {statuses.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>

            <h2 className="results-search__group-heading">Dates</h2>
            <Select
              id="os-dateType"
              className="results-search__row-start"
              labelText="Date Type"
              value={criteria.dateType}
              onChange={(e) => set('dateType', e.target.value as OpeningSearchCriteria['dateType'])}
              invalid={!!fieldError('dateType')}
              invalidText={fieldError('dateType')}
            >
              {DATE_TYPES.map((t) => (
                <SelectItem key={t} value={t} text={t} />
              ))}
            </Select>
            <DateField
              id="os-dateFrom"
              labelText="From (YYYY-MM-DD)"
              value={criteria.dateFrom}
              onChange={(v) => set('dateFrom', v)}
              invalidText={fieldError('dateFrom')}
            />
            <DateField
              id="os-dateTo"
              labelText="To"
              value={criteria.dateTo}
              onChange={(v) => set('dateTo', v)}
              invalidText={fieldError('dateTo')}
            />

            <RadioButtonGroup
              legendText="Sort By"
              name="os-sortBy"
              valueSelected={criteria.sortBy}
              onChange={(v) => set('sortBy', v as 'O' | 'L')}
            >
              <RadioButton id="os-sort-o" labelText="Opening" value="O" />
              <RadioButton id="os-sort-l" labelText="Licence Number" value="L" />
            </RadioButtonGroup>
            <Checkbox
              id="os-viewable"
              labelText="Include Other Viewable Categories"
              checked={criteria.includeOtherViewableCategories}
              onChange={(_, { checked }) => set('includeOtherViewableCategories', checked)}
            />
          </div>

          <RuleErrorNotification failure={failure} inline={!!onSelect} />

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
            <Button type="submit" size="md" disabled={loading} renderIcon={SearchIcon}>
              {loading ? 'Searching...' : 'Search'}
            </Button>
          </div>
        </form>
      </Tile>

      {(loading || result) && (
        <div className="results-search__results-fullbleed">
          <div className="results-search__results">
            {/* The empty state below already says nothing was found, so the
                server's matching info message is not repeated above it. */}
            {result && notices.length > 0 && (
              <InlineNotification
                kind="info"
                lowContrast
                hideCloseButton
                title={notices.join(' ')}
              />
            )}
            {loading ? (
              <div className="results-search__table-container">
                <DataTableSkeleton
                  headers={HEADERS}
                  rowCount={10}
                  showHeader={false}
                  showToolbar={false}
                />
              </div>
            ) : result && result.totalElements > 0 ? (
              <>
                <div className="results-search__results-header">
                  <span className="results-search__results-count">
                    {result.totalElements.toLocaleString()} rows returned
                  </span>
                </div>
                <div className="results-search__table-container">
                  <div className="results-search__table">
                    <DataTable
                      rows={result.content.map((r, i) => ({
                        id: `${r.openingId ?? 'x'}-${i}`,
                        ...r,
                        actions: '',
                      }))}
                      headers={HEADERS}
                    >
                      {({ rows, headers, getTableProps, getHeaderProps, getRowProps }) => (
                        <TableContainer>
                          <Table {...getTableProps()} size="md">
                            <TableHead>
                              <TableRow>
                                {headers.map((h) => {
                                  const { key, ...headerProps } = getHeaderProps({ header: h });
                                  return (
                                    <TableHeader key={key} {...headerProps}>
                                      {h.header}
                                    </TableHeader>
                                  );
                                })}
                              </TableRow>
                            </TableHead>
                            <TableBody>
                              {rows.map((row, i) => {
                                const data = result.content[i];
                                const { key: rowKey, ...rowProps } = getRowProps({ row });
                                return (
                                  <TableRow key={rowKey} {...rowProps}>
                                    {row.cells.map((cell) =>
                                      cell.info.header === 'actions' ? (
                                        <TableCell
                                          key={cell.id}
                                          className="results-search__row-actions"
                                        >
                                          {data.openingId !== null && can(`${ACTION}/Details`) && (
                                            <Button
                                              kind="ghost"
                                              size="sm"
                                              onClick={() =>
                                                navigate(`/openings/${data.openingId}/inquiry`)
                                              }
                                            >
                                              Details
                                            </Button>
                                          )}
                                          {onSelect && (
                                            <Button
                                              kind="ghost"
                                              size="sm"
                                              onClick={() => onSelect(data)}
                                            >
                                              Select
                                            </Button>
                                          )}
                                          {data.openingId !== null && can(`${ACTION}/History`) && (
                                            <Button
                                              kind="ghost"
                                              size="sm"
                                              onClick={() =>
                                                navigate(
                                                  `/event-tracking/history?type=O&openingId=${data.openingId}`,
                                                )
                                              }
                                            >
                                              History
                                            </Button>
                                          )}
                                        </TableCell>
                                      ) : (
                                        <TableCell
                                          key={cell.id}
                                          className={
                                            cell.info.header === 'disturbanceGrossArea'
                                              ? 'results-search__numeric'
                                              : undefined
                                          }
                                        >
                                          {(cell.value as string | number | null) ?? ''}
                                        </TableCell>
                                      ),
                                    )}
                                  </TableRow>
                                );
                              })}
                            </TableBody>
                          </Table>
                        </TableContainer>
                      )}
                    </DataTable>
                  </div>
                </div>
                <Pagination
                  page={page + 1}
                  pageSize={PAGE_SIZE}
                  pageSizes={[PAGE_SIZE]}
                  totalItems={result.totalElements}
                  onChange={({ page: p }) => searched && void run(searched, p - 1)}
                  size="md"
                />
              </>
            ) : (
              result && <NoSearchResults />
            )}
          </div>
        </div>
      )}
    </>
  );
};

export default OpeningSearchPanel;
