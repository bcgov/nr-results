import {
  Button,
  Checkbox,
  InlineNotification,
  Link as CarbonLink,
  Select,
  SelectItem,
  SkeletonText,
  TextInput,
} from '@carbon/react';
import { useEffect, useMemo, useState, type FC } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SilvSystemLookup from '@/components/search/SilvSystemLookup';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { A337, activityMapPath } from '@/pages/maps/mapPaths';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';

import {
  A316_DELETE,
  A316_SAVE,
  A316_SEARCH_SYSTEM,
  A316_SEE_COMMENTS,
  CONFIRM_DELETE,
  DELETE_SUCCESS,
  SAVE_SUCCESS,
} from './activityButtons';
import {
  deleteDisturbance,
  getDisturbance,
  newDisturbance,
  saveDisturbance,
  type Disturbance,
  type DisturbanceFields,
} from './disturbanceApi';
import { phaseOptions, systemOptions, variantOptions, type Option } from './silvSystemFilter';
import './Activities.scss';

/** Dirty-form id (legacy multiformSaveCheck). */
export const FORM_ID = 'disturbance-316';

const fieldsOf = (d: Disturbance): DisturbanceFields => ({
  activityLicenseeId: d.activityLicenseeId,
  silvSystemCode: d.silvSystemCode,
  silvSystemVariantCode: d.silvSystemVariantCode,
  silvCutPhaseCode: d.silvCutPhaseCode,
  disturbanceStartDate: d.disturbanceStartDate,
  atuCompletionDate: d.atuCompletionDate,
  treatmentAmount: d.treatmentAmount,
  drForestFileId: d.drForestFileId,
  drCuttingPermitId: d.drCuttingPermitId,
  drCutBlockId: d.drCutBlockId,
  disturbanceCode: d.disturbanceCode,
  disturbanceCompletedInd: d.disturbanceCompletedInd === 'Y' ? 'Y' : 'N',
});

const same = (a: DisturbanceFields, b: DisturbanceFields) =>
  (Object.keys(a) as (keyof DisturbanceFields)[]).every((k) => a[k] === b[k]);

/** A loaded value that the filtered list lacks still shows (legacy selectValue kept the bean's value). */
const withCurrent = (options: Option[], value: string): Option[] =>
  value && !options.some((o) => o.value === value)
    ? [{ value, label: value }, ...options]
    : options;

/**
 * RESULTS316 Disturbance Results (legacy results316DisturbRslts.jsp): view, add, change and delete one base DN
 * activity. Save is enabled for a loaded opening and `/Save` (getSaveEnabled); Delete when the record exists and
 * `/Delete`. Legacy had no status lock on this screen.
 */
