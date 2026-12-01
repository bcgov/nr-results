import { Fragment, type FC } from 'react';

import type { StdsHistorySpecies } from './historyApi';

/** One output piece of the compare rule: its text, and whether it is in the "changed" style. */
export interface ComparePart {
  /** Which piece: the compare value, the delimiter or the base value. */
  id: 'compare' | 'br' | 'base';
  text: string;
  changed: boolean;
  /** A `<br/>` delimiter (Name, Expiry Date, Objective, Geographic). */
  br?: boolean;
}

export interface CompareInput {
  base: string;
  compare: string;
  /** The base bean's id property ("" when the base side is empty). */
  baseId: string;
  /** The compare bean's id property ("" when the compare side is empty). */
  compareId: string;
  /** The base layer id, for the "()" deletion marker of layer and species values. */
  baseLayerId?: string;
  /** `delimiter="<br/>"`. */
  br?: boolean;
  /** The tag's normal style is itself red (layer values after a single/multi conversion). */
  normalChanged?: boolean;
}

/**
 * `resultsTags:compareSSHistText` (CompareSSHistTextTag.doStartTag):
 * - both values blank: nothing;
 * - both beans populated: the compare (previous) value, then, when the base (current) value differs,
 *   the delimiter (only when both are non-blank) and "(base)" in the changed style;
 * - only the compare bean: the compare value, then "()" when the base layer exists (a deletion);
 * - only the base bean: the base value in the changed style (unless equal to the compare text).
 * The base piece uses the normal style when it equals the compare text.
 */
export function compareParts(i: CompareInput): ComparePart[] {
  const base = i.base ?? '';
  const compare = i.compare ?? '';
  if (!base.trim() && !compare.trim()) return [];
  const normal = !!i.normalChanged;
  const baseChanged = compare === base ? normal : true;
  const hasBase = !!i.baseId.trim();
  const hasCompare = !!i.compareId.trim();
  if (hasCompare && hasBase) {
    const out: ComparePart[] = [{ id: 'compare', text: compare, changed: normal }];
    if (compare !== base) {
      if (base.trim() && compare.trim() && i.br)
        out.push({ id: 'br', text: '', changed: false, br: true });
      out.push({ id: 'base', text: `(${base})`, changed: baseChanged });
    }
    return out;
  }
  if (hasCompare) {
    const out: ComparePart[] = [{ id: 'compare', text: compare, changed: normal }];
    if (i.baseLayerId?.trim()) out.push({ id: 'base', text: '()', changed: baseChanged });
    return out;
  }
  if (hasBase) return [{ id: 'base', text: base, changed: baseChanged }];
  return [];
}

/** Renders {@link compareParts}; pieces are separated by a space as the tag's newlines were. */
export const CompareText: FC<CompareInput & { testId?: string }> = ({ testId, ...input }) => {
  const parts = compareParts(input);
  return (
    <span data-testid={testId}>
      {parts.map((p, k) =>
        p.br ? (
          <br key={p.id} />
        ) : (
          <Fragment key={p.id}>
            {k > 0 && !parts[k - 1].br && ' '}
            <span className={p.changed ? 'changed' : undefined}>{p.text}</span>
          </Fragment>
        ),
      )}
    </span>
  );
};

/** One row of `resultsTags:coIterate` over the base and compare species of the shown layer. */
export interface SpeciesPair {
  base: StdsHistorySpecies | null;
  compare: StdsHistorySpecies | null;
}

/**
 * `CoIterator` with `SpeciesCodeComparator`: both lists sorted by species code, walked together;
 * equal codes pair up, otherwise the smaller code comes alone.
 */
export function coIterate(
  base: StdsHistorySpecies[],
  compare: StdsHistorySpecies[],
): SpeciesPair[] {
  const cmp = (a: StdsHistorySpecies, b: StdsHistorySpecies) =>
    a.speciesCode < b.speciesCode ? -1 : a.speciesCode > b.speciesCode ? 1 : 0;
  const l = [...base].sort(cmp);
  const r = [...compare].sort(cmp);
  const out: SpeciesPair[] = [];
  let i = 0;
  let j = 0;
  while (i < l.length || j < r.length) {
    const order = i >= l.length ? 1 : j >= r.length ? -1 : cmp(l[i], r[j]);
    if (order < 0) out.push({ base: l[i++], compare: null });
    else if (order > 0) out.push({ base: null, compare: r[j++] });
    else out.push({ base: l[i++], compare: r[j++] });
  }
  return out;
}

/** How a species pair shows in one of the two species tables (results314StdsHistoryDetail.jsp). */
export type SpeciesRowKind =
  /** Shown with the plain / added / deleted rule (both, base only, compare only). */
  | 'normal'
  /** Moved between the lists: compare shown with "()" (deleted here). */
  | 'movedOut'
  /** Moved between the lists: base shown in the changed style (added here). */
  | 'movedIn'
  | 'hidden';

/**
 * The preferred table shows a pair when neither side is acceptable ('N'); the acceptable table
 * when neither side is preferred ('Y'). Since FY2017Q2 a species moved between the lists shows in
 * the list it left as deleted and in the list it joined as added.
 */
export function speciesRowKind(p: SpeciesPair, table: 'preferred' | 'acceptable'): SpeciesRowKind {
  const b = p.base?.preferredInd ?? '';
  const c = p.compare?.preferredInd ?? '';
  const mine = table === 'preferred' ? 'Y' : 'N';
  const other = table === 'preferred' ? 'N' : 'Y';
  if (b !== other && c !== other) return 'normal';
  if (c === mine && b === other) return 'movedOut';
  if (c === other && b === mine) return 'movedIn';
  return 'hidden';
}
