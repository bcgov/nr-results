import {
  Button,
  InlineNotification,
  Select,
  SelectItem,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useMemo, useState, type FC } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';

import {
  baseOptions,
  methodOptions,
  objectiveOptions,
  parseTechMeth,
  techOptions,
  type Option,
} from './activityXref';
import {
  A531,
  copyRegime,
  deleteRegimeActivity,
  deleteRegimeFromDetails,
  getRegimeDetails,
  recalculatePlanDates,
  saveRegimeActivity,
  type ActivitySaveRequest,
  type RegimeActivity,
  type RegimeDetails,
} from './treatmentRegimeApi';
import './treatmentRegimes.scss';

export const SAVE = `${A531}/Save`;
export const CANCEL = `${A531}/Cancel`;
export const UPDATE = `${A531}/Update`;
export const REMOVE = `${A531}/Remove`;
export const DELETE = `${A531}/Delete`;
export const RECALCULATE = `${A531}/Date`;
export const COPY = `${A531}/Copy`;

/** Legacy texts, verbatim. */
export const SAVE_SUCCESS = 'Save successful.';
export const DELETE_SUCCESS = 'Delete successful.';
export const COPY_SUCCESS = 'Copy successful.';
export const RECALCULATED = 'Plan. Date(s) have been recalculated.';
export const CONFIRM_DELETE_REGIME = 'Do you wish to delete this treatment regime?';
export const CONFIRM_DELETE_ACTIVITY = 'Do you wish to delete this activity?';

const EMPTY_ACTIVITY: ActivitySaveRequest = {
  treatmentRegimeActivityId: null,
  revisionCount: null,
  activityStartOffsetYears: '',
  silvBaseCode: '',
  silvTechniqueCode: '',
  silvMethodCode: '',
  silvObjectiveCode1: '',
  silvObjectiveCode2: '',
  silvObjectiveCode3: '',
};

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

/** The legacy `TreatmentRegimeDetailsFieldManager.getObjectiveCodes_1_2_3`: the three joined with a space. */
export const objectives = (a: RegimeActivity) =>
  `${a.silvObjectiveCode1} ${a.silvObjectiveCode2} ${a.silvObjectiveCode3}`;

const CodeSelect: FC<{
  id: string;
  label: string;
  value: string;
  options: Option[];
  onChange: (v: string) => void;
  invalidText?: string;
  className?: string;
}> = ({ id, label, value, options, onChange, invalidText, className }) => (
  <Select
    id={id}
    className={className}
    labelText={label}
    value={value}
    onChange={(e) => onChange(e.target.value)}
    invalid={!!invalidText}
    invalidText={invalidText}
  >
    <SelectItem value="" text="" />
    {options
      .filter((o) => o.code !== '')
      .map((o) => (
        <SelectItem key={o.code} value={o.code} text={o.label || o.code} />
      ))}
  </Select>
);

/**
 * RESULTS531 Treatment Regime Details (legacy results531TreatmentRegimeDetails.jsp, docs/legacy/screens.md AD531).
 * Maintenance mode edits the regime's activities; copy mode (`?copyToOpening=<id>`) recalculates the planned dates
 * from the Over-ride Activation Date and copies the activities to the opening as planned activities.
 */
