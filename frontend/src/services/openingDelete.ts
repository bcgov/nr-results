import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';

/** Body of DELETE /openings/{id} (backend opening.delete.OpeningDeleteRequest). */
export interface OpeningDeleteRequest {
  /** Legacy performKeyChangedTest payload: useOpening().keyCheck(). */
  keyCheck: TombstoneKeyCheck | null;
  /** OPENING.REVISION_COUNT as loaded (checked by the final delete). */
  revisionCount: number | null;
}

/**
 * RESULTS301 Delete (legacy MAINLINE('REMOVE') + RESULTS_DELETE_OPENING).
 * Resolves on 204; rejects with ApiRuleFailure carrying the legacy messages.
 */
export async function deleteOpening(
  openingId: number | string,
  request: OpeningDeleteRequest,
): Promise<void> {
  const res = await apiFetch(`/v1/results/openings/${encodeURIComponent(String(openingId))}`, {
    method: 'DELETE',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be deleted.');
}
