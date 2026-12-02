import { Button } from '@carbon/react';
import type { FC } from 'react';

import { Modal } from '@/components/Modal';

/**
 * RESULTS506 Additional Standards (legacy results506AdditionalStandards.jsp, a `window.open`
 * popup of RESULTS310): the additional standards of the SU on show and a Close button.
 * Legacy wrote the text unescaped into the page; here it is shown as text (HTML whitespace
 * rules kept: line breaks collapse as they did in the popup).
 */
const AdditionalStandardsModal: FC<{ open: boolean; text: string; onClose: () => void }> = ({
  open,
  text,
  onClose,
}) => (
  <Modal
    open={open}
    size="sm"
    modalHeading="RESULTS506 - Additional Standards"
    passiveModal
    className="results-dialog"
    preventCloseOnClickOutside
    onRequestClose={onClose}
  >
    <p className="stocking-standards__additional" data-testid="additional-standards">
      {text}
    </p>
    <div className="results-dialog__actions">
      <Button kind="primary" onClick={onClose}>
        Close
      </Button>
    </div>
  </Modal>
);

export default AdditionalStandardsModal;
