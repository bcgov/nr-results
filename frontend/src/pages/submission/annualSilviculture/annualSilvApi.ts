import { toRuleFailure } from '@/lib/ruleErrors';
import { apiFetch } from '@/services/apiFetch';

/** Backend opening.annualsilv.Annual341Views (RESULTS341). Texts are legacy's ('' = NULL). */
export interface Header {
  orgUnitNo: string;
  forestFileId: string;
  fiscalYear: string;
  clientAcronym: string;
  clientNumber: string;
  clientLocnCode: string;
  clientName: string;
  forestRegion: string;
  sbFundInd: string;
}

export interface Row {
  silvActivitySummaryId: number;
  baseCode: string;
  techniqueCode: string;
  methodCode: string;
  fundSourceCode: string;
  baseDesc: string;
  techniqueDesc: string;
  methodDesc: string;
  fundSourceDesc: string;
  area: string;
  revisionCount: number;
}

export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

export interface View {
  header: Header;
  rows: Row[];
  buttons: { save: boolean; update: boolean; delete: boolean };
  messages: UiMessage[];
}

export interface Criteria {
  orgUnitNo: string;
  forestFileId: string;
  fiscalYear: string;
}

export interface SaveRequest extends Criteria {
  baseCode: string;
  techniqueCode: string;
  methodCode: string;
  fundSourceCode: string;
  area: string;
  revisionCount: number | null;
}

const BASE = '/v1/results/annual-silviculture';

async function read(res: Response, fallback: string): Promise<View> {
  if (!res.ok) throw await toRuleFailure(res, fallback);
  return (await res.json()) as View;
}

/** Go (legacy MAINLINE GET). */
export async function getAccomplishments(c: Criteria): Promise<View> {
  const q = new URLSearchParams({
    orgUnitNo: c.orgUnitNo,
    forestFileId: c.forestFileId,
    fiscalYear: c.fiscalYear,
  });
  return read(
    await apiFetch(`${BASE}?${q.toString()}`),
    'The accomplishments could not be loaded.',
  );
}

/** Save: a new row (no id) or the row loaded with Update. */
export async function saveAccomplishment(id: number | null, body: SaveRequest): Promise<View> {
  const res = await apiFetch(
    id == null ? `${BASE}/accomplishments` : `${BASE}/accomplishments/${id}`,
    {
      method: id == null ? 'POST' : 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    },
  );
  return read(res, 'The accomplishment could not be saved.');
}

/** Delete (legacy REMOVE), then the re-GET. */
export async function deleteAccomplishment(row: Row): Promise<View> {
  const res = await apiFetch(
    `${BASE}/accomplishments/${row.silvActivitySummaryId}?revisionCount=${row.revisionCount}`,
    { method: 'DELETE' },
  );
  return read(res, 'The accomplishment could not be deleted.');
}
