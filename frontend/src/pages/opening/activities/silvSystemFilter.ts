import type { CodeEntry } from '@/services/codeLists';

export interface Option {
  value: string;
  label: string;
}

/** One `results.lookup.silvSysVarPhaseXref` row: code `system;variant;phase`, description likewise. */
interface XrefRow {
  system: string;
  variant: string;
  phase: string;
  variantLabel: string;
  phaseLabel: string;
}

function parse(xref: CodeEntry[]): XrefRow[] {
  return xref.map((e) => {
    const [system = '', variant = '', phase = ''] = e.code.split(';');
    const [, variantLabel = '', phaseLabel = ''] = e.description.split(';');
    return {
      system: system.trim(),
      variant: variant.trim(),
      phase: phase.trim(),
      variantLabel: variantLabel.trim(),
      phaseLabel: phaseLabel.trim(),
    };
  });
}

function dedupe(options: Option[]): Option[] {
  const seen = new Set<string>();
  return options.filter((o) => (seen.has(o.value) ? false : (seen.add(o.value), true)));
}

/** System select: the code list (label = code), then any xref system not in it (legacy addToDropDown). */
export function systemOptions(systems: CodeEntry[], xref: CodeEntry[]): Option[] {
  return dedupe([
    ...systems.map((c) => ({ value: c.code, label: c.code })),
    ...parse(xref).map((r) => ({ value: r.system, label: r.system })),
  ]).filter((o) => o.value !== '');
}

/** `filterOnSystem`: the xref variants of the selected system (a NULL variant is the blank option). */
export function variantOptions(xref: CodeEntry[], system: string): Option[] {
  return dedupe(
    parse(xref)
      .filter((r) => r.system === system && r.variant !== '')
      .map((r) => ({ value: r.variant, label: r.variantLabel || r.variant })),
  );
}

/**
 * `filterOnVariant`: the xref cut phases of the selected system and variant. Legacy kept a NULL variant as a
 * separate " " option, so with the blank option selected no phase was listed; here blank matches a NULL variant
 * (the bean setters trimmed " " to blank anyway).
 */
export function phaseOptions(xref: CodeEntry[], system: string, variant: string): Option[] {
  return dedupe(
    parse(xref)
      .filter((r) => r.system === system && r.variant === variant && r.phase !== '')
      .map((r) => ({ value: r.phase, label: r.phaseLabel || r.phase })),
  );
}