const DisturbanceBody: FC<{ openingId: number; atuId: number | null }> = ({ openingId, atuId }) => {
  const { saveEnabled, keyCheck, reload } = useOpening();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const location = useLocation();
  const arrived = (location.state as { message?: string } | null)?.message;
  const listPath = `/openings/${openingId}/activities`;

  const systems = useCodeList('results.lookup.silvSystemCodes');
  const xref = useCodeList('results.lookup.silvSysVarPhaseXref');
  const codes = useCodeList('results.lookup.disturbanceCodes');

  const [data, setData] = useState<Disturbance | null>(null);
  const [baseline, setBaseline] = useState<DisturbanceFields | null>(null);
  const [form, setForm] = useState<DisturbanceFields | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [success, setSuccess] = useState<string | null>(arrived ?? null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);

  useEffect(() => {
    let live = true;
    (atuId == null ? newDisturbance(openingId) : getDisturbance(openingId, atuId))
      .then((d) => {
        if (!live) return;
        setData(d);
        setBaseline(fieldsOf(d));
        setForm(fieldsOf(d));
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
  }, [openingId, atuId]);

  useDirtyForm(FORM_ID, form != null && baseline != null && !same(form, baseline));

  const systemOpts = useMemo(
    () => systemOptions(systems.entries, xref.entries),
    [systems.entries, xref.entries],
  );

  if (loading) return <SkeletonText paragraph lineCount={6} />;
  if (!data || !form) return <RuleErrorNotification failure={failure} />;

  const set = (field: keyof DisturbanceFields) => (value: string) =>
    setForm((f) => (f ? { ...f, [field]: value } : f));
  const err = (field: string) => fieldError(failure, field);

  const variantOpts = withCurrent(
    variantOptions(xref.entries, form.silvSystemCode),
    form.silvSystemVariantCode,
  );
  const phaseOpts = withCurrent(
    phaseOptions(xref.entries, form.silvSystemCode, form.silvSystemVariantCode),
    form.silvCutPhaseCode,
  );
  const exists = data.revisionCount != null;
  const canSave = saveEnabled(A316_SAVE) && !busy;
  const canDelete = exists && saveEnabled(A316_DELETE) && !busy;
  // Legacy getDistCompleteIsDisabled: no end date and not already complete (evaluated on the current values).
  const completeDisabled = !form.atuCompletionDate && form.disturbanceCompletedInd !== 'Y';

  const save = async () => {
    setBusy(true);
    setFailure(null);
    setSuccess(null);
    try {
      const next = await saveDisturbance(openingId, data.activityTreatmentUnitId, {
        ...form,
        keyCheck: keyCheck(),
        revisionCount: data.revisionCount,
        openingRevisionCount: data.openingRevisionCount,
      });
      await reload();
      if (data.activityTreatmentUnitId == null && next.activityTreatmentUnitId != null) {
        setBaseline(form);
        navigate(`${listPath}/disturbance/${next.activityTreatmentUnitId}`, {
          replace: true,
          state: { message: SAVE_SUCCESS },
        });
        return;
      }
      setData(next);
      setBaseline(fieldsOf(next));
      setForm(fieldsOf(next));
      setSuccess(SAVE_SUCCESS);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    if (data.activityTreatmentUnitId == null) return;
    setFailure(null);
    setSuccess(null);
    try {
      await deleteDisturbance(openingId, data.activityTreatmentUnitId, {
        keyCheck: keyCheck(),
        revisionCount: data.revisionCount,
        openingRevisionCount: data.openingRevisionCount,
      });
      await reload();
      setBaseline(form);
      navigate(listPath, { state: { message: DELETE_SUCCESS } });
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  const commentsText = data.commentsInd === 'Y' ? 'Yes' : 'No';

  return (
    <section className="results-section disturbance">
      <div className="results-section__header">
        <h2 className="results-section__title">Disturbance Results</h2>
        <div className="results-section__actions">
          <Button kind="ghost" size="sm" onClick={() => navigate(listPath)}>
            Back
          </Button>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {success && <InlineNotification kind="success" lowContrast hideCloseButton title={success} />}
      {data.notFoundWarning && (
        // Legacy results.web.warning.disturb.notfound ("No disturbance result records found.").
        <NoRecords
          compact
          title="No disturbance results found"
          body="No disturbance result has been recorded for this activity yet."
        />
      )}

      <form
        className="disturbance__form"
        aria-label="Disturbance"
        onSubmit={(e) => {
          e.preventDefault();
          confirmDiscard(() => void save(), FORM_ID);
        }}
      >
        <div className="results-form-grid">
          <ReadOnlyField label="ATU ID" data-testid="atu-id">
            {data.activityTreatmentUnitId ?? ''}
          </ReadOnlyField>
          <TextInput
            id="dist-licensee"
            labelText="Licensee Activity ID"
            maxLength={30}
            value={form.activityLicenseeId}
            onChange={(e) => set('activityLicenseeId')(e.target.value)}
          />
          <ReadOnlyField label="Actual Base Activity">{data.silvBaseCodeDesc}</ReadOnlyField>
          <Select
            id="dist-system"
            labelText="Silviculture Systems - System"
            value={form.silvSystemCode}
            invalid={!!err('silvSystemCode')}
            invalidText={err('silvSystemCode')}
            onChange={(e) =>
              setForm((f) =>
                f
                  ? {
                      ...f,
                      silvSystemCode: e.target.value,
                      silvSystemVariantCode: '',
                      silvCutPhaseCode: '',
                    }
                  : f,
              )
            }
          >
            <SelectItem value="" text="" />
            {withCurrent(systemOpts, form.silvSystemCode).map((o) => (
              <SelectItem key={o.value} value={o.value} text={o.label} />
            ))}
          </Select>
          <Select
            id="dist-variant"
            labelText="Variant"
            value={form.silvSystemVariantCode}
            invalid={!!err('silvSystemVariantCode')}
            invalidText={err('silvSystemVariantCode')}
            onChange={(e) =>
              setForm((f) =>
                f ? { ...f, silvSystemVariantCode: e.target.value, silvCutPhaseCode: '' } : f,
              )
            }
          >
            <SelectItem value="" text="" />
            {variantOpts.map((o) => (
              <SelectItem key={o.value} value={o.value} text={o.label} />
            ))}
          </Select>
          <div className="results-field-with-lookup">
            <Select
              id="dist-phase"
              labelText="Cut Phase"
              value={form.silvCutPhaseCode}
              invalid={!!err('silvCutPhaseCode')}
              invalidText={err('silvCutPhaseCode')}
              onChange={(e) => set('silvCutPhaseCode')(e.target.value)}
            >
              <SelectItem value="" text="" />
              {phaseOpts.map((o) => (
                <SelectItem key={o.value} value={o.value} text={o.label} />
              ))}
            </Select>
            <SilvSystemLookup
              disabled={!can(A316_SEARCH_SYSTEM)}
              onSelect={(row) =>
                setForm((f) =>
                  f
                    ? {
                        ...f,
                        silvSystemCode: row.silvSystemCode,
                        silvSystemVariantCode: row.silvSystemVariantCode ?? '',
                        silvCutPhaseCode: row.silvCutPhaseCode,
                      }
                    : f,
                )
              }
            />
          </div>
          <TextInput
            id="dist-start"
            labelText="Disturbance Start Date (YYYY-MM-DD)"
            placeholder="YYYY-MM-DD"
            value={form.disturbanceStartDate}
            invalid={!!err('disturbanceStartDate')}
            invalidText={err('disturbanceStartDate')}
            onChange={(e) => set('disturbanceStartDate')(e.target.value)}
          />
          <TextInput
            id="dist-end"
            labelText="Disturbance End Date (YYYY-MM-DD)"
            placeholder="YYYY-MM-DD"
            value={form.atuCompletionDate}
            invalid={!!err('atuCompletionDate')}
            invalidText={err('atuCompletionDate')}
            onChange={(e) => set('atuCompletionDate')(e.target.value)}
          />
          <TextInput
            id="dist-area"
            labelText="Disturbance Area(ha)"
            maxLength={11}
            value={form.treatmentAmount}
            invalid={!!err('treatmentAmount')}
            invalidText={err('treatmentAmount')}
            onChange={(e) => set('treatmentAmount')(e.target.value)}
          />
          <TextInput
            id="dist-licence"
            labelText="Licence Number"
            maxLength={10}
            value={form.drForestFileId}
            invalid={!!err('drForestFileId')}
            invalidText={err('drForestFileId')}
            onChange={(e) => set('drForestFileId')(e.target.value)}
          />
          <Select
            id="dist-code"
            labelText="Disturbance Code"
            value={form.disturbanceCode}
            invalid={!!err('disturbanceCode')}
            invalidText={err('disturbanceCode')}
            onChange={(e) => set('disturbanceCode')(e.target.value)}
          >
            <SelectItem value="" text="" />
            {withCurrent(
              codes.entries.map((c) => ({ value: c.code, label: `${c.code} - ${c.description}` })),
              form.disturbanceCode,
            ).map((o) => (
              <SelectItem key={o.value} value={o.value} text={o.label} />
            ))}
          </Select>
          <TextInput
            id="dist-cp"
            labelText="Cutting Permit"
            maxLength={3}
            value={form.drCuttingPermitId}
            onChange={(e) => set('drCuttingPermitId')(e.target.value)}
          />
          <TextInput
            id="dist-block"
            labelText="Cut Block"
            maxLength={10}
            value={form.drCutBlockId}
            invalid={!!err('drCutBlockId')}
            invalidText={err('drCutBlockId')}
            onChange={(e) => set('drCutBlockId')(e.target.value)}
          />
          <Checkbox
            id="dist-complete"
            labelText="Disturbance Complete"
            checked={form.disturbanceCompletedInd === 'Y'}
            disabled={completeDisabled}
            onChange={(_, { checked }) => set('disturbanceCompletedInd')(checked ? 'Y' : 'N')}
          />
          <ReadOnlyField label="Comments">
            {exists && can(A316_SEE_COMMENTS) ? (
              <CarbonLink
                as={Link}
                to={`${listPath}/disturbance/${data.activityTreatmentUnitId}/comments`}
              >
                {commentsText}
              </CarbonLink>
            ) : (
              commentsText
            )}
          </ReadOnlyField>
          <ReadOnlyField label="Map">
            {/* "Y" links to the RESULTS337 live activity map. */}
            {data.mapImageInd === 'Y' && data.activityTreatmentUnitId != null && can(A337) ? (
              <CarbonLink as={Link} to={activityMapPath(openingId, data.activityTreatmentUnitId)}>
                {data.mapImageInd}
              </CarbonLink>
            ) : (
              data.mapImageInd
            )}
          </ReadOnlyField>
        </div>
        <div className="results-form-actions">
          <Button
            type="button"
            kind="danger--tertiary"
            disabled={!canDelete}
            onClick={() => setConfirming(true)}
          >
            Delete
          </Button>
          <Button type="submit" disabled={!canSave}>
            Save
          </Button>
        </div>
      </form>

      {confirming && (
        <ConfirmationModal
          open={confirming}
          onClose={() => setConfirming(false)}
          heading="Delete disturbance"
          confirmLabel="Delete"
          danger
          onConfirm={async () => {
            setConfirming(false);
            await remove();
          }}
        >
          {CONFIRM_DELETE}
        </ConfirmationModal>
      )}
    </section>
  );
};

/** Mounted at `disturbance/new` and `disturbance/:atuId` under the activities tab. */
const DisturbanceScreen: FC = () => {
  const { openingId } = useOpening();
  const { atuId } = useParams();
  if (openingId == null) return null;
  const id = atuId == null ? null : Number(atuId);
  if (id != null && !Number.isInteger(id)) return null;
  return (
    <DisturbanceBody key={`${openingId}|${atuId ?? 'new'}`} openingId={openingId} atuId={id} />
  );
};

export default DisturbanceScreen;
