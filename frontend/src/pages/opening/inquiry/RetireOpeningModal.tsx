import { Button, Loading } from '@carbon/react';
import { useEffect, useRef, useState, type FC, type RefObject } from 'react';

import { Modal } from '@/components/Modal';
import { useNotification } from '@/context/notification/useNotification';
import { useOpening } from '@/context/opening/useOpening';
import { retireOpening, type UiMessage } from '@/services/openingInquiry';

/** Spinner shown in the Retire button while the request runs. */
const BusyIcon = () => <Loading small withOverlay={false} description="" />;

/** Rev. 4 handoff / Inquiry-05 retire modal body (approved deliberate change from legacy confirmRetire()). */
export const RETIRE_CONFIRM_BODY =
  'The opening status changes to RET - Retired. The opening stays viewable but can no longer be edited. Use this when another active opening overlaps it. Headquarters and you are notified by email.';

export interface RetireOpeningModalProps {
  open: boolean;
  onClose: () => void;
  /** Called when retire succeeds (with any non-"Save successful." messages such as email warnings). */
  onRetired?: (messages: UiMessage[]) => void;
  /** Called when retire fails; the modal closes and the caller shows a header error banner. */
  onRefused: (error: Error, openingId: number) => void;
  /** Menu trigger button to restore focus to when cancelled/closed via Cancel, Esc, or ×. */
  triggerRef?: RefObject<HTMLButtonElement | null>;
}

/**
 * RESULTS301 Retire confirmation modal (Inquiry-05), launched from the shared
 * Opening header Actions menu across all 9 tabs.
 */
export const RetireOpeningModal: FC<RetireOpeningModalProps> = ({
  open,
  onClose,
  onRetired,
  onRefused,
  triggerRef,
}) => {
  const { openingId, tombstone, keyCheck, reload } = useOpening();
  const { display } = useNotification();
  const cancelRef = useRef<HTMLButtonElement>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!open) return;
    const raf = requestAnimationFrame(() => cancelRef.current?.focus());
    return () => cancelAnimationFrame(raf);
  }, [open]);

  if (!open || openingId === null || tombstone === null) return null;

  const closeAndReturnFocus = () => {
    if (busy) return;
    onClose();
    requestAnimationFrame(() => triggerRef?.current?.focus());
  };

  const confirm = async () => {
    setBusy(true);
    try {
      const updated = await retireOpening(openingId, tombstone.openingRevisionCount, keyCheck());
      onClose();
      const extra = updated.messages.filter((m) => m.text.trim() !== 'Save successful.');
      onRetired?.(extra);
      await reload();
      display({
        kind: 'success',
        title: 'Opening retired',
        subtitle: `Opening ${openingId} is now retired.`,
        timeout: 6000,
      });
    } catch (e) {
      const err = e instanceof Error ? e : new Error('The opening could not be retired.');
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
      modalHeading="Retire this opening?"
      selectorPrimaryFocus="[data-modal-cancel]"
      preventCloseOnClickOutside={busy}
      onRequestClose={closeAndReturnFocus}
    >
      <p>{RETIRE_CONFIRM_BODY}</p>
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
          {busy ? 'Retiring…' : 'Retire opening'}
        </Button>
      </div>
    </Modal>
  );
};
