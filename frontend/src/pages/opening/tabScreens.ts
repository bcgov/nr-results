import type { FC } from 'react';

import ActivitiesTab from './activities/ActivitiesTab';
import AttachmentsScreen from './attachments/AttachmentsScreen';
import ForestCoverTab from './forestCover/ForestCoverTab';
import OpeningInquiryTab from './inquiry/OpeningInquiryTab';
import StockingStandardsTab from './stocking/StockingStandardsTab';
import LandStatusScreen from './landstatus/LandStatusScreen';
import MilestonesTab from './milestones/MilestonesTab';
import MultiTenureScreen from './tenure/MultiTenureScreen';
import OpeningProjectsTab from './projects/OpeningProjectsTab';

/**
 * The ported screen of each opening tab, by tab slug (routes/openingTabs.ts).
 * A tab without an entry shows the "not yet available" placeholder.
 *
 * Screen agents: register the tab's root component here, e.g.
 * `'multi-tenure': MultiTenureScreen`. It is mounted at
 * `/openings/:openingId/<slug>/*` inside the opening shell, so it can use
 * `useOpening()` and nested `<Routes>` for its own sub-screens (e.g.
 * 130-132 comments under `inquiry/comments`).
 */
export const OPENING_TAB_SCREENS: Partial<Record<string, FC>> = {
  'inquiry': OpeningInquiryTab,
  'multi-tenure': MultiTenureScreen,
  'stocking-standards': StockingStandardsTab,
  'activities': ActivitiesTab,
  'projects': OpeningProjectsTab,
  'forest-cover': ForestCoverTab,
  'milestones': MilestonesTab,
  'land-status': LandStatusScreen,
  'attachments': AttachmentsScreen,
};
