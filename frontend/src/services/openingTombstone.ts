import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';

/**
 * The 13 tombstone key fields (backend opening.tombstone.TombstoneKeys). All
 * strings, as legacy's VARCHAR2 parameters; '' means empty.
 */
export interface TombstoneKeys {
  orgUnitNo: string;
  clientNumber: string;
  clientLocnCode: string;
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
  openingId: string;
  licenseeOpeningId: string;
  forestFileId: string;
  cuttingPermitId: string;
  timberMark: string;
  cutBlockId: string;
}

export const EMPTY_KEYS: TombstoneKeys = {
  orgUnitNo: '',
  clientNumber: '',
  clientLocnCode: '',
  openingNumber1: '',
  openingNumber2: '',
  openingNumber3: '',
  openingNumber4: '',
  openingId: '',
  licenseeOpeningId: '',
  forestFileId: '',
  cuttingPermitId: '',
  timberMark: '',
  cutBlockId: '',
};

/** The opening header (backend opening.tombstone.Tombstone). Area texts are legacy-formatted. */
export interface Tombstone {
  keys: TombstoneKeys;
  openingStatusCode: string;
  openingStatusDesc: string;
  clientName: string;
  exhibitAArea: string;
  disturbanceGrossArea: string;
  narArea: string;
  forestCoverArea: string;
  openingGrossArea: string;
  openCategoryCode: string;
  openingRevisionCount: number | null;
  /** Legacy getSaveEnabled steps 2-3 (SYSTEM_ADMIN or opening security). */
  editEnabled: boolean;
  /** USER_CAN_UPDATE_OPENING (the server's write fence). */
  canUpdate: boolean;
}

/**
 * Sent with every opening save/delete/status request (backend
 * opening.write.TombstoneKeyCheck): legacy performKeyChangedTest.
 */
export interface TombstoneKeyCheck {
  openingId: number;
  loaded: TombstoneKeys;
  current: TombstoneKeys;
}

/** The tombstone of an opening (legacy tab auto-fill). */
export async function getTombstone(openingId: string | number): Promise<Tombstone> {
  const res = await apiFetch(
    `/v1/results/openings/${encodeURIComponent(String(openingId))}/tombstone`,
  );
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be loaded.');
  return (await res.json()) as Tombstone;
}

/** The tombstone Go: `criteria` as typed, `current` = the keys of the tombstone shown (null if none). */
export async function searchTombstone(
  criteria: TombstoneKeys,
  current: TombstoneKeys | null,
): Promise<Tombstone> {
  const res = await apiFetch('/v1/results/openings/tombstone-search', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ criteria, current }),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be found.');
  return (await res.json()) as Tombstone;
}

/** Legacy performKeyChangedTest over all 13 keys (register R16 fixed). */
export function keysDiffer(a: TombstoneKeys, b: TombstoneKeys): boolean {
  return (Object.keys(EMPTY_KEYS) as (keyof TombstoneKeys)[]).some((k) => a[k] !== b[k]);
}
