import { Button, Loading } from '@carbon/react';
import { TrashCan } from '@carbon/icons-react';
import { useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { Modal } from '@/components/Modal';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useNotification } from '@/context/notification/useNotification';
import { useOpening } from '@/context/opening/useOpening';
import { deleteOpening } from '@/services/openingDelete';

/** Legacy WebADE action of the 301 Delete button (APPROVAL, SYSTEM_ADMIN). */
export const DELETE_ACTION = 'RESULTS301OPENINGINQUIRYACTION/Delete';

/** Spinner shown in the Delete button while the delete runs. */
const BusyIcon = () => <Loading small withOverlay={false} description="" />;

/** Legacy confirmDelete.js text. */
const CONFIRM_TEXT = 'Are you sure you want to delete?';
/** Legacy results.web.warning.delete.success. */
const SUCCESS_TEXT = 'Delete successful.';

/**
 * RESULTS301 "Delete". Enabled as legacy Results301OpeningInquiryForm.getDeleteEnabled():
 * an opening is loaded, its status is not RET/AMG, the user holds SYSTEM_ADMIN or APPROVAL,
 * and an APPROVAL holder only for openings of their own org unit; plus the WebADE action.
 * The server re-checks all of it, then runs VERIFY_DELETE and RESULTS_DELETE_OPENING.
 */
const DeleteOpeningButton: FC = () => {
  const { me, can } = useMe();
  const { openingId, tombstone, keyCheck } = useOpening();
  const { display } = useNotification();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);

  const status = tombstone?.openingStatusCode.trim().toUpperCase() ?? '';
  const roles = me?.roles ?? [];
  const isSystemAdmin = roles.includes('RESULTS_SYSTEM_ADMIN');
  const isApproval = roles.includes('RESULTS_APPROVAL');
  const enabled =
    tombstone !== null &&
    openingId !== null &&
    status !== 'RET' &&
    status !== 'AMG' &&
    can(DELETE_ACTION) &&
    (isSystemAdmin || isApproval) &&
    (!isApproval || String(me?.orgUnitNo ?? '') === tombstone.keys.orgUnitNo);

  const close = () => {
    if (busy) return;
    setOpen(false);
    setFailure(null);
  };

  const confirm = async () => {
    if (openingId === null || tombstone === null) return;
    setBusy(true);
    setFailure(null);
    try {
      await deleteOpening(openingId, {
        keyCheck: keyCheck(),
        revisionCount: tombstone.openingRevisionCount,
      });
      setOpen(false);
      display({ kind: 'success', title: SUCCESS_TEXT, timeout: 6000 });
      navigate('/openings');
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The opening could not be deleted.'));
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <Button
        kind="danger--tertiary"
        size="md"
        renderIcon={TrashCan}
        disabled={!enabled}
        onClick={() => setOpen(true)}
      >
        Delete
      </Button>
      {open && (
        <Modal
          open
          passiveModal
          size="sm"
          className="results-dialog"
          modalHeading="Delete opening"
          preventCloseOnClickOutside={busy}
          onRequestClose={close}
        >
          <p>{CONFIRM_TEXT}</p>
          <RuleErrorNotification failure={failure} inline />
          <div className="results-dialog__actions">
            <Button kind="tertiary" disabled={busy} onClick={close}>
              Cancel
            </Button>
            <Button
              kind="danger"
              disabled={busy}
              renderIcon={busy ? BusyIcon : undefined}
              onClick={() => void confirm()}
            >
              {busy ? 'Delete…' : 'Delete'}
            </Button>
          </div>
        </Modal>
      )}
    </>
  );
};

export default DeleteOpeningButton;
