import { Button, Select, SelectItem, TextInput } from '@carbon/react';
import type { FC } from 'react';

import { fieldError } from '@/components/search/RuleErrorNotification';
import { extCodeDescription, type CodeEntry } from '@/services/codeLists';

import type { Fc328Damage, Fc328Species, Fc328Stratum } from './fc328Api';
import { SILVICULTURE } from './fc328Rules';

/** A legacy code select: a blank option, then "code-description" (ExtCodeBean.getExtCodeDescription). */
export const CodeSelect: FC<{
  id: string;
  label: string;
  value: string;
  entries: CodeEntry[];
  disabled?: boolean;
  hideLabel?: boolean;
  error?: string;
  onChange: (v: string) => void;
}> = ({ id, label, value, entries, disabled, hideLabel, error, onChange }) => (
  <Select
    id={id}
    labelText={label}
    hideLabel={hideLabel}
    value={value}
    disabled={disabled}
    invalid={!!error}
    invalidText={error}
    onChange={(e) => onChange(e.target.value)}
  >
    <SelectItem value="" text="" />
    {entries.map((c) => (
      <SelectItem key={c.code} value={c.code} text={extCodeDescription(c)} />
    ))}
    {value && !entries.some((c) => c.code === value) && <SelectItem value={value} text={value} />}
  </Select>
);

/** Select over plain options (stocking status / type from the xref). */
export const OptionSelect: FC<{
  id: string;
  label: string;
  value: string;
  options: { code: string; label: string }[];
  disabled?: boolean;
  hideLabel?: boolean;
  error?: string;
  onChange: (v: string) => void;
}> = ({ id, label, value, options, disabled, hideLabel, error, onChange }) => (
  <Select
    id={id}
    labelText={label}
    hideLabel={hideLabel}
    value={value}
    disabled={disabled}
    invalid={!!error}
    invalidText={error}
    onChange={(e) => onChange(e.target.value)}
  >
    <SelectItem value="" text="" />
    {options.map((o) => (
      <SelectItem key={o.code} value={o.code} text={o.label} />
    ))}
  </Select>
);

const STRATUM_FIELDS: [keyof Fc328Stratum, string, number][] = [
  ['crownClosure', 'Crown Closure', 3],
  ['basalArea', 'Basal Area', 5],
  ['totalStems', 'Stems/ha Total', 10],
  ['totalWellSpaced', 'Total Well Spaced', 10],
  ['wellSpaced', 'Well Spaced', 10],
  ['freeGrowingStems', 'Free Growing', 10],
];

export interface StratumHandlers {
  change: (patch: Partial<Fc328Stratum>) => void;
  remove: () => void;
  addSpecies: () => void;
  removeSpecies: (k: number) => void;
  changeSpecies: (k: number, patch: Partial<Fc328Species>) => void;
  addDamage: () => void;
  removeDamage: (k: number) => void;
  changeDamage: (k: number, patch: Partial<Fc328Damage>) => void;
}

/**
 * One layer (results321LayerEdit.jsp): Delete Layer, the layer values (Stems/ha Total read-only on
 * the silviculture layer), the species grid and the damage agent grid.
 */
