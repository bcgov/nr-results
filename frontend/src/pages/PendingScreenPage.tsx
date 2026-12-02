import type { FC } from 'react';
import { InlineNotification } from '@carbon/react';

import PageLayout from './PageLayout';

/**
 * Placeholder for a legacy screen whose port is still in progress. Each one
 * names the legacy screen it replaces so the gap is visible, not silent.
 */
const PendingScreenPage: FC<{ title: string; legacyScreen: string }> = ({
  title,
  legacyScreen,
}) => (
  <PageLayout title={title}>
    <InlineNotification
      kind="info"
      lowContrast
      hideCloseButton
      title="Not yet available"
      subtitle={`This screen (legacy ${legacyScreen}) is being ported to the new RESULTS application.`}
    />
  </PageLayout>
);

export default PendingScreenPage;
