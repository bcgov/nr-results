import {
  Button,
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
import { useMemo, useState, type FC, type FormEvent } from 'react';

import { DestructiveModal } from '@/components/core/DestructiveModal';
import { NoRecords, isNoRecordsMessage } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import ActivityCodeLookup from '@/components/search/ActivityCodeLookup';
import OpeningLookup from '@/components/search/OpeningLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import {
  baseOptions,
  fundOptions,
  methodOptions,
  parseXref,
  techniqueOptions,
} from '@/pages/opening/activities/edit/act317Rules';
import PageLayout from '@/pages/PageLayout';

import {
  deleteAccomplishment,
  getAccomplishments,
  saveAccomplishment,
  type Criteria,
  type Row,
  type View,
} from './annualSilvApi';
import {
  A,
  applyActivityCode,
  clientText,
  CONFIRM_DELETE,
  defaultCriteria,
  editorDirty,
  editorOf,
  EMPTY_EDITOR,
  saveRequest,
  type EditorForm,
} from './annualSilvRules';
import './annualSilv.scss';

const FORM_ID = 'annual341-editor';

/**
 * RESULTS341 Annual Silviculture Accomplishments (legacy results341AnnualSilvAccomp.jsp,
 * Results341AnnualSilvAccompAction): District / Licence / Fiscal Year Ending criteria with Go; once loaded, the
 * licence's client, the editor row (Base / Technique / Method with the SIL67 lookup / Funding Source / Area; Save,
 * Cancel) and the grid with Update / Delete. Button enables come from the server's `isSaveEnabled` and the
 * WebADE actions.
 */
