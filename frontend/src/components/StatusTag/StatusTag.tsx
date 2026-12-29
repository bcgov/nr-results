import { Tag } from '@carbon/react';
import type { FC } from 'react';
import type { OpeningTagType } from './openingStatus';
import './StatusTag.css';

// Map a status description to a pill variant. Substring matching keeps it
// resilient to the slightly different wordings each list endpoint returns
// (e.g. "Submitted" vs "Submitted - under review").
const statusVariant = (desc: string): string => {
  const d = desc.toLowerCase();
  if (d.includes('draft')) return 'draft';
  // The Workflow tab labels a returned-to-draft (DFT) decision as
  // "Clarification Requested" — same lifecycle state as Draft, so share
  // its colour.
  if (d.includes('clarification')) return 'draft';
  if (d.includes('submit')) return 'submitted';
  if (d.includes('in effect') || d.includes('in-effect') || d.includes('effective'))
    return 'in-effect';
  if (d.includes('approv')) return 'approved';
  // Client (FOREST_CLIENT) status: "Active" is green. Guard against
  // "inactive"/"deactivated" so only a truly active client goes green.
  if (d.includes('active') && !d.includes('inactive')) return 'approved';
  if (d.includes('reject')) return 'rejected';
  if (d.includes('expir')) return 'expired';
  if (d.includes('cancel')) return 'cancelled';
  if (d.includes('retir')) return 'retired';
  if (d.includes('delet')) return 'deleted';
  if (d.includes('heard') || d.includes('opportun')) return 'opportunity';
  if (d.includes('updat')) return 'update';
  return 'default';
};

interface StatusTagProps {
  /** The status description text shown inside the pill. */
  status: string;
  /**
   * The colour, when the caller knows it from the status code — for code sets
   * whose descriptions the matcher above cannot read (e.g. client status codes,
   * StatusTag/clientStatus.ts). Falls back to matching on `status` when absent.
   */
  variant?: string;
  /** Carbon/FDS read-only Tag colour (used for Opening status codes per #15 / #26). */
  tagType?: OpeningTagType;
  /** Carbon Tag size when `tagType` is used (defaults to `md`). */
  size?: 'sm' | 'md';
  /** Extra classes. */
  className?: string;
}

/**
 * FSP / Carbon status pill, shared across list pages.
 */
const StatusTag: FC<StatusTagProps> = ({ status, variant, tagType, size = 'md', className }) =>
  tagType ? (
    <Tag type={tagType} size={size} className={className}>
      {status}
    </Tag>
  ) : (
    <span
      className={`bc-status-tag bc-status-tag--${variant ?? statusVariant(status)}${
        className ? ` ${className}` : ''
      }`}
    >
      {status}
    </span>
  );

export default StatusTag;
