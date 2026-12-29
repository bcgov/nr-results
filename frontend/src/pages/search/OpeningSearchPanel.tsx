import {
  Button,
  Checkbox,
  DataTable,
  DataTableSkeleton,
  Dropdown,
  IconButton,
  InlineNotification,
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
import {
  CaretLeft,
  CaretRight,
  CloseFilled,
  Search as SearchIcon,
  View,
} from '@carbon/icons-react';
import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type FC,
  type FocusEvent,
  type FormEvent,
  type Ref,
} from 'react';
import ClearableDropdown from '@/components/ClearableDropdown';
import DateField from '@/components/DateField';
import { useNavigate } from 'react-router-dom';

import { isNoRecordsMessage, NoSearchResults } from '@/components/EmptyState/NoResults';
import ClientComboBox from '@/components/ClientComboBox';
import { openingStatus } from '@/components/StatusTag/openingStatus';
import StatusTag from '@/components/StatusTag/StatusTag';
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
  type OpeningSortDir,
} from '@/services/openingSearch';
import { parseTypedDate } from '@/utils/typedDate';

/**
 * SIL56 Opening search (docs/legacy/screens.md "SIL56").
 *
 * Fields, dropdown sources, defaults, and Details / History row actions follow
 * the legacy screen. R86: Block Status and Sort By were removed in Search-01
 * (#11 / #19). M6: missing-criteria and general errors render in a closable
 * inline notification above the form (no toast), and date validation uses
 * shorter field-level messages (Search-02 / Search-03, #11 / #25). R87: Results
 * use modernized column order, StatusTag, Yes/No amend, — empty cells,
 * server-side sorting, selectable page sizes (default 10), and Search > Openings
 * omits History (Search-04 / Search-05, #11 / #26). Criteria and results are
 * kept for the browser tab, so returning to the screen shows them again.
 */

const DEFAULT_PAGE_SIZE = 10;
const PAGE_SIZES = [10, 20, 50, 100];
const DEFAULT_SORT_FIELD = 'opening';
const DEFAULT_SORT_DIR: OpeningSortDir = 'ASC';
const ACTION = 'RESULTS56OPENTENSRCHACTION';

const OPENING_SEARCH_MIN_DATE = '1900-01-01';
const OPENING_SEARCH_MAX_DATE = '2050-12-31';
const OPENING_ID_IGNORED_MSG = 'Opening ID was entered, all other criteria have been ignored.';

const isOpeningIdIgnoredMessage = (text: string): boolean =>
  text.trim().toLowerCase() === OPENING_ID_IGNORED_MSG.toLowerCase();

const CRITERIA_ERROR_KEY = 'results.web.error.user.searchCriteriaRequired';
const CRITERIA_ERROR_TITLE = 'Enter more search criteria';
const CRITERIA_ERROR_BODY = 'Fill in one of the fields listed above.';
const DATE_REQUIRED_MSG = 'Enter a date.';
const DATE_RANGE_ORDER_MSG = 'From must be on or before To.';
const DATE_YEAR_RANGE_MSG = 'Enter a date between 1900 and 2050.';
const DATE_FORMAT_MSG = 'Enter a valid date (YYYY-MM-DD).';

type DateFieldKey = 'dateFrom' | 'dateTo';

interface InlineErrorState {
  title: string;
  subtitle?: string;
  rules?: string[];
}

const FIELD_FOCUS_IDS: Record<string, string> = {
  openingId: 'os-openingId',
  openingNumber: 'os-openingNumber1',
  orgUnitNo: 'os-orgUnit',
  clientNumber: 'os-client',
  clientLocnCode: 'os-client',
  dateType: 'os-dateType',
  dateFrom: 'os-dateFrom',
  dateTo: 'os-dateTo',
};

const FIELD_ORDER = [
  'openingId',
  'openingNumber',
  'orgUnitNo',
  'clientNumber',
  'clientLocnCode',
  'dateType',
  'dateFrom',
  'dateTo',
] as const;

