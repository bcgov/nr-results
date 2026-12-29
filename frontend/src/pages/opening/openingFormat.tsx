import type { FC, ReactNode } from 'react';

import { ApiRuleFailure } from '@/lib/ruleErrors';

/** Read-only empty placeholder (`—`) with screen-reader label ("No value") per UI patterns §2.1. */
export const EmptyValue: FC = () => (
  <span>
    <span aria-hidden="true">—</span>
    <span className="cds--visually-hidden">No value</span>
  </span>
);

/** Displays trimmed value when present, or `EmptyValue` (`—` / "No value"). */
export const orEmpty = (value: string | null | undefined): ReactNode => {
  const trimmed = value?.trim() ?? '';
  return trimmed !== '' ? trimmed : <EmptyValue />;
};

/** Normalizes legacy Y/N indicators to Yes/No text per UI patterns §2.2. */
export const yesNoText = (value: string | null | undefined): string => {
  const trimmed = value?.trim() ?? '';
  if (trimmed === '') return '';
  const upper = trimmed.toUpperCase();
  if (upper === 'Y' || upper === 'YES') return 'Yes';
  if (upper === 'N' || upper === 'NO') return 'No';
  return trimmed;
};

/** Renders Yes/No text or `EmptyValue` when empty. */
export const formatYesNo = (value: string | null | undefined): ReactNode => {
  const text = yesNoText(value);
  return text !== '' ? text : <EmptyValue />;
};

/** Red required marker (`*` in `text-error`) placed before required labels per UI patterns §1.1. */
export const RequiredLabel: FC<{ text: string }> = ({ text }) => (
  <>
    <span className="results-opening__required" aria-hidden="true">
      *
    </span>{' '}
    {text}
  </>
);

/** Extracts ordered legacy rule message strings from an API failure, or falls back to `message`. */
export function apiFailureMessages(failure: Error): string[] {
  if (failure instanceof ApiRuleFailure && failure.rules.length > 0) {
    return failure.rules.map((r) => r.message).filter((m) => m.trim() !== '');
  }
  return failure.message.trim() !== '' ? [failure.message] : [];
}
