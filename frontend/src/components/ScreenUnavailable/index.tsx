import { Locked, WarningAlt } from '@carbon/icons-react';
import { InlineNotification } from '@carbon/react';
import { use, useEffect, type FC } from 'react';

import EmptyState from '@/components/EmptyState/EmptyState';
import { NotificationContext } from '@/context/notification/NotificationContext';

type Props = {
  /** Short reason, e.g. "Not authorized" or "Project not found". */
  title: string;
  /** The message, e.g. the legacy "Project ID not found in RESULTS." */
  message: string;
  /** Lock pictogram for a permission refusal; a warning sign otherwise. */
  kind?: 'not-authorized' | 'not-found';
};

/**
 * A screen that cannot show anything (no permission, unknown id): the message goes to the error
 * snackbar, as every error does, and the page keeps a short placeholder saying why it is empty,
 * so it is not blank once the snackbar is closed. Without a NotificationProvider (a screen
 * rendered alone in a unit test) the message is shown inline instead.
 */
const ScreenUnavailable: FC<Props> = ({ title, message, kind = 'not-found' }) => {
  const ctx = use(NotificationContext);
  useEffect(() => {
    if (!ctx) return;
    const handle = ctx.display({ kind: 'error', timeout: 0, title, subtitle: message });
    return () => ctx.clear(handle);
  }, [ctx, title, message]);
  if (!ctx) {
    return (
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title={title}
        subtitle={message}
      />
    );
  }
  return (
    <EmptyState
      icon={kind === 'not-authorized' ? <Locked size={48} /> : <WarningAlt size={48} />}
      title={title}
      body={message}
    />
  );
};

export default ScreenUnavailable;