/** Mirrors OpeningSearchService.searchCriteria (SIL56: at least 1 of the 6 qualifying fields). */
function hasQualifyingCriteria(
  c: OpeningSearchCriteria,
  dateFrom: string,
  dateTo: string,
): boolean {
  return (
    [
      c.openingNumber1,
      c.openingNumber2,
      c.openingNumber3,
      c.openingNumber4,
      c.openingId,
      c.licenseeOpeningId,
      c.timberMark,
      c.forestFileId,
    ].some((v) => v.trim() !== '') ||
    (c.dateType !== '' && (dateFrom.trim() !== '' || dateTo.trim() !== ''))
  );
}

/** Validates a single typed date string against legacy SIL56 rules with M6 copy. */
function validateSingleDate(raw: string): { error?: string; iso?: string } {
  const trimmed = raw.trim();
  if (trimmed === '') return { error: DATE_REQUIRED_MSG };
  const parsed = parseTypedDate(trimmed);
  if (!parsed) return { error: DATE_FORMAT_MSG };
  const year = Number(parsed.slice(0, 4));
  if (year < 1900 || year > 2050) return { error: DATE_YEAR_RANGE_MSG };
  return { iso: parsed };
}

type DropdownOption = { value: string; label: string };
const PLACEHOLDER = 'Choose an option';

const DATE_TYPES: Exclude<OpeningSearchCriteria['dateType'], ''>[] = [
  'Disturbance',
  'Regen Delay',
  'Free Growing',
  'Update',
];

const DATE_TYPE_ITEMS: DropdownOption[] = DATE_TYPES.map((t) => ({ value: t, label: t }));

const selectedOption = (items: DropdownOption[], value: string): DropdownOption | null =>
  value ? (items.find((o) => o.value === value) ?? null) : null;

const HEADERS = [
  { key: 'actions', header: 'Actions' },
  { key: 'openingId', header: 'Opening ID' },
  { key: 'openingStatusCode', header: 'Status' },
  { key: 'forestFileId', header: 'Licence number' },
  { key: 'cutBlockId', header: 'Cut block' },
  { key: 'timberMark', header: 'Timber mark' },
  { key: 'cuttingPermitId', header: 'Cutting permit' },
  { key: 'opening', header: 'Mapsheet key' },
  { key: 'disturbanceGrossArea', header: 'Harvest area (ha)' },
  { key: 'openCategoryCode', header: 'Category' },
  { key: 'amendmentInd', header: 'Amend' },
  { key: 'licenseeOpeningId', header: 'Licensee opening ID' },
];

const EmptyCell: FC = () => (
  <span>
    <span aria-hidden="true">—</span>
    <span className="cds--visually-hidden">No value</span>
  </span>
);

interface OpeningPaginationProps {
  page: number;
  pageSize: number;
  pageSizes: number[];
  totalItems: number;
  containerRef?: Ref<HTMLDivElement>;
  onPageChange: (nextPageOneBased: number) => void;
  onPageSizeChange: (nextSize: number) => void;
}

