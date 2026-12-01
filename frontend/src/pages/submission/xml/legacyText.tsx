import { Fragment, type ReactNode } from 'react';

/**
 * Renders legacy ESF message text safely (no innerHTML): `<BR>` (any case) and newlines become line breaks, and each
 * `%helpURL:<page>:<label>%` token (legacy HelpUrlProcessor) becomes a link to `<helpBaseUrl><page>` when an
 * http(s) base is configured, otherwise just its label. Everything else is shown as text.
 */

const TOKEN = /%helpURL:([^%]*):([^:%]*)%/g;

export interface TextPart {
  kind: 'text' | 'link' | 'break';
  text: string;
  href?: string;
}

const safeBase = (base: string): string => (/^https?:\/\//i.test(base.trim()) ? base.trim() : '');

/** Splits one line into text and help-link parts. */
function lineParts(line: string, base: string): TextPart[] {
  const parts: TextPart[] = [];
  let last = 0;
  for (const m of line.matchAll(TOKEN)) {
    const at = m.index ?? 0;
    if (at > last) parts.push({ kind: 'text', text: line.slice(last, at) });
    const [, page, label] = m;
    parts.push(
      base ? { kind: 'link', text: label, href: base + page } : { kind: 'text', text: label },
    );
    last = at + m[0].length;
  }
  if (last < line.length) parts.push({ kind: 'text', text: line.slice(last) });
  return parts;
}

/** The parts of a legacy text (exported for tests). */
export function legacyTextParts(text: string, helpBaseUrl = ''): TextPart[] {
  const base = safeBase(helpBaseUrl);
  const lines = (text ?? '').split(/<br\s*\/?>|\r?\n/i);
  const out: TextPart[] = [];
  lines.forEach((line, i) => {
    if (i > 0) out.push({ kind: 'break', text: '' });
    out.push(...lineParts(line, base));
  });
  return out;
}

/** React nodes for a legacy text. */
export function renderLegacyText(text: string, helpBaseUrl = ''): ReactNode {
  return legacyTextParts(text, helpBaseUrl).map((p, i) => {
    if (p.kind === 'break') return <br key={i} />;
    if (p.kind === 'link') {
      return (
        <a key={i} href={p.href} target="_blank" rel="noopener noreferrer">
          {p.text}
        </a>
      );
    }
    return <Fragment key={i}>{p.text}</Fragment>;
  });
}
