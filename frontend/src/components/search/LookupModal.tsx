import type { FC, ReactNode } from 'react';

import { Modal } from '@/components/Modal';

/**
 * Hosts a search panel as a lookup (legacy "sub-search", docs/legacy/screens.md
 * 0.1): the panel is rendered with an onSelect, so each row shows Select,
 * and the modal closes when one is picked or on its close X (legacy Back).
 * Built as nr-fta's UserSearchModal: a passive dialog sized for a search, the
 * panel's own buttons inside it, no footer.
 */
const LookupModal: FC<{
  open: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
}> = ({ open, title, onClose, children }) => (
  <Modal
    open={open}
    modalHeading={title}
    passiveModal
    size="lg"
    className="results-dialog results-lookup-modal"
    hasScrollingContent
    onRequestClose={onClose}
  >
    {open ? children : null}
  </Modal>
);

export default LookupModal;
