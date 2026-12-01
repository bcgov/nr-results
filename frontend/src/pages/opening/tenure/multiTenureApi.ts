import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/**
 * One listed tenure (backend opening.tenure.TenureRow, legacy
 * RESULTS_305_MULTI_TENURE.GET). Texts are trimmed, '' for NULL.
 */
export interface TenureRow {
  cutBlockOpenAdminId: number;
  forestFileId: string;
  cuttingPermitId: string;
  cutBlockId: string;
  timberMark: string;
  plannedGrossBlockArea: string;
  plannedNetBlockArea: string;
  /** 'Yes' / 'No' / '' (legacy DECODE). */
  openingPrimeLicenceInd: string;
  openingId: string;
  revisionCount: number;
  blkForestFileId: string;
  blkCutPermitId: string;
  blockStatusSt: string;
}

export interface MultiTenure {
  openingId: number;
  rows: TenureRow[];
}

/** Save: no revisionCount adds a tenure; with one, the row's prime indicator is changed. */
export interface TenureSaveRequest {
  keyCheck: TombstoneKeyCheck | null;
  cutBlockOpenAdminId: number | null;
  revisionCount: number | null;
  forestFileId: string;
  cuttingPermitId: string;
  cutBlockId: string;
  timberMark: string;
  /** 'Yes' / 'No' (or '' when an Update loaded a row with no indicator, as legacy could). */
  primeLicenceInd: string;
}

/** Delete: the row's listed values (legacy posted them as hidden fields). */
export interface TenureDeleteRequest {
  keyCheck: TombstoneKeyCheck | null;
  revisionCount: number;
  forestFileId: string;
  cuttingPermitId: string;
  cutBlockId: string;
  timberMark: string;
  primeLicenceInd: string;
}

const base = (openingId: number) =>
  `/v1/results/openings/${encodeURIComponent(String(openingId))}/tenures`;

export async function getTenures(openingId: number): Promise<MultiTenure> {
  const res = await apiFetch(base(openingId));
  if (!res.ok) throw await toRuleFailure(res, 'The tenures could not be loaded.');
  return (await res.json()) as MultiTenure;
}

export async function saveTenure(openingId: number, req: TenureSaveRequest): Promise<MultiTenure> {
  const res = await apiFetch(base(openingId), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The tenure could not be saved.');
  return (await res.json()) as MultiTenure;
}

export async function deleteTenure(
  openingId: number,
  cutBlockOpenAdminId: number,
  req: TenureDeleteRequest,
): Promise<MultiTenure> {
  const res = await apiFetch(
    `${base(openingId)}/${encodeURIComponent(String(cutBlockOpenAdminId))}/delete`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(req),
    },
  );
  if (!res.ok) throw await toRuleFailure(res, 'The tenure could not be deleted.');
  return (await res.json()) as MultiTenure;
}
