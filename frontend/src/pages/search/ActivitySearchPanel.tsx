import {
  Button,
  Checkbox,
  InlineNotification,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  TextInput,
  Tile,
} from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import { useEffect, useMemo, useRef, useState, type FC, type FormEvent } from 'react';
import DateField from '@/components/DateField';
import { useNavigate } from 'react-router-dom';

import ClientComboBox from '@/components/ClientComboBox';
import { Modal } from '@/components/Modal';
import ActivityCodeLookup from '@/components/search/ActivityCodeLookup';
import OpeningLookup from '@/components/search/OpeningLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import {
  EMPTY_ACTIVITY_CRITERIA,
  getActivitySearchDefaults,
  searchActivities,
  type ActivitySearchCriteria,
  type ActivitySearchDefaults,
  type ActivitySearchResult,
  type ActivitySearchRow,
} from '@/services/activitySearch';

/**
 * RESULTS105 Activity Search (docs/legacy/screens.md "RESULTS105").
 *
 * Normal mode is the menu screen: Details opens the opening's activities
 * (legacy RESULTS315). With `project` it is the "Activity Search and Select"
 * mode RESULTS525 opened with Add Activity: the org unit is fixed, defaults
 * are Unassigned / Planned, rows get a checkbox, and Select hands the checked
 * activities to `onSelect` (the caller assigns them, legacy ASSIGN_ACTIVITIES).
 */

const ACTION = 'RESULTS105ACTIVITYSEARCHACTION';

/** Legacy JS alert / confirm texts (results105ActivitySearch.jsp), without the hard line breaks. */
export const NONE_SELECTED =
  'At least one Activity must be selected in order to assign activities to a project';
export const REASSIGN_CONFIRM =
  'Some or all of the ATUs selected are assigned to another Project in Planned Status, do you wish to re-assign these ATUs to the current Project ?';

/** The project the activities are picked for (legacy ProjectBean from RESULTS525). */
export interface ActivitySelectProject {
  silvicultureProjectId: string;
  /** ORG_UNIT_NO of the project. */
  orgUnit: string;
  silvBaseCode: string;
}

interface PanelProps {
  /** Select mode: the project activities are assigned to. */
  project?: ActivitySelectProject;
  /** Select mode: receives the checked activities (after the legacy re-assign confirmation). */
  onSelect?: (rows: ActivitySearchRow[]) => void;
  /** Keep criteria and results for the tab (menu screen only). */
  persistKey?: string;
}

const label = (code: string, description: string) => `${code} - ${description}`;

/** setDefaults(): normal mode, or select mode keeping the project's id, org unit and base. */
function defaultCriteria(
  d: ActivitySearchDefaults | null,
  project: ActivitySelectProject | undefined,
): ActivitySearchCriteria {
  const base: ActivitySearchCriteria = {
    ...EMPTY_ACTIVITY_CRITERIA,
    clientNumber: d?.clientNumber ?? '',
    sort: d?.sort ?? 'O',
  };
  if (project) {
    return {
      ...base,
      silvicultureProjectId: project.silvicultureProjectId,
      orgUnit: project.orgUnit,
      silvBaseCode: project.silvBaseCode,
      activityStatusInd: 'U',
      resultsInd: 'P',
    };
  }
  return {
    ...base,
    orgUnit: d?.orgUnit ?? '',
    activityStatusInd: d?.activityStatusInd ?? 'B',
    resultsInd: d?.resultsInd ?? 'R',
  };
}

