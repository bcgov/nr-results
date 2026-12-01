import { useContext, useEffect } from 'react';

import { ApiRuleFailure } from '@/lib/ruleErrors';

import { NotificationContext } from './NotificationContext';

/** A legacy message from the API (UiMessage on the backend). */
export type ToastableMessage = { kind: string; text: string };

const TITLE_RULES = 'Please correct the following';

/** Toast text for a failed request: the legacy rule messages one per line, or the single message. */
export function failureToast(failure: Error): { title: string; subtitle?: string } {
  const rules = failure instanceof ApiRuleFailure ? failure.rules : [];
  return rules.length > 0
    ? { title: TITLE_RULES, subtitle: rules.map((r) => r.message).join('\n') }
    : { title: failure.message };
}

/**
 * Shows a failed request as an error snackbar (as nr-fta / nr-fsp-new), and takes it down again
 * when the failure is cleared (a later successful request), unless another toast has replaced it.
 * Field-level messages stay on the fields (`fieldError` → `invalidText`).
 *
 * Returns false when there is no NotificationProvider above (unit tests that render a screen on
 * its own), so the caller can fall back to showing the message inline.
 */
export function useErrorToast(failure: Error | null | undefined): boolean {
  const ctx = useContext(NotificationContext);
  useEffect(() => {
    if (!ctx || !failure) return;
    const handle = ctx.display({ kind: 'error', timeout: 0, ...failureToast(failure) });
    return () => ctx.clear(handle);
  }, [ctx, failure]);
  return !!ctx;
}

/**
 * Legacy message lists (UiMessage[] after a save or search): the ERROR messages go to one error
 * snackbar, one per line; the rest (confirmations, "No records found.") are returned for the
 * screen to show inline as before. Without a provider (unit tests) nothing is taken out.
 */
export function useMessageToasts<M extends ToastableMessage>(
  messages: readonly M[] | null | undefined,
): M[] {
  const ctx = useContext(NotificationContext);
  const list = messages ?? [];
  const errors = ctx ? list.filter((m) => m.kind.toUpperCase() === 'ERROR') : [];
  const text = errors.map((m) => m.text).join('\n');
  useEffect(() => {
    if (!ctx || !text) return;
    const multi = text.includes('\n');
    const handle = ctx.display(
      multi
        ? { kind: 'error', timeout: 0, title: TITLE_RULES, subtitle: text }
        : { kind: 'error', timeout: 0, title: text },
    );
    return () => ctx.clear(handle);
    // Re-shown when the message list itself changes (a new save), not on every render.
    // eslint-disable-next-line @eslint-react/exhaustive-deps
  }, [ctx, messages]);
  return ctx ? list.filter((m) => m.kind.toUpperCase() !== 'ERROR') : [...list];
}
