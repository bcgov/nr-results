import { DatePicker, DatePickerInput } from '@carbon/react';
import type { FC } from 'react';

import { parseTypedDate, TYPED_DATE_PATTERN } from '@/utils/typedDate';

/** yyyy-mm-dd in local time. */
const toIsoDate = (d: Date) =>
  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

interface DateFieldProps {
  id: string;
  labelText: string;
  /** `YYYY-MM-DD`, or '' when empty. */
  value: string;
  onChange: (value: string) => void;
  invalidText?: string | null;
  helperText?: string;
  size?: 'sm' | 'md' | 'lg';
  disabled?: boolean;
  hideLabel?: boolean;
}

/**
 * A single date, picked from the calendar or typed as `YYYY-MM-DD`, filling its
 * grid cell. Ported from nr-fta: typed text reaches the form only once it is a
 * whole date (or empty), so partial typing is never fed back into the picker,
 * which would clear the box on every keystroke.
 */
const DateField: FC<DateFieldProps> = ({
  id,
  labelText,
  value,
  onChange,
  invalidText,
  helperText,
  size,
  disabled,
  hideLabel,
}) => (
  <DatePicker
    datePickerType="single"
    dateFormat="Y-m-d"
    value={value}
    invalid={!!invalidText}
    onChange={(dates: Date[]) => onChange(dates[0] ? toIsoDate(dates[0]) : '')}
  >
    <DatePickerInput
      id={id}
      labelText={labelText}
      hideLabel={hideLabel}
      placeholder="YYYY-MM-DD"
      pattern={TYPED_DATE_PATTERN}
      invalid={!!invalidText}
      invalidText={invalidText ?? undefined}
      helperText={helperText}
      size={size}
      disabled={disabled}
      onChange={(e) => {
        const text = e.target.value;
        if (text.trim() === '') onChange('');
        else {
          const typed = parseTypedDate(text);
          if (typed) onChange(typed);
        }
      }}
    />
  </DatePicker>
);

export default DateField;
