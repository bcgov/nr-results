import {
  Button,
  InlineNotification,
  Loading,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextArea,
} from '@carbon/react';
import { useCallback, useEffect, useState, type FC } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import { Modal } from '@/components/Modal';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { A335, sitePlanMapPath } from '@/pages/maps/mapPaths';
import PageLayout from '@/pages/PageLayout';

import {
  approveAmalgamation,
  getAmalgamation,
  preApproveAmalgamation,
  rejectAmalgamation,
  type AmalgamationOpeningRow,
  type AmalgamationView,
  type DecisionResult,
} from './amalgamationApi';

/** Legacy WebADE actions of RESULTS210 (webade-action-grants.csv). */
export const DETAILS_ACTION = 'RESULTS210AMGAPPACTION/Details';
export const SP_MAP_ACTION = 'RESULTS210AMGAPPACTION/spMap';

/** Legacy results210AmgApp.jsp approveConfirm() text, typo included. */
export const APPROVE_CONFIRM =
  'Approval of this amalgamation will result in a new opening being created as well as all openings in the list being amalgamated and deleted.\n Are you sure you wish to contine?';
/** Legacy confirmPreApprove.jsp text (it says "Amendment" for every type). */
export const PRE_APPROVE_CONFIRM = 'About to Pre-Approve an Amendment. Do you wish to proceed?';
/** Server limit (backend Amg210Service.REJECT_NOTE_MAX: the 2000-character audit text minus its prefix). */
export const REJECT_NOTE_MAX = 1886;

type Dialog = 'approve' | 'reject' | 'preApprove' | null;

/** Spinner shown in a dialog's primary button while its request runs (as components/ConfirmationModal). */
const BusyIcon = () => <Loading small withOverlay={false} description="" />;

const COLUMNS = [
  'Opening Id',
  'Gross Area (ha)',
  'Actual Disturbance Start',
  'Post Harvest Declared',
  'Regeneration Due',
  'Free Growing Due',
  'Map',
] as const;

