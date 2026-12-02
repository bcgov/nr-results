import { apiFetch } from '@/services/apiFetch';
import { postSearch } from '@/services/paged';

/** SIL21 criteria (backend ClientSearchRequest). */
export interface ClientSearchCriteria {
  clientAcronym: string;
  clientNumber: string;
  clientName: string;
  legalFirstName: string;
  legalMiddleName: string;
}

export const EMPTY_CLIENT_CRITERIA: ClientSearchCriteria = {
  clientAcronym: '',
  clientNumber: '',
  clientName: '',
  legalFirstName: '',
  legalMiddleName: '',
};

/** One SIL21 row: one per client location. */
export interface ClientSearchRow {
  clientNumber: string;
  clientAcronym: string | null;
  displayClientNumber: string;
  clientName: string | null;
  legalFirstName: string | null;
  legalMiddleName: string | null;
  /** What callers receive on Select (legacy getDisplay_name()). */
  displayName: string;
  clientLocnCode: string;
  clientLocnName: string | null;
  city: string | null;
  clientStatusCode: string | null;
}

export const searchClients = (criteria: ClientSearchCriteria, page: number) =>
  postSearch<ClientSearchCriteria, ClientSearchRow>('/v1/results/client-search', criteria, page);

/**
 * GET client-search/suggest — the type-ahead behind every client field (components/ClientComboBox, as
 * nr-fta's): up to 20 client locations whose number (typed digits) or name contains the text. A licensee
 * only gets their own clients.
 */
export async function suggestClients(q: string): Promise<ClientSearchRow[]> {
  const res = await apiFetch(`/v1/results/client-search/suggest?q=${encodeURIComponent(q)}`);
  if (!res.ok) throw new Error(`Client suggestions failed (${res.status})`);
  return (await res.json()) as ClientSearchRow[];
}
