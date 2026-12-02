import type { ROLE_TYPE } from './types';

/** Display labels for the RESULTS roles. */
export const ROLE_LABEL: Record<ROLE_TYPE, string> = {
  RESULTS_SYSTEM_ADMIN: 'System Administrator',
  RESULTS_APPROVAL: 'Approver',
  RESULTS_PREVIEW: 'Pre-Approver',
  RESULTS_DECLARATION: 'Declaration',
  RESULTS_UPDATE: 'Update',
  RESULTS_REPORTING: 'Reporting',
  RESULTS_VIEW_ONLY: 'View Only',
  RESULTS_PROJECT_UPDATE: 'Project Update',
  RESULTS_PROJECT_VIEW: 'Project View',
};
