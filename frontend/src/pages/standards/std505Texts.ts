/** RESULTS505 legacy texts, verbatim (results505StdsProposal.jsp, confirm505SaveApprovedRecord.jsp). */
export const TITLE_505 = 'Standards Proposal';
export const TITLE_205 = 'Standards Proposal';
export const DELETE_TEXT = 'Are you sure you want to delete?';
export const DESCRIPTION_REQUIRED = 'The description field must be entered.';
export const CLIENT_EXISTS = 'Client already exists.';

/**
 * confirm505SaveApprovedRecord.jsp. Legacy opened it with `confirmAccept`, which was commented out, so every
 * Save / Copy Layers / Delete on a regime in use failed with a JavaScript error; here the prompt works.
 */
export const inUseText = (count: string): string[] => [
  'The Standards Regime you are attempting to modify is in use by existing Stocking Standards. If you modify the Regime, the changes will not be carried through to the Stocking Standards that use this Regime.',
  `Currently, this regime is used by ${count} stocking standard(s), do you wish to continue?`,
];

/** Layer tabs in legacy order (results505tabs.jsp). */
export const LAYER_TABS: { code: string; label: string }[] = [
  { code: 'I', label: 'Single' },
  { code: '4', label: 'Layer 4 - Regen' },
  { code: '3', label: 'Layer 3 - Sapling' },
  { code: '2', label: 'Layer 2 - Pole' },
  { code: '1', label: 'Layer 1 - Mature' },
];

/** Where Back goes (legacy bucket p_processRequest). */
export const backPath = (from: string | undefined, regimeId: number | null): string => {
  switch (from) {
    case 'inbox':
      return '/inbox';
    case 'search':
      return '/search/standards';
    case 'eventTracking':
      return '/event-tracking/standards';
    case 'review':
      return regimeId !== null ? `/standards/${regimeId}/review` : '/admin/standards';
    default:
      return '/admin/standards';
  }
};