const TreatmentRegimeDetailsScreen: FC = () => {
  const { me, can } = useMe();
  const navigate = useNavigate();
  const regimeId = Number(useParams().regimeId);
  const [params] = useSearchParams();
  const copyTo = params.get('copyToOpening');
  const openingId = copyTo ? Number(copyTo) : null;
  const copyMode = openingId !== null;
  const back = copyTo ? `..?copyToOpening=${encodeURIComponent(copyTo)}` : '..';

  const xref = useCodeList('results.lookup.baseTechMethXref');
  const objXref = useCodeList('results.lookup.silvBaseObjectiveXref');
  const rows = useMemo(() => parseTechMeth(xref.entries), [xref.entries]);

  const [data, setData] = useState<RegimeDetails | null>(null);
  const [activity, setActivity] = useState<ActivitySaveRequest>(EMPTY_ACTIVITY);
  const [override, setOverride] = useState('');
  const [failure, setFailure] = useState<Error | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [confirm, setConfirm] = useState<'regime' | RegimeActivity | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    setFailure(null);
    try {
      const d = await getRegimeDetails(regimeId, openingId);
      setData(d);
      setOverride(d.overrideActivationDate);
    } catch (e) {
      setData(null);
      setFailure(toError(e));
    } finally {
      setLoading(false);
    }
  }, [regimeId, openingId]);

  useEffect(() => {
    void load();
  }, [load]);

  const run = async (fn: () => Promise<void>) => {
    setFailure(null);
    setMessage(null);
    setBusy(true);
    try {
      await fn();
    } catch (e) {
      setFailure(toError(e));
    } finally {
      setBusy(false);
    }
  };

  const loaded = data != null;
  const canMaintain = !!data?.canMaintain;
  const acts = data?.activities ?? [];
  const lastRecalculated = data?.overrideActivationDate ?? '';
  const set = (patch: Partial<ActivitySaveRequest>) => setActivity({ ...activity, ...patch });

  const saveActivity = () =>
    run(async () => {
      const d = await saveRegimeActivity(regimeId, activity);
      setData(d);
      setActivity(EMPTY_ACTIVITY);
      setMessage(SAVE_SUCCESS);
    });

  const recalculate = () =>
    run(async () => {
      const d = await recalculatePlanDates(regimeId, openingId, override, lastRecalculated);
      setData(d);
      setOverride(d.overrideActivationDate);
      setMessage(RECALCULATED);
    });

  const copy = () =>
    run(async () => {
      if (openingId === null) return;
      await copyRegime(openingId, regimeId, override, lastRecalculated);
      navigate(`/openings/${openingId}/activities`, { state: { message: COPY_SUCCESS } });
    });

  const deleteRegime = () =>
    run(async () => {
      if (!data) return;
      await deleteRegimeFromDetails(regimeId, data.revisionCount);
      navigate(back, { state: { message: DELETE_SUCCESS, orgUnitNo: data.orgUnitNo } });
    });

  const removeActivity = (a: RegimeActivity) =>
    run(async () => {
      const d = await deleteRegimeActivity(regimeId, a.treatmentRegimeActivityId, a.revisionCount);
      setData(d);
      setMessage(DELETE_SUCCESS);
    });

  const header: [string, string][] = data
    ? [
        ['Org Unit', data.orgUnitDesc],
        ['Opening ID', data.openingId == null ? '' : String(data.openingId)],
        ['Regime ID', String(data.treatmentRegimeId)],
        ['Disturbance Start Date', data.disturbanceStartDate],
        ['Regime Name', data.treatmentRegimeName],
        ['Disturbance Completion Date', data.disturbanceCompletionDate],
        ['BGC Zone', data.bgcZoneCode],
        ['Subzone', data.bgcSubzoneCode],
        ['Variant', data.bgcVariant],
        ['Phase', data.bgcPhase],
        ['Site Series', data.becSiteSeriesCd],
        ['Site Series Phase', data.becSiteSeriesPhaseCd],
        ['Seral', data.becSeral],
      ]
    : [];

  return (
    <div className="results-search-page treatment-regimes">
      <div className="results-search__header">
        <div>
          <h1>Treatment Regime Details</h1>
          <p className="results-search__subtitle">
            {copyMode
              ? `Copy the regime's activities to opening ${copyTo} as planned activities.`
              : 'Activities of a treatment regime.'}
          </p>
        </div>
        <Button kind="ghost" size="md" onClick={() => navigate(back)}>
          Back
        </Button>
      </div>

      <RuleErrorNotification failure={failure} />
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}

      {loading ? (
        <SkeletonText paragraph lineCount={4} />
      ) : (
        <>
          <section className="results-section" aria-labelledby="tr531-regime-title">
            <div className="results-section__header">
              <h2 className="results-section__title" id="tr531-regime-title">
                Treatment Regime
              </h2>
              <div className="results-section__actions">
                <Button
                  size="md"
                  kind="danger--tertiary"
                  disabled={!(can(DELETE) && canMaintain && loaded && acts.length === 0) || busy}
                  onClick={() => setConfirm('regime')}
                >
                  Delete
                </Button>
              </div>
            </div>
            <div className="results-form-grid">
              {header.map(([k, v]) => (
                <ReadOnlyField key={k} label={k} compact>
                  {v}
                </ReadOnlyField>
              ))}
            </div>
          </section>

          <section className="results-section" aria-labelledby="tr531-activities-title">
            <div className="results-section__header">
              <h2 className="results-section__title" id="tr531-activities-title">
                Regime Activities
              </h2>
            </div>

            {!copyMode && (
              <form
                className="results-criteria"
                aria-label="Regime activity"
                onSubmit={(e) => {
                  e.preventDefault();
                  void saveActivity();
                }}
              >
                <div className="results-form-grid">
                  <TextInput
                    id="tr531-offset"
                    labelText="Offset"
                    maxLength={2}
                    value={activity.activityStartOffsetYears}
                    invalid={!!fieldError(failure, 'activityStartOffsetYears')}
                    invalidText={fieldError(failure, 'activityStartOffsetYears')}
                    onChange={(e) => set({ activityStartOffsetYears: e.target.value })}
                  />
                  <CodeSelect
                    id="tr531-base"
                    label="Base"
                    value={activity.silvBaseCode}
                    options={baseOptions(rows)}
                    invalidText={fieldError(failure, 'silvBaseCode')}
                    // filterOnBase: the dependent lists are cleared.
                    onChange={(v) =>
                      set({
                        silvBaseCode: v,
                        silvTechniqueCode: '',
                        silvMethodCode: '',
                        silvObjectiveCode1: '',
                        silvObjectiveCode2: '',
                        silvObjectiveCode3: '',
                      })
                    }
                  />
                  <CodeSelect
                    id="tr531-tech"
                    label="Tech"
                    value={activity.silvTechniqueCode}
                    options={techOptions(rows, activity.silvBaseCode)}
                    invalidText={fieldError(failure, 'silvTechniqueCode')}
                    onChange={(v) => set({ silvTechniqueCode: v, silvMethodCode: '' })}
                  />
                  <CodeSelect
                    id="tr531-method"
                    label="Method"
                    value={activity.silvMethodCode}
                    options={methodOptions(rows, activity.silvBaseCode, activity.silvTechniqueCode)}
                    invalidText={fieldError(failure, 'silvMethodCode')}
                    onChange={(v) => set({ silvMethodCode: v })}
                  />
                  {(
                    ['silvObjectiveCode1', 'silvObjectiveCode2', 'silvObjectiveCode3'] as const
                  ).map((k, i) => (
                    <CodeSelect
                      key={k}
                      id={`tr531-${k}`}
                      className={i === 0 ? 'results-form-grid__row-start' : undefined}
                      label={`Objective ${i + 1}`}
                      value={activity[k]}
                      options={objectiveOptions(objXref.entries, activity.silvBaseCode)}
                      invalidText={fieldError(failure, k)}
                      onChange={(v) => set({ [k]: v })}
                    />
                  ))}
                </div>
                <div className="results-form-actions">
                  <Button
                    type="button"
                    size="md"
                    kind="secondary"
                    disabled={!me?.ministry}
                    onClick={() => {
                      setFailure(null);
                      setActivity(EMPTY_ACTIVITY);
                    }}
                  >
                    Cancel
                  </Button>
                  <Button
                    type="submit"
                    size="md"
                    disabled={!(can(SAVE) && canMaintain && loaded) || busy}
                  >
                    Save
                  </Button>
                </div>
              </form>
            )}

            {copyMode && (
              <div className="results-criteria">
                <div className="results-form-grid">
                  <div className="results-field-with-lookup results-form-grid__wide">
                    <TextInput
                      id="tr531-override"
                      labelText="Over-ride Activation Date (YYYY-MM-DD)"
                      placeholder="YYYY-MM-DD"
                      maxLength={10}
                      value={override}
                      onChange={(e) => setOverride(e.target.value)}
                      invalid={!!fieldError(failure, 'overrideActivationDate')}
                      invalidText={fieldError(failure, 'overrideActivationDate')}
                    />
                    <Button
                      size="md"
                      kind="secondary"
                      disabled={!(can(RECALCULATE) && loaded && acts.length > 0) || busy}
                      onClick={() => void recalculate()}
                    >
                      Recalculate Plan. Date
                    </Button>
                  </div>
                </div>
                <div className="results-form-actions">
                  <Button
                    size="md"
                    disabled={
                      !(can(COPY) && loaded && acts.some((a) => a.plannedDate !== '')) || busy
                    }
                    onClick={() => void copy()}
                  >
                    Copy Regime Activities
                  </Button>
                </div>
              </div>
            )}

            {loaded && acts.length === 0 && (
              // Legacy "No records found." for a regime without activities.
              <NoRecords compact body="This treatment regime has no activities yet." />
            )}
            {acts.length > 0 && (
              <div className="treatment-regimes__table-wrap">
                <Table size="md" aria-label="Regime activities">
                  <TableHead>
                    <TableRow>
                      {[
                        'Offset',
                        'Base',
                        'Tech',
                        'Method',
                        'Objective',
                        'Plan. Date',
                        'Unit Cost',
                      ].map((h) => (
                        <TableHeader key={h}>{h}</TableHeader>
                      ))}
                      {!copyMode && (
                        <TableHeader>
                          <span className="cds--visually-hidden">Actions</span>
                        </TableHeader>
                      )}
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {acts.map((a) => (
                      <TableRow key={a.treatmentRegimeActivityId}>
                        <TableCell>{a.activityStartOffsetYears ?? ''}</TableCell>
                        <TableCell>{a.silvBaseCode}</TableCell>
                        <TableCell>{a.silvTechniqueCode}</TableCell>
                        <TableCell>{a.silvMethodCode}</TableCell>
                        <TableCell>{objectives(a)}</TableCell>
                        <TableCell>{a.plannedDate}</TableCell>
                        <TableCell className="treatment-regimes__numeric">
                          {a.estimatedUnitCost}
                        </TableCell>
                        {!copyMode && (
                          <TableCell>
                            <div className="treatment-regimes__row-actions">
                              <Button
                                size="sm"
                                kind="ghost"
                                disabled={!(can(UPDATE) && canMaintain)}
                                onClick={() => {
                                  setFailure(null);
                                  setActivity({
                                    treatmentRegimeActivityId: a.treatmentRegimeActivityId,
                                    revisionCount: a.revisionCount,
                                    activityStartOffsetYears:
                                      a.activityStartOffsetYears == null
                                        ? ''
                                        : String(a.activityStartOffsetYears),
                                    silvBaseCode: a.silvBaseCode,
                                    silvTechniqueCode: a.silvTechniqueCode,
                                    silvMethodCode: a.silvMethodCode,
                                    silvObjectiveCode1: a.silvObjectiveCode1,
                                    silvObjectiveCode2: a.silvObjectiveCode2,
                                    silvObjectiveCode3: a.silvObjectiveCode3,
                                  });
                                }}
                              >
                                Update
                              </Button>
                              <Button
                                size="sm"
                                kind="ghost"
                                disabled={!(can(REMOVE) && canMaintain) || busy}
                                onClick={() => setConfirm(a)}
                              >
                                Delete
                              </Button>
                            </div>
                          </TableCell>
                        )}
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </div>
            )}
          </section>
        </>
      )}

      {confirm != null && (
        <ConfirmationModal
          open
          onClose={() => setConfirm(null)}
          heading={confirm === 'regime' ? 'Delete treatment regime' : 'Delete activity'}
          confirmLabel="Delete"
          danger
          onConfirm={async () => {
            const c = confirm;
            setConfirm(null);
            if (c === 'regime') await deleteRegime();
            else await removeActivity(c);
          }}
        >
          {confirm === 'regime' ? CONFIRM_DELETE_REGIME : CONFIRM_DELETE_ACTIVITY}
        </ConfirmationModal>
      )}
    </div>
  );
};

export default TreatmentRegimeDetailsScreen;