const OpeningRows: FC<{
  rows: AmalgamationOpeningRow[];
  label: string;
  showPrimary: boolean;
  canDetails: boolean;
  /** SP Map (RESULTS335); undefined disables it. */
  onSpMap?: (openingId: AmalgamationOpeningRow['openingId']) => void;
}> = ({ rows, label, showPrimary, canDetails, onSpMap }) =>
  rows.length === 0 ? (
    <NoRecords compact body="No openings are listed in this amalgamation." />
  ) : (
    <Table size="sm" aria-label={label}>
      <TableHead>
        <TableRow>
          {COLUMNS.map((c) => (
            <TableHeader key={c}>{c}</TableHeader>
          ))}
          {showPrimary && <TableHeader>Primary Opening</TableHeader>}
          <TableHeader>
            <span className="cds--visually-hidden">Details</span>
          </TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {rows.map((r) => (
          <TableRow key={r.openingId} data-testid={`opening-${r.openingId}`}>
            <TableCell>{r.openingId}</TableCell>
            <TableCell>{r.grossArea ?? ''}</TableCell>
            <TableCell>{r.actHarvStartDt ?? ''}</TableCell>
            <TableCell>{r.phDeclaredDt ?? ''}</TableCell>
            <TableCell>{r.rgDeclaredDt ?? ''}</TableCell>
            <TableCell>{r.fgDeclaredDt ?? ''}</TableCell>
            <TableCell>
              {/* SP Map: the row's opening in the RESULTS335 live map (handleRedirect spMap). */}
              <Button
                kind="ghost"
                size="sm"
                disabled={!onSpMap}
                onClick={() => onSpMap?.(r.openingId)}
              >
                SP Map
              </Button>
            </TableCell>
            {showPrimary && <TableCell>{r.primaryInd ?? ''}</TableCell>}
            <TableCell>
              {canDetails ? (
                <Link to={`/openings/${r.openingId}/inquiry`}>Details</Link>
              ) : (
                <span aria-disabled="true">Details</span>
              )}
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );

/**
 * RESULTS210 Amalgamation Submission View (legacy results210AmgApp.jsp, Results210AmgAppAction).
 * Header, the new opening, the amalgamation list (primary first) with Details links to the
 * opening inquiry, and Approve / Not Approve / Pre-Approve as legacy showed them. After a
 * decision the inbox opens with the legacy confirmation.
 */
const AmalgamationScreen: FC = () => {
  const { amalgamationId = '' } = useParams();
  const { can } = useMe();
  const navigate = useNavigate();

  const [view, setView] = useState<AmalgamationView | null>(null);
  const [loadFailure, setLoadFailure] = useState<Error | null>(null);
  const [dialog, setDialog] = useState<Dialog>(null);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);
  const [rejectNote, setRejectNote] = useState('');
  const [comment, setComment] = useState('');

  useEffect(() => {
    let live = true;
    getAmalgamation(amalgamationId)
      .then((v) => {
        if (live) setView(v);
      })
      .catch((e: unknown) => {
        if (live) setLoadFailure(e instanceof Error ? e : new Error('Load failed.'));
      });
    return () => {
      live = false;
    };
  }, [amalgamationId]);

  const close = () => {
    if (busy) return;
    setDialog(null);
    setFailure(null);
  };

  const backToInbox = useCallback(
    (result: DecisionResult) => {
      const message = result.messages.map((m) => m.text).join(' ');
      navigate('/inbox', { state: { message } });
    },
    [navigate],
  );

  const run = async (action: () => Promise<void>) => {
    setBusy(true);
    setFailure(null);
    try {
      await action();
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The request failed.'));
    } finally {
      setBusy(false);
    }
  };

  const approve = () => run(async () => backToInbox(await approveAmalgamation(amalgamationId)));
  const reject = () => {
    if (!rejectNote.trim()) {
      setFailure(new Error('Reject Reason field cannot be blank when rejecting.'));
      return;
    }
    return run(async () => backToInbox(await rejectAmalgamation(amalgamationId, rejectNote)));
  };
  const preApprove = () =>
    run(async () => {
      setView(await preApproveAmalgamation(amalgamationId, comment));
      setDialog(null);
    });

  if (loadFailure) {
    return (
      <PageLayout title="Amalgamation Submission View">
        <RuleErrorNotification failure={loadFailure} />
        <div className="results-form-actions">
          <Button kind="secondary" onClick={() => navigate('/inbox')}>
            Back
          </Button>
        </div>
      </PageLayout>
    );
  }
  if (!view) return <SkeletonText paragraph lineCount={6} />;

  const { buttons } = view;
  const canDetails = can(DETAILS_ACTION);
  const onSpMap =
    can(SP_MAP_ACTION) && can(A335)
      ? (id: AmalgamationOpeningRow['openingId']) => navigate(sitePlanMapPath(id))
      : undefined;
  const pending = view.openingStatusCode === 'AMG';

  return (
    <PageLayout title="Amalgamation Submission View">
      <div className="results-form-grid">
        <ReadOnlyField label="Submitted By" compact data-testid="submittedBy">
          {view.submittedBy ?? ''}
        </ReadOnlyField>
        <ReadOnlyField label="District" compact data-testid="district">
          {view.orgUnitCode ? `${view.orgUnitCode} - ${view.orgUnitName ?? ''}` : ''}
        </ReadOnlyField>
        <ReadOnlyField label="Submission Date" compact data-testid="submissionDate">
          {view.submissionDate ?? ''}
        </ReadOnlyField>
        <ReadOnlyField label="XML Submission" compact data-testid="xmlSubmission">
          {view.xmlSubmission ?? ''}
        </ReadOnlyField>
      </div>
      {view.preApproval && (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title="Pre-approved"
          subtitle={`${view.preApproval.previewerUserid ?? ''} ${view.preApproval.datePreviewed ?? ''}${
            view.preApproval.previewerComment ? `: ${view.preApproval.previewerComment}` : ''
          }`}
        />
      )}

      <section className="results-section">
        <div className="results-section__header">
          <h2 className="results-section__title">Amalgamation Opening</h2>
        </div>
        <OpeningRows
          rows={[view.newOpening]}
          label="Amalgamation Opening"
          showPrimary={false}
          canDetails={canDetails}
          onSpMap={onSpMap}
        />
      </section>

      <section className="results-section">
        <div className="results-section__header">
          <h2 className="results-section__title">Amalgamation List</h2>
        </div>
        <OpeningRows
          rows={view.amalgamatedOpenings}
          label="Amalgamation List"
          showPrimary
          canDetails={canDetails}
          onSpMap={onSpMap}
        />
      </section>

      {!dialog && <RuleErrorNotification failure={failure} />}

      <div className="results-form-actions">
        <Button kind="secondary" onClick={() => navigate('/inbox')}>
          Back
        </Button>
        {pending && !buttons.preApproveVisible && (
          <Button disabled={!buttons.approveEnabled} onClick={() => setDialog('approve')}>
            Approve
          </Button>
        )}
        {pending && buttons.preApproveVisible && (
          <Button onClick={() => setDialog('preApprove')}>Pre-Approve</Button>
        )}
        {pending && (
          <Button
            kind="danger--tertiary"
            disabled={!buttons.notApproveEnabled}
            onClick={() => setDialog('reject')}
          >
            Not Approve
          </Button>
        )}
      </div>

      {dialog === 'approve' && (
        <Modal
          open
          size="sm"
          passiveModal
          className="results-dialog"
          modalHeading="Approve amalgamation"
          preventCloseOnClickOutside={busy}
          onRequestClose={close}
        >
          <p className="results-dialog__subtitle" style={{ whiteSpace: 'pre-line' }}>
            {APPROVE_CONFIRM}
          </p>
          <RuleErrorNotification failure={failure} inline />
          <div className="results-dialog__actions">
            <Button kind="tertiary" disabled={busy} onClick={close}>
              Cancel
            </Button>
            <Button
              kind="primary"
              disabled={busy}
              renderIcon={busy ? BusyIcon : undefined}
              onClick={() => void approve()}
            >
              {busy ? 'OK…' : 'OK'}
            </Button>
          </div>
        </Modal>
      )}
      {dialog === 'reject' && (
        <Modal
          open
          size="sm"
          passiveModal
          className="results-dialog"
          modalHeading="Reject Reason"
          preventCloseOnClickOutside
          onRequestClose={close}
        >
          <TextArea
            id="amg210-reject-reason"
            labelText="Reject Reason"
            rows={10}
            maxCount={REJECT_NOTE_MAX}
            enableCounter
            value={rejectNote}
            invalid={!!fieldError(failure, 'rejectNote')}
            invalidText={fieldError(failure, 'rejectNote')}
            onChange={(e) => setRejectNote(e.target.value)}
          />
          <RuleErrorNotification failure={failure} inline />
          <div className="results-dialog__actions">
            <Button kind="tertiary" disabled={busy} onClick={close}>
              Cancel
            </Button>
            <Button
              kind="danger"
              disabled={busy}
              renderIcon={busy ? BusyIcon : undefined}
              onClick={() => void reject()}
            >
              {busy ? 'Save…' : 'Save'}
            </Button>
          </div>
        </Modal>
      )}
      {dialog === 'preApprove' && (
        <Modal
          open
          size="sm"
          passiveModal
          className="results-dialog"
          modalHeading="Pre-Approve"
          preventCloseOnClickOutside
          onRequestClose={close}
        >
          <div className="results-dialog__grid">
            <p className="results-dialog__subtitle results-dialog__full">{PRE_APPROVE_CONFIRM}</p>
            <div className="results-dialog__full">
              <TextArea
                id="amg210-preview-comment"
                labelText="Comment"
                rows={8}
                value={comment}
                onChange={(e) => setComment(e.target.value)}
              />
            </div>
          </div>
          <RuleErrorNotification failure={failure} inline />
          <div className="results-dialog__actions">
            <Button kind="tertiary" disabled={busy} onClick={close}>
              No
            </Button>
            <Button
              kind="primary"
              disabled={busy}
              renderIcon={busy ? BusyIcon : undefined}
              onClick={() => void preApprove()}
            >
              {busy ? 'Yes…' : 'Yes'}
            </Button>
          </div>
        </Modal>
      )}
    </PageLayout>
  );
};

export default AmalgamationScreen;
