import {
  Button,
  InlineNotification,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  SkeletonText,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useMemo, useState, type FC, type ReactNode } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import ReadOnlyField from '@/components/ReadOnlyField';
import ActivityCodeLookup from '@/components/search/ActivityCodeLookup';
import ObjectiveLookup from '@/components/search/ObjectiveLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { A337, activityMapPath } from '@/pages/maps/mapPaths';
import ProjectLookupModal from '@/pages/projects/ProjectLookupModal';
import { A317_SEARCH_PROJECT } from '@/pages/projects/projectsApi';
import { useNotification } from '@/context/notification/useNotification';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';

import {
  deleteActivity,
  getActivity,
  getNewActivity,
  saveActivity,
  type Act317Fields,
  type Act317Screen,
} from './act317Api';
import {
  A,
  CONFIRM_DELETE,
  CONFIRM_REMOVE,
  applyActivityCode,
  baseEnabled,
  baseOptions,
  blankGridRow,
  display,
  fieldsOf,
  fundOptions,
  gridBlocksDeleteOnLoad,
  initialGrid,
  methodOptions,
  normalizeSelections,
  pageTitle,
  parseXref,
  plannedFieldsEnabled,
  removeRow,
  sectionOf,
  techniqueOptions,
  type ActivityType,
  type GridRow,
  type Option,
} from './act317Rules';
import PlantingStockGrid from './PlantingStockGrid';
import './ActivityEdit.scss';

const FORM_ID = 'act317-activity';

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);

/**
 * RESULTS317 Maintain Activity Detail (legacy results317MntActRslts.jsp and its base sections
 * results317MntActRslts{BASE,DS,JS,PR,PL,SP,SU}.jsp). `atuId` null = a new activity (`type` from `?pl=`).
 *
 * The Project Id magnifier opens RESULTS520 as a lookup (ProjectLookupModal). The Map "Y" links to the RESULTS337
 * live map. Legacy 317 had no Cancel button (only Back).
 */
