import {
  Button,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  TextInput,
} from '@carbon/react';
import type { FC } from 'react';

import { extCodeDescription, type CodeEntry } from '@/services/codeLists';

import type { GridRow } from './act317Rules';

/**
 * The planting stock grid of results317MntActRsltsPL.jsp / ...DS.jsp: Index, Species, Number Planted, Number
 * Beyond Transfer Limit, CBST, (PL: Request ID), Lot, (PL: Stock Type / Cntr / Age read-only, Bid Price Per Tree
 * — a PLANNED element), Remove.
 */
const PlantingStockGrid: FC<{
  base: 'PL' | 'DS';
  rows: GridRow[];
  species: CodeEntry[];
  hidePlanned: boolean;
  removeEnabled: boolean;
  addEnabled: boolean;
  onChange: (index: number, row: GridRow) => void;
  onRemove: (index: number) => void;
  onAdd: () => void;
}> = ({
  base,
  rows,
  species,
  hidePlanned,
  removeEnabled,
  addEnabled,
  onChange,
  onRemove,
  onAdd,
}) => {
  const pl = base === 'PL';
  const set = (i: number, patch: Partial<GridRow>) => onChange(i, { ...rows[i], ...patch });
  return (
    <div className="act317__stock">
      <p className="act317__rows-returned">
        <strong>{rows.length}</strong> rows returned
      </p>
      <table className="act317__stock-table" aria-label="Planting stock">
        <thead>
          <tr>
            <th>Index</th>
            <th>Species</th>
            <th>Number Planted</th>
            <th>Number Beyond Transfer Limit</th>
            <th>CBST</th>
            {pl && <th>Request ID</th>}
            <th>Lot</th>
            {pl && (
              <>
                <th>Stock Type</th>
                <th>Cntr</th>
                <th>Age</th>
                {!hidePlanned && <th>Bid Price Per Tree ($)</th>}
              </>
            )}
            <th>
              <span className="cds--visually-hidden">Actions</span>
            </th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => {
            const n = i + 1;
            return (
              // eslint-disable-next-line @eslint-react/no-array-index-key -- grid rows have no identity (legacy index)
              <tr key={i}>
                <td>{n}</td>
                <td>
                  <Select
                    id={`act317-stock-${n}-species`}
                    labelText={`Row ${n} species`}
                    hideLabel
                    size="sm"
                    value={r.silvTreeSpeciesCode}
                    onChange={(e) => set(i, { silvTreeSpeciesCode: e.target.value })}
                  >
                    <SelectItem value="" text="" />
                    {species.map((s) => (
                      <SelectItem key={s.code} value={s.code} text={extCodeDescription(s)} />
                    ))}
                  </Select>
                </td>
                <td>
                  <TextInput
                    id={`act317-stock-${n}-planted`}
                    labelText={`Row ${n} number planted`}
                    hideLabel
                    size="sm"
                    maxLength={10}
                    value={r.numberPlanted}
                    onChange={(e) => set(i, { numberPlanted: e.target.value })}
                  />
                </td>
                <td>
                  <TextInput
                    id={`act317-stock-${n}-beyond`}
                    labelText={`Row ${n} number beyond transfer limit`}
                    hideLabel
                    size="sm"
                    maxLength={10}
                    value={r.plantedNoBeyondXferLimit}
                    onChange={(e) => set(i, { plantedNoBeyondXferLimit: e.target.value })}
                  />
                </td>
                <td>
                  <RadioButtonGroup
                    name={`act317-stock-${n}-cbst`}
                    legendText={<span className="cds--visually-hidden">{`Row ${n} CBST`}</span>}
                    valueSelected={r.climateBasedSeedXferInd}
                    onChange={(v) => set(i, { climateBasedSeedXferInd: String(v) })}
                  >
                    <RadioButton id={`act317-stock-${n}-cbst-y`} labelText="Yes" value="Y" />
                    <RadioButton id={`act317-stock-${n}-cbst-n`} labelText="No" value="N" />
                  </RadioButtonGroup>
                </td>
                {pl && (
                  <td>
                    <TextInput
                      id={`act317-stock-${n}-request`}
                      labelText={`Row ${n} request ID`}
                      hideLabel
                      size="sm"
                      maxLength={12}
                      value={r.sparRequestId}
                      onChange={(e) => set(i, { sparRequestId: e.target.value })}
                    />
                  </td>
                )}
                <td>
                  <TextInput
                    id={`act317-stock-${n}-lot`}
                    labelText={`Row ${n} lot`}
                    hideLabel
                    size="sm"
                    maxLength={5}
                    value={r.seedlotNumber}
                    onChange={(e) => set(i, { seedlotNumber: e.target.value })}
                  />
                </td>
                {pl && (
                  <>
                    <td>{r.stockType}</td>
                    <td>{r.container}</td>
                    <td>{r.age}</td>
                    {!hidePlanned && (
                      <td>
                        <TextInput
                          id={`act317-stock-${n}-bid`}
                          labelText={`Row ${n} bid price per tree`}
                          hideLabel
                          size="sm"
                          maxLength={6}
                          value={r.bidPricePerTree}
                          onChange={(e) => set(i, { bidPricePerTree: e.target.value })}
                        />
                      </td>
                    )}
                  </>
                )}
                <td>
                  <Button
                    kind="tertiary"
                    size="sm"
                    disabled={!removeEnabled}
                    onClick={() => onRemove(i)}
                  >
                    Remove
                  </Button>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      <div className="results-form-actions">
        <Button kind="secondary" size="md" disabled={!addEnabled} onClick={onAdd}>
          Add Planting Stock Row
        </Button>
      </div>
    </div>
  );
};

export default PlantingStockGrid;
