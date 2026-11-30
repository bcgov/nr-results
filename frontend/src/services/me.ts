import type { Me } from '@/context/me/MeContext';
import { apiFetch, readErrorMessage } from '@/services/apiFetch';

/** The caller's RESULTS user context and permitted legacy actions. */
export async function getMe(): Promise<Me> {
  const res = await apiFetch('/v1/results/me');
  if (!res.ok) {
    throw new Error(
      (await readErrorMessage(res)) || `Unable to load your profile (${res.status}).`,
    );
  }
  return (await res.json()) as Me;
}
