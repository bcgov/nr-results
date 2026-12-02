import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** One OPENING_LAND_STATUS row as RESULTS_330_LAND_STATUS formatted it (backend LandStatusScreen.Row). */
export interface LandStatusRow {
  /** YYYY-MM-DD */
  openingLandStatusDate: string;
  npUnnArea: string;
  npNatArea: string;
  npForArea: string;
  totalNp: string;
  nsrNplArea: string;
  nsrPlArea: string;
  nsrNatArea: string;
  totalNsr: string;
  srArtArea: string;
  srNatArea: string;
  totalImm: string;
  matArea: string;
  ncBrArea: string;
  totalOther: string;
  fgNormArea: string;
  grandTotal: string;
}

/** RESULTS330 Land Status (backend LandStatusScreen). Indicators are "Yes" / "No". */
export interface LandStatus {
  postHarvestInd: string;
  regenInd: string;
  freeGrowInd: string;
  /** Newest first. */
  rows: LandStatusRow[];
}

export async function getLandStatus(openingId: number): Promise<LandStatus> {
  const res = await apiFetch(
    `/v1/results/openings/${encodeURIComponent(String(openingId))}/land-status`,
  );
  if (!res.ok) throw await toRuleFailure(res, 'The land status could not be loaded.');
  return (await res.json()) as LandStatus;
}

/**
 * Where "Forest Cover Details" goes: RESULTS321 Forest Cover Details under the
 * Forest Cover tab. Legacy (`Results330LandStatusAction` FCDetail) put the
 * record's status date into session `fc_date` for every record except the
 * first (newest), so 321 showed the current forest cover for the first record
 * and the archived forest cover of that date for the others.
 */
export function forestCoverDetailPath(
  openingId: number,
  index: number,
  statusDate: string,
): string {
  const base = `/openings/${openingId}/forest-cover/detail`;
  return index === 0 ? base : `${base}?landStatusDate=${encodeURIComponent(statusDate)}`;
}
