import type { FC } from 'react';

import ScreenUnavailable from '@/components/ScreenUnavailable';

/**
 * A screen whose WebADE entry action the user lacks (legacy security error): an error snackbar,
 * and a placeholder in the page saying why it is empty (components/ScreenUnavailable).
 */
const NotAuthorized: FC<{ subtitle?: string }> = ({
  subtitle = 'You are not authorized to view this screen.',
}) => <ScreenUnavailable kind="not-authorized" title="Not authorized" message={subtitle} />;

export default NotAuthorized;
