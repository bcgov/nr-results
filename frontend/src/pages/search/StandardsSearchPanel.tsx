import { Button, Select, SelectItem, TextInput, Tile } from '@carbon/react';
import { Add, Search as SearchIcon } from '@carbon/icons-react';
import { useEffect, useRef, useState, type FC, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';

import ClientComboBox from '@/components/ClientComboBox';
import BecFieldsInput from '@/components/search/BecFieldsInput';
import BgcLookup from '@/components/search/BgcLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { useMe } from '@/context/me/useMe';
import { env } from '@/env';
import { useCodeList } from '@/hooks/useCodeList';
import {
  EMPTY_STANDARDS_CRITERIA,
  getStandardsSearchDefaults,
  searchStandards,
  type StandardsSearchCriteria,
  type StandardsSearchDefaults,
  type StandardsSearchResult,
  type StandardsSearchRow,
} from '@/services/standardsSearch';
import { pickBec } from '@/services/bgcSearch';

import './StandardsSearchPanel.scss';

/** Legacy WebADE screen action; buttons are `${ACTION}/<label>`. */
const STANDARDS_SEARCH_ACTION = 'RESULTS501STDSSRCHACTION';
const ACTION = STANDARDS_SEARCH_ACTION;

const label = (code: string, description: string) => `${code} - ${description}`;

/** Legacy fspLnkAction.do redirected to the FSP Tracking System with these parameters. */
function FspLinks({ row }: { row: StandardsSearchRow }) {
  const base = env.VITE_FSPTS_URL;
  // An FSP repeats once per amendment that references the regime, so the slot is the key.
  const slots = row.fspLinks.map((l, slot) => ({ ...l, slot }));
  return (
    <>
      {slots.map((l) => (
        <span key={l.slot}>
          {l.slot > 0 && ','}
          {base ? (
            <a
              href={`${base}?fsp_id=${encodeURIComponent(l.fspId)}&fsp_amendment_number=${encodeURIComponent(l.amendmentNumber)}`}
              target="_blank"
              rel="noreferrer"
            >
              {l.fspId}
            </a>
          ) : (
            l.fspId
          )}
        </span>
      ))}
    </>
  );
}

const COLUMNS: Column<StandardsSearchRow>[] = [
  {
    key: 'standardsRegimeId',
    header: 'Standards ID',
    render: (r) => `${r.standardsRegimeId}${r.defaultInd === 'Y' ? ' (*)' : ''}`,
  },
  { key: 'standardsRegimeName', header: 'Standards Name' },
  { key: 'standardsObjective', header: 'Objective' },
  { key: 'bgc', header: 'BGC' },
  { key: 'clientNumber', header: 'Client Number' },
  { key: 'statusDescription', header: 'Status' },
  { key: 'expiryDate', header: 'Expiry Date' },
  { key: 'fspIdList', header: 'FSP ID', render: (r) => <FspLinks row={r} /> },
];

interface StandardsSearchPanelProps {
  /** Lookup mode (legacy `searchStandards` sub-search): rows offer Select. */
  onSelect?: (row: StandardsSearchRow) => void;
  /** Keep criteria and results for the tab (menu screens only). */
  persistKey?: string;
  /** Where Details / Add New / History came from, passed in the navigation state. */
  entry?: StandardsEntry;
}

/** The three legacy menu entries; legacy behaved identically for all of them. */
export type StandardsEntry = 'search' | 'admin' | 'eventTracking';

/**
 * RESULTS501 Standards Search (docs/legacy/screens.md "S501"). Criteria,
 * defaults, validation messages, 50-row pages and the row buttons follow the
 * legacy screen. Details goes to the standards regime (legacy RESULTS205
 * read-only view when the regime has an FSP or is not Draft, else the
 * RESULTS505 editor); History goes to its event tracking (RESULTS610, type S).
 */
const StandardsSearchPanel: FC<StandardsSearchPanelProps> = ({
  onSelect,
  persistKey,
  entry = 'search',
}) => {
  const navigate = useNavigate();
  const { can } = useMe();
  const s = usePagedSearch<StandardsSearchCriteria, StandardsSearchRow>(
    EMPTY_STANDARDS_CRITERIA,
    searchStandards,
    persistKey,
  );
  const result = s.result as StandardsSearchResult | null;
  const [defaults, setDefaults] = useState<StandardsSearchDefaults | null>(null);
  const [clientName, setClientName] = useState(result?.clientName ?? '');

  const orgUnits = useCodeList('sil.lookup.orgunit');
  const species = useCodeList('results.lookup.silvTreeSpCodes');
  const statuses = useCodeList('results.lookup.stndsRegStatCodes');

  const { setCriteria } = s;
  // Whether the screen opened on saved criteria, read once: `hadSavedState` turns true
  // as soon as this search saves its own state, which would re-run the effect, cancel
  // the defaults fetch and then skip applying them (as StandardsUnitSearchPanel does).
  const hadSavedState = useRef(s.hadSavedState).current;
  // Legacy setDefaultValues: ministry users get their org unit, others their client.
  useEffect(() => {
    let cancelled = false;
    getStandardsSearchDefaults()
      .then((d) => {
        if (cancelled) return;
        setDefaults(d);
        if (!hadSavedState) {
          setCriteria((c) => ({ ...c, orgUnitNo: d.orgUnitNo, clientNumber: d.clientNumber }));
          setClientName(d.clientName);
        }
      })
      .catch(() => {
        // Defaults are a convenience; the search still works without them.
      });
    return () => {
      cancelled = true;
    };
  }, [setCriteria, hadSavedState]);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const r = (await s.search()) as StandardsSearchResult | null;
    if (r) {
      // The package returned the resolved client and p_client_name.
      setCriteria((c) => ({ ...c, clientNumber: r.clientNumber }));
      setClientName(r.clientName);
    }
  };

  const clear = () => {
    s.clear({
      ...EMPTY_STANDARDS_CRITERIA,
      orgUnitNo: defaults?.orgUnitNo ?? '',
      clientNumber: defaults?.clientNumber ?? '',
    });
    setClientName(defaults?.clientName ?? '');
  };

  const err = (field: string) => fieldError(s.failure, field);
  const text = (
    key: keyof StandardsSearchCriteria,
    labelText: string,
    maxLength: number,
    extra?: { inputMode?: 'numeric' },
  ) => (
    <TextInput
      id={`ss-${key}`}
      labelText={labelText}
      value={s.criteria[key]}
      onChange={(e) => s.set(key, e.target.value)}
      maxLength={maxLength}
      inputMode={extra?.inputMode}
      invalid={!!err(key)}
      invalidText={err(key)}
    />
  );

  const navState = { from: entry };
  const rowActions = (row: StandardsSearchRow) => (
    <>
      {can(`${ACTION}/Details`) && (
        <Button
          kind="ghost"
          size="sm"
          onClick={() =>
            // Legacy: an FSP-linked or non-Draft regime opened RESULTS205 (Copy / Save), else RESULTS505.
            navigate(
              row.detailsReadOnly
                ? `/standards/${row.standardsRegimeId}/review`
                : `/standards/${row.standardsRegimeId}`,
              { state: navState },
            )
          }
        >
          Details
        </Button>
      )}
      {onSelect && (
        <Button kind="ghost" size="sm" onClick={() => onSelect(row)}>
          Select
        </Button>
      )}
      {can(`${ACTION}/History`) && (
        <Button
          kind="ghost"
          size="sm"
          onClick={() =>
            navigate(`/event-tracking/history?type=S&standardsId=${row.standardsRegimeId}`, {
              state: navState,
            })
          }
        >
          History
        </Button>
      )}
    </>
  );

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={(e) => void submit(e)} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="ss-orgUnitNo"
              labelText="Org Unit"
              value={s.criteria.orgUnitNo}
              onChange={(e) => s.set('orgUnitNo', e.target.value)}
              invalid={!!err('orgUnitNo')}
              invalidText={err('orgUnitNo')}
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>

            {/* One type-ahead field (ClientComboBox) in place of legacy's client box and SIL21
                magnifier. The criterion is the client number only (no location), and on this screen
                any user may take any client. */}
            <ClientComboBox
              id="ss-clientNumber"
              withLocation={false}
              clientNumber={s.criteria.clientNumber}
              clientName={clientName}
              invalid={!!err('clientNumber')}
              invalidText={err('clientNumber')}
              onChange={(next) => {
                s.set('clientNumber', next.clientNumber);
                setClientName(next.clientName);
              }}
            />

            {text('standardsRegimeId', 'Standards ID', 10, { inputMode: 'numeric' })}
            {text('standardsRegimeName', 'Name', 50)}
            {text('fspId', 'FSP ID', 10, { inputMode: 'numeric' })}

            <Select
              id="ss-defaultInd"
              labelText="Default Standards Indicator"
              value={s.criteria.defaultInd}
              onChange={(e) =>
                s.set('defaultInd', e.target.value as StandardsSearchCriteria['defaultInd'])
              }
            >
              <SelectItem value="" text="" />
              <SelectItem value="Y" text="Yes" />
              <SelectItem value="N" text="No" />
            </Select>

            {text('standardsObjective', 'Objective', 50)}
            {text('geographicDescription', 'Geographic', 50)}

            <Select
              id="ss-preferredSpecies"
              labelText="Preferred Species"
              value={s.criteria.preferredSpecies}
              onChange={(e) => s.set('preferredSpecies', e.target.value)}
            >
              <SelectItem value="" text="" />
              {species.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <Select
              id="ss-acceptableSpecies"
              labelText="Acceptable Species"
              value={s.criteria.acceptableSpecies}
              onChange={(e) => s.set('acceptableSpecies', e.target.value)}
            >
              <SelectItem value="" text="" />
              {species.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <Select
              id="ss-status"
              labelText="Regime Status"
              value={s.criteria.standardsRegimeStatusCode}
              onChange={(e) => s.set('standardsRegimeStatusCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {statuses.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>

            {/* Legacy becFieldsContainer with the "Search Series" (SIL52) magnifier;
                picking a row clears all seven then fills them (processBGCSearchResults). */}
            <BecFieldsInput
              idPrefix="ss"
              value={pickBec(s.criteria)}
              onChange={(bec) => s.setCriteria((c) => ({ ...c, ...bec }))}
              failure={s.failure}
              lookup={
                <BgcLookup
                  current={pickBec(s.criteria)}
                  onSelect={(bec) => s.setCriteria((c) => ({ ...c, ...bec }))}
                />
              }
            />
          </div>

          <RuleErrorNotification failure={s.failure} inline={!!onSelect} />

          <div className="results-search__actions">
            <Button kind="tertiary" size="md" type="button" onClick={clear} disabled={s.loading}>
              Clear
            </Button>
            {can(`${ACTION}/Add New`) && (
              <Button
                kind="secondary"
                size="md"
                type="button"
                renderIcon={Add}
                disabled={s.loading}
                onClick={() => navigate('/standards/new', { state: navState })}
              >
                Add New
              </Button>
            )}
            <Button type="submit" size="md" disabled={s.loading} renderIcon={SearchIcon}>
              {s.loading ? 'Searching...' : 'Search'}
            </Button>
          </div>
        </form>
      </Tile>

      {result && result.totalElements > 0 && !s.loading && (
        <p className="standards-search__note">Note: (*) = Default Standards ID</p>
      )}
      <SearchResultsTable
        columns={COLUMNS}
        result={s.result}
        loading={s.loading}
        onPage={(p) => void s.goToPage(p)}
        actions={rowActions}
        rowKey={(r, i) => `${r.standardsRegimeId}-${r.clientNumber ?? ''}-${r.fspId ?? ''}-${i}`}
        inline={!!onSelect}
      />
    </>
  );
};

export default StandardsSearchPanel;
