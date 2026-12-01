import type { FC, ReactNode } from 'react';

type Props = {
  /** The field's label, without a trailing colon. */
  'label': string;
  'children'?: ReactNode;
  /** A summary list rather than a form row: no input-height value row. */
  'compact'?: boolean;
  'className'?: string;
  /** Id on the value, e.g. for aria-describedby or tests. */
  'id'?: string;
  'data-testid'?: string;
};

/**
 * A read-only value laid out like a Carbon input: the same label, and (in a
 * `.results-form-grid`) a value row as tall as an input, so read-only and
 * editable fields line up across a row. Styles: styles/_forms.scss.
 */
export const ReadOnlyField: FC<Props> = ({
  label,
  children,
  compact,
  className,
  id,
  'data-testid': testId,
}) => (
  <div
    className={`results-readonly${compact ? ' results-readonly--compact' : ''}${className ? ` ${className}` : ''}`}
  >
    <span className="results-readonly__label">{label}</span>
    <span className="results-readonly__value" id={id} data-testid={testId}>
      {children}
    </span>
  </div>
);

export default ReadOnlyField;