const ActivitySearchPanel: FC<PanelProps> = ({ project, onSelect, persistKey }) => {
  const navigate = useNavigate();
  const { can } = useMe();
  const selectMode = !!project;
  const s = usePagedSearch<ActivitySearchCriteria, ActivitySearchRow>(
    defaultCriteria(null, project),
    searchActivities,
    persistKey,
  );
  const [defaults, setDefaults] = useState<ActivitySearchDefaults | null>(null);
  const [clientName, setClientName] = useState(
    (s.result as ActivitySearchResult | null)?.clientName ?? '',
  );
  const [loadFailure, setLoadFailure] = useState<Error | null>(null);
  // Checked ATU ids (legacy selectActivity boxes; they live on the current page only).
  const [checked, setChecked] = useState<Set<number>>(() => new Set());
  const [notice, setNotice] = useState<string | null>(null);
  const [confirming, setConfirming] = useState<ActivitySearchRow[] | null>(null);

  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');
  const adminZones = useCodeList('results.lookup.allAdminZones');
  const bases = useCodeList('results.lookup.baseCodes');
  const techniques = useCodeList('results.lookup.techniqueCodes');
  const methods = useCodeList('results.lookup.methodCodes');
  const fundSources = useCodeList('results.lookup.silvFundSrceCodes');
  const categories = useCodeList('results.lookup.categoryCodes');

  const { criteria, set, setCriteria } = s;
  // Read once: defaults apply only to a fresh form, as legacy setDefaults() did.
  const initialRef = useRef({ hadSavedState: s.hadSavedState, project, setCriteria });

  useEffect(() => {
    const { hadSavedState, project: p, setCriteria: apply } = initialRef.current;
    let cancelled = false;
    getActivitySearchDefaults()
      .then((d) => {
        if (cancelled) return;
        setDefaults(d);
        if (!hadSavedState) {
          apply(defaultCriteria(d, p));
          setClientName(d.clientName);
        }
      })
      .catch((e: unknown) => {
        if (!cancelled)
          setLoadFailure(e instanceof Error ? e : new Error('Unable to load the search screen.'));
      });
    return () => {
      cancelled = true;
    };
  }, []);

  // ResultsCodesManager.getAdminZones(): every zone, grouped by org unit; the dropdown shows the selected org's.
  const zones = useMemo(() => {
    const prefix = `${criteria.orgUnit}|`;
    return criteria.orgUnit
      ? adminZones.entries
          .filter((z) => z.code.startsWith(prefix))
          .map((z) => ({ code: z.code.slice(prefix.length), description: z.description }))
      : [];
  }, [adminZones.entries, criteria.orgUnit]);

  const resetSelection = () => {
    setChecked(new Set());
    setNotice(null);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    resetSelection();
    const r = (await s.search()) as ActivitySearchResult | null;
    if (r) setClientName(r.clientName);
  };

  // Legacy Clear: normal mode clear(); select mode clearSearch() keeps the project, org unit and base.
  const clear = () => {
    resetSelection();
    s.clear(defaultCriteria(defaults, project));
    setClientName(defaults?.clientName ?? '');
  };

  const clientLocked = defaults?.clientLocked ?? true;

  // listSelected(): nothing checked → alert; any checked row already in a project → confirm.
  const handleSelect = () => {
    const rows = (s.result?.content ?? []).filter((r) => checked.has(r.activityTreatmentUnitId));
    if (rows.length === 0) {
      setNotice(NONE_SELECTED);
      return;
    }
    setNotice(null);
    if (rows.some((r) => r.silvicultureProjectId !== null)) {
      setConfirming(rows);
      return;
    }
    onSelect?.(rows);
  };

  const toggle = (id: number, on: boolean) =>
    setChecked((prev) => {
      const next = new Set(prev);
      if (on) next.add(id);
      else next.delete(id);
      return next;
    });

  const columns: Column<ActivitySearchRow>[] = selectMode
    ? [
        {
          key: 'selectActivity',
          header: '',
          render: (r) => (
            <Checkbox
              id={`as-select-${r.activityTreatmentUnitId}`}
              labelText={`Select activity ${r.activityTreatmentUnitId}`}
              hideLabel
              checked={checked.has(r.activityTreatmentUnitId)}
              onChange={(_, { checked: on }) => toggle(r.activityTreatmentUnitId, on)}
            />
          ),
        },
        { key: 'openingDisp', header: 'Opening' },
        { key: 'forestFileId', header: 'License Number' },
        { key: 'cuttingPermitId', header: 'CP' },
        { key: 'timberMark', header: 'Mark' },
        { key: 'cutBlockId', header: 'Cut Block' },
        { key: 'silvBaseCode', header: 'Activity Base' },
        { key: 'silvTechniqueCode', header: 'Activity Tech' },
        { key: 'silvMethodCode', header: 'Activity Method' },
        { key: 'projectId', header: 'Project ID' },
        { key: 'silvProjectStatusCode', header: 'Project Status' },
        { key: 'openCategoryCode', header: 'Opening Cat.' },
        { key: 'completionDate', header: 'Comp. Date' },
        { key: 'resultsInd', header: 'Rslt' },
        { key: 'distAdminZone', header: 'Admin Zone' },
        { key: 'silvFundSrceCode', header: 'Fund Src' },
      ]
    : [
        { key: 'openingDisp', header: 'Opening' },
        { key: 'forestFileId', header: 'Licence Number' },
        { key: 'cuttingPermitId', header: 'CP' },
        { key: 'timberMark', header: 'Timber Mark' },
        { key: 'cutBlockId', header: 'Cut Block' },
        { key: 'activityTreatmentUnitId', header: 'Activity ID' },
        { key: 'silvBaseCode', header: 'Activity Base' },
        { key: 'silvTechniqueCode', header: 'Activity Tech' },
        { key: 'silvMethodCode', header: 'Activity Method' },
        { key: 'fiaProjectId', header: 'Intra-agency No' },
        { key: 'openCategoryCode', header: 'Opening Cat.' },
      ];

  // Details: normal mode → RESULTS315 (the opening's activities); select mode → RESULTS317 (that activity).
  const details = (r: ActivitySearchRow) =>
    can(`${ACTION}/Details`) ? (
      <Button
        kind="ghost"
        size="sm"
        onClick={() =>
          navigate(
            selectMode
              ? `/openings/${r.openingId}/activities/${r.activityTreatmentUnitId}`
              : `/openings/${r.openingId}/activities`,
          )
        }
      >
        Details
      </Button>
    ) : null;

  const failure = s.failure ?? loadFailure;
  const hasRows = !!s.result && s.result.totalElements > 0;

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={(e) => void submit(e)} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="as-orgUnit"
              labelText="Org Unit"
              value={criteria.orgUnit}
              disabled={selectMode}
              // Legacy "Select ORG": refilters the admin zones; the previous zone is no longer listed.
              onChange={(e) =>
                setCriteria((c) => ({ ...c, orgUnit: e.target.value, distAdminZone: '' }))
              }
              invalid={!!fieldError(failure, 'orgUnit')}
              invalidText={fieldError(failure, 'orgUnit')}
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>
            <Select
              id="as-adminZone"
              labelText="Admin Zone"
              value={criteria.distAdminZone}
              onChange={(e) => set('distAdminZone', e.target.value)}
            >
              <SelectItem value="" text="" />
              {zones.map((z) => (
                <SelectItem key={z.code} value={z.code} text={label(z.code, z.description)} />
              ))}
            </Select>

            {/* One type-ahead field for client and location (ClientComboBox) in place of legacy's
                client box, SIL21 magnifier and location box. processClientSearchResults: a licensee
                only takes back their own client, so another client is put back. */}
            <ClientComboBox
              id="as-client"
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
                  setCriteria((c) => ({
                    ...c,
                    clientNumber: defaults?.clientNumber ?? '',
                    clientLocnCode: '',
                  }));
                  setClientName(defaults?.clientName ?? '');
                  return;
                }
                setCriteria((c) => ({
                  ...c,
                  clientNumber: next.clientNumber,
                  clientLocnCode: next.clientLocnCode,
                }));
                setClientName(next.clientName);
              }}
            />

            <Select
              id="as-base"
              labelText="Base"
              value={criteria.silvBaseCode}
              onChange={(e) => set('silvBaseCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {bases.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <Select
              id="as-technique"
              labelText="Technique"
              value={criteria.silvTechniqueCode}
              onChange={(e) => set('silvTechniqueCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {techniques.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <div className="results-search__with-lookup">
              <Select
                id="as-method"
                labelText="Method"
                value={criteria.silvMethodCode}
                onChange={(e) => set('silvMethodCode', e.target.value)}
              >
                <SelectItem value="" text="" />
                {methods.entries.map((o) => (
                  <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
                ))}
              </Select>
              {/* processMethodSearchResults: technique, method and base; blank when absent. */}
              <ActivityCodeLookup
                label="Search for an activity method"
                onSelect={(row) =>
                  setCriteria((c) => ({
                    ...c,
                    silvTechniqueCode: row.silvTechniqueCode ?? '',
                    silvMethodCode: row.silvMethodCode ?? '',
                    silvBaseCode: row.silvBaseCode ?? '',
                  }))
                }
              />
            </div>
            <TextInput
              id="as-projectId"
              labelText="Project ID"
              placeholder="PL2006DAB0004"
              value={criteria.projectId}
              onChange={(e) => set('projectId', e.target.value)}
              maxLength={13}
              invalid={!!fieldError(failure, 'projectId')}
              invalidText={fieldError(failure, 'projectId')}
            />

            <RadioButtonGroup
              legendText="Activity Status"
              name="as-activityStatus"
              valueSelected={criteria.activityStatusInd}
              onChange={(v) =>
                set('activityStatusInd', v as ActivitySearchCriteria['activityStatusInd'])
              }
            >
              <RadioButton id="as-status-u" labelText="Unassigned" value="U" />
              <RadioButton id="as-status-a" labelText="Assigned" value="A" />
              <RadioButton id="as-status-b" labelText="Both" value="B" />
            </RadioButtonGroup>
            <RadioButtonGroup
              legendText="Results Indicator"
              name="as-resultsInd"
              valueSelected={criteria.resultsInd}
              onChange={(v) => set('resultsInd', v as ActivitySearchCriteria['resultsInd'])}
            >
              <RadioButton id="as-results-r" labelText="Results" value="R" />
              <RadioButton id="as-results-p" labelText="Planned" value="P" />
              <RadioButton id="as-results-b" labelText="Both" value="B" />
            </RadioButtonGroup>

            <DateField
              id="as-dateFrom"
              labelText="Date Range From (YYYY-MM-DD)"
              value={criteria.planCompDateFrom}
              onChange={(v) => set('planCompDateFrom', v)}
              invalidText={fieldError(failure, 'planCompDateFrom')}
            />
            <DateField
              id="as-dateTo"
              labelText="To"
              value={criteria.planCompDateTo}
              onChange={(v) => set('planCompDateTo', v)}
              invalidText={fieldError(failure, 'planCompDateTo')}
            />
            <Select
              id="as-fundSource"
              labelText="Funding Source"
              value={criteria.actFundSrceCode}
              onChange={(e) => set('actFundSrceCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {fundSources.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>

            <fieldset className="results-search__opening">
              <legend className="cds--label">Opening</legend>
              <div className="results-search__opening-parts">
                {(
                  [
                    ['openingPart1', 4, 'Mapsheet grid and letter'],
                    ['openingPart2', 3, 'Mapsheet square'],
                    ['openingPart3', 3, 'Quadrant.subquadrant'],
                    ['openingPart4', 4, 'Opening number'],
                  ] as const
                ).map(([key, max, aria]) => (
                  <TextInput
                    key={key}
                    id={`as-${key}`}
                    labelText=""
                    hideLabel
                    aria-label={aria}
                    value={criteria[key]}
                    onChange={(e) => set(key, e.target.value)}
                    maxLength={max}
                    invalid={key === 'openingPart1' && !!fieldError(failure, 'openingNumber')}
                    invalidText={
                      key === 'openingPart1' ? fieldError(failure, 'openingNumber') : undefined
                    }
                  />
                ))}
              </div>
            </fieldset>
            <TextInput
              id="as-licence"
              labelText="Licence No"
              value={criteria.licenseeNo}
              onChange={(e) => set('licenseeNo', e.target.value)}
              maxLength={6}
            />
            <TextInput
              id="as-openingId"
              labelText="Opening ID"
              value={criteria.openingId}
              onChange={(e) => set('openingId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!fieldError(failure, 'openingId')}
              invalidText={fieldError(failure, 'openingId')}
            />
            <TextInput
              id="as-licenseeOpeningId"
              labelText="Licensee Opening ID"
              value={criteria.licenseeOpeningId}
              onChange={(e) => set('licenseeOpeningId', e.target.value)}
              maxLength={30}
            />
            <TextInput
              id="as-cp"
              labelText="Cutting Permit"
              value={criteria.cuttingPermit}
              onChange={(e) => set('cuttingPermit', e.target.value)}
              maxLength={3}
            />
            <TextInput
              id="as-timberMark"
              labelText="Timber Mark"
              value={criteria.timberMark}
              onChange={(e) => set('timberMark', e.target.value)}
              maxLength={6}
            />
            <div className="results-search__with-lookup">
              <TextInput
                id="as-block"
                labelText="Block"
                value={criteria.cutBlockId}
                onChange={(e) => set('cutBlockId', e.target.value)}
                maxLength={10}
              />
              {/* processBlockSearchResults: CP, timber mark and block, each only when it has a value. */}
              <OpeningLookup
                label="Search for a block"
                onSelect={(row) =>
                  setCriteria((c) => ({
                    ...c,
                    cuttingPermit: row.cuttingPermitId || c.cuttingPermit,
                    timberMark: row.timberMark || c.timberMark,
                    cutBlockId: row.cutBlockId || c.cutBlockId,
                  }))
                }
              />
            </div>
            <Select
              id="as-category"
              labelText="Opening Category"
              value={criteria.openCategoryCode}
              onChange={(e) => set('openCategoryCode', e.target.value)}
            >
              <SelectItem value="" text="" />
              {categories.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={label(o.code, o.description)} />
              ))}
            </Select>
            <TextInput
              id="as-fia"
              labelText="Intra-agency No"
              value={criteria.fiaProjectId}
              onChange={(e) => set('fiaProjectId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!fieldError(failure, 'fiaProjectId')}
              invalidText={fieldError(failure, 'fiaProjectId')}
            />

            <RadioButtonGroup
              legendText="Sort By"
              name="as-sort"
              valueSelected={criteria.sort}
              onChange={(v) => set('sort', v as 'O' | 'L')}
            >
              <RadioButton id="as-sort-o" labelText="Opening" value="O" />
              <RadioButton id="as-sort-l" labelText="Licence Number" value="L" />
            </RadioButtonGroup>
            <Checkbox
              id="as-viewable"
              labelText="Include Other Viewable Categories"
              checked={criteria.includeOtherViewableCategories}
              onChange={(_, { checked: on }) => set('includeOtherViewableCategories', on)}
            />
          </div>

          <RuleErrorNotification failure={failure} inline={!!onSelect} />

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

      <SearchResultsTable
        columns={columns}
        result={s.result}
        loading={s.loading}
        onPage={(p) => {
          resetSelection();
          void s.goToPage(p);
        }}
        actions={details}
        rowKey={(r, i) => `${r.activityTreatmentUnitId}-${i}`}
        inline={!!onSelect}
      />

      {selectMode && hasRows && !s.loading && (
        <div className="results-search__actions">
          {notice && (
            <InlineNotification
              kind="warning"
              lowContrast
              title={notice}
              onClose={() => {
                setNotice(null);
                return false;
              }}
            />
          )}
          {/* Legacy Clear below the grid: unchecks every box, then the same server Clear as above. */}
          <Button kind="tertiary" size="md" type="button" onClick={clear}>
            Clear
          </Button>
          {can(`${ACTION}/Select`) && (
            <Button size="md" type="button" onClick={handleSelect}>
              Select
            </Button>
          )}
        </div>
      )}

      <Modal
        open={confirming !== null}
        modalHeading="Re-assign activities"
        passiveModal
        className="results-dialog"
        preventCloseOnClickOutside
        onRequestClose={() => setConfirming(null)}
      >
        <p>{REASSIGN_CONFIRM}</p>
        <div className="results-dialog__actions">
          <Button kind="tertiary" onClick={() => setConfirming(null)}>
            Cancel
          </Button>
          <Button
            kind="primary"
            onClick={() => {
              const rows = confirming ?? [];
              setConfirming(null);
              onSelect?.(rows);
            }}
          >
            OK
          </Button>
        </div>
      </Modal>
    </>
  );
};

export default ActivitySearchPanel;
