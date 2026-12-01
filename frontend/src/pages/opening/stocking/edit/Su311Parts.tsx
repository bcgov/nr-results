import {
  Button,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useMemo, type FC } from 'react';

import { fieldError } from '@/components/search/RuleErrorNotification';
import { useCodeList } from '@/hooks/useCodeList';
import { extCodeDescription } from '@/services/codeLists';

import type { LayerValues, Su311Species } from './su311Api';

export const LAYER_FIELDS: [keyof LayerValues, string, number][] = [
  ['targetStocking', 'Well Spaced Trees/ha - Target', 5],
  ['minHorizontalDistance', 'Min Horiz (m)', 4],
  ['minPrefStockingStandard', 'Min Pref', 5],
  ['minStockingStandard', 'Min', 5],
  ['residualBasalArea', 'Residual Basal Area (m2/ha) Min', 5],
  ['minPostSpacing', 'Post Spacing Density (st/ha) Min', 10],
  ['maxPostSpacing', 'Post Spacing Density (st/ha) Max', 10],
  ['maxConifer', 'Max Coniferous (st/ha)', 10],
  ['hghtRelativeToComp', 'Height Relative to Comp (cm/%)', 3],
];

/** A species entry form (legacy save*SpeciesBean): blank code = adding. */
export interface SpeciesForm {
  code: string;
  oldCode: string;
  minHeight: string;
  revisionCount: number | null;
}

export const BLANK_SPECIES: SpeciesForm = {
  code: '',
  oldCode: '',
  minHeight: '',
  revisionCount: null,
};

/** The shared layer fields (screens.md "Layer fields"); the unit select shows the code only. */
export const LayerFields: FC<{
  value: LayerValues;
  failure: Error | null;
  enabled: boolean;
  onChange: (v: LayerValues) => void;
}> = ({ value, failure, enabled, onChange }) => {
  const units = useCodeList('results.lookup.treeSizeUnitCodes');
  return (
    <div className="results-form-grid">
      {LAYER_FIELDS.map(([k, label, max]) => (
        <TextInput
          key={k}
          id={`su311-layer-${k}`}
          labelText={label}
          maxLength={max}
          value={value[k]}
          disabled={!enabled}
          invalid={!!fieldError(failure, k)}
          invalidText={fieldError(failure, k)}
          onChange={(e) => onChange({ ...value, [k]: e.target.value })}
        />
      ))}
      <Select
        id="su311-layer-unit"
        labelText="Height Relative to Comp (Unit)"
        value={value.treeSizeUnitCode}
        disabled={!enabled}
        onChange={(e) => onChange({ ...value, treeSizeUnitCode: e.target.value })}
      >
        <SelectItem value="" text="" />
        {units.entries.map((u) => (
          <SelectItem key={u.code} value={u.code} text={u.code} />
        ))}
      </Select>
    </div>
  );
};

/** Preferred or acceptable species: the entry form and the rows (legacy forms 2-5). */
export const SpeciesList: FC<{
  list: 'preferred' | 'acceptable';
  rows: Su311Species[];
  form: SpeciesForm;
  setForm: (f: SpeciesForm) => void;
  failure: Error | null;
  entryEnabled: boolean;
  saveEnabled: boolean;
  rowsEnabled: boolean;
  deleteEnabled: boolean;
  onSave: () => void;
  onDelete: (row: Su311Species) => void;
}> = ({
  list,
  rows,
  form,
  setForm,
  failure,
  entryEnabled,
  saveEnabled,
  rowsEnabled,
  deleteEnabled,
  onSave,
  onDelete,
}) => {
  const species = useCodeList('results.lookup.silvTreeSpCodes');
  const label = list === 'preferred' ? 'Preferred' : 'Acceptable';
  const options = useMemo(() => species.entries, [species.entries]);
  return (
    <div role="group" className="results-section su311__species" aria-label={`${label} Species`}>
      <h3 className="results-section__subtitle">{label} Species</h3>
      <div className="results-form-grid">
        <Select
          id={`su311-${list}-code`}
          labelText={`${label} Species`}
          value={form.code}
          // getSpeciesDropListEnabled: only a blank code is editable (codes are never updated).
          disabled={!entryEnabled || form.oldCode !== ''}
          invalid={!!fieldError(failure, 'silvTreeSpeciesCodeNew')}
          invalidText={fieldError(failure, 'silvTreeSpeciesCodeNew')}
          onChange={(e) => setForm({ ...form, code: e.target.value })}
        >
          <SelectItem value="" text="" />
          {options.map((o) => (
            <SelectItem key={o.code} value={o.code} text={extCodeDescription(o)} />
          ))}
        </Select>
        <TextInput
          id={`su311-${list}-height`}
          labelText="Min Height"
          maxLength={5}
          value={form.minHeight}
          disabled={!entryEnabled}
          invalid={!!fieldError(failure, 'minHeight')}
          invalidText={fieldError(failure, 'minHeight')}
          onChange={(e) => setForm({ ...form, minHeight: e.target.value })}
        />
      </div>
      <div className="results-form-actions">
        <Button size="sm" disabled={!saveEnabled} onClick={onSave}>
          Save {label}
        </Button>
        <Button
          size="sm"
          kind="secondary"
          disabled={!saveEnabled}
          onClick={() => setForm(BLANK_SPECIES)}
        >
          Cancel
        </Button>
      </div>
      {rows.length > 0 && (
        <Table size="sm" className="su311__table">
          <TableBody>
            {rows.map((r) => (
              <TableRow key={r.silvTreeSpeciesCode}>
                <TableCell>{r.speciesDescription}</TableCell>
                <TableCell className="su311__numeric">{r.minHeight}</TableCell>
                <TableCell>
                  <Button
                    size="sm"
                    kind="ghost"
                    disabled={!rowsEnabled}
                    onClick={() =>
                      setForm({
                        code: r.silvTreeSpeciesCode,
                        oldCode: r.silvTreeSpeciesCode,
                        minHeight: r.minHeight,
                        revisionCount: r.revisionCount,
                      })
                    }
                  >
                    Update
                  </Button>
                  <Button
                    size="sm"
                    kind="ghost"
                    disabled={!deleteEnabled}
                    onClick={() => onDelete(r)}
                  >
                    Delete
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
    </div>
  );
};