const ActivityEditScreen: FC<{ atuId: number | null; type: ActivityType }> = ({
  atuId,
  type: routeType,
}) => {
  const { openingId, saveEnabled, keyCheck, reload } = useOpening();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const { display: notify } = useNotification();
  const navigate = useNavigate();
  const location = useLocation();
  const btmList = useCodeList('results.lookup.baseTechMethXref');
  const bfList = useCodeList('results.lookup.baseFundXref');
  const speciesList = useCodeList('results.lookup.silvTreeSpCodes');
  const btm = useMemo(() => parseXref(btmList.entries), [btmList.entries]);
  const bf = useMemo(() => parseXref(bfList.entries), [bfList.entries]);

  const [screen, setScreen] = useState<Act317Screen | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<string[]>(
    () => (location.state as { messages?: string[] } | null)?.messages ?? [],
  );
  const [busy, setBusy] = useState(false);
  const [type, setType] = useState<ActivityType>(routeType);
  const [form, setForm] = useState<Act317Fields>(() => fieldsOf(null, routeType));
  const [baseline, setBaseline] = useState<Act317Fields>(() => fieldsOf(null, routeType));
  const [grid, setGrid] = useState<GridRow[]>(() => [blankGridRow()]);
  const [gridBaseline, setGridBaseline] = useState<GridRow[]>(() => [blankGridRow()]);
  const [gridBlocksDelete, setGridBlocksDelete] = useState(false);
  const [confirm, setConfirm] = useState<
    { kind: 'delete' } | { kind: 'remove'; index: number } | null
  >(null);

  const activity = screen?.activity ?? null;
  const isNew = atuId == null;

  useDirtyForm(FORM_ID, !same(form, baseline) || !same(grid, gridBaseline));

  const listsReady = !btmList.loading && !bfList.loading;

  /**
   * handleGet: shows fresh data. The filter tag selected the stored technique / method / fund only when they were
   * among the filtered options (else the blank option stayed selected and was saved): normalizeSelections.
   */
  const show = useCallback(
    (s: Act317Screen) => {
      setScreen(s);
      const loaded = fieldsOf(s.activity, s.activity ? '' : routeType);
      const f = s.activity ? normalizeSelections(loaded, btm, bf) : loaded;
      setForm(f);
      setBaseline(f);
      const g = initialGrid(s.activity, f.silvBaseCode);
      setGrid(g);
      setGridBaseline(g);
      setGridBlocksDelete(gridBlocksDeleteOnLoad(f.silvBaseCode, g.length));
    },
    [routeType, btm, bf],
  );

  // One load per visit (the route remounts this screen for another activity), once the xref lists are in.
  useEffect(() => {
    if (openingId == null || !listsReady) return;
    let live = true;
    (atuId == null ? getNewActivity(openingId) : getActivity(openingId, atuId))
      .then((s) => {
        if (live) show(s);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [openingId, atuId, listsReady, show]);

  if (openingId == null) return null;

  const base = form.silvBaseCode;
  const view = display(isNew, base, type, activity?.plannedDate ?? '');
  const section = sectionOf(base);
  const permission = screen?.userPermission ?? false;
  const saveOn = !busy && saveEnabled(A.save) && permission;
  const deleteBase = activity != null && saveEnabled(A.delete) && permission;
  const deleteOn = !busy && deleteBase && !screen?.stockBlocksDelete && !gridBlocksDelete;
  const removeOn = !busy && saveEnabled(A.delete) && permission;
  const plannedOn = plannedFieldsEnabled(activity);
  const projectOn = screen?.projectIdEnabled ?? false;
  const listUrl = `/openings/${openingId}/activities`;

  const set = (patch: Partial<Act317Fields>) => setForm((f) => ({ ...f, ...patch }));

  /** filterOnBase: technique, method and fund are reset. */
  const setBase = (v: string) => {
    set({ silvBaseCode: v, silvTechniqueCode: '', silvMethodCode: '', silvFundSourceCode: '' });
    const g = [blankGridRow(v === 'DS' ? 'N' : 'Y')];
    setGrid(g);
    setGridBlocksDelete(false);
  };

  const run = async (call: () => Promise<void>) => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      await call();
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const doSave = () =>
    void run(async () => {
      const s = await saveActivity(openingId, atuId, {
        ...form,
        newActivityType: isNew ? type : '',
        keyCheck: keyCheck(),
        revisionCount: activity?.revisionCount ?? null,
        plantingStock:
          base === 'PL' || base === 'DS'
            ? grid.map((r) => ({
                silvTreeSpeciesCode: r.silvTreeSpeciesCode,
                numberPlanted: r.numberPlanted,
                plantedNoBeyondXferLimit: r.plantedNoBeyondXferLimit,
                climateBasedSeedXferInd: r.climateBasedSeedXferInd,
                sparRequestId: r.sparRequestId,
                seedlotNumber: r.seedlotNumber,
                bidPricePerTree: r.bidPricePerTree,
              }))
            : [],
      });
      await reload();
      const texts = s.messages.map((m) => m.text);
      if (isNew && s.activity) {
        setBaseline(form);
        setGridBaseline(grid);
        navigate(`${listUrl}/activity/${s.activity.activityTreatmentUnitId}`, {
          replace: true,
          state: { messages: texts },
        });
        return;
      }
      show(s);
      setMessages(texts);
    });

  const doDelete = async () => {
    if (!activity) return;
    setConfirm(null);
    await run(async () => {
      const d = await deleteActivity(openingId, activity.activityTreatmentUnitId, {
        keyCheck: keyCheck(),
        revisionCount: activity.revisionCount,
      });
      setBaseline(form);
      setGridBaseline(grid);
      await reload();
      d.messages.forEach((m) => notify({ kind: 'success', title: m.text, timeout: 5000 }));
      navigate(listUrl, { state: { messages: d.messages.map((m) => m.text) } });
    });
  };

  const doRemove = (index: number) => {
    setConfirm(null);
    const r = removeRow(grid, index);
    setGrid(r.rows);
    // The last row blanked re-enabled Delete in legacy; here only when the server rule allows it anyway.
    setGridBlocksDelete(r.blocksDelete);
  };

  const back = () => confirmDiscard(() => navigate(listUrl), FORM_ID);

  const text = (
    field: keyof Act317Fields,
    label: string,
    max: number,
    opts: { enabled?: boolean; size?: number } = {},
  ) => (
    <TextInput
      id={`act317-${field}`}
      labelText={label}
      maxLength={max}
      value={form[field]}
      disabled={opts.enabled === false}
      invalid={!!fieldError(failure, field)}
      invalidText={fieldError(failure, field)}
      onChange={(e) => set({ [field]: e.target.value })}
    />
  );

  const select = (
    field: keyof Act317Fields,
    label: string,
    options: Option[],
    onChange: (v: string) => void,
    enabled = true,
  ) => (
    <Select
      id={`act317-${field}`}
      labelText={label}
      value={form[field]}
      disabled={!enabled}
      invalid={!!fieldError(failure, field)}
      invalidText={fieldError(failure, field)}
      onChange={(e) => onChange(e.target.value)}
    >
      <SelectItem value="" text="" />
      {options.map((o) => (
        <SelectItem key={o.code} value={o.code} text={o.label} />
      ))}
    </Select>
  );

  const unit = form.silvBaseCode ? (activity?.silvActivityMeasurementCode ?? '') : '';
  const buttons = (
    <div className="results-form-actions">
      <Button
        kind="danger--tertiary"
        disabled={!deleteOn}
        onClick={() => setConfirm({ kind: 'delete' })}
      >
        Delete
      </Button>
      <Button kind="primary" disabled={!saveOn} onClick={() => doSave()}>
        Save
      </Button>
    </div>
  );

  const objective = (
    field: 'silvObjectiveCode1' | 'silvObjectiveCode2' | 'silvObjectiveCode3',
    n: number,
  ) => (
    <div className="results-field-with-lookup act317__objective">
      {text(field, `Objective ${n}`, 3)}
      <ObjectiveLookup
        baseCode={base}
        label={`Search for objective ${n}`}
        onSelect={(row) => set({ [field]: row.silvObjectiveCode })}
      />
    </div>
  );

  const specs = (title: string, children: ReactNode) => (
    <fieldset className="act317__section">
      <legend className="results-section__subtitle">{title}</legend>
      <div className="results-form-grid">{children}</div>
    </fieldset>
  );

  const sectionBody = (): ReactNode => {
    switch (section) {
      case 'JS':
        return view.hidePlanned
          ? null
          : specs(
              'Spacing Specifications',
              <>
                {text('interTreeTargetDistance', 'Target Inter-tree Distance(m)', 4)}
                {text('interTreeVariation', 'Allowable Variation in Inter-tree Distance(m)', 4)}
                {text('maxTreesPerPlot', 'Allowable Trees Per Plot', 2)}
                {text('maxTreesPerHa', 'Per Ha', 4)}
              </>,
            );
      case 'PR':
        return view.hidePlanned
          ? null
          : specs(
              'Pruning Specifications',
              <>
                {text('totalStemsPerHa', 'Total Stems per Ha', 4)}
                {text('stemsToPrune', 'Stems per Ha to Prune', 4)}
                {text('interTreeTargetDistance', 'Target Inter-tree Distance(m)', 4)}
                {text('interTreeMinDistance', 'Minimum Inter-tree Distance', 4)}
                {text('pruneHeight', 'Height Above Ground(m)', 4)}
                {text('pruningMinCrownPct', 'Minimum % Live Crown', 3)}
              </>,
            );
      case 'SP':
        return view.hidePlanned
          ? null
          : specs(
              'Site Prep Specifications',
              text('targetPreparedSpots', 'Target Prepared Spot Per Ha', 4),
            );
      case 'SU':
        return specs(
          'Surveys Specifications',
          <>
            {text('surveyNumPlots', 'No. of Plots', 4)}
            {!view.hidePlanned && text('surveyMinPlotsPerStratum', 'Min. Plots per Stratum', 2)}
          </>,
        );
      case 'PL':
      case 'DS':
        return (
          <>
            {specs(
              'Planting Specifications',
              <>
                <ReadOnlyField label="Total Planted">{activity?.actPlantedNum ?? ''}</ReadOnlyField>
                {section === 'PL' && !view.hidePlanned && (
                  <>
                    {text('interTreeTargetDistance', 'Inter-tree Spacing', 4)}
                    {text('interTreeMinDistance', 'Min. Accept. Inter-tree Spacing', 4)}
                    {text('minAcceptableDensity', 'Min. Accept. Density', 4)}
                  </>
                )}
              </>,
            )}
            <PlantingStockGrid
              base={section}
              rows={grid}
              species={speciesList.entries}
              hidePlanned={view.hidePlanned}
              removeEnabled={removeOn}
              addEnabled={saveOn}
              onChange={(i, row) => setGrid((g) => g.map((r, j) => (j === i ? row : r)))}
              onRemove={(index) => setConfirm({ kind: 'remove', index })}
              onAdd={() => {
                setGrid((g) => [...g, blankGridRow('Y')]);
                setGridBlocksDelete(true);
              }}
            />
          </>
        );
      default:
        return null;
    }
  };

  const comments =
    activity?.revisionCount != null ? (
      <Link
        to={`${listUrl}/activity/${activity.activityTreatmentUnitId}/comments`}
        onClick={(e) => {
          e.preventDefault();
          const to = `${listUrl}/activity/${activity.activityTreatmentUnitId}/comments`;
          confirmDiscard(() => navigate(to), FORM_ID);
        }}
      >
        {activity.commentsInd === 'Y' ? 'Yes' : 'No'}
      </Link>
    ) : (
      <span>{activity?.commentsInd === 'Y' ? 'Yes' : 'No'}</span>
    );

  return (
    <section className="results-section act317">
      <div className="results-section__header">
        <h2 className="results-section__title">
          Maintain Activity Detail{pageTitle(activity?.resultsInd ?? '')}
        </h2>
        <div className="results-section__actions">
          <Button kind="secondary" size="md" onClick={back}>
            Back
          </Button>
        </div>
      </div>
      {messages.map((m) => (
        <InlineNotification key={m} kind="success" lowContrast hideCloseButton title={m} />
      ))}
      <RuleErrorNotification failure={failure} />
      {loading ? (
        <SkeletonText paragraph lineCount={6} />
      ) : (
        screen && (
          <>
            {view.selection && (
              <RadioButtonGroup
                name="act317-type"
                legendText="Activity Status"
                valueSelected={type}
                onChange={(v) => {
                  setType(v as ActivityType);
                  set({ newActivityType: String(v) });
                }}
              >
                <RadioButton id="act317-type-complete" labelText="Complete" value="COMPLETE" />
                <RadioButton id="act317-type-planned" labelText="Planned" value="PLANNED" />
              </RadioButtonGroup>
            )}
            {view.entry && (
              <form
                className="act317__form"
                aria-label="Activity"
                onSubmit={(e) => e.preventDefault()}
              >
                <div className="results-form-grid">
                  <ReadOnlyField label="ATU ID">
                    {activity?.activityTreatmentUnitId ?? ''}
                  </ReadOnlyField>
                  {text('licenseeId', 'Licensee Activity ID', 30)}
                  {select(
                    'silvBaseCode',
                    'Activity Base',
                    baseOptions(btm),
                    setBase,
                    baseEnabled(base),
                  )}
                  {select('silvTechniqueCode', 'Technique', techniqueOptions(btm, base), (v) =>
                    set({ silvTechniqueCode: v, silvMethodCode: '' }),
                  )}
                  <div className="results-field-with-lookup">
                    {select(
                      'silvMethodCode',
                      'Method',
                      methodOptions(btm, base, form.silvTechniqueCode),
                      (v) => set({ silvMethodCode: v }),
                    )}
                    <ActivityCodeLookup
                      label="Search Method"
                      disabled={!can(A.searchMethod)}
                      onSelect={(row) => setForm((f) => applyActivityCode(f, row))}
                    />
                  </div>
                  {objective('silvObjectiveCode1', 1)}
                  {objective('silvObjectiveCode2', 2)}
                  {objective('silvObjectiveCode3', 3)}
                  {select('silvFundSourceCode', 'Funding Source', fundOptions(bf, base), (v) =>
                    set({ silvFundSourceCode: v }),
                  )}
                </div>
                {!view.hidePlanned && (
                  <div className="results-form-grid" data-testid="act317-planned">
                    {text('plannedDate', 'Planned Date (YYYY-MM-DD)', 10, { enabled: plannedOn })}
                    <div className="results-field-with-lookup">
                      {text('plannedTreatmentAmount', 'Planned Amount', 12, { enabled: plannedOn })}
                      <span className="act317__unit">{unit}</span>
                    </div>
                    {text('plannedTreatmentCost', 'Planned Costs ($)', 9, { enabled: plannedOn })}
                  </div>
                )}
                {!view.hideComplete && (
                  <div className="results-form-grid" data-testid="act317-complete">
                    {text('completionDate', 'Completion Date (YYYY-MM-DD)', 10)}
                    <div className="results-field-with-lookup">
                      {text('treatmentAmount', 'Treated Amount', 12)}
                      <span className="act317__unit">{unit}</span>
                    </div>
                    {text('actualTreatmentCost', 'Actual Cost ($)', 9)}
                  </div>
                )}
                <div className="results-form-grid">
                  {text('fiaProjectId', 'Inter-agency No', 10)}
                  <div className="results-field-with-lookup">
                    {text('projectId', 'Project Id', 13, { enabled: projectOn })}
                    <ProjectLookupModal
                      silvBaseCode={base}
                      projectId={form.projectId}
                      disabled={!projectOn || !can(A317_SEARCH_PROJECT)}
                      onSelect={(row) => set({ projectId: row.projectId })}
                    />
                  </div>
                  <ReadOnlyField label="Comments">
                    {can(A.seeComments) ? (
                      comments
                    ) : (
                      <span>{activity?.commentsInd === 'Y' ? 'Yes' : 'No'}</span>
                    )}
                  </ReadOnlyField>
                  <ReadOnlyField label="Map">
                    {/* "Y" links to the RESULTS337 live activity map. */}
                    {atuId != null && activity?.spatialInd === 'Y' && can(A337) ? (
                      <Link to={activityMapPath(openingId, atuId)}>Y</Link>
                    ) : (
                      <span>{activity?.spatialInd ?? ''}</span>
                    )}
                  </ReadOnlyField>
                </div>
                {sectionBody()}
                {buttons}
              </form>
            )}
          </>
        )
      )}
      {confirm && (
        <ConfirmationModal
          open
          heading={confirm.kind === 'delete' ? 'Delete activity' : 'Remove planting stock row'}
          danger={confirm.kind === 'delete'}
          confirmLabel={confirm.kind === 'delete' ? 'Delete' : 'Remove'}
          onClose={() => setConfirm(null)}
          onConfirm={() => (confirm.kind === 'delete' ? doDelete() : doRemove(confirm.index))}
        >
          <span className="act317__confirm">
            {confirm.kind === 'delete' ? CONFIRM_DELETE : CONFIRM_REMOVE}
          </span>
        </ConfirmationModal>
      )}
    </section>
  );
};

export default ActivityEditScreen;
