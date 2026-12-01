import type { Me } from '@/context/me/MeContext';

import type { Criteria, Header, Row, SaveRequest } from './annualSilvApi';

/** Legacy screen action; buttons are `${A341}/<label>` (webade-action-grants.csv). */
export const A341 = 'RESULTS341ANNUALSILVACCOMPACTION';
export const A = {
  go: `${A341}/Go`,
  save: `${A341}/Save`,
  cancel: `${A341}/Cancel`,
  update: `${A341}/Update`,
  delete: `${A341}/Delete`,
  searchFile: `${A341}/searchFile`,
  searchMethod: `${A341}/searchMethod`,
} as const;

/** confirmDelete.js. */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';

/** The editor row (legacy `saveBean`); `id` / `revisionCount` are set after a row's Update. */
export interface EditorForm {
  id: number | null;
  revisionCount: number | null;
  baseCode: string;
  techniqueCode: string;
  methodCode: string;
  fundSourceCode: string;
  area: string;
}

export const EMPTY_EDITOR: EditorForm = {
  id: null,
  revisionCount: null,
  baseCode: '',
  techniqueCode: '',
  methodCode: '',
  fundSourceCode: '',
  area: '',
};

/** Legacy setDefaults: the district defaults to the user's org unit unless the user is at HQ (org level H). */
export function defaultCriteria(me: Me | null): Criteria {
  const org =
    me && me.orgLevel.toUpperCase() !== 'H' && me.orgUnitNo !== null ? String(me.orgUnitNo) : '';
  return { orgUnitNo: org, forestFileId: '', fiscalYear: '' };
}

/** The row's hidden `saveBean.*` copies: Update loads the row into the editor. */
export function editorOf(r: Row): EditorForm {
  return {
    id: r.silvActivitySummaryId,
    revisionCount: r.revisionCount,
    baseCode: r.baseCode,
    techniqueCode: r.techniqueCode,
    methodCode: r.methodCode,
    fundSourceCode: r.fundSourceCode,
    area: r.area,
  };
}

export function editorDirty(f: EditorForm): boolean {
  return (
    f.id !== null ||
    f.baseCode !== '' ||
    f.techniqueCode !== '' ||
    f.methodCode !== '' ||
    f.fundSourceCode !== '' ||
    f.area !== ''
  );
}

/** handleSave: org, licence and fiscal year come from the loaded header (legacy `dataBean`). */
export function saveRequest(h: Header, f: EditorForm): SaveRequest {
  return {
    orgUnitNo: h.orgUnitNo,
    forestFileId: h.forestFileId,
    fiscalYear: h.fiscalYear,
    baseCode: f.baseCode,
    techniqueCode: f.techniqueCode,
    methodCode: f.methodCode,
    fundSourceCode: f.fundSourceCode,
    area: f.area.trim(),
    revisionCount: f.revisionCount,
  };
}

/** processMethodSearchResults: base, technique and method from the SIL67 pick (when it has a base). */
export function applyActivityCode(
  f: EditorForm,
  row: { silvBaseCode: string; silvTechniqueCode: string | null; silvMethodCode: string | null },
): EditorForm {
  if (!row.silvBaseCode) return f;
  return {
    ...f,
    baseCode: row.silvBaseCode,
    techniqueCode: row.silvTechniqueCode ?? '',
    methodCode: row.silvMethodCode ?? '',
  };
}

/** The header's Client field: acronym (or number) and location. */
export function clientText(h: Header): string {
  return [h.clientAcronym, h.clientLocnCode].filter((s) => s !== '').join(' ');
}
