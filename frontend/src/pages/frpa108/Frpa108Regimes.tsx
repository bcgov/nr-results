import {
  Button,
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
} from '@carbon/react';
import { useMemo, useState, type FC } from 'react';

import ActivityCodeLookup from '@/components/search/ActivityCodeLookup';
import { DestructiveModal } from '@/components/core/DestructiveModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import {
  baseOptions,
  fundOptions,
  methodOptions,
  parseXref,
  techniqueOptions,
} from '@/pages/opening/activities/edit/act317Rules';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

import {
  deleteRegime,
  saveRegime,
  type Application,
  type Frpa108View,
  type Regime,
} from './frpa108Api';
import {
  A,
  applyActivityCode,
  CONFIRM_DELETE,
  EMPTY_REGIME,
  regimeDirty,
  regimeFormOf,
  regimeRequest,
  SAVE_FIRST,
  type RegimeForm,
} from './frpa108Rules';

const FORM_ID = 'frpa108-regime';

/**
 * The planned activity regime of RESULTS108: the editor (`resultsTags:silvBaseTechMethFundFilter` Base /
 * Technique / Method / Funding Source, the SIL67 lookup, Area, Cost, Licensee ID; Save Activity / Cancel) and the
 * grid with Update / Delete. Enable rules: Save Activity / Cancel = `getSaveActivityIsEnabled`, row Update /
 * Delete = `getSaveIsEnabled` (from the server's `buttons`), each also with its WebADE action.
 */