const AnnualSilvScreen: FC = () => {
  const { me, can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const districts = useCodeList('sil.lookup.districtOrgUnitCode');
  const fiscal = useCodeList('results.lookup.fiscalCodes');
  const btm = useCodeList('results.lookup.baseTechMethXref.341');
  const bf = useCodeList('results.lookup.baseFundXref.341');
  const btmRows = useMemo(() => parseXref(btm.entries), [btm.entries]);
  const bfRows = useMemo(() => parseXref(bf.entries), [bf.entries]);

  const [criteria, setCriteria] = useState<Criteria>(() => defaultCriteria(me));
  const [view, setView] = useState<View | null>(null);
  const [form, setForm] = useState<EditorForm>(EMPTY_EDITOR);
  const [failure, setFailure] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const [deleting, setDeleting] = useState<Row | null>(null);
  useDirtyForm(FORM_ID, view !== null && editorDirty(form));
  // ERROR messages go to the snackbar; the rest stay inline.
  const messages = useMessageToasts(view?.messages);

  const set = (patch: Partial<EditorForm>) => setForm((f) => ({ ...f, ...patch }));
  const fail = (e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e)));

  const run = (call: () => Promise<View>, clearEditor: boolean, onError?: () => void) => {
    setBusy(true);
    setFailure(null);
    call()
      .then((v) => {
        setView(v);
        if (clearEditor) setForm(EMPTY_EDITOR);
      })
      .catch((e: unknown) => {
        fail(e);
        onError?.();
      })
      .finally(() => setBusy(false));
  };

  // Not in legacy 341 (Go only): back to the default criteria with nothing loaded, as every search
  // screen's Clear. Asks first when the editor has unsaved changes, like Go.
  const clear = () =>
    confirmDiscard(() => {
      setCriteria(defaultCriteria(me));
      setView(null);
      setForm(EMPTY_EDITOR);
      setFailure(null);
    });

  const go = (e: FormEvent) => {
    e.preventDefault();
    confirmDiscard(() =>
      // Legacy: an error on Go hides the detail section (areErrors).
      run(
        () => getAccomplishments(criteria),
        true,
        () => setView(null),
      ),
    );
  };

  const save = () =>
    confirmDiscard(() => {
      if (!view) return;
      run(() => saveAccomplishment(form.id, saveRequest(view.header, form)), true);
    }, FORM_ID);

  const remove = () => {
    if (!deleting) return;
    const row = deleting;
    setDeleting(null);
    run(() => deleteAccomplishment(row), true);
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

  const buttons = view?.buttons;
  const header = view?.header;

  return (
    <PageLayout title="Annual Silviculture Accomplishments">
      <Tile className="results-tombstone">
        <form className="results-tombstone__form" onSubmit={go} noValidate>
          <div className="results-form-grid">
            <Select
              id="annual341-district"
              labelText="District"
              value={criteria.orgUnitNo}
              invalid={!!fieldError(failure, 'orgUnitNo')}
              invalidText={fieldError(failure, 'orgUnitNo')}
              onChange={(e) => setCriteria({ ...criteria, orgUnitNo: e.target.value })}
            >
              <SelectItem value="" text="" />
              {districts.entries.map((d) => (
                <SelectItem key={d.code} value={d.code} text={d.description} />
              ))}
            </Select>
            <div className="results-field-with-lookup">
              <TextInput
                id="annual341-licence"
                labelText="Licence"
                maxLength={10}
                value={criteria.forestFileId}
                invalid={!!fieldError(failure, 'forestFileId')}
                invalidText={fieldError(failure, 'forestFileId')}
                onChange={(e) => setCriteria({ ...criteria, forestFileId: e.target.value })}
              />
              {can(A.searchFile) && (
                <OpeningLookup
                  label="Search for a licence"
                  onSelect={(row) => {
                    if (row.forestFileId)
                      setCriteria({ ...criteria, forestFileId: row.forestFileId });
                  }}
                />
              )}
            </div>
            <ReadOnlyField label="Client" data-testid="annual341-client">
              {header ? clientText(header) : ''}
            </ReadOnlyField>
            <ReadOnlyField label="Name" data-testid="annual341-name">
              {header?.clientName ?? ''}
            </ReadOnlyField>
            <Select
              id="annual341-fiscal"
              labelText="Fiscal Year Ending"
              value={criteria.fiscalYear}
              invalid={!!fieldError(failure, 'fiscalYear')}
              invalidText={fieldError(failure, 'fiscalYear')}
              onChange={(e) => setCriteria({ ...criteria, fiscalYear: e.target.value })}
            >
              <SelectItem value="" text="" />
              {fiscal.entries.map((f) => (
                <SelectItem key={f.code} value={f.code} text={f.description} />
              ))}
            </Select>
          </div>
          <div className="results-tombstone__actions">
            <Button kind="secondary" size="md" onClick={clear} disabled={busy}>
              Clear
            </Button>
            <Button type="submit" size="md" disabled={busy || !can(A.go)}>
              Go
            </Button>
          </div>
        </form>
      </Tile>

      <RuleErrorNotification failure={failure} />
      {/* An empty list shows the empty state below, so the legacy "No records found." is not repeated. */}
      {messages
        .filter((m) => !(view && view.rows.length === 0 && isNoRecordsMessage(m.text)))
        .map((m) => (
          <InlineNotification
            key={m.text}
            kind={m.kind === 'ERROR' ? 'error' : 'info'}
            lowContrast
            hideCloseButton
            title={m.text}
          />
        ))}

      {view && buttons && (
        <section className="results-section" aria-label="Accomplishments">
          <div className="results-section__header">
            <h2 className="results-section__title">Accomplishments</h2>
          </div>
          <div className="results-form-grid">
            <Select
              id="annual341-base"
              labelText="Base"
              value={form.baseCode}
              invalid={!!fieldError(failure, 'baseCode')}
              invalidText={fieldError(failure, 'baseCode')}
              onChange={(e) =>
                set({
                  baseCode: e.target.value,
                  techniqueCode: '',
                  methodCode: '',
                  fundSourceCode: '',
                })
              }
            >
              {options(baseOptions(btmRows), form.baseCode)}
            </Select>
            <Select
              id="annual341-technique"
              labelText="Technique"
              value={form.techniqueCode}
              invalid={!!fieldError(failure, 'techniqueCode')}
              invalidText={fieldError(failure, 'techniqueCode')}
              onChange={(e) => set({ techniqueCode: e.target.value, methodCode: '' })}
            >
              {options(techniqueOptions(btmRows, form.baseCode), form.techniqueCode)}
            </Select>
            <div className="results-field-with-lookup">
              <Select
                id="annual341-method"
                labelText="Method"
                value={form.methodCode}
                invalid={!!fieldError(failure, 'methodCode')}
                invalidText={fieldError(failure, 'methodCode')}
                onChange={(e) => set({ methodCode: e.target.value })}
              >
                {options(
                  methodOptions(btmRows, form.baseCode, form.techniqueCode),
                  form.methodCode,
                )}
              </Select>
              {can(A.searchMethod) && (
                <ActivityCodeLookup onSelect={(row) => setForm((f) => applyActivityCode(f, row))} />
              )}
            </div>
            <Select
              id="annual341-fund"
              labelText="Funding Source"
              value={form.fundSourceCode}
              invalid={!!fieldError(failure, 'fundSourceCode')}
              invalidText={fieldError(failure, 'fundSourceCode')}
              onChange={(e) => set({ fundSourceCode: e.target.value })}
            >
              {options(fundOptions(bfRows, form.baseCode), form.fundSourceCode)}
            </Select>
            <TextInput
              id="annual341-area"
              labelText="Area (ha)"
              maxLength={12}
              className="annual341__area"
              value={form.area}
              invalid={!!fieldError(failure, 'area')}
              invalidText={fieldError(failure, 'area')}
              onChange={(e) => set({ area: e.target.value })}
            />
          </div>
          <div className="results-form-actions">
            <Button size="md" disabled={busy || !buttons.save || !can(A.save)} onClick={save}>
              Save
            </Button>
            <Button
              size="md"
              kind="secondary"
              disabled={!can(A.cancel)}
              onClick={() => {
                setForm(EMPTY_EDITOR);
                setFailure(null);
              }}
            >
              Cancel
            </Button>
          </div>

          {view.rows.length === 0 && (
            <NoRecords
              compact
              body="No accomplishments have been recorded for this licence and fiscal year."
            />
          )}
          {view.rows.length > 0 && (
            <TableContainer>
              <Table size="sm" aria-label="Accomplishments">
                <TableHead>
                  <TableRow>
                    <TableHeader>Base</TableHeader>
                    <TableHeader>Technique</TableHeader>
                    <TableHeader>Method</TableHeader>
                    <TableHeader>Funding Source</TableHeader>
                    <TableHeader className="annual341__num">Area (ha)</TableHeader>
                    <TableHeader aria-label="Actions" />
                  </TableRow>
                </TableHead>
                <TableBody>
                  {view.rows.map((r) => (
                    <TableRow
                      key={r.silvActivitySummaryId}
                      data-testid={`row-${r.silvActivitySummaryId}`}
                    >
                      <TableCell>{r.baseDesc}</TableCell>
                      <TableCell>{r.techniqueDesc}</TableCell>
                      <TableCell>{r.methodDesc}</TableCell>
                      <TableCell>{r.fundSourceDesc}</TableCell>
                      <TableCell className="annual341__num">{r.area}</TableCell>
                      <TableCell>
                        <Button
                          size="sm"
                          kind="ghost"
                          disabled={!buttons.update || !can(A.update)}
                          onClick={() => confirmDiscard(() => setForm(editorOf(r)))}
                        >
                          Update
                        </Button>
                        <Button
                          size="sm"
                          kind="ghost"
                          disabled={busy || !buttons.delete || !can(A.delete)}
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
          )}
        </section>
      )}
      {deleting && (
        <DestructiveModal
          open
          title="Delete accomplishment"
          message={CONFIRM_DELETE}
          loading={busy}
          onConfirm={remove}
          onCancel={() => setDeleting(null)}
        />
      )}
    </PageLayout>
  );
};

export default AnnualSilvScreen;
