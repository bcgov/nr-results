import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { PagedResult } from '@/services/paged';

/** One SIL35 row (backend SilvSystemSearchRow). RESULTS316 takes the three codes on Select. */
export interface SilvSystemSearchRow {
  silvSystemCode: string;
  silvSystemVariantCode: string | null;
  silvCutPhaseCode: string;
  description: string | null;
}

/** SIL35 has no criteria: it lists every system / variant / cut phase combination. */
export async function searchSilvSystems(page: number): Promise<PagedResult<SilvSystemSearchRow>> {
  const res = await apiFetch(`/v1/results/silviculture-system-search?page=${page}`);
  if (!res.ok) throw await toRuleFailure(res, 'The search could not be completed.');
  return (await res.json()) as PagedResult<SilvSystemSearchRow>;
}
