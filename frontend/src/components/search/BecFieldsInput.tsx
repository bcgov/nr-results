import { TextInput } from '@carbon/react';
import type { FC, ReactNode } from 'react';

import { fieldError } from '@/components/search/RuleErrorNotification';
import type { BecFields } from '@/services/bgcSearch';

import './BecFieldsInput.scss';

const FIELDS: [keyof BecFields, string, number][] = [
  ['bgcZoneCode', 'BGC Zone', 4],
  ['bgcSubzoneCode', 'BGC Subzone', 3],
  ['bgcVariant', 'Variant', 1],
  ['bgcPhase', 'Phase', 1],
  ['becSiteSeriesCd', 'Site Series', 4],
  ['becSiteSeriesPhaseCd', 'Site Phase', 3],
  ['becSeral', 'Seral', 4],
];

/**
 * The legacy `<resultsTags:becFieldsContainer>` (sil/taglib/BECControlTag):
 * seven text boxes with the legacy labels and max lengths. `lookup` is the
 * optional "Search Series" magnifier (a BgcLookup) shown after Seral.
 */
const BecFieldsInput: FC<{
  idPrefix: string;
  value: BecFields;
  onChange: (next: BecFields) => void;
  failure?: Error | null;
  lookup?: ReactNode;
  disabled?: boolean;
}> = ({ idPrefix, value, onChange, failure = null, lookup, disabled }) => (
  <fieldset className="results-bec-fields">
    <legend className="cds--visually-hidden">BEC</legend>
    <div className="results-bec-fields__row">
      {FIELDS.map(([key, label, max]) => (
        <TextInput
          key={key}
          id={`${idPrefix}-${key}`}
          labelText={label}
          value={value[key]}
          onChange={(e) => onChange({ ...value, [key]: e.target.value })}
          maxLength={max}
          disabled={disabled}
          invalid={!!fieldError(failure, key)}
          invalidText={fieldError(failure, key)}
        />
      ))}
      {lookup && <div className="results-bec-fields__lookup">{lookup}</div>}
    </div>
  </fieldset>
);

export default BecFieldsInput;
