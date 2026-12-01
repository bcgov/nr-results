import type { Me } from '@/context/me/MeContext';
import type { Tombstone } from '@/services/openingTombstone';

/** Legacy screen action; buttons are `${SCREEN}/<label>`. */
export const SCREEN = 'RESULTS301OPENINGINQUIRYACTION';
export const SAVE = `${SCREEN}/Save`;
export const ADD = `${SCREEN}/Add`;
export const RETIRE = `${SCREEN}/Retire`;
export const SUMMARY_REPORT = `${SCREEN}/Summary Report`;
export const COMMENTS = `${SCREEN}/130Comments`;

const SA = 'RESULTS_SYSTEM_ADMIN';
const APPROVAL = 'RESULTS_APPROVAL';
/** Legacy ResultsUser rolesHierarchy, highest first. */
const HIERARCHY = [
  SA,
  APPROVAL,
  'RESULTS_PREVIEW',
  'RESULTS_DECLARATION',
  'RESULTS_UPDATE',
  'RESULTS_REPORTING',
  'RESULTS_VIEW_ONLY',
];

/** Legacy ResultsUser.hasAuthority(role) on the effective (highest) role. */
export function hasAuthority(me: Me | null, role: string): boolean {
  const have = HIERARCHY.indexOf(me?.effectiveRole ?? '');
  const need = HIERARCHY.indexOf(role);
  return have >= 0 && need >= 0 && have <= need;
}

/** getSaveDisabled (form 750-758): no opening, RET/AMG, or getSaveEnabled(Save) false. */
export function saveEnabled(tombstone: Tombstone | null, saveEnabledFor: (a: string) => boolean) {
  if (!tombstone) return false;
  if (['RET', 'AMG'].includes(tombstone.openingStatusCode)) return false;
  return saveEnabledFor(SAVE);
}

/**
 * getRetireDisabled (form 716-748): an opening is loaded, its status is not
 * RMD/RET/SUB/AMG, the user is SYSTEM_ADMIN or APPROVAL, and APPROVAL only in
 * the opening's org unit; plus the button's WebADE action.
 */
export function retireEnabled(
  tombstone: Tombstone | null,
  me: Me | null,
  can: (a: string) => boolean,
): boolean {
  if (!tombstone || !me) return false;
  if (['RMD', 'RET', 'SUB', 'AMG'].includes(tombstone.openingStatusCode)) return false;
  const role = me.effectiveRole;
  if (role !== SA && role !== APPROVAL) return false;
  if (role === APPROVAL && String(me.orgUnitNo ?? '') !== tombstone.keys.orgUnitNo) return false;
  return can(RETIRE);
}

/**
 * getOpeningStatusEnabled (form 1026-1053): NAR area 0 or blank, APPROVAL
 * authority or higher, and the status APP or FG.
 */
export function statusEnabled(tombstone: Tombstone | null, me: Me | null): boolean {
  if (!tombstone) return false;
  const nar = tombstone.narArea.trim() === '' ? 0 : Number(tombstone.narArea);
  if (nar > 0) return false;
  if (!hasAuthority(me, APPROVAL)) return false;
  return ['APP', 'FG'].includes(tombstone.openingStatusCode.toUpperCase());
}

/** getSpExemptEnabled: SYSTEM_ADMIN only ("Results has no use for this attribute"). */
export function spExemptEnabled(me: Me | null): boolean {
  return hasAuthority(me, SA);
}

/** getEhibitASpatialIndEnabled: a loaded opening whose (loaded) category ends with WL. */
export function exhibitAShown(loadedCategory: string): boolean {
  return loadedCategory.endsWith('WL');
}

/** Legacy JSP: a declared date is shown only when it is longer than 2 characters. */
export function isDeclaredDate(v: string): boolean {
  return v.length > 2;
}
