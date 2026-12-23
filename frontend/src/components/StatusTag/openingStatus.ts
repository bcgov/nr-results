export type OpeningTagType =
  'gray' | 'green' | 'teal' | 'blue' | 'purple' | 'magenta' | 'red' | 'outline';

const OPENING_STATUSES: Record<string, { label: string; type: OpeningTagType }> = {
  DFT: { label: 'Draft', type: 'gray' },
  APP: { label: 'Approved', type: 'green' },
  FG: { label: 'Free growing', type: 'teal' },
  SUB: { label: 'Submitted', type: 'blue' },
  AMD: { label: 'Amended', type: 'purple' },
  AMG: { label: 'Amalgamate', type: 'magenta' },
  RET: { label: 'Retired', type: 'red' },
  RMD: { label: 'Removed', type: 'outline' },
};

/** Read-only Opening status label and FDS/Carbon Tag colour (#15 / #26). */
export const openingStatus = (
  code: string | null | undefined,
): { label: string; type: OpeningTagType } | null => {
  const c = code?.trim().toUpperCase();
  if (!c) return null;
  return OPENING_STATUSES[c] ?? { label: c, type: 'gray' };
};
