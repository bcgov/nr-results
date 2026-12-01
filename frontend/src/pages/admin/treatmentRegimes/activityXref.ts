import type { CodeEntry } from '@/services/codeLists';

/**
 * The legacy `<resultsTags:silvBaseTechMethFundFilter>` dropdown filter (SilvBaseTechMethFundFilterTag +
 * javascript/silvBaseTechMethFundFilter.js): Base lists every base of `results.lookup.baseTechMethXref`;
 * Tech lists the techniques of the chosen base; Method the methods of the chosen base and technique; the three
 * Objectives the objectives of the chosen base (`results.lookup.silvBaseObjectiveXref`). Codes are
 * `base;tech;method` with ' ' for NULL, descriptions `desc;desc;desc` (expired ones starred).
 */
export interface Option {
  code: string;
  label: string;
}

interface XrefRow {
  base: string;
  tech: string;
  method: string;
  baseLabel: string;
  techLabel: string;
  methodLabel: string;
}

const part = (s: string, i: number) => (s.split(';')[i] ?? '').trim();

export function parseTechMeth(entries: CodeEntry[]): XrefRow[] {
  return entries.map((e) => ({
    base: part(e.code, 0),
    tech: part(e.code, 1),
    method: part(e.code, 2),
    baseLabel: part(e.description, 0),
    techLabel: part(e.description, 1),
    methodLabel: part(e.description, 2),
  }));
}

/** legacy addToDropDown skips a value already listed. */
function unique(options: Option[]): Option[] {
  const seen = new Set<string>();
  return options.filter((o) => (seen.has(o.code) ? false : (seen.add(o.code), true)));
}

export const baseOptions = (rows: XrefRow[]): Option[] =>
  unique(rows.map((r) => ({ code: r.base, label: r.baseLabel })));

export const techOptions = (rows: XrefRow[], base: string): Option[] =>
  unique(rows.filter((r) => r.base === base).map((r) => ({ code: r.tech, label: r.techLabel })));

export const methodOptions = (rows: XrefRow[], base: string, tech: string): Option[] =>
  unique(
    rows
      .filter((r) => r.base === base && r.tech === tech)
      .map((r) => ({ code: r.method, label: r.methodLabel })),
  );

export const objectiveOptions = (entries: CodeEntry[], base: string): Option[] =>
  unique(
    entries
      .filter((e) => part(e.code, 0) === base)
      .map((e) => ({ code: part(e.code, 1), label: part(e.description, 1) })),
  );
