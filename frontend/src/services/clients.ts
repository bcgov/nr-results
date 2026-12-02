import { apiFetch } from '@/services/apiFetch';

/** A forest client's display name (legacy SIL_GET_CLIENT_NAME), or null when unknown. */
export async function getClientName(clientNumber: string): Promise<string | null> {
  const res = await apiFetch(`/v1/results/clients/${encodeURIComponent(clientNumber)}/name`);
  if (!res.ok) return null;
  const body = (await res.json()) as { clientName?: string };
  return body.clientName?.trim() || null;
}