const OpeningPagination: FC<OpeningPaginationProps> = ({
  page,
  pageSize,
  pageSizes,
  totalItems,
  containerRef,
  onPageChange,
  onPageSizeChange,
}) => {
  const totalPages = Math.max(Math.ceil(totalItems / pageSize), 1);
  const startItem = Math.min(pageSize * (page - 1) + 1, totalItems);
  const endItem = Math.min(page * pageSize, totalItems);
  const backDisabled = page <= 1;
  const forwardDisabled = page >= totalPages;

  return (
    <div
      ref={containerRef}
      className="cds--pagination cds--pagination--md cds--layout--size-md results-search__pagination"
    >
      <div className="cds--pagination__left">
        <Dropdown<number>
          id="os-page-size"
          className="results-search__page-size-dropdown"
          type="inline"
          size="md"
          direction="top"
          titleText="Items per page:"
          label={String(pageSize)}
          items={pageSizes}
          selectedItem={pageSize}
          itemToString={(n) => (n != null ? String(n) : '')}
          onChange={({ selectedItem }) => {
            if (selectedItem != null && selectedItem !== pageSize) {
              onPageSizeChange(selectedItem);
            }
          }}
        />
        <span className="cds--pagination__text cds--pagination__items-count">
          {`${startItem}–${endItem} of ${totalItems} items`}
        </span>
      </div>
      <div className="cds--pagination__right">
        <Select
          id="os-page-number"
          className="cds--select__page-number"
          labelText={`Page of ${totalPages} ${totalPages === 1 ? 'page' : 'pages'}`}
          inline
          hideLabel
          value={page}
          disabled={totalPages <= 1}
          onChange={(e) => {
            const nextPage = Number(e.target.value);
            if (nextPage >= 1 && nextPage <= totalPages && nextPage !== page) {
              onPageChange(nextPage);
            }
          }}
        >
          {Array.from({ length: totalPages }, (_, idx) => idx + 1).map((p) => (
            <SelectItem key={p} value={p} text={String(p)} />
          ))}
        </Select>
        <span className="cds--pagination__text">
          {`of ${totalPages} ${totalPages === 1 ? 'page' : 'pages'}`}
        </span>
        <div className="cds--pagination__control-buttons">
          <IconButton
            align="top"
            disabled={backDisabled}
            kind="ghost"
            className={`cds--pagination__button cds--pagination__button--backward${
              backDisabled ? ' cds--pagination__button--no-index' : ''
            }`}
            label="Previous page"
            aria-label="Previous page"
            onClick={() => onPageChange(page - 1)}
          >
            <CaretLeft />
          </IconButton>
          <IconButton
            align="top"
            disabled={forwardDisabled}
            kind="ghost"
            className={`cds--pagination__button cds--pagination__button--forward${
              forwardDisabled ? ' cds--pagination__button--no-index' : ''
            }`}
            label="Next page"
            aria-label="Next page"
            onClick={() => onPageChange(page + 1)}
          >
            <CaretRight />
          </IconButton>
        </div>
      </div>
    </div>
  );
};

interface SavedState {
  criteria: OpeningSearchCriteria;
  /** The criteria of the last search: paging re-runs these, as legacy's pager did. */
  searched: OpeningSearchCriteria | null;
  clientName: string;
  result: OpeningSearchResult | null;
  page: number;
  pageSize?: number;
  sortField?: string;
  sortDir?: OpeningSortDir;
}

const REMOVED_CRITERIA_KEYS = ['blockStatus', 'sortBy'] as const;

const hasRemovedCriteriaKeys = (obj: unknown): boolean =>
  typeof obj === 'object' &&
  obj !== null &&
  REMOVED_CRITERIA_KEYS.some((k) => Object.prototype.hasOwnProperty.call(obj, k));

