import { Information } from '@carbon/icons-react';
import { TextInput, Toggletip, ToggletipButton, ToggletipContent } from '@carbon/react';
import { useId, type FC } from 'react';

import ClearableDropdown from '@/components/ClearableDropdown';

import {
  MAPSHEET_GRIDS,
  MAPSHEET_LETTERS,
  MAPSHEET_QUADS,
  composeOpeningNumberParts,
  optionsWithCurrent,
  parseOpeningNumberParts,
  type MapsheetKeyParts,
  type OpeningNumberParts,
} from './mapsheetKey';
import './MapsheetKeyField.scss';

export interface MapsheetKeyFieldProps {
  /** Base id used to derive child control ids (`${id}-openingNumber`, `${id}-grid`, etc.). */
  id?: string;
  /** Controlled 4-part opening number values (`openingNumber1..4`). */
  value: OpeningNumberParts;
  /** Called with updated `openingNumber1..4` values when any part changes. */
  onChange: (next: OpeningNumberParts) => void;
  /** Server-side or local validation error (typically mapped from `openingNumber`). */
  invalidText?: string | null;
  /** Disables all 6 inputs cleanly. */
  disabled?: boolean;
  /** Marks the controls read-only cleanly. */
  readOnly?: boolean;
  /** Called when focus leaves one of the controls. */
  onBlur?: () => void;
}

/**
 * Shared form fields for `Opening number` (1 column) and `Mapsheet key` (2 columns,
 * 5 clearable/typed parts + info `Toggletip`), mapping losslessly to/from legacy
 * `openingNumber1..4` (`OpeningNumber.java`).
 */
const MapsheetKeyField: FC<MapsheetKeyFieldProps> = ({
  id = 'opening-key',
  value,
  onChange,
  invalidText,
  disabled = false,
  readOnly = false,
  onBlur,
}) => {
  const reactId = useId();
  const groupLabelId = `${id}-mapsheet-label-${reactId}`;
  const errorId = `${id}-error-${reactId}`;
  const parsed = parseOpeningNumberParts(value);
  const hasError = !!invalidText;

  const gridOptions = optionsWithCurrent(MAPSHEET_GRIDS, parsed.grid);
  const letterOptions = optionsWithCurrent(MAPSHEET_LETTERS, parsed.letter);
  const quadOptions = optionsWithCurrent(MAPSHEET_QUADS, parsed.quad);
  const subquadOptions = optionsWithCurrent(MAPSHEET_QUADS, parsed.subquad);

  const updatePart = <K extends keyof MapsheetKeyParts>(key: K, nextValue: string) => {
    onChange(composeOpeningNumberParts({ ...parsed, [key]: nextValue }, value));
  };

  const renderDropdown = (
    partKey: 'grid' | 'letter' | 'quad' | 'subquad',
    label: string,
    items: string[],
    current: string,
  ) => (
    <ClearableDropdown<string | null>
      id={`${id}-${partKey}`}
      size="sm"
      titleText=""
      label={label}
      aria-label={label}
      items={items}
      selectedItem={current || null}
      itemToString={(item) => item ?? ''}
      disabled={disabled}
      readOnly={readOnly}
      onBlur={onBlur}
      onChange={({ selectedItem }) => updatePart(partKey, selectedItem ?? '')}
    />
  );

  return (
    <>
      <div
        className={`results-mapsheet-opening-number${hasError ? ' results-mapsheet-field--invalid' : ''}`}
      >
        <TextInput
          id={`${id}-openingNumber`}
          size="sm"
          labelText="Opening number"
          helperText="Last part of the opening, e.g. 123"
          maxLength={4}
          value={parsed.openingNumber}
          disabled={disabled}
          readOnly={readOnly}
          aria-invalid={hasError || undefined}
          aria-describedby={hasError ? errorId : undefined}
          onBlur={onBlur}
          onChange={(e) => updatePart('openingNumber', e.target.value)}
        />
      </div>

      <div
        role="group"
        aria-labelledby={groupLabelId}
        className={`results-mapsheet-key results-form-grid__wide${hasError ? ' results-mapsheet-field--invalid' : ''}`}
      >
        <div className="results-mapsheet-key__label-row">
          <span id={groupLabelId} className="cds--label">
            Mapsheet key
          </span>
          <Toggletip align="top">
            <ToggletipButton label="About the mapsheet key">
              <Information size={16} />
            </ToggletipButton>
            <ToggletipContent>
              <div className="results-mapsheet-key__toggletip-body">
                <p>
                  The mapsheet key is the mapsheet grid, letter, square, quad and sub-quad. Together
                  with the opening number, it identifies the opening.
                </p>
                <div className="results-mapsheet-key__toggletip-example">
                  <p>Example: 92L 045 0.0 123</p>
                  <p>Grid 92 · Letter L · Square 045</p>
                  <p>Quad 0 · Sub-quad 0 · Opening number 123</p>
                </div>
              </div>
            </ToggletipContent>
          </Toggletip>
        </div>

        <div className="results-mapsheet-key__parts">
          {renderDropdown('grid', 'Grid', gridOptions, parsed.grid)}
          {renderDropdown('letter', 'Letter', letterOptions, parsed.letter)}

          <TextInput
            id={`${id}-square`}
            size="sm"
            labelText="Square"
            hideLabel
            placeholder="Square"
            aria-label="Square"
            maxLength={3}
            value={parsed.square}
            disabled={disabled}
            readOnly={readOnly}
            aria-invalid={hasError || undefined}
            aria-describedby={hasError ? errorId : undefined}
            onBlur={onBlur}
            onChange={(e) => updatePart('square', e.target.value)}
          />

          {renderDropdown('quad', 'Quad', quadOptions, parsed.quad)}
          {renderDropdown('subquad', 'Subquad', subquadOptions, parsed.subquad)}
        </div>

        {hasError ? (
          <div id={errorId} className="cds--form-requirement results-mapsheet-key__error">
            {invalidText}
          </div>
        ) : (
          <div className="cds--form__helper-text results-mapsheet-key__helper">
            Grid and letter, square, quad and sub-quad, e.g. 92L 045 0.0
          </div>
        )}
      </div>
    </>
  );
};

export default MapsheetKeyField;