const Frpa108Regimes: FC<{
  openingId: number;
  view: Frpa108View;
  application: Application | null;
  keyCheck: () => TombstoneKeyCheck | null;
  onView: (v: Frpa108View) => void;
  onFailure: (e: unknown) => void;
}> = ({ openingId, view, application, keyCheck, onView, onFailure }) => {
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const btm = useCodeList('results.lookup.baseTechMethXref');
  const bf = useCodeList('results.lookup.baseFundXref');
  const btmRows = useMemo(() => parseXref(btm.entries), [btm.entries]);
  const bfRows = useMemo(() => parseXref(bf.entries), [bf.entries]);
  const [form, setForm] = useState<RegimeForm>(EMPTY_REGIME);
  const [busy, setBusy] = useState(false);
  const [deleting, setDeleting] = useState<Regime | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  useDirtyForm(FORM_ID, regimeDirty(form));

  const editable = view.buttons.saveActivity;
  const rowEditable = view.buttons.save && !!application;
  const set = (patch: Partial<RegimeForm>) => setForm((f) => ({ ...f, ...patch }));
  const fail = (e: unknown) => {
    setFailure(e instanceof Error ? e : new Error(String(e)));
    onFailure(e);
  };

  const save = () =>
    confirmDiscard(() => {
      if (!application) return;
      setBusy(true);
      setFailure(null);
      saveRegime(openingId, application.applicationId, regimeRequest(form, keyCheck()))
        .then((v) => {
          setForm(EMPTY_REGIME);
          onView(v);
        })
        .catch(fail)
        .finally(() => setBusy(false));
    }, FORM_ID);

  const remove = () => {
    if (!application || !deleting) return;
    setBusy(true);
    deleteRegime(openingId, application.applicationId, deleting, keyCheck())
      .then((v) => {
        setForm(EMPTY_REGIME);
        onView(v);
      })
      .catch(fail)
      .finally(() => {
        setBusy(false);
        setDeleting(null);
      });
  };

  const options = (list: { code: string; label: string }[], value: string) => {
    const known = list.some((o) => o.code === value);
    return (
      <>
        <SelectItem value="" text="" />
        {!known && value !== '' && <SelectItem value={value} text={value} />}
        {list.map((o) => (
          <SelectItem key={o.code} value={o.code} text={o.label} />
        ))}
      </>
    );
  };

  return (
    <section className="results-section" aria-labelledby="frpa108-regime-title">
      <div className="results-section__header">
        <h2 id="frpa108-regime-title" className="results-section__title">
          Planned Activity Regime
        </h2>
      </div>
      {!application && <p className="frpa108-warning">{SAVE_FIRST}</p>}
      <div className="results-form-grid">
        <Select
          id="frpa108-base"
          labelText="Activity Base"
          value={form.silvBaseCode}
          disabled={!editable}
          invalid={!!fieldError(failure, 'silvBaseCode')}
          invalidText={fieldError(failure, 'silvBaseCode')}
          onChange={(e) =>
            set({
              silvBaseCode: e.target.value,
              silvTechniqueCode: '',
              silvMethodCode: '',
              silvFundSourceCode: '',
            })
          }
        >
          {options(baseOptions(btmRows), form.silvBaseCode)}
        </Select>
        <Select
          id="frpa108-technique"
          labelText="Technique"
          value={form.silvTechniqueCode}
          disabled={!editable}
          onChange={(e) => set({ silvTechniqueCode: e.target.value, silvMethodCode: '' })}
        >
          {options(techniqueOptions(btmRows, form.silvBaseCode), form.silvTechniqueCode)}
        </Select>
        <div className="results-field-with-lookup">
          <Select
            id="frpa108-method"
            labelText="Method"
            value={form.silvMethodCode}
            disabled={!editable}
            onChange={(e) => set({ silvMethodCode: e.target.value })}
          >
            {options(
              methodOptions(btmRows, form.silvBaseCode, form.silvTechniqueCode),
              form.silvMethodCode,
            )}
          </Select>
          {can(A.searchMethod) && (
            <ActivityCodeLookup
              disabled={!editable}
              onSelect={(row) => setForm((f) => applyActivityCode(f, row))}
            />
          )}
        </div>
        <Select
          id="frpa108-fund"
          labelText="Funding Source"
          value={form.silvFundSourceCode}
          disabled={!editable}
          invalid={!!fieldError(failure, 'silvFundSourceCode')}
          invalidText={fieldError(failure, 'silvFundSourceCode')}
          onChange={(e) => set({ silvFundSourceCode: e.target.value })}
        >
          {options(fundOptions(bfRows, form.silvBaseCode), form.silvFundSourceCode)}
        </Select>
        <TextInput
          id="frpa108-area"
          labelText="Area (ha)"
          maxLength={11}
          value={form.treatmentAmount}
          disabled={!editable}
          invalid={!!fieldError(failure, 'treatmentAmount')}
          invalidText={fieldError(failure, 'treatmentAmount')}
          onChange={(e) => set({ treatmentAmount: e.target.value })}
        />
        <TextInput
          id="frpa108-cost"
          labelText="Cost ($)"
          maxLength={8}
          value={form.fundingCost}
          disabled={!editable}
          invalid={!!fieldError(failure, 'fundingCost')}
          invalidText={fieldError(failure, 'fundingCost')}
          onChange={(e) => set({ fundingCost: e.target.value })}
        />
        <TextInput
          id="frpa108-licensee"
          labelText="Licensee ID"
          maxLength={30}
          value={form.activityLicenseeId}
          disabled={!editable}
          onChange={(e) => set({ activityLicenseeId: e.target.value })}
        />
      </div>
      <div className="results-form-actions">
        <Button size="md" disabled={!editable || !can(A.saveActivity) || busy} onClick={save}>
          Save Activity
        </Button>
        <Button
          size="md"
          kind="secondary"
          disabled={!editable || !can(A.cancel)}
          onClick={() => {
            setForm(EMPTY_REGIME);
            setFailure(null);
          }}
        >
          Cancel
        </Button>
      </div>

      {(!application || application.regimes.length === 0) && (
        <NoRecords compact body="No activities have been planned for this application yet." />
      )}
      {application && application.regimes.length > 0 && (
        <div className="frpa108-table">
          <TableContainer>
            <Table size="sm" aria-label="Planned activity regime">
              <TableHead>
                <TableRow>
                  <TableHeader>Base</TableHeader>
                  <TableHeader>Technique</TableHeader>
                  <TableHeader>Method</TableHeader>
                  <TableHeader>Funding Source</TableHeader>
                  <TableHeader className="frpa108-num">Area (ha)</TableHeader>
                  <TableHeader className="frpa108-num">Cost ($)</TableHeader>
                  <TableHeader>Licensee ID</TableHeader>
                  <TableHeader aria-label="Actions" />
                </TableRow>
              </TableHead>
              <TableBody>
                {application.regimes.map((r) => (
                  <TableRow key={r.regimeId}>
                    <TableCell>{r.base}</TableCell>
                    <TableCell>{r.technique}</TableCell>
                    <TableCell>{r.method}</TableCell>
                    <TableCell>{r.fundSource}</TableCell>
                    <TableCell className="frpa108-num">{r.treatmentAmount}</TableCell>
                    <TableCell className="frpa108-num">{r.plannedTreatmentCost}</TableCell>
                    <TableCell>{r.activityLicenseeId}</TableCell>
                    <TableCell>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!rowEditable || !can(A.updateActivity)}
                        onClick={() => confirmDiscard(() => setForm(regimeFormOf(r)))}
                      >
                        Update
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!rowEditable || !can(A.deleteActivity) || busy}
                        onClick={() => setDeleting(r)}
                      >
                        Delete
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </div>
      )}
      {deleting && (
        <DestructiveModal
          open
          title="Delete activity"
          message={CONFIRM_DELETE}
          loading={busy}
          onConfirm={remove}
          onCancel={() => setDeleting(null)}
        />
      )}
    </section>
  );
};

export default Frpa108Regimes;
