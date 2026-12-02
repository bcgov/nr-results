import type { FC } from 'react';

import ActivitySearchPanel, {
  type ActivitySelectProject,
} from '@/pages/search/ActivitySearchPanel';
import type { ActivitySearchRow } from '@/services/activitySearch';

import LookupModal from './LookupModal';

/**
 * RESULTS105 in "Activity Search and Select" mode, as RESULTS525 Maintain
 * Project's Add Activity opened it: the org unit is fixed to the project's,
 * rows have checkboxes, and Select returns the checked activities. The caller
 * performs the assignment (legacy RESULTS_105_ACTIVITY_SEARCH ASSIGN_ACTIVITIES)
 * and closes the modal.
 */
const ActivityLookup: FC<{
  open: boolean;
  project: ActivitySelectProject;
  onClose: () => void;
  onSelect: (rows: ActivitySearchRow[]) => void;
}> = ({ open, project, onClose, onSelect }) => (
  <LookupModal open={open} title="Activity Search and Select" onClose={onClose}>
    <ActivitySearchPanel project={project} onSelect={onSelect} />
  </LookupModal>
);

export default ActivityLookup;
