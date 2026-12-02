import { Select, SelectItem, TextInput } from '@carbon/react';
import type { FC } from 'react';

import { fieldError } from '@/components/search/RuleErrorNotification';

import { isChanged } from './amendmentRules';

/**
 * `resultsTags:compareText`: a text field shown in the legacy
 * `changedtextfield` style (white on red) when its value differs from the
 * approved value. `data-changed` exposes the state to tests and assistive CSS.
 */
export const CompareInput: FC<{
  id: string;
  field: string;
  label: string;
  value: string;
  approved: string | undefined;
  onChange: (v: string) => void;
  maxLength?: number;
  disabled?: boolean;
  right?: boolean;
  failure?: Error | null;
  /** Force the changed style (BEC fields compare trimmed). */
  changed?: boolean;
}> = ({
  id,
  field,
  label,
  value,
  approved,
  onChange,
  maxLength,
  disabled,
  right,
  failure,
  changed,
}) => {
  const isDiff = changed ?? isChanged(value, approved);
  return (
    <div
      className={`amd312-field${isDiff ? ' amd312-field--changed' : ''}${right ? ' amd312-field--right' : ''}`}
      data-changed={isDiff ? 'true' : 'false'}
    >
      <TextInput
        id={id}
        labelText={label}
        value={value}
        maxLength={maxLength}
        disabled={disabled}
        onChange={(e) => onChange(e.target.value)}
        invalid={!!fieldError(failure ?? null, field)}
        invalidText={fieldError(failure ?? null, field)}
      />
    </div>
  );
};

/** `resultsTags:compareSelect` over a code list (label = the code, blank first option). */
export const CompareSelect: FC<{
  id: string;
  label: string;
  value: string;
  approved: string | undefined;
  codes: string[];
  onChange: (v: string) => void;
  disabled?: boolean;
}> = ({ id, label, value, approved, codes, onChange, disabled }) => {
  const isDiff = isChanged(value, approved);
  return (
    <div
      className={`amd312-field${isDiff ? ' amd312-field--changed' : ''}`}
      data-changed={isDiff ? 'true' : 'false'}
    >
      <Select
        id={id}
        labelText={label}
        value={value}
        disabled={disabled}
        onChange={(e) => onChange(e.target.value)}
      >
        <SelectItem value="" text="" />
        {codes.map((c) => (
          <SelectItem key={c} value={c} text={c} />
        ))}
      </Select>
    </div>
  );
};
