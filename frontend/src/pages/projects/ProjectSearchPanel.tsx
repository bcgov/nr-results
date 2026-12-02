import { Button, Select, SelectItem, TextInput, Tile } from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import { useEffect, useMemo, useRef, useState, type FC, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';

import ClientComboBox from '@/components/ClientComboBox';
import DateField from '@/components/DateField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';

import {
  A520,
  EMPTY_PROJECT_CRITERIA,
  getProjectSearchDefaults,
  maintainProjectPath,
  searchProjects,
  type ProjectRow,
  type ProjectSearchCriteria,
} from './projectsApi';

/** The eight result columns of RESULTS520 (and RESULTS521). */
export const PROJECT_COLUMNS: Column<ProjectRow>[] = [
  { key: 'projectId', header: 'Project ID' },
  { key: 'projectLocation', header: 'Location' },
  { key: 'distAdminZone', header: 'Admin Zone' },
  { key: 'startDate', header: 'Start Date' },
  { key: 'completionDate', header: 'Completion Date' },
  { key: 'projectStatusCode', header: 'Project Status' },
  { key: 'clientName', header: 'Contractor' },
  { key: 'totalBidPrice', header: 'Total Bid', numeric: true },
];

interface Props {
  /** Lookup mode (legacy sub-search from RESULTS317 / RESULTS105): rows offer Select. */
  onSelect?: (row: ProjectRow) => void;
  /** Lookup mode: what the caller passed (legacy clearSearch: base of the activity, the typed project id). */
  initial?: Partial<ProjectSearchCriteria>;
  /** Keep criteria and results for the tab (menu screen only). */
  persistKey?: string;
}

/**
 * RESULTS520 Projects Search (docs/legacy/screens.md "P520"): criteria, Search / Clear / Add New, and the
 * projects with Details (RESULTS525) or, as a lookup, Select. The first menu entry starts blank (legacy's
 * setDefaults call on entry was commented out); Clear and the lookup apply the defaults (a district user's org
 * unit, status Planned).
 */
const ProjectSearchPanel: FC<Props> = ({ onSelect, initial, persistKey }) => {
  const navigate = useNavigate();
  const { can, me } = useMe();
  const lookup = !!onSelect;
  const s = usePagedSearch<ProjectSearchCriteria, ProjectRow>(
    { ...EMPTY_PROJECT_CRITERIA, ...initial },
    searchProjects,
    lookup ? undefined : persistKey,
  );
  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');
  const adminZones = useCodeList('results.lookup.allAdminZones');
  const statuses = useCodeList('results.lookup.projectStatus');
  const bases = useCodeList('sil.lookup.baseCodes');
  const [defaultsFailure, setDefaultsFailure] = useState<Error | null>(null);
  const [clientName, setClientName] = useState('');
  const { criteria, set, setCriteria } = s;

  // Lookup entry (legacy clearSearch): the defaults under what the caller passed.
  const initialRef = useRef({ lookup, initial, setCriteria });
  useEffect(() => {
    const { lookup: isLookup, initial: given, setCriteria: apply } = initialRef.current;
    if (!isLookup) return;
    let live = true;
    getProjectSearchDefaults()
      .then((d) => {
        if (live)
          apply((c) => ({
            ...c,
            orgUnitNo: d.orgUnitNo,
            projectStatusCode: d.projectStatusCode,
            ...given,
          }));
      })
      .catch(
        (e: unknown) => live && setDefaultsFailure(e instanceof Error ? e : new Error(String(e))),
      );
    return () => {
      live = false;
    };
  }, []);

  // GET_ADMIN_ZONE_ORG through the all-zones list: the selected org's zones.
  const zones = useMemo(() => {
    const prefix = `${criteria.orgUnitNo}|`;
    return criteria.orgUnitNo
      ? adminZones.entries
          .filter((z) => z.code.startsWith(prefix))
          .map((z) => ({ code: z.code.slice(prefix.length), description: z.description }))
      : [];
  }, [adminZones.entries, criteria.orgUnitNo]);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    void s.search();
  };

  const clear = () => {
    setClientName('');
    getProjectSearchDefaults()
      .then((d) =>
        s.clear({
          ...EMPTY_PROJECT_CRITERIA,
          orgUnitNo: d.orgUnitNo,
          projectStatusCode: d.projectStatusCode,
          ...(lookup ? { projectTypeCode: initial?.projectTypeCode ?? '' } : {}),
        }),
      )
      .catch((e: unknown) => setDefaultsFailure(e instanceof Error ? e : new Error(String(e))));
  };

  // processClientSearchResults: only ministry or project-update users take the picked client.
  const mayPickClient = !!me && (me.ministry || me.roles.includes('RESULTS_PROJECT_UPDATE'));

  const actions = (r: ProjectRow) =>
    can(`${A520}/Details`) && !lookup ? (
      <Button
        kind="ghost"
        size="sm"
        onClick={() => navigate(maintainProjectPath(r.silvicultureProjectId))}
      >
        Details
      </Button>
    ) : null;

  const failure = s.failure ?? defaultsFailure;

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={submit} noValidate>
          <div className="results-search__field-grid">
            <TextInput
              id="ps-projectId"
              labelText="Project Id"
              maxLength={13}
              value={criteria.searchProjectId}
              onChange={(e) => set('searchProjectId', e.target.value)}
              invalid={!!fieldError(failure, 'searchProjectId')}
              invalidText={fieldError(failure, 'searchProjectId')}
            />
            {/* One type-ahead field (ClientComboBox) in place of legacy's contractor box and SIL21
                magnifier; the criterion is the client number only (no location). Typed digits count
                for everyone, as typing into legacy's box did; processClientSearchResults: only
                ministry or project-update users take a picked client. */}
            <ClientComboBox
              id="ps-client"
              titleText="Contractor"
              withLocation={false}
              inDialog={lookup}
              clientNumber={criteria.clientNumber}
              clientName={clientName}
              invalid={!!fieldError(failure, 'clientNumber')}
              invalidText={fieldError(failure, 'clientNumber')}
              onChange={(next) => {
                const picked = !!next.clientNumber && !!next.clientName;
                if (picked && !mayPickClient) return;
                set('clientNumber', next.clientNumber);
                setClientName(next.clientName);
              }}
            />
            <Select
              id="ps-orgUnit"
              labelText="Org Unit"
              value={criteria.orgUnitNo}
              // Legacy "Select ORG": refilters the admin zones.
              onChange={(e) =>
                setCriteria((c) => ({ ...c, orgUnitNo: e.target.value, adminZone: '' }))
              }
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>
            <Select
              id="ps-adminZone"
              labelText="Admin Zone"
              value={criteria.adminZone}
              onChange={(e) => set('adminZone', e.target.value)}
            >
              <SelectItem value="" text="" />
              {zones.map((z) => (
                <SelectItem key={z.code} value={z.code} text={`${z.code} - ${z.description}`} />
              ))}
            </Select>
            <Select
              id="ps-dateType"
              labelText="Date type"
              value={criteria.dateSearchType}
              onChange={(e) =>
                set('dateSearchType', e.target.value as ProjectSearchCriteria['dateSearchType'])
              }
            >
              <SelectItem value="START" text="Start" />
              <SelectItem value="COMPLETE" text="Complete" />
              <SelectItem value="UPDATE" text="Update" />
            </Select>
            <DateField
              id="ps-dateFrom"
              labelText="Date From (YYYY-MM-DD)"
              value={criteria.dateFrom}
              onChange={(v) => set('dateFrom', v)}
              invalidText={fieldError(failure, 'dateFrom')}
            />
            <DateField
              id="ps-dateTo"
              labelText="Date To (YYYY-MM-DD)"
              value={criteria.dateTo}
              onChange={(v) => set('dateTo', v)}
              invalidText={fieldError(failure, 'dateTo')}
            />
            <Select
              id="ps-status"
              labelText="Project Status"
              value={criteria.projectStatusCode}
              onChange={(e) => set('projectStatusCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {statuses.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={`${o.code} - ${o.description}`} />
              ))}
            </Select>
            <Select
              id="ps-type"
              labelText="Project Type"
              value={criteria.projectTypeCode}
              onChange={(e) => set('projectTypeCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {bases.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={`${o.code} - ${o.description}`} />
              ))}
            </Select>
            <TextInput
              id="ps-bidFrom"
              labelText="Total Bid From"
              maxLength={10}
              value={criteria.totalBidPriceFrom}
              onChange={(e) => set('totalBidPriceFrom', e.target.value)}
              invalid={!!fieldError(failure, 'totalBidPriceFrom')}
              invalidText={fieldError(failure, 'totalBidPriceFrom')}
            />
            <TextInput
              id="ps-bidTo"
              labelText="Total Bid To"
              maxLength={10}
              value={criteria.totalBidPriceTo}
              onChange={(e) => set('totalBidPriceTo', e.target.value)}
              invalid={!!fieldError(failure, 'totalBidPriceTo')}
              invalidText={fieldError(failure, 'totalBidPriceTo')}
            />
          </div>
          <RuleErrorNotification failure={failure} inline={lookup} />
          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={clear}
              disabled={!can(`${A520}/Clear`)}
            >
              Clear
            </Button>
            {!lookup && (
              <Button
                kind="secondary"
                size="md"
                type="button"
                disabled={!can(`${A520}/Add New`)}
                onClick={() => navigate('/projects/maintain/new')}
              >
                Add New
              </Button>
            )}
            <Button
              type="submit"
              size="md"
              disabled={s.loading || !can(`${A520}/Search`)}
              renderIcon={SearchIcon}
            >
              {s.loading ? 'Searching...' : 'Search'}
            </Button>
          </div>
        </form>
      </Tile>
      <SearchResultsTable
        columns={PROJECT_COLUMNS}
        result={s.result}
        loading={s.loading}
        onPage={(p) => void s.goToPage(p)}
        actions={lookup ? undefined : actions}
        onSelect={lookup && can(`${A520}/Select`) ? onSelect : undefined}
        rowKey={(r) => String(r.silvicultureProjectId)}
        inline={lookup}
      />
    </>
  );
};

export default ProjectSearchPanel;
