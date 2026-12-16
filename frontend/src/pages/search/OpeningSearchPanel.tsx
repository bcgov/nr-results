import {
  Button,
  Checkbox,
  DataTable,
  DataTableSkeleton,
  Dropdown,
  InlineNotification,
  Pagination,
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
import { Close, Search as SearchIcon } from '@carbon/icons-react';
import { useCallback, useEffect, useMemo, useState, type FC, type FormEvent } from 'react';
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
 * SIL56 Opening search (docs/legacy/screens.md "SIL56").
 *
 * Fields, dropdown sources, defaults, validation messages, 50-row pages and
 * the Details / History row actions follow the legacy screen. R86: Block Status
 * and Sort By were removed in the Search-01 modernization (#11 / #19). Criteria
 * and results are kept for the browser tab, so returning to the screen shows
 * them again as legacy's session form did.
 */

const PAGE_SIZE = 50;
const ACTION = 'RESULTS56OPENTENSRCHACTION';

type DropdownOption = { value: string; label: string };
const CLEAR_OPTION: DropdownOption = { value: '', label: 'Clear selection' };
const PLACEHOLDER = 'Choose an option';

const DATE_TYPES: Exclude<OpeningSearchCriteria['dateType'], ''>[] = [
  'Disturbance',
  'Regen Delay',
  'Free Growing',
  'Update',
];

const DATE_TYPE_ITEMS: DropdownOption[] = DATE_TYPES.map((t) => ({ value: t, label: t }));

const withClearOption = (items: DropdownOption[], selected: string): DropdownOption[] =>
  selected ? [CLEAR_OPTION, ...items] : items;

const dropdownItemToElement = (item: DropdownOption | null) =>
  item?.value === '' ? (
    <span className="results-search__dropdown-clear">
      <Close size={16} aria-hidden="true" />
      <span>{item.label}</span>
    </span>
  ) : (
    (item?.label ?? '')
  );

const selectedOption = (items: DropdownOption[], value: string): DropdownOption | null =>
  value ? (items.find((o) => o.value === value) ?? null) : null;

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
    saved?.criteria ? { ...EMPTY_CRITERIA, ...saved.criteria } : EMPTY_CRITERIA,
  );
  const [clientName, setClientName] = useState(saved?.clientName ?? '');
  const [defaults, setDefaults] = useState<OpeningSearchDefaults | null>(null);
  const [searched, setSearched] = useState<OpeningSearchCriteria | null>(saved?.searched ?? null);
  const [result, setResult] = useState<OpeningSearchResult | null>(saved?.result ?? null);
  const [page, setPage] = useState(saved?.page ?? 0);
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<ApiRuleFailure | Error | null>(null);

  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');
  const categories = useCodeList('sil.lookup.openCategory');
  const statuses = useCodeList('sil.lookup.openingStatus');

  // sil.lookup.districtOrgUnitCode already returns description as "<code> - <name>".
  const orgUnitItems = useMemo<DropdownOption[]>(
    () => orgUnits.entries.map((o) => ({ value: o.code, label: o.description })),
    [orgUnits.entries],
  );
  const statusItems = useMemo<DropdownOption[]>(
    () => statuses.entries.map((o) => ({ value: o.code, label: label(o.code, o.description) })),
    [statuses.entries],
  );
  const categoryItems = useMemo<DropdownOption[]>(
    () => categories.entries.map((o) => ({ value: o.code, label: label(o.code, o.description) })),
    [categories.entries],
  );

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
  const openingError = fieldError('openingNumber');
  const dateTypeSelected = criteria.dateType !== '';

  const notices =
    result?.messages.filter((m) => !(result.totalElements === 0 && isNoRecordsMessage(m))) ?? [];

  return (
    <>
      <Tile className="results-search__tile results-search__tile--compact">
        <form className="results-search__form" onSubmit={handleSubmit} noValidate>
          <div className="results-search__field-grid">
            <TextInput
              id="os-openingId"
              size="sm"
              labelText="Opening ID"
              helperText="Other fields are ignored when Opening ID is entered."
              value={criteria.openingId}
              onChange={(e) => set('openingId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!fieldError('openingId')}
              invalidText={fieldError('openingId')}
            />

            <fieldset className="results-search__opening">
              <legend className="cds--label">Opening</legend>
              <div className="results-search__opening-parts">
                {(
                  [
                    ['openingNumber1', 4, 'Opening part 1'],
                    ['openingNumber2', 3, 'Opening part 2'],
                    ['openingNumber3', 3, 'Opening part 3'],
                    ['openingNumber4', 4, 'Opening part 4'],
                  ] as const
                ).map(([key, max, aria]) => (
                  <TextInput
                    key={key}
                    id={`os-${key}`}
                    size="sm"
                    labelText=""
                    hideLabel
                    aria-label={aria}
                    value={criteria[key]}
                    onChange={(e) => set(key, e.target.value)}
                    maxLength={max}
                    invalid={key === 'openingNumber1' && !!openingError}
                    invalidText={key === 'openingNumber1' ? openingError : undefined}
                  />
                ))}
              </div>
              {!openingError && (
                <div className="cds--form__helper-text">Mapsheet and opening number</div>
              )}
            </fieldset>

            <Dropdown<DropdownOption | null>
              id="os-orgUnit"
              size="sm"
              titleText="Org unit"
              label={PLACEHOLDER}
              items={withClearOption(orgUnitItems, criteria.orgUnitNo)}
              selectedItem={selectedOption(orgUnitItems, criteria.orgUnitNo)}
              itemToString={(item) => item?.label ?? ''}
              itemToElement={dropdownItemToElement}
              onChange={({ selectedItem }) => set('orgUnitNo', selectedItem?.value ?? '')}
            />

            {/* One type-ahead field for client and location (nr-fta / nr-fsp-new ClientComboBox) in
                place of legacy's client box, SIL21 magnifier and location box. A licensee keeps their
                own client (legacy disabled the box; Sil56 processClientSearchResults refused any other
                client), and the server only suggests their own clients. */}
            <ClientComboBox
              id="os-client"
              size="sm"
              titleText="Client"
              helperText="Enter a client number or name"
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

            <Dropdown<DropdownOption | null>
              id="os-status"
              size="sm"
              titleText="Status"
              label={PLACEHOLDER}
              items={withClearOption(statusItems, criteria.openingStatusCode)}
              selectedItem={selectedOption(statusItems, criteria.openingStatusCode)}
              itemToString={(item) => item?.label ?? ''}
              itemToElement={dropdownItemToElement}
              onChange={({ selectedItem }) => set('openingStatusCode', selectedItem?.value ?? '')}
            />

            <TextInput
              id="os-licence"
              size="sm"
              labelText="Licence number"
              value={criteria.forestFileId}
              onChange={(e) => set('forestFileId', e.target.value)}
              maxLength={6}
            />

            <Dropdown<DropdownOption | null>
              id="os-category"
              size="sm"
              titleText="Open category"
              label={PLACEHOLDER}
              items={withClearOption(categoryItems, criteria.openCategoryCode)}
              selectedItem={selectedOption(categoryItems, criteria.openCategoryCode)}
              itemToString={(item) => item?.label ?? ''}
              itemToElement={dropdownItemToElement}
              onChange={({ selectedItem }) => set('openCategoryCode', selectedItem?.value ?? '')}
            />

            <div className="results-search__checkbox-cell">
              <Checkbox
                id="os-viewable"
                labelText="Include viewable categories"
                checked={criteria.includeOtherViewableCategories}
                onChange={(_, { checked }) => set('includeOtherViewableCategories', checked)}
              />
            </div>

            <TextInput
              id="os-licenseeOpeningId"
              size="sm"
              labelText="Licensee opening ID"
              value={criteria.licenseeOpeningId}
              onChange={(e) => set('licenseeOpeningId', e.target.value)}
              maxLength={30}
            />

            <TextInput
              id="os-cp"
              size="sm"
              labelText="Cutting permit"
              value={criteria.cuttingPermitId}
              onChange={(e) => set('cuttingPermitId', e.target.value)}
              maxLength={3}
            />

            <TextInput
              id="os-block"
              size="sm"
              labelText="Block"
              value={criteria.cutBlockId}
              onChange={(e) => set('cutBlockId', e.target.value)}
              maxLength={10}
            />

            <TextInput
              id="os-timberMark"
              size="sm"
              labelText="Timber mark"
              value={criteria.timberMark}
              onChange={(e) => set('timberMark', e.target.value)}
              maxLength={6}
            />

            <h2 className="results-search__group-heading">Dates</h2>
            <Dropdown<DropdownOption | null>
              id="os-dateType"
              className="results-search__row-start"
              size="sm"
              titleText="Date type"
              label={PLACEHOLDER}
              items={withClearOption(DATE_TYPE_ITEMS, criteria.dateType)}
              selectedItem={selectedOption(DATE_TYPE_ITEMS, criteria.dateType)}
              itemToString={(item) => item?.label ?? ''}
              itemToElement={dropdownItemToElement}
              onChange={({ selectedItem }) => {
                const nextType = (selectedItem?.value ?? '') as OpeningSearchCriteria['dateType'];
                setCriteria((c) => ({
                  ...c,
                  dateType: nextType,
                  ...(nextType === '' ? { dateFrom: '', dateTo: '' } : {}),
                }));
              }}
              invalid={!!fieldError('dateType')}
              invalidText={fieldError('dateType')}
            />
            <DateField
              id="os-dateFrom"
              size="sm"
              labelText="From"
              value={criteria.dateFrom}
              onChange={(v) => set('dateFrom', v)}
              disabled={!dateTypeSelected}
              helperText={dateTypeSelected ? 'YYYY-MM-DD' : 'Select a date type to enter dates'}
              invalidText={fieldError('dateFrom')}
            />
            <DateField
              id="os-dateTo"
              size="sm"
              labelText="To"
              value={criteria.dateTo}
              onChange={(v) => set('dateTo', v)}
              disabled={!dateTypeSelected}
              helperText={dateTypeSelected ? 'YYYY-MM-DD' : 'Select a date type to enter dates'}
              invalidText={fieldError('dateTo')}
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
              Clear all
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