export const StratumEditor: FC<{
  idPrefix: string;
  path: string;
  label: string;
  stratumIndex: number;
  value: Fc328Stratum;
  enabled: boolean;
  failure: Error | null;
  speciesCodes: CodeEntry[];
  damageCodes: CodeEntry[];
  on: StratumHandlers;
}> = ({
  idPrefix,
  path,
  label,
  stratumIndex,
  value,
  enabled,
  failure,
  speciesCodes,
  damageCodes,
  on,
}) => {
  const err = (f: string) => fieldError(failure, `${path}.${f}`);
  return (
    <section className="fc328__layer" aria-label={`Layer ${label}`}>
      <div className="fc328__layer-head">
        <h3 className="results-section__subtitle">Layer {label}</h3>
        <Button size="sm" kind="danger--ghost" disabled={!enabled} onClick={on.remove}>
          Delete Layer
        </Button>
      </div>
      <div className="results-form-grid">
        {STRATUM_FIELDS.map(([k, text, max]) => {
          const readOnly = k === 'totalStems' && stratumIndex === SILVICULTURE;
          return (
            <TextInput
              key={k}
              id={`${idPrefix}-${k}`}
              labelText={text}
              maxLength={max}
              value={String(value[k] ?? '')}
              disabled={!enabled || readOnly}
              invalid={!!err(k)}
              invalidText={err(k)}
              onChange={(e) => on.change({ [k]: e.target.value })}
            />
          );
        })}
      </div>

      <table className="fc328__table" aria-label={`Species ${label}`}>
        <thead>
          <tr>
            <th scope="col">Order</th>
            <th scope="col">Species</th>
            <th scope="col">%</th>
            <th scope="col">Average Age</th>
            <th scope="col">Average Height</th>
            <th scope="col">
              <Button size="sm" kind="ghost" disabled={!enabled} onClick={on.addSpecies}>
                Add Species
              </Button>
            </th>
          </tr>
        </thead>
        <tbody>
          {value.species.map((sp, k) => {
            const e = (f: string) => fieldError(failure, `${path}.species[${k}].${f}`);
            const id = `${idPrefix}-sp${k}`;
            return (
              // eslint-disable-next-line @eslint-react/no-array-index-key -- rows have no identity, as legacy
              <tr key={k}>
                <td>
                  <TextInput
                    id={`${id}-order`}
                    labelText="Order"
                    hideLabel
                    maxLength={2}
                    value={sp.order}
                    disabled={!enabled}
                    onChange={(ev) => on.changeSpecies(k, { order: ev.target.value })}
                  />
                </td>
                <td>
                  <CodeSelect
                    id={`${id}-code`}
                    label="Species"
                    hideLabel
                    value={sp.speciesCode}
                    entries={speciesCodes}
                    disabled={!enabled}
                    error={e('speciesCode')}
                    onChange={(v) => on.changeSpecies(k, { speciesCode: v })}
                  />
                </td>
                <td>
                  <TextInput
                    id={`${id}-pct`}
                    labelText="%"
                    hideLabel
                    maxLength={3}
                    value={sp.speciesPercent}
                    disabled={!enabled}
                    invalid={!!e('speciesPercent')}
                    invalidText={e('speciesPercent')}
                    onChange={(ev) => on.changeSpecies(k, { speciesPercent: ev.target.value })}
                  />
                </td>
                <td>
                  <TextInput
                    id={`${id}-age`}
                    labelText="Average Age"
                    hideLabel
                    maxLength={3}
                    value={sp.age}
                    disabled={!enabled}
                    invalid={!!e('age')}
                    invalidText={e('age')}
                    onChange={(ev) => on.changeSpecies(k, { age: ev.target.value })}
                  />
                </td>
                <td>
                  <TextInput
                    id={`${id}-height`}
                    labelText="Average Height"
                    hideLabel
                    maxLength={4}
                    value={sp.height}
                    disabled={!enabled}
                    invalid={!!e('height')}
                    invalidText={e('height')}
                    onChange={(ev) => on.changeSpecies(k, { height: ev.target.value })}
                  />
                </td>
                <td>
                  <Button
                    size="sm"
                    kind="ghost"
                    disabled={!enabled}
                    onClick={() => on.removeSpecies(k)}
                  >
                    Delete
                  </Button>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      {err('species') && <p className="fc328__error">{err('species')}</p>}

      <table className="fc328__table" aria-label={`Damage agents ${label}`}>
        <thead>
          <tr>
            <th scope="col">Damage Agent</th>
            <th scope="col">%</th>
            <th scope="col">Area</th>
            <th scope="col">
              <Button size="sm" kind="ghost" disabled={!enabled} onClick={on.addDamage}>
                Add Damage
              </Button>
            </th>
          </tr>
        </thead>
        <tbody>
          {value.damageAgents.map((d, k) => {
            const e = (f: string) => fieldError(failure, `${path}.damageAgents[${k}].${f}`);
            const id = `${idPrefix}-dm${k}`;
            return (
              // eslint-disable-next-line @eslint-react/no-array-index-key -- rows have no identity, as legacy
              <tr key={k}>
                <td>
                  <CodeSelect
                    id={`${id}-code`}
                    label="Damage Agent"
                    hideLabel
                    value={d.damageAgentCode}
                    entries={damageCodes}
                    disabled={!enabled}
                    error={e('damageAgentCode')}
                    onChange={(v) => on.changeDamage(k, { damageAgentCode: v })}
                  />
                </td>
                <td>
                  <TextInput
                    id={`${id}-pct`}
                    labelText="%"
                    hideLabel
                    maxLength={3}
                    value={d.damagePercent}
                    disabled={!enabled}
                    invalid={!!e('damagePercent')}
                    invalidText={e('damagePercent')}
                    onChange={(ev) => on.changeDamage(k, { damagePercent: ev.target.value })}
                  />
                </td>
                <td>
                  <TextInput
                    id={`${id}-area`}
                    labelText="Area"
                    hideLabel
                    maxLength={7}
                    value={d.area}
                    disabled={!enabled}
                    invalid={!!e('area')}
                    invalidText={e('area')}
                    onChange={(ev) => on.changeDamage(k, { area: ev.target.value })}
                  />
                </td>
                <td>
                  <Button
                    size="sm"
                    kind="ghost"
                    disabled={!enabled}
                    onClick={() => on.removeDamage(k)}
                  >
                    Delete
                  </Button>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </section>
  );
};
