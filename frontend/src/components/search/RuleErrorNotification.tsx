import { InlineNotification } from '@carbon/react';
import type { FC } from 'react';

import { useErrorToast } from '@/context/notification/useErrorToast';
import { ApiRuleFailure } from '@/lib/ruleErrors';

/**
 * Shows a failed request as an error snackbar (top right, stays until closed), like the sibling
 * apps: the legacy rule messages one per line, or the single message. Renders nothing in the
 * page. Only without a NotificationProvider (a screen rendered alone in a unit test) does it fall
 * back to the inline notification below.
 */
const RuleErrorNotification: FC<{
  failure: Error | null;
  /**
   * Inside a modal: keep the message in the dialog, where the user is looking (a snackbar would
   * sit beside the dialog, behind its overlay).
   */
  inline?: boolean;
}> = ({ failure, inline }) => {
  const toasted = useErrorToast(inline ? null : failure);
  if (!failure || (toasted && !inline)) return null;
  const rules = failure instanceof ApiRuleFailure ? failure.rules : [];
  return (
    <InlineNotification
      kind="error"
      lowContrast
      hideCloseButton
      title={rules.length > 0 ? 'Please correct the following' : failure.message}
    >
      {rules.length > 0 && (
        <ul className="results-search__rule-list">
          {rules.map((r) => (
            <li key={`${r.key}-${r.field ?? ''}-${r.message}`}>{r.message}</li>
          ))}
        </ul>
      )}
    </InlineNotification>
  );
};

/** The first legacy rule message for a field, for a Carbon `invalidText`. */
export const fieldError = (failure: Error | null, field: string): string | undefined =>
  failure instanceof ApiRuleFailure ? failure.forField(field) : undefined;

export default RuleErrorNotification;