function loadState(key: string | undefined): SavedState | null {
  if (!key) return null;
  try {
    const raw = sessionStorage.getItem(key);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<SavedState> | null;
    // R86: drop pre-upgrade snapshots so removed blockStatus/sortBy cannot leak to the API.
    if (
      !parsed ||
      hasRemovedCriteriaKeys(parsed.criteria) ||
      hasRemovedCriteriaKeys(parsed.searched)
    ) {
      sessionStorage.removeItem(key);
      return null;
    }
    return parsed as SavedState;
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
  /** Show History row action (Event Tracking entry point -> RESULTS610). */
  showHistory?: boolean;
  /** Disable Details row action (OpeningLookup opened from RESULTS301 Opening Inquiry). */
  disableDetails?: boolean;
}

const OpeningSearchPanel: FC<PanelProps> = ({
  onSelect,
  persistKey,
  showHistory = false,
  disableDetails = false,
}) => {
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
  const restoredPageSize = saved?.pageSize ?? saved?.result?.size;
  const [page, setPage] = useState(saved?.page ?? 0);
  const [pageSize, setPageSize] = useState(
    restoredPageSize && restoredPageSize > 0 ? restoredPageSize : DEFAULT_PAGE_SIZE,
  );
  const [sortField, setSortField] = useState(saved?.sortField ?? DEFAULT_SORT_FIELD);
  const [sortDir, setSortDir] = useState<OpeningSortDir>(saved?.sortDir ?? DEFAULT_SORT_DIR);
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<ApiRuleFailure | Error | null>(null);
  const [inlineError, setInlineError] = useState<InlineErrorState | null>(null);
  const [dateErrors, setDateErrors] = useState<Partial<Record<DateFieldKey, string>>>({});
  const [notificationFocusTick, setNotificationFocusTick] = useState(0);
  const formRef = useRef<HTMLFormElement>(null);
  const notificationRef = useRef<HTMLDivElement>(null);
  const headerRefs = useRef<Record<string, HTMLTableCellElement | null>>({});
  const paginationRef = useRef<HTMLDivElement | null>(null);
  const pendingFocusRef = useRef<{ kind: 'sort'; key: string } | { kind: 'pageSize' } | null>(null);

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
        if (!cancelled) {
          const err = e instanceof Error ? e : new Error('Unable to load defaults.');
          setFailure(err);
          setInlineError({ title: err.message });
          setNotificationFocusTick((n) => n + 1);
        }
      });
    return () => {
      cancelled = true;
    };
    // Only on first render: `saved` is read once.
  }, []);

  useEffect(() => {
    if (!persistKey) return;
    const state: SavedState = {
      criteria,
      searched,
      clientName,
      result,
      page,
      pageSize,
      sortField,
      sortDir,
    };
    sessionStorage.setItem(persistKey, JSON.stringify(state));
  }, [persistKey, criteria, searched, clientName, result, page, pageSize, sortField, sortDir]);

  useEffect(() => {
    if (notificationFocusTick > 0) {
      notificationRef.current?.focus();
    }
  }, [notificationFocusTick]);

  useEffect(() => {
    if (loading) return;
    const target = pendingFocusRef.current;
    if (!target) return;
    pendingFocusRef.current = null;
    if (!result || result.totalElements === 0) return;

    // Do not steal focus back if the user moved into another control while loading.
    const active = document.activeElement;
    if (active && active !== document.body && active !== document.documentElement) return;

    if (target.kind === 'sort') {
      headerRefs.current[target.key]
        ?.querySelector<HTMLButtonElement>('button.cds--table-sort')
        ?.focus();
    } else {
      paginationRef.current
        ?.querySelector<HTMLButtonElement>('#os-page-size button[role="combobox"]')
        ?.focus();
    }
  }, [loading, result]);

  const focusField = useCallback((id: string) => {
    const el = formRef.current?.querySelector<HTMLElement>(`[id="${id}"]`);
    if (!el) return;
    // Carbon Dropdown puts `id` on its wrapper div; focus the inner combobox button when so.
    const target = el.matches('input, button, select, textarea, [tabindex]')
      ? el
      : el.querySelector<HTMLElement>('button[role="combobox"], input, button, select, textarea');
    target?.focus();
  }, []);

  const readDateInput = (key: DateFieldKey): string => {
    const id = key === 'dateFrom' ? 'os-dateFrom' : 'os-dateTo';
    const el = formRef.current?.querySelector<HTMLInputElement>(`[id="${id}"]`);
    return el ? el.value : criteria[key];
  };

  const clearDateInputs = () => {
    for (const id of ['os-dateFrom', 'os-dateTo']) {
      const el = formRef.current?.querySelector<HTMLInputElement>(`[id="${id}"]`);
      if (el) el.value = '';
    }
  };

  const clearDateError = (key: DateFieldKey) => {
    setDateErrors((prev) => {
      if (!prev[key] && !(key === 'dateFrom' && prev.dateTo === DATE_RANGE_ORDER_MSG)) {
        return prev;
      }
      const next = { ...prev };
      delete next[key];
      if (key === 'dateFrom' && next.dateTo === DATE_RANGE_ORDER_MSG) {
        delete next.dateTo;
      }
      return next;
    });
  };

  const set = <K extends keyof OpeningSearchCriteria>(key: K, value: OpeningSearchCriteria[K]) => {
    setCriteria((c) => ({ ...c, [key]: value }));
    setInlineError(null);
    if (key === 'dateFrom' || key === 'dateTo') clearDateError(key);
  };

  const handleDateBlur = (key: DateFieldKey, e: FocusEvent<HTMLInputElement>) => {
    if (criteria.dateType === '') return;
    const fromRaw = readDateInput('dateFrom');
    const toRaw = readDateInput('dateTo');
    const currentRaw = key === 'dateFrom' ? fromRaw : toRaw;
    // Skip empty-field blur while focus moves into the picker's own calendar popup
    // (Carbon moves Tab focus there too), so picking a date doesn't flash "Enter a date.".
    if (
      currentRaw.trim() === '' &&
      e.relatedTarget instanceof Element &&
      e.relatedTarget.closest('.flatpickr-calendar')
    ) {
      return;
    }
    const currentRes = validateSingleDate(currentRaw);
    setDateErrors((prev) => {
      const next = { ...prev };
      if (currentRes.error) next[key] = currentRes.error;
      else delete next[key];

      const fromRes = key === 'dateFrom' ? currentRes : validateSingleDate(fromRaw);
      const toRes = key === 'dateTo' ? currentRes : validateSingleDate(toRaw);
      if (fromRes.iso && toRes.iso) {
        if (fromRes.iso > toRes.iso) next.dateTo = DATE_RANGE_ORDER_MSG;
        else if (next.dateTo === DATE_RANGE_ORDER_MSG) delete next.dateTo;
      } else if (next.dateTo === DATE_RANGE_ORDER_MSG) {
        delete next.dateTo;
      }
      return next;
    });
  };

  const run = useCallback(
    async (
      c: OpeningSearchCriteria,
      nextPage: number,
      nextSize = pageSize,
      nextSortField = sortField,
      nextSortDir = sortDir,
    ) => {
      setLoading(true);
      setFailure(null);
      setInlineError(null);
      try {
        const r = await searchOpenings(c, nextPage, {
          size: nextSize,
          sortField: nextSortField,
          sortDir: nextSortDir,
        });
        setResult(r);
        setSearched(c);
        setPage(nextPage);
        setPageSize(nextSize);
        setSortField(nextSortField);
        setSortDir(nextSortDir);
        setClientName(r.clientName);
      } catch (e) {
        const err = e instanceof Error ? e : new Error('The search could not be completed.');
        setFailure(err);
        setResult(null);
        if (err instanceof ApiRuleFailure) {
          const hasCriteriaError = err.rules.some((r) => r.key === CRITERIA_ERROR_KEY);
          const unmappedRules = err.rules.filter(
            (r) => r.key !== CRITERIA_ERROR_KEY && (!r.field || !(r.field in FIELD_FOCUS_IDS)),
          );
          if (hasCriteriaError) {
            setInlineError({ title: CRITERIA_ERROR_TITLE, subtitle: CRITERIA_ERROR_BODY });
            setNotificationFocusTick((n) => n + 1);
          } else if (unmappedRules.length > 0) {
            setInlineError({
              title: 'Please correct the following',
              rules: unmappedRules.map((r) => r.message),
            });
            setNotificationFocusTick((n) => n + 1);
          } else if (err.rules.length === 0) {
            setInlineError({ title: err.message });
            setNotificationFocusTick((n) => n + 1);
          } else {
            const firstField = FIELD_ORDER.find((f) => err.forField(f));
            if (firstField) focusField(FIELD_FOCUS_IDS[firstField]);
          }
        } else {
          setInlineError({ title: err.message });
          setNotificationFocusTick((n) => n + 1);
        }
      } finally {
        setLoading(false);
      }
    },
    [focusField, pageSize, sortDir, sortField],
  );

  const handleSort = (headerKey: string, keyboardActivated = false) => {
    if (headerKey === 'actions' || !searched || loading) return;
    pendingFocusRef.current = keyboardActivated ? { kind: 'sort', key: headerKey } : null;
    const nextDir: OpeningSortDir = headerKey === sortField && sortDir === 'ASC' ? 'DESC' : 'ASC';
    void run(searched, 0, pageSize, headerKey, nextDir);
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    pendingFocusRef.current = null;
    const rawFrom = readDateInput('dateFrom');
    const rawTo = readDateInput('dateTo');

    if (criteria.dateType !== '') {
      const fromRes = validateSingleDate(rawFrom);
      const toRes = validateSingleDate(rawTo);
      const nextDateErrors: Partial<Record<DateFieldKey, string>> = {};
      if (fromRes.error) nextDateErrors.dateFrom = fromRes.error;
      if (toRes.error) nextDateErrors.dateTo = toRes.error;
      if (fromRes.iso && toRes.iso && fromRes.iso > toRes.iso) {
        nextDateErrors.dateTo = DATE_RANGE_ORDER_MSG;
      }
      if (Object.keys(nextDateErrors).length > 0) {
        setDateErrors(nextDateErrors);
        setInlineError(null);
        setFailure(null);
        setResult(null);
        focusField(nextDateErrors.dateFrom ? 'os-dateFrom' : 'os-dateTo');
        return;
      }
      setDateErrors({});
      void run(
        {
          ...criteria,
          dateFrom: fromRes.iso ?? '',
          dateTo: toRes.iso ?? '',
        },
        0,
      );
      return;
    }

    setDateErrors({});
    if (!hasQualifyingCriteria(criteria, rawFrom, rawTo)) {
      setInlineError({ title: CRITERIA_ERROR_TITLE, subtitle: CRITERIA_ERROR_BODY });
      setFailure(null);
      setResult(null);
      setNotificationFocusTick((n) => n + 1);
      return;
    }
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
    setSortField(DEFAULT_SORT_FIELD);
    setSortDir(DEFAULT_SORT_DIR);
    setFailure(null);
    setInlineError(null);
    setDateErrors({});
    clearDateInputs();
  };

  const fieldError = (field: string) =>
    failure instanceof ApiRuleFailure ? failure.forField(field) : undefined;
  const clientLocked = defaults?.clientLocked ?? true;
  const openingError = fieldError('openingNumber');
  const dateFromError = dateErrors.dateFrom ?? fieldError('dateFrom');
  const dateToError = dateErrors.dateTo ?? fieldError('dateTo');
  const dateTypeSelected = criteria.dateType !== '';

  // R87: the Opening ID helper text already explains that other criteria are ignored, and the
  // empty state already explains zero results, so neither server info message is repeated.
  const notices =
    result?.messages.filter(
      (m) =>
        !(result.totalElements === 0 && isNoRecordsMessage(m)) && !isOpeningIdIgnoredMessage(m),
    ) ?? [];

  return (
    <>
      <Tile className="results-search__tile results-search__tile--compact">
        <form
          ref={formRef}
          className="results-search__form"
          onSubmit={handleSubmit}
          onChangeCapture={(e) => {
            setInlineError(null);
            if (e.target instanceof HTMLInputElement) {
              if (e.target.id === 'os-dateFrom') clearDateError('dateFrom');
              else if (e.target.id === 'os-dateTo') clearDateError('dateTo');
            }
          }}
          noValidate
        >
          {inlineError && (
            <div ref={notificationRef} tabIndex={-1} className="results-search__notification">
              <InlineNotification
                kind="error"
                lowContrast
                role="alert"
                title={inlineError.title}
                subtitle={inlineError.subtitle}
                onClose={() => {
                  setInlineError(null);
                  setFailure(null);
                  return false;
                }}
              >
                {inlineError.rules && inlineError.rules.length > 0 && (
                  <ul className="results-search__rule-list">
                    {inlineError.rules.map((msg) => (
                      <li key={msg}>{msg}</li>
                    ))}
                  </ul>
                )}
              </InlineNotification>
              {/* Figma uses CloseFilled (× in circle) rather than Carbon's default ErrorFilled (\). */}
              <CloseFilled
                size={20}
                className="results-search__notification-icon"
                aria-hidden="true"
              />
            </div>
          )}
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
              autoComplete="off"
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

            <ClearableDropdown<DropdownOption | null>
              id="os-orgUnit"
              size="sm"
              titleText="Org unit"
              label={PLACEHOLDER}
              items={orgUnitItems}
              selectedItem={selectedOption(orgUnitItems, criteria.orgUnitNo)}
              itemToString={(item) => item?.label ?? ''}
              onChange={({ selectedItem }) => set('orgUnitNo', selectedItem?.value ?? '')}
              invalid={!!fieldError('orgUnitNo')}
              invalidText={fieldError('orgUnitNo')}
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

            <ClearableDropdown<DropdownOption | null>
              id="os-status"
              size="sm"
              titleText="Status"
              label={PLACEHOLDER}
              items={statusItems}
              selectedItem={selectedOption(statusItems, criteria.openingStatusCode)}
              itemToString={(item) => item?.label ?? ''}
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

            <ClearableDropdown<DropdownOption | null>
              id="os-category"
              size="sm"
              titleText="Open category"
              label={PLACEHOLDER}
              items={categoryItems}
              selectedItem={selectedOption(categoryItems, criteria.openCategoryCode)}
              itemToString={(item) => item?.label ?? ''}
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
            <ClearableDropdown<DropdownOption | null>
              id="os-dateType"
              className="results-search__row-start"
              size="sm"
              titleText="Date type"
              label={PLACEHOLDER}
              items={DATE_TYPE_ITEMS}
              selectedItem={selectedOption(DATE_TYPE_ITEMS, criteria.dateType)}
              itemToString={(item) => item?.label ?? ''}
              onChange={({ selectedItem }) => {
                const nextType = (selectedItem?.value ?? '') as OpeningSearchCriteria['dateType'];
                setInlineError(null);
                if (nextType === '') {
                  setDateErrors({});
                  clearDateInputs();
                }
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
              onBlur={(e) => handleDateBlur('dateFrom', e)}
              disabled={!dateTypeSelected}
              minDate={OPENING_SEARCH_MIN_DATE}
              maxDate={criteria.dateTo || OPENING_SEARCH_MAX_DATE}
              helperText={dateTypeSelected ? undefined : 'Select a date type to enter dates'}
              invalidText={dateFromError}
            />
            <DateField
              id="os-dateTo"
              size="sm"
              labelText="To"
              value={criteria.dateTo}
              onChange={(v) => set('dateTo', v)}
              onBlur={(e) => handleDateBlur('dateTo', e)}
              disabled={!dateTypeSelected}
              minDate={criteria.dateFrom || OPENING_SEARCH_MIN_DATE}
              maxDate={OPENING_SEARCH_MAX_DATE}
              helperText={dateTypeSelected ? undefined : 'Select a date type to enter dates'}
              invalidText={dateToError}
            />
          </div>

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
              <>
                <div className="results-search__results-header">
                  <span className="results-search__results-count results-search__results-count--searching">
                    <span className="results-search__searching-spinner" aria-hidden="true" />
                    Searching...
                  </span>
                </div>
                <div className="results-search__table-container">
                  <div className="results-search__table results-search__table--opening">
                    <DataTableSkeleton
                      headers={HEADERS}
                      columnCount={HEADERS.length}
                      rowCount={pageSize}
                      size="md"
                      showHeader={false}
                      showToolbar={false}
                    />
                  </div>
                </div>
              </>
            ) : result ? (
              <>
                <div className="results-search__results-header">
                  <span className="results-search__results-count">
                    Total search results: {result.totalElements.toLocaleString()}
                  </span>
                </div>
                {result.totalElements > 0 ? (
                  <>
                    <div className="results-search__table-container">
                      <div className="results-search__table results-search__table--opening">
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
                              <Table {...getTableProps()} size="md" isSortable>
                                <TableHead>
                                  <TableRow>
                                    {headers.map((h) => {
                                      const sortable = h.key !== 'actions';
                                      const isActive = sortable && h.key === sortField;
                                      const { key, ...headerProps } = getHeaderProps({
                                        header: h,
                                        isSortable: sortable,
                                      });
                                      return (
                                        <TableHeader
                                          key={key}
                                          {...headerProps}
                                          isSortable={sortable}
                                          isSortHeader={isActive}
                                          sortDirection={isActive ? sortDir : 'NONE'}
                                          onClick={
                                            sortable
                                              ? (e) => handleSort(h.key, e.detail === 0)
                                              : undefined
                                          }
                                          ref={(node: HTMLTableCellElement | null) => {
                                            headerRefs.current[h.key] = node;
                                            if (node && !isActive)
                                              node.removeAttribute('aria-sort');
                                          }}
                                        >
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
                                        {row.cells.map((cell) => {
                                          if (cell.info.header === 'actions') {
                                            return (
                                              <TableCell
                                                key={cell.id}
                                                className="results-search__row-actions"
                                              >
                                                {data.openingId !== null &&
                                                  can(`${ACTION}/Details`) && (
                                                    <Button
                                                      kind="ghost"
                                                      size="sm"
                                                      renderIcon={View}
                                                      disabled={disableDetails}
                                                      onClick={() =>
                                                        navigate(
                                                          `/openings/${data.openingId}/inquiry`,
                                                        )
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
                                                {showHistory &&
                                                  data.openingId !== null &&
                                                  can(`${ACTION}/History`) && (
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
                                            );
                                          }
                                          if (cell.info.header === 'openingStatusCode') {
                                            const st = openingStatus(data.openingStatusCode);
                                            return (
                                              <TableCell key={cell.id}>
                                                {st ? (
                                                  <StatusTag status={st.label} tagType={st.type} />
                                                ) : (
                                                  <EmptyCell />
                                                )}
                                              </TableCell>
                                            );
                                          }
                                          if (cell.info.header === 'amendmentInd') {
                                            const amend =
                                              data.amendmentInd === 'Y'
                                                ? 'Yes'
                                                : data.amendmentInd === 'N'
                                                  ? 'No'
                                                  : null;
                                            return (
                                              <TableCell key={cell.id}>
                                                {amend ?? <EmptyCell />}
                                              </TableCell>
                                            );
                                          }
                                          const raw = cell.value as string | number | null;
                                          const empty =
                                            raw === null ||
                                            raw === undefined ||
                                            (typeof raw === 'string' && raw.trim() === '');
                                          return (
                                            <TableCell
                                              key={cell.id}
                                              className={
                                                cell.info.header === 'disturbanceGrossArea'
                                                  ? 'results-search__numeric'
                                                  : undefined
                                              }
                                            >
                                              {empty ? <EmptyCell /> : raw}
                                            </TableCell>
                                          );
                                        })}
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
                    <OpeningPagination
                      page={page + 1}
                      pageSize={pageSize}
                      pageSizes={PAGE_SIZES}
                      totalItems={result.totalElements}
                      containerRef={paginationRef}
                      onPageChange={(p) => {
                        pendingFocusRef.current = null;
                        if (searched) void run(searched, p - 1, pageSize, sortField, sortDir);
                      }}
                      onPageSizeChange={(nextSize) => {
                        if (!searched) return;
                        pendingFocusRef.current = { kind: 'pageSize' };
                        void run(searched, 0, nextSize, sortField, sortDir);
                      }}
                    />
                  </>
                ) : (
                  <NoSearchResults />
                )}
              </>
            ) : null}
          </div>
        </div>
      )}
    </>
  );
};

export default OpeningSearchPanel;
