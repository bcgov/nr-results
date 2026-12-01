import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { CodeEntry } from '@/services/codeLists';

/** Legacy RESULTS515 action; buttons are `${A515}/<label>` (RESULTS_APPROVAL and RESULTS_SYSTEM_ADMIN). */
export const A515 = 'RESULTS515DISTRICTOPTIONSACTION';

/** Backend Dist515Context. */
export interface DistrictOptionsContext {
  defaultOrgUnitNo: number | null;
  /** Legacy hasMultipleOrgUnits(): the District select is enabled. */
  canSelectDistrict: boolean;
  orgUnits: CodeEntry[];
}

/** Backend Dist515Options. */
export interface DistrictOptions {
  orgUnitNo: number | null;
  orgUnitCode: string;
  orgUnitName: string;
  /** "Y" = Autogenerate Opening Numbers. */
  openingNoGenerate: string;
  inboxNotifierEmail: string;
  /** null until the district has a profile row. */
  revisionCount: number | null;
  canSave: boolean;
}

export interface DistrictOptionsSaveRequest {
  searchOrgUnitNo: number | null;
  orgUnitNo: number | null;
  openingNoGenerate: 'Y' | 'N';
  inboxNotifierEmail: string;
  revisionCount: number | null;
}

const BASE = '/v1/results/admin/district-options';

async function read<T>(res: Response, fallback: string): Promise<T> {
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as T;
}

export const getDistrictOptionsContext = async () =>
  read<DistrictOptionsContext>(
    await apiFetch(`${BASE}/context`),
    'The district list could not be loaded.',
  );

export const getDistrictOptions = async (orgUnitNo: number | null) =>
  read<DistrictOptions>(
    await apiFetch(
      orgUnitNo === null ? BASE : `${BASE}?orgUnitNo=${encodeURIComponent(orgUnitNo)}`,
    ),
    'The district options could not be loaded.',
  );

export const saveDistrictOptions = async (req: DistrictOptionsSaveRequest) =>
  read<DistrictOptions>(
    await apiFetch(BASE, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(req),
    }),
    'The district options could not be saved.',
  );
