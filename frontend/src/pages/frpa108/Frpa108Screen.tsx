import {
  Button,
  Checkbox,
  InlineNotification,
  Select,
  SelectItem,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TextArea,
} from '@carbon/react';
import { useEffect, useRef, useState, type FC } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { DestructiveModal } from '@/components/core/DestructiveModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import { Modal } from '@/components/Modal';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { detailPath } from '@/pages/opening/forestCover/forestCoverNav';
import type { Tombstone, TombstoneKeyCheck, TombstoneKeys } from '@/services/openingTombstone';

import {
  approveApplication,
  deleteApplication,
  getDisturbance,
  getFrpa108,
  notApproveApplication,
  preApproveApplication,
  saveApplication,
  submitApplication,
  type Disturbance,
  type Frpa108View,
} from './frpa108Api';
import Frpa108Attachments from './Frpa108Attachments';
import Frpa108Regimes from './Frpa108Regimes';
import {
  A,
  appFormOf,
  AUTHORIZATION,
  canNext,
  canPrevious,
  CONFIRM_DELETE,
  CONFIRM_PRE_APPROVE,
  ELIGIBILITY,
  EMPTY_APP_FORM,
  sameForm,
  saveRequest,
  statusText,
  type AppForm,
} from './frpa108Rules';

const FORM_ID = 'frpa108-application';

/**
 * RESULTS108 FRPA s.108 Application body (results108FRPAApp.jsp below the tombstone): the application (status,
 * number, relief from obligation, disturbance with its grid, before / after forest cover dates with the Forest
 * Cover Details link), the planned activity regime, the amended SUs, attachments, eligibility and authorization,
 * the reject reason, and Save / Submit / Delete or, from the inbox (`approveMode`), Approve / Pre-Approve / Not
 * Approve. Button enable rules come from the server (`view.buttons`, legacy Results108FRPAAppForm) and the
 * user's WebADE actions.
 */
