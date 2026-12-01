import {
  Button,
  Checkbox,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  TextInput,
  Tile,
} from '@carbon/react';
import DateField from '@/components/DateField';
import { Search as SearchIcon } from '@carbon/icons-react';
import { useCallback, useEffect, useRef, useState, type FC, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';

import ClientComboBox from '@/components/ClientComboBox';
import BecFieldsInput from '@/components/search/BecFieldsInput';
import BgcLookup from '@/components/search/BgcLookup';
import OpeningLookup from '@/components/search/OpeningLookup';
import StandardsLookup from '@/components/search/StandardsLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import { pickBec } from '@/services/bgcSearch';
import {
  EMPTY_STD_UNIT_CRITERIA,
  getStandardsUnitSearchDefaults,
  searchStandardsUnits,
  type StandardsUnitSearchCriteria,
  type StandardsUnitSearchDefaults,
  type StandardsUnitSearchRow,
} from '@/services/standardsUnitSearch';

import './StandardsUnitSearch.scss';

const ACTION = 'RESULTS110STDUNITSRCHACTION';

const DATE_TYPES: { value: StandardsUnitSearchCriteria['dateType']; text: string }[] = [
  { value: '', text: '' },
  { value: 'D', text: 'Disturbance' },
  { value: 'RD', text: 'Regen Delay' },
  { value: 'FG', text: 'Free Growing' },
];

const num = (v: number | null) => (v === null ? '' : String(v));

const COLUMNS: Column<StandardsUnitSearchRow>[] = [
  { key: 'forestFileId', header: 'License' },
  { key: 'cuttingPermitId', header: 'CP' },
  { key: 'timberMark', header: 'Timber Mark' },
  { key: 'cutBlockId', header: 'Cut Block' },
  { key: 'opening', header: 'Opening' },
  { key: 'standardsRegimeId', header: 'Standards ID', render: (r) => num(r.standardsRegimeId) },
  { key: 'standardsUnitId', header: 'SU' },
  { key: 'netArea', header: 'HAR (ha)', numeric: true, render: (r) => num(r.netArea) },
  {
    key: 'regenDelayOffsetYrs',
    header: 'Regen Delay',
    numeric: true,
    render: (r) => num(r.regenDelayOffsetYrs),
  },
  {
    key: 'freeGrowingEarlyOffsetYrs',
    header: 'Free Growing Early',
    numeric: true,
    render: (r) => num(r.freeGrowingEarlyOffsetYrs),
  },
  {
    key: 'freeGrowingLateOffsetYrs',
    header: 'Free Growing Late',
    numeric: true,
    render: (r) => num(r.freeGrowingLateOffsetYrs),
  },
  { key: 'stockingLayerCode', header: 'Layer', numeric: true },
  {
    key: 'targetStocking',
    header: 'Well Spaced Species(ha) Target',
    numeric: true,
    render: (r) => num(r.targetStocking),
  },
  {
    key: 'minStockingStandard',
    header: 'Well Spaced Species(ha) Min',
    numeric: true,
    render: (r) => num(r.minStockingStandard),
  },
  { key: 'preferredSpecies', header: 'Species Preferred' },
];

function loadName(key: string | undefined): string | null {
  if (!key) return null;
  try {
    return sessionStorage.getItem(`${key}:clientName`);
  } catch {
    return null;
  }
}

/** Legacy setDefaults() applied to a fresh bean (fresh screen and Clear). */
const withDefaults = (d: StandardsUnitSearchDefaults | null): StandardsUnitSearchCriteria => ({
  ...EMPTY_STD_UNIT_CRITERIA,
  orgUnitNo: d?.orgUnitNo ?? '',
  clientNumber: d?.clientNumber ?? '',
  sortBy: d?.sortBy ?? 'O',
});

/**
 * RESULTS110 Standards Unit Search (docs/legacy/screens.md "RESULTS110").
 * Fields, dropdown sources, defaults, sub-searches (client, block, BGC) and
 * the row Details follow the legacy screen. With `onSelect` each row offers
 * Select instead of Details (legacy: no screen requested 110 as a sub-search).
 */
const StandardsUnitSearchPanel: FC<{
  onSelect?: (row: StandardsUnitSearchRow) => void;
  persistKey?: string;
}> = ({ onSelect, persistKey }) => {
  const navigate = useNavigate();
  const { can } = useMe();
  const [defaults, setDefaults] = useState<StandardsUnitSearchDefaults | null>(null);
  const [clientName, setClientName] = useState(() => loadName(persistKey) ?? '');
  const [loadFailure, setLoadFailure] = useState<Error | null>(null);

  // The package returned the client name with the results ("Name:").
  const run = useCallback(async (c: StandardsUnitSearchCriteria, page: number) => {
    const r = await searchStandardsUnits(c, page);
    setClientName(r.clientName);
    return r;
  }, []);
  const s = usePagedSearch<StandardsUnitSearchCriteria, StandardsUnitSearchRow>(
    EMPTY_STD_UNIT_CRITERIA,
    run,
    persistKey,
  );
  const { setCriteria } = s;
  // Defaults apply only to a fresh screen (legacy: a menu pick gave a fresh form).
  const freshRef = useRef(!s.hadSavedState);

  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');
  const categories = useCodeList('results.lookup.categoryCodes');

  useEffect(() => {
    let cancelled = false;
    getStandardsUnitSearchDefaults()
      .then((d) => {
        if (cancelled) return;
        setDefaults(d);
        if (freshRef.current) {
          setCriteria(withDefaults(d));
          setClientName(d.clientName);
        }
      })
      .catch((e: unknown) => {
        if (!cancelled)
          setLoadFailure(e instanceof Error ? e : new Error('Unable to load defaults.'));
      });
    return () => {
      cancelled = true;
    };
  }, [setCriteria]);

  useEffect(() => {
    if (!persistKey) return;
    try {
      sessionStorage.setItem(`${persistKey}:clientName`, clientName);
    } catch {
      // storage unavailable: the name is simply not kept
    }
  }, [persistKey, clientName]);

  const c = s.criteria;
  const set = s.set;
  const err = (field: string) => fieldError(s.failure, field);
  const clientLocked = defaults?.clientLocked ?? true;

  const submit = (e: FormEvent) => {
    e.preventDefault();
    void s.search();
  };

  // Legacy Clear: a new bean with setDefaults(); the client location is blanked.
  const clear = () => {
    s.clear(withDefaults(defaults));
    setClientName(defaults?.clientName ?? '');
  };

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={submit} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="su-orgUnit"
              labelText="Org Unit"
              value={c.orgUnitNo}
              onChange={(e) => set('orgUnitNo', e.target.value)}
              invalid={!!err('orgUnitNo')}
              invalidText={err('orgUnitNo')}
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>

            {/* One type-ahead field for client and location (ClientComboBox) in place of legacy's
                client box, SIL21 magnifier and location box. Legacy processClientSearchResults: a
                ministry user takes the client, location and name; others only a location of their
                own client (legacy disabled the client box), so another client is put back. */}
            <ClientComboBox
              id="su-client"
              clientNumber={c.clientNumber}
              clientLocnCode={c.clientLocnCode}
              clientName={clientName}
              invalid={!!err('clientNumber') || !!err('clientLocnCode')}
              invalidText={err('clientNumber') ?? err('clientLocnCode')}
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
                    id={`su-${key}`}
                    labelText=""
                    hideLabel
                    aria-label={aria}
                    value={c[key]}
                    onChange={(e) => set(key, e.target.value)}
                    maxLength={max}
                    invalid={key === 'openingNumber1' && !!err('openingNumber')}
                    invalidText={key === 'openingNumber1' ? err('openingNumber') : undefined}
                  />
                ))}
              </div>
            </fieldset>

            <TextInput
              id="su-licence"
              labelText="License No"
              value={c.forestFileId}
              onChange={(e) => set('forestFileId', e.target.value)}
              maxLength={6}
            />
            <TextInput
              id="su-openingId"
              labelText="Opening ID"
              value={c.openingId}
              onChange={(e) => set('openingId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!err('openingId')}
              invalidText={err('openingId')}
            />
            <TextInput
              id="su-licenseeOpeningId"
              labelText="Licensee Opening ID"
              value={c.licenseeOpeningId}
              onChange={(e) => set('licenseeOpeningId', e.target.value)}
              maxLength={30}
            />
            <TextInput
              id="su-cp"
              labelText="Cutting Permit"
              value={c.cuttingPermitId}
              onChange={(e) => set('cuttingPermitId', e.target.value)}
              maxLength={3}
            />
            <TextInput
              id="su-timberMark"
              labelText="Timber Mark"
              value={c.timberMark}
              onChange={(e) => set('timberMark', e.target.value)}
              maxLength={6}
            />
            <div className="results-search__with-lookup">
              <TextInput
                id="su-block"
                labelText="Block"
                value={c.cutBlockId}
                onChange={(e) => set('cutBlockId', e.target.value)}
                maxLength={10}
              />
              {/* Legacy searchBlock (SIL56): copies CP, timber mark and block when present. */}
              <OpeningLookup
                label="Search Block"
                onSelect={(row) => {
                  if (row.cuttingPermitId) set('cuttingPermitId', row.cuttingPermitId);
                  if (row.timberMark) set('timberMark', row.timberMark);
                  if (row.cutBlockId) set('cutBlockId', row.cutBlockId);
                }}
              />
            </div>

            <Select
              id="su-category"
              labelText="Opening Category"
              value={c.openCategoryCode}
              onChange={(e) => set('openCategoryCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {categories.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.code} />
              ))}
            </Select>
            <div className="results-search__with-lookup">
              <TextInput
                id="su-standardsId"
                labelText="Standards ID"
                value={c.standardsId}
                onChange={(e) => set('standardsId', e.target.value)}
                maxLength={10}
                inputMode="numeric"
                invalid={!!err('standardsId')}
                invalidText={err('standardsId')}
              />
              {/* Legacy searchStandards (RESULTS501): takes the standards regime id. */}
              <StandardsLookup
                label="Search Standards"
                onSelect={(row) => {
                  if (row.standardsRegimeId !== null && row.standardsRegimeId !== undefined) {
                    set('standardsId', String(row.standardsRegimeId));
                  }
                }}
              />
            </div>

            <h2 className="results-search__group-heading">Dates</h2>
            <Select
              id="su-dateType"
              className="results-search__row-start"
              labelText="Date Type"
              value={c.dateType}
              onChange={(e) =>
                set('dateType', e.target.value as StandardsUnitSearchCriteria['dateType'])
              }
              invalid={!!err('dateType')}
              invalidText={err('dateType')}
            >
              {DATE_TYPES.map((t) => (
                <SelectItem key={t.value} value={t.value} text={t.text} />
              ))}
            </Select>
            <DateField
              id="su-dateFrom"
              labelText="From (YYYY-MM-DD)"
              value={c.dateFrom}
              onChange={(v) => set('dateFrom', v)}
              invalidText={err('dateFrom')}
            />
            <DateField
              id="su-dateTo"
              labelText="To"
              value={c.dateTo}
              onChange={(v) => set('dateTo', v)}
              invalidText={err('dateTo')}
            />

            <h2 className="results-search__group-heading">BEC</h2>
            <BecFieldsInput
              idPrefix="su"
              value={pickBec(c)}
              onChange={(bec) => setCriteria((prev) => ({ ...prev, ...bec }))}
              failure={s.failure}
              lookup={
                <BgcLookup
                  current={pickBec(c)}
                  onSelect={(bec) => setCriteria((prev) => ({ ...prev, ...bec }))}
                />
              }
            />

            <RadioButtonGroup
              legendText="Sort By"
              name="su-sortBy"
              valueSelected={c.sortBy}
              onChange={(v) => set('sortBy', v as 'O' | 'L')}
            >
              <RadioButton id="su-sort-o" labelText="Opening" value="O" />
              <RadioButton id="su-sort-l" labelText="Licence Number" value="L" />
            </RadioButtonGroup>
            <Checkbox
              id="su-viewable"
              labelText="Include Other Viewable Categories"
              checked={c.includeOtherViewableCategories}
              onChange={(_, { checked }) => set('includeOtherViewableCategories', checked)}
            />
          </div>

          <RuleErrorNotification failure={s.failure ?? loadFailure} inline={!!onSelect} />

          <div className="results-search__actions">
            <Button kind="tertiary" size="md" type="button" onClick={clear} disabled={s.loading}>
              Clear
            </Button>
            <Button type="submit" size="md" disabled={s.loading} renderIcon={SearchIcon}>
              {s.loading ? 'Searching...' : 'Search'}
            </Button>
          </div>
        </form>
      </Tile>
      <div className="results-su-search__results">
        <SearchResultsTable
          columns={COLUMNS}
          result={s.result}
          loading={s.loading}
          onPage={(p) => void s.goToPage(p)}
          onSelect={onSelect}
          actions={
            onSelect
              ? undefined
              : (row) =>
                  row.openingId !== null &&
                  can(`${ACTION}/Details`) && (
                    // Legacy Details: RESULTS310 Stocking Standards for the opening, with the
                    // row's SU label in the bucket and autoSearch.
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() =>
                        navigate(
                          `/openings/${row.openingId}/stocking-standards?su=${encodeURIComponent(
                            row.standardsUnitId,
                          )}`,
                        )
                      }
                    >
                      Details
                    </Button>
                  )
          }
          rowKey={(r, i) =>
            `${r.openingId ?? 'x'}-${r.standardsUnitId}-${r.stockingLayerCode}-${i}`
          }
        />
      </div>
    </>
  );
};

export default StandardsUnitSearchPanel;
