import { Button, InlineNotification, SkeletonText, TextArea } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';

import { Modal } from '@/components/Modal';

import { getPreviewComment } from './inboxApi';

/**
 * The legacy RESULTS201 popups as modals (legacy opened them with window.open / showModalDialog; the confirm
 * texts are those of confirmAccept.htm, confirmAmendmentApprove.htm, confirmStandardApprove.htm,
 * confirmPreApprove.jsp, getRejectReason.jsp and results202PreviewComment.jsp).
 */

export const ACCEPT_TEXT =
  'I am authorized to commit the license holder to these standards. On their behalf, I agree to and accept these standards.';
export const APPROVE_AMENDMENT_TEXT = 'About to Approve an Amendment. Do you wish to proceed?';
export const APPROVE_STANDARDS_TEXT =
  'About to Approve a Standards Proposal. Do you wish to proceed?';
export const PRE_APPROVE_TEXT = 'About to Pre-Approve an Amendment. Do you wish to proceed?';
export const DELETE_TEXT = 'Are you sure you want to delete?';

/** A yes / no confirmation (confirmAccept / confirmAmendmentApprove / confirmStandardApprove / confirmDelete). */
export const InboxConfirmModal: FC<{
  open: boolean;
  heading: string;
  text: string;
  yesLabel: string;
  noLabel: string;
  danger?: boolean;
  onYes: () => void;
  onClose: () => void;
}> = ({ open, heading, text, yesLabel, noLabel, danger, onYes, onClose }) =>
  open && (
    <Modal
      open={open}
      modalHeading={heading}
      passiveModal
      size="sm"
      className="results-dialog"
      onRequestClose={onClose}
    >
      <p className="results-dialog__subtitle">{text}</p>
      <div className="results-dialog__actions">
        <Button kind="tertiary" onClick={onClose}>
          {noLabel}
        </Button>
        <Button kind={danger ? 'danger' : 'primary'} onClick={onYes}>
          {yesLabel}
        </Button>
      </div>
    </Modal>
  );

/**
 * getRejectReason.jsp: the reason, then Save. Legacy submitted only a reason with a non-blank character
 * (blank: nothing happened), so Save is disabled until then. The server validates 1800 characters.
 */
export const RejectReasonModal: FC<{
  open: boolean;
  onSave: (reason: string) => void;
  onClose: () => void;
}> = ({ open, onSave, onClose }) => {
  const [reason, setReason] = useState('');
  useEffect(() => {
    if (open) setReason('');
  }, [open]);
  if (!open) return null;
  return (
    <Modal
      open={open}
      modalHeading="Reject Reason"
      passiveModal
      size="md"
      className="results-dialog"
      preventCloseOnClickOutside
      onRequestClose={onClose}
    >
      <TextArea
        id="inbox-reject-reason"
        labelText="Reason"
        rows={10}
        value={reason}
        onChange={(e) => setReason(e.target.value)}
      />
      <div className="results-dialog__actions">
        <Button kind="tertiary" onClick={onClose}>
          Cancel
        </Button>
        <Button kind="primary" disabled={!/\S/.test(reason)} onClick={() => onSave(reason)}>
          Save
        </Button>
      </div>
    </Modal>
  );
};

/** confirmPreApprove.jsp: the confirmation and an optional comment (legacy also posted a blank one). */
export const PreApproveModal: FC<{
  open: boolean;
  onYes: (comment: string) => void;
  onClose: () => void;
}> = ({ open, onYes, onClose }) => {
  const [comment, setComment] = useState('');
  useEffect(() => {
    if (open) setComment('');
  }, [open]);
  if (!open) return null;
  return (
    <Modal
      open={open}
      modalHeading="Pre-Approve"
      passiveModal
      size="md"
      className="results-dialog"
      preventCloseOnClickOutside
      onRequestClose={onClose}
    >
      <div className="results-dialog__grid">
        <p className="results-dialog__subtitle results-dialog__full">{PRE_APPROVE_TEXT}</p>
        <div className="results-dialog__full">
          <TextArea
            id="inbox-preview-comment"
            labelText="Comment"
            rows={8}
            maxCount={2000}
            enableCounter
            value={comment}
            onChange={(e) => setComment(e.target.value)}
          />
        </div>
      </div>
      <div className="results-dialog__actions">
        <Button kind="tertiary" onClick={onClose}>
          No
        </Button>
        <Button kind="primary" onClick={() => onYes(comment)}>
          Yes
        </Button>
      </div>
    </Modal>
  );
};

/** RESULTS202 Inbox Pre-Approve Comment: read-only comment, Close. */
export const PreviewCommentModal: FC<{ ripId: string | null; onClose: () => void }> = ({
  ripId,
  onClose,
}) => {
  const [comment, setComment] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    if (!ripId) return;
    let cancelled = false;
    setComment(null);
    setError(null);
    getPreviewComment(ripId)
      .then((c) => !cancelled && setComment(c))
      .catch((e: unknown) => !cancelled && setError(e instanceof Error ? e.message : 'Error'));
    return () => {
      cancelled = true;
    };
  }, [ripId]);
  if (ripId === null) return null;
  return (
    <Modal
      open
      modalHeading="Inbox Pre-Approve Comment"
      passiveModal
      size="sm"
      className="results-dialog"
      onRequestClose={onClose}
    >
      {error ? (
        <InlineNotification kind="error" lowContrast hideCloseButton title={error} />
      ) : comment === null ? (
        <SkeletonText paragraph lineCount={2} />
      ) : (
        <p className="inbox-preview-comment">{comment}</p>
      )}
      <div className="results-dialog__actions">
        <Button kind="primary" onClick={onClose}>
          Close
        </Button>
      </div>
    </Modal>
  );
};
