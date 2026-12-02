import { Button, Select, SelectItem, TextInput } from '@carbon/react';
import type { FC } from 'react';

import { fieldError } from '@/components/search/RuleErrorNotification';
import { extCodeDescription, type CodeEntry } from '@/services/codeLists';

import type { AmdSpecies, ApprovedSpecies } from './amendmentApi';
import { speciesStyle } from './amendmentRules';

/** The species entry form (legacy save*SpeciesBean). */
export interface SpeciesEntry {
  code: string;
  /** p_silv_tree_species_code_old: set when a row was loaded with Update. */
  codeOld: string;
  minHeight: string;
  revisionCount: number | null;
}

export const EMPTY_ENTRY: SpeciesEntry = {
  code: '',
  codeOld: '',
  minHeight: '',
  revisionCount: null,
};

/**
 * One species list of results312SsAmendRqstInclude.jsp: the entry row
 * (species drop-down + Min Height, Save / Cancel) and the amended rows with
 * Update / Delete. Rows not in the approved list show in red; a different min
 * height shows the value in red.
 */
const SpeciesSection: FC<{
  list: 'Preferred' | 'Acceptable';
  rows: AmdSpecies[];
  approved: ApprovedSpecies[];
  codes: CodeEntry[];
  entry: SpeciesEntry;
  onEntry: (e: SpeciesEntry) => void;
  /** Drop-down: blank code (not loaded for Update) and SaveChild. */
  dropDownEnabled: boolean;
  saveEnabled: boolean;
  cancelEnabled: boolean;
  updateEnabled: boolean;
  deleteEnabled: boolean;
  onSave: () => void;
  onCancel: () => void;
  onDelete: (row: AmdSpecies) => void;
  failure: Error | null;
  printer?: boolean;
}> = ({
  list,
  rows,
  approved,
  codes,
  entry,
  onEntry,
  dropDownEnabled,
  saveEnabled,
  cancelEnabled,
  updateEnabled,
  deleteEnabled,
  onSave,
  onCancel,
  onDelete,
  failure,
  printer,
}) => {
  const id = `amd312-${list.toLowerCase()}`;
  return (
    <section className="amd312-species" aria-label={`${list} Species`}>
      <table className="amd312-species__table">
        <thead>
          <tr>
            <th scope="col">{list} Species</th>
            <th scope="col" className="amd312-num">
              Min Height
            </th>
            {!printer && (
              <th scope="col">
                <span className="cds--visually-hidden">Actions</span>
              </th>
            )}
          </tr>
        </thead>
        <tbody>
          {!printer && (
            <tr className="amd312-species__entry">
              <td>
                <Select
                  id={`${id}-code`}
                  labelText={`${list} Species`}
                  hideLabel
                  value={entry.code}
                  disabled={!dropDownEnabled}
                  invalid={!!fieldError(failure, 'silvTreeSpeciesCodeNew')}
                  invalidText={fieldError(failure, 'silvTreeSpeciesCodeNew')}
                  onChange={(e) => onEntry({ ...entry, code: e.target.value })}
                >
                  <SelectItem value="" text="" />
                  {codes.map((c) => (
                    <SelectItem key={c.code} value={c.code} text={extCodeDescription(c)} />
                  ))}
                </Select>
              </td>
              <td>
                <TextInput
                  id={`${id}-height`}
                  labelText={`${list} Min Height`}
                  hideLabel
                  maxLength={5}
                  value={entry.minHeight}
                  invalid={!!fieldError(failure, 'minHeight')}
                  invalidText={fieldError(failure, 'minHeight')}
                  onChange={(e) => onEntry({ ...entry, minHeight: e.target.value })}
                />
              </td>
              <td className="amd312-actions">
                <Button size="sm" disabled={!saveEnabled} onClick={onSave}>
                  Save
                </Button>
                <Button size="sm" kind="secondary" disabled={!cancelEnabled} onClick={onCancel}>
                  Cancel
                </Button>
              </td>
            </tr>
          )}
          {rows.map((r) => {
            const style = speciesStyle(r.silvTreeSpeciesCode, r.minHeight, approved);
            return (
              <tr key={r.silvTreeSpeciesCode}>
                <td>
                  <span
                    className={style.codeChanged ? 'amd312-red' : undefined}
                    data-changed={style.codeChanged ? 'true' : 'false'}
                  >
                    {r.speciesDescription}
                  </span>
                </td>
                <td className="amd312-num">
                  <span
                    className={style.valueChanged ? 'amd312-red' : undefined}
                    data-changed={style.valueChanged ? 'true' : 'false'}
                  >
                    {r.minHeight}
                  </span>
                </td>
                {!printer && (
                  <td className="amd312-actions">
                    <Button
                      size="sm"
                      kind="ghost"
                      disabled={!updateEnabled}
                      onClick={() =>
                        onEntry({
                          code: r.silvTreeSpeciesCode,
                          codeOld: r.silvTreeSpeciesCode,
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
                  </td>
                )}
              </tr>
            );
          })}
        </tbody>
      </table>
    </section>
  );
};

export default SpeciesSection;