const Frpa108Screen: FC<{
  openingId: number;
  applicationId: number | null;
  approveMode: boolean;
  criteria: TombstoneKeys;
  onTombstone: (t: Tombstone) => void;
}> = ({ openingId, applicationId, approveMode, criteria, onTombstone }) => {
  const { can } = useMe();
  const navigate = useNavigate();
  const { confirmDiscard } = useUnsavedChanges();
  const [view, setView] = useState<Frpa108View | null>(null);
  const [loadFailure, setLoadFailure] = useState<Error | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [form, setForm] = useState<AppForm>(EMPTY_APP_FORM);
  const [disturbance, setDisturbance] = useState<Disturbance | null>(null);
  const [newMode, setNewMode] = useState(false);
  const [busy, setBusy] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [preApproveOpen, setPreApproveOpen] = useState(false);
  const [previewComment, setPreviewComment] = useState('');

  const show = (v: Frpa108View) => {
    setView(v);
    setNewMode(false);
    setForm(appFormOf(v.application));
    setDisturbance(v.application?.disturbance ?? null);
    onTombstone(v.tombstone);
  };

  // The page's setter, read through a ref so the load runs only for another opening / application.
  const tombstoneSinkRef = useRef(onTombstone);
  tombstoneSinkRef.current = onTombstone;

  useEffect(() => {
    let live = true;
    getFrpa108(openingId, { applicationId })
      .then((v) => {
        if (!live) return;
        setView(v);
        setForm(appFormOf(v.application));
        setDisturbance(v.application?.disturbance ?? null);
        tombstoneSinkRef.current(v.tombstone);
      })
      .catch((e: unknown) => live && setLoadFailure(e instanceof Error ? e : new Error(String(e))));
    return () => {
      live = false;
    };
  }, [openingId, applicationId]);

  const app = newMode ? null : (view?.application ?? null);
  const dirty = !!view && !sameForm(form, appFormOf(app));
  useDirtyForm(FORM_ID, dirty);
  // ERROR messages go to the snackbar; the confirmations stay inline.
  const messages = useMessageToasts(view?.messages);

  if (loadFailure) return <RuleErrorNotification failure={loadFailure} />;
  if (!view) return <SkeletonText paragraph lineCount={6} />;

  // Add New: a new application (status blank), so Save follows the role / opening-security part alone.
  const b = newMode
    ? { ...view.buttons, save: view.buttons.maintain, submit: false, saveActivity: false }
    : view.buttons;
  const saveEnabled = b.save;
  const keyCheck = (): TombstoneKeyCheck => ({
    openingId,
    loaded: view.tombstone.keys,
    current: criteria,
  });
  const fail = (e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e)));
  const run = (p: () => Promise<Frpa108View>) => {
    setBusy(true);
    setFailure(null);
    p()
      .then(show)
      .catch(fail)
      .finally(() => setBusy(false));
  };
  const set = (patch: Partial<AppForm>) => setForm((f) => ({ ...f, ...patch }));
  const yn = (v: boolean) => (v ? 'Y' : 'N');

  const page = (record: number) =>
    confirmDiscard(() => run(() => getFrpa108(openingId, { record })));

  const addNew = () =>
    confirmDiscard(() => {
      // Legacy Add New: clear the application fields, keep the paging position at the last application.
      setNewMode(true);
      setForm(EMPTY_APP_FORM);
      setDisturbance(null);
      setFailure(null);
      setView({ ...view, selectedRecord: view.numberOfApps, messages: [] });
    });

  const selectDisturbance = (atuId: string) => {
    set({ disAtuId: atuId });
    if (!atuId) {
      setDisturbance(null);
      return;
    }
    if (!can(A.selectDisturbance)) return;
    getDisturbance(openingId, atuId).then(setDisturbance).catch(fail);
  };

  const save = () =>
    confirmDiscard(
      () => run(() => saveApplication(openingId, saveRequest(form, app, keyCheck()))),
      FORM_ID,
    );
  const submit = () =>
    confirmDiscard(
      () => run(() => submitApplication(openingId, saveRequest(form, app, keyCheck()))),
      FORM_ID,
    );
  const remove = () => {
    setConfirmDelete(false);
    if (!app) return;
    run(() => deleteApplication(openingId, app.applicationId, app.revisionCount, keyCheck()));
  };
  const approve = () =>
    app &&
    run(() => approveApplication(openingId, app.applicationId, app.revisionCount, keyCheck()));
  const notApprove = () =>
    app &&
    run(() =>
      notApproveApplication(openingId, app.applicationId, app.revisionCount, form.rejectComment),
    );
  const preApprove = () => {
    setPreApproveOpen(false);
    if (app) run(() => preApproveApplication(openingId, app.applicationId, previewComment));
  };

  const fcLink = (date: string, label: string) =>
    date && can(A.forestCover) ? (
      <Link to={detailPath(openingId, { landStatusDate: date })}>{label}</Link>
    ) : null;

  const showReject = approveMode || form.rejectComment !== '';
  const inputsEnabled = saveEnabled;

  return (
    <div className="frpa108">
      {messages.map((m) => (
        <InlineNotification
          key={m.text}
          kind={m.kind === 'ERROR' ? 'error' : 'success'}
          lowContrast
          hideCloseButton
          title={m.text}
        />
      ))}
      <RuleErrorNotification failure={failure} />

      <section className="results-section" aria-labelledby="frpa108-app-title">
        <div className="results-section__header">
          <h2 id="frpa108-app-title" className="results-section__title">
            FRPA Application
          </h2>
          <div className="results-section__actions">
            <Button
              size="sm"
              kind="tertiary"
              disabled={!canPrevious(view, approveMode) || !can(A.prev) || busy}
              onClick={() => page((view.selectedRecord ?? 1) - 1)}
            >
              &lt;
            </Button>
            <span className="cds--label" data-testid="frpa108-position">
              {view.numberOfApps > 0 && !approveMode
                ? `${view.selectedRecord ?? ''} of ${view.numberOfApps}`
                : ''}
            </span>
            <Button
              size="sm"
              kind="tertiary"
              disabled={!canNext(view, approveMode) || !can(A.next) || busy}
              onClick={() => page((view.selectedRecord ?? 1) + 1)}
            >
              &gt;
            </Button>
            <Button
              size="sm"
              kind="secondary"
              disabled={approveMode || !can(A.addNew) || busy}
              onClick={addNew}
            >
              Add New
            </Button>
          </div>
        </div>
        <div className="results-form-grid">
          {app && (
            <ReadOnlyField label="Status of Application" data-testid="frpa108-status">
              {statusText(app)}
            </ReadOnlyField>
          )}
          <ReadOnlyField label="Application Number">{app?.applicationNo ?? ''}</ReadOnlyField>
          {!inputsEnabled && (
            <ReadOnlyField label="Relief from Obligation">
              {form.obligationReliefInd === 'Y' ? 'Checked' : 'Not Checked'}
            </ReadOnlyField>
          )}
        </div>
        {inputsEnabled && (
          <Checkbox
            id="frpa108-relief"
            labelText="Relief from Obligation"
            checked={form.obligationReliefInd === 'Y'}
            onChange={(_, { checked }) => set({ obligationReliefInd: yn(checked) })}
          />
        )}
        <div className="results-form-grid">
          <div className="results-form-grid__wide">
            <Select
              id="frpa108-disturbance"
              labelText="Disturbance Activity (ATU)"
              value={form.disAtuId}
              disabled={!inputsEnabled}
              invalid={!!fieldError(failure, 'disAtuId')}
              invalidText={fieldError(failure, 'disAtuId')}
              onChange={(e) => selectDisturbance(e.target.value)}
            >
              <SelectItem value="" text="" />
              {view.disturbances.map((d) => (
                <SelectItem key={d.code} value={d.code} text={d.description} />
              ))}
            </Select>
          </div>
        </div>
        {disturbance && (
          <div className="frpa108-table">
            <TableContainer>
              <Table size="sm" aria-label="Disturbance" data-testid="frpa108-disturbance">
                <TableHead>
                  <TableRow>
                    <TableHeader>ATU</TableHeader>
                    <TableHeader>Base</TableHeader>
                    <TableHeader>Technique</TableHeader>
                    <TableHeader>Disturbance</TableHeader>
                    <TableHeader>System</TableHeader>
                    <TableHeader>Variant</TableHeader>
                    <TableHeader>Phase</TableHeader>
                    <TableHeader>Start Date</TableHeader>
                    <TableHeader>Completion Date</TableHeader>
                    <TableHeader>Area (ha)</TableHeader>
                    <TableHeader>Activity Map</TableHeader>
                  </TableRow>
                </TableHead>
                <TableBody>
                  <TableRow>
                    <TableCell>{disturbance.activityTreatmentUnitId}</TableCell>
                    <TableCell>{disturbance.baseCode}</TableCell>
                    <TableCell>{disturbance.techniqueCode}</TableCell>
                    <TableCell>{disturbance.disturbanceDesc}</TableCell>
                    <TableCell>{disturbance.systemCode}</TableCell>
                    <TableCell>{disturbance.variantCode}</TableCell>
                    <TableCell>{disturbance.phaseCode}</TableCell>
                    <TableCell>{disturbance.startDate}</TableCell>
                    <TableCell>{disturbance.completionDate}</TableCell>
                    <TableCell>{disturbance.area}</TableCell>
                    <TableCell>{disturbance.mapImageId != null ? 'Y' : 'N'}</TableCell>
                  </TableRow>
                </TableBody>
              </Table>
            </TableContainer>
          </div>
        )}
        <div className="results-form-grid">
          {(
            [
              ['preEventForestCoverDate', 'Before Event Date'],
              ['postEventForestCoverDate', 'After Event Date'],
            ] as const
          ).map(([key, label]) => (
            <div key={key} className="frpa108-date">
              <Select
                id={`frpa108-${key}`}
                labelText={label}
                value={form[key]}
                disabled={!inputsEnabled}
                invalid={!!fieldError(failure, key)}
                invalidText={fieldError(failure, key)}
                onChange={(e) => set({ [key]: e.target.value })}
              >
                <SelectItem value="" text="" />
                {!view.forestCoverDates.some((d) => d.code === form[key]) && form[key] !== '' && (
                  <SelectItem value={form[key]} text={form[key]} />
                )}
                {view.forestCoverDates.map((d) => (
                  <SelectItem key={d.code} value={d.code} text={d.description} />
                ))}
              </Select>
              {fcLink(form[key], 'Forest Cover Details')}
            </div>
          ))}
        </div>
      </section>

      <Frpa108Regimes
        key={`regimes-${app?.applicationId ?? 'new'}`}
        openingId={openingId}
        view={newMode ? { ...view, buttons: b } : view}
        application={app}
        keyCheck={keyCheck}
        onView={show}
        onFailure={fail}
      />

      {view.amendmentNumber != null && (
        <section className="results-section" aria-labelledby="frpa108-amd-title">
          <div className="results-section__header">
            <h2 id="frpa108-amd-title" className="results-section__title">
              Amendment No: {view.amendmentNumber}
            </h2>
          </div>
          {view.amendedSus.length === 0 && (
            <NoRecords compact body="No standards units are listed for this amendment." />
          )}
          {view.amendedSus.length > 0 && (
            <div className="frpa108-table">
              <TableContainer>
                <Table size="sm" aria-label="Amended standards units">
                  <TableHead>
                    <TableRow>
                      <TableHeader>SU</TableHeader>
                      <TableHeader>Amendment Proposed</TableHeader>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {view.amendedSus.map((s) => (
                      <TableRow key={s.stockingStandardUnitId}>
                        <TableCell>{s.standardsUnitId}</TableCell>
                        <TableCell>
                          {s.amendUpdatedInd === 'Y' && can(A.stockingStandard) ? (
                            <Link
                              to={`/openings/${openingId}/stocking-standards/amendment?suId=${s.stockingStandardUnitId}`}
                            >
                              Y
                            </Link>
                          ) : (
                            s.amendUpdatedInd
                          )}
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </TableContainer>
            </div>
          )}
        </section>
      )}

      {app && (
        <Frpa108Attachments
          key={`attachments-${app.applicationId}`}
          openingId={openingId}
          view={view}
          application={app}
          keyCheck={keyCheck}
          onView={show}
          onFailure={fail}
        />
      )}

      <section className="results-section" aria-labelledby="frpa108-eligibility-title">
        <div className="results-section__header">
          <h2 id="frpa108-eligibility-title" className="results-section__title">
            Eligibility
          </h2>
        </div>
        {ELIGIBILITY.map(([key, label]) => (
          <Checkbox
            key={key}
            id={`frpa108-${key}`}
            labelText={label}
            checked={form[key] === 'Y'}
            disabled={!inputsEnabled}
            onChange={(_, { checked }) => set({ [key]: yn(checked) })}
          />
        ))}
        <Checkbox
          id="frpa108-authorization"
          labelText={AUTHORIZATION}
          checked={form.authorizationCheckedInd === 'Y'}
          disabled={!inputsEnabled}
          onChange={(_, { checked }) => set({ authorizationCheckedInd: yn(checked) })}
        />
      </section>

      {showReject && (
        <TextArea
          id="frpa108-reject"
          labelText="Application Rejection Reason"
          rows={6}
          value={form.rejectComment}
          disabled={!approveMode}
          invalid={!!fieldError(failure, 'rejectComment')}
          invalidText={fieldError(failure, 'rejectComment')}
          onChange={(e) => set({ rejectComment: e.target.value })}
        />
      )}

      <div className="results-form-grid">
        {(
          [
            ['Submitted By', app?.submittedByUserid],
            ['Submitted Date', app?.submittedDate],
            ['Approved By', app?.approvedByUserid],
            ['Approved Date', app?.approvedDate],
          ] as const
        ).map(([label, value]) => (
          <ReadOnlyField key={label} label={label}>
            {value ?? ''}
          </ReadOnlyField>
        ))}
      </div>
      {view.preApproval && (
        <p className="cds--label" data-testid="frpa108-preapproval">
          Pre-approved by {view.preApproval.previewerUserid} {view.preApproval.datePreviewed}
          {view.preApproval.comment ? `: ${view.preApproval.comment}` : ''}
        </p>
      )}

      <div className="results-form-actions" data-testid="frpa108-actions">
        {!approveMode && (
          <>
            <Button disabled={!saveEnabled || !can(A.save) || busy} onClick={save}>
              Save
            </Button>
            <Button disabled={!b.submit || !can(A.submit) || busy} onClick={submit}>
              Submit
            </Button>
            <Button
              kind="danger"
              disabled={!app || !b.save || !can(A.delete) || busy}
              onClick={() => setConfirmDelete(true)}
            >
              Delete
            </Button>
          </>
        )}
        {approveMode && app && (
          <>
            {!b.preApproveVisible && (
              <Button disabled={!b.approve || busy} onClick={approve}>
                Approve
              </Button>
            )}
            {b.preApproveVisible && (
              <Button
                disabled={!can(A.preApprove) || busy}
                onClick={() => {
                  setPreviewComment('');
                  setPreApproveOpen(true);
                }}
              >
                Pre-Approve
              </Button>
            )}
            <Button kind="danger--tertiary" disabled={!b.notApprove || busy} onClick={notApprove}>
              Not Approve
            </Button>
            <Button kind="secondary" onClick={() => confirmDiscard(() => navigate('/inbox'))}>
              Back
            </Button>
          </>
        )}
      </div>

      {confirmDelete && (
        <DestructiveModal
          open
          title="Delete FRPA application"
          message={CONFIRM_DELETE}
          loading={busy}
          onConfirm={remove}
          onCancel={() => setConfirmDelete(false)}
        />
      )}
      <Modal
        open={preApproveOpen}
        modalHeading={CONFIRM_PRE_APPROVE}
        passiveModal
        size="sm"
        className="results-dialog"
        preventCloseOnClickOutside
        onRequestClose={() => setPreApproveOpen(false)}
      >
        <TextArea
          id="frpa108-preview-comment"
          labelText="Comment"
          rows={6}
          value={previewComment}
          onChange={(e) => setPreviewComment(e.target.value)}
        />
        <div className="results-dialog__actions">
          <Button kind="tertiary" onClick={() => setPreApproveOpen(false)}>
            No
          </Button>
          <Button kind="primary" onClick={preApprove}>
            Yes
          </Button>
        </div>
      </Modal>
    </div>
  );
};

export default Frpa108Screen;
