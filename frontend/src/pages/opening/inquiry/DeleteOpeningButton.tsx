import { Button, Loading } from '@carbon/react';
import { useEffect, useRef, useState, type FC, type RefObject } from 'react';
import { useNavigate } from 'react-router-dom';

import { Modal } from '@/components/Modal';
import type { Me } from '@/context/me/MeContext';
import { useNotification } from '@/context/notification/useNotification';
import { useOpening } from '@/context/opening/useOpening';
import { deleteOpening } from '@/services/openingDelete';
import type { Tombstone } from '@/services/openingTombstone';

/** Legacy WebADE action of the 301 Delete button (APPROVAL, SYSTEM_ADMIN). */
export const DELETE_ACTION = 'RESULTS301OPENINGINQUIRYACTION/Delete';

/** Spinner shown in the Delete button while the delete runs. */
const BusyIcon = () => <Loading small withOverlay={false} description="" />;

/**
 * Legacy Results301OpeningInquiryForm.getDeleteEnabled() (register S11):
 * an opening is loaded, its status is not RET/AMG, the user holds SYSTEM_ADMIN or APPROVAL,
 * and an APPROVAL holder only for openings of their own org unit (even when also SYSTEM_ADMIN);
 * plus the WebADE action.
 */
export function deleteAllowed(
  tombstone: Tombstone | null,
  me: Me | null,
  can: (action: string) => boolean,
): boolean {
  if (!tombstone || !me) return false;
  const status = tombstone.openingStatusCode.trim().toUpperCase();
  if (status === 'RET' || status === 'AMG') return false;
  const roles = me.roles ?? [];
  const isSystemAdmin = roles.includes('RESULTS_SYSTEM_ADMIN');
  const isApproval = roles.includes('RESULTS_APPROVAL');
  return (
    can(DELETE_ACTION) &&
    (isSystemAdmin || isApproval) &&
    (!isApproval || String(me.orgUnitNo ?? '') === tombstone.keys.orgUnitNo)
  );
}

/** Rev. 4 handoff / Inquiry-07 delete modal body (approved deliberate change from legacy confirmDelete.js). */
export const deleteConfirmBody = (openingId: number) =>
  `This permanently deletes opening ${openingId} and its related records: stocking standards, forest cover, forest health, land status, comments, amendment history, maps, attachments and FRPA 108 applications. This can't be undone.`;

export interface DeleteOpeningModalProps {
  open: boolean;
  onClose: () => void;
  /** Called when the backend refuses delete; the modal closes and the caller shows a header error banner. */
  onRefused: (error: Error, openingId: number) => void;
  /** Menu trigger button to restore focus to when cancelled/closed via Cancel, Esc, or ×. */
  triggerRef?: RefObject<HTMLButtonElement | null>;
}

/**
 * RESULTS301 Delete confirmation modal (Inquiry-07), launched from the shared
 * Opening header Actions menu across all 9 tabs.
 * The server re-checks role/district/status, then runs VERIFY_DELETE and RESULTS_DELETE_OPENING.
 */
export const DeleteOpeningModal: FC<DeleteOpeningModalProps> = ({
  open,
  onClose,
  onRefused,
  triggerRef,
}) => {
  const { openingId, tombstone, keyCheck } = useOpening();
  const { display } = useNotification();
  const navigate = useNavigate();
  const cancelRef = useRef<HTMLButtonElement>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!open) return;
    const raf = requestAnimationFrame(() => cancelRef.current?.focus());
    return () => cancelAnimationFrame(raf);
  }, [open]);

  if (!open || openingId === null || tombstone === null) return null;

  const restoreTriggerFocus = () => {
    requestAnimationFrame(() => triggerRef?.current?.focus());
  };

  const closeAndReturnFocus = () => {
    if (busy) return;
    onClose();
    restoreTriggerFocus();
  };

  const confirm = async () => {
    setBusy(true);
    try {
      await deleteOpening(openingId, {
        keyCheck: keyCheck(),
        revisionCount: tombstone.openingRevisionCount,
      });
      onClose();
      display({ kind: 'success', title: `Opening ${openingId} deleted.`, timeout: 6000 });
      navigate('/search/openings');
    } catch (e) {
      const err = e instanceof Error ? e : new Error('The opening could not be deleted.');
      onClose();
      onRefused(err, openingId);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open
      passiveModal
      size="sm"
      className="results-dialog"
      modalLabel={`Opening ${openingId}`}
      modalHeading="Delete this opening?"
      selectorPrimaryFocus="[data-modal-cancel]"
      preventCloseOnClickOutside={busy}
      onRequestClose={closeAndReturnFocus}
    >
      <p>{deleteConfirmBody(openingId)}</p>
      <div className="results-dialog__actions">
        <Button
          ref={cancelRef}
          data-modal-cancel=""
          kind="tertiary"
          disabled={busy}
          onClick={closeAndReturnFocus}
        >
          Cancel
        </Button>
        <Button
          kind="danger"
          disabled={busy}
          renderIcon={busy ? BusyIcon : undefined}
          onClick={() => void confirm()}
        >
          {busy ? 'Deleting…' : 'Delete opening'}
        </Button>
      </div>
    </Modal>
  );
};
