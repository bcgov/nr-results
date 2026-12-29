import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';

import MapsheetKeyField from './MapsheetKeyField';
import {
  MAPSHEET_GRIDS,
  MAPSHEET_LETTERS,
  MAPSHEET_QUADS,
  composeOpeningNumberParts,
  optionsWithCurrent,
  parseOpeningNumberParts,
  type OpeningNumberParts,
} from './mapsheetKey';

const EMPTY_OPENING: OpeningNumberParts = {
  openingNumber1: '',
  openingNumber2: '',
  openingNumber3: '',
  openingNumber4: '',
};

function Harness({
  initial = EMPTY_OPENING,
  invalidText,
  disabled,
}: {
  initial?: OpeningNumberParts;
  invalidText?: string | null;
  disabled?: boolean;
}) {
  const [value, setValue] = useState<OpeningNumberParts>(initial);
  const dirty = JSON.stringify(value) !== JSON.stringify(initial);
  return (
    <div>
      <MapsheetKeyField
        id="test"
        value={value}
        onChange={setValue}
        invalidText={invalidText}
        disabled={disabled}
      />
      <output data-testid="dirty">{String(dirty)}</output>
      <output data-testid="composed">{JSON.stringify(value)}</output>
    </div>
  );
}

describe('mapsheetKey helpers', () => {
  it('parses and composes standard 2-digit and 3-digit grids losslessly', () => {
    const padded: OpeningNumberParts = {
      openingNumber1: ' 82A',
      openingNumber2: '007',
      openingNumber3: '1.2',
      openingNumber4: '  12',
    };
    expect(parseOpeningNumberParts(padded)).toEqual({
      grid: '82',
      letter: 'A',
      square: '007',
      quad: '1',
      subquad: '2',
      openingNumber: '12',
    });
    expect(composeOpeningNumberParts(parseOpeningNumberParts(padded), padded)).toEqual(padded);

    const threeDigit: OpeningNumberParts = {
      openingNumber1: '104P',
      openingNumber2: '045',
      openingNumber3: '0.0',
      openingNumber4: '1020',
    };
    expect(parseOpeningNumberParts(threeDigit)).toEqual({
      grid: '104',
      letter: 'P',
      square: '045',
      quad: '0',
      subquad: '0',
      openingNumber: '1020',
    });
    expect(composeOpeningNumberParts(parseOpeningNumberParts(threeDigit))).toEqual(threeDigit);
  });

  it('handles blank, partial, and unexpected legacy values cleanly', () => {
    expect(parseOpeningNumberParts(EMPTY_OPENING)).toEqual({
      grid: '',
      letter: '',
      square: '',
      quad: '',
      subquad: '',
      openingNumber: '',
    });
    expect(composeOpeningNumberParts(parseOpeningNumberParts(EMPTY_OPENING))).toEqual(
      EMPTY_OPENING,
    );

    // Partial quad only -> "1." ; subquad only -> ".2" (preserves OpeningNumber.validate semantics).
    expect(
      composeOpeningNumberParts({
        grid: '92',
        letter: '',
        square: '',
        quad: '1',
        subquad: '',
        openingNumber: '',
      }),
    ).toEqual({
      openingNumber1: '92',
      openingNumber2: '',
      openingNumber3: '1.',
      openingNumber4: '',
    });
    expect(
      composeOpeningNumberParts({
        grid: '',
        letter: 'L',
        square: '',
        quad: '',
        subquad: '3',
        openingNumber: '',
      }),
    ).toEqual({
      openingNumber1: 'L',
      openingNumber2: '',
      openingNumber3: '.3',
      openingNumber4: '',
    });

    // Unexpected legacy grid/letter/quad values are preserved.
    const unexpected: OpeningNumberParts = {
      openingNumber1: ' 99Z',
      openingNumber2: '045',
      openingNumber3: '5.9',
      openingNumber4: '123',
    };
    expect(parseOpeningNumberParts(unexpected)).toEqual({
      grid: '99',
      letter: 'Z',
      square: '045',
      quad: '5',
      subquad: '9',
      openingNumber: '123',
    });
    // Malformed multi-letter values stay intact in Grid without shifting into Letter.
    expect(parseOpeningNumberParts({ ...EMPTY_OPENING, openingNumber1: '99ZZ' })).toEqual({
      grid: '99ZZ',
      letter: '',
      square: '',
      quad: '',
      subquad: '',
      openingNumber: '',
    });
    expect(optionsWithCurrent(MAPSHEET_GRIDS, '99')[0]).toBe('99');
    expect(optionsWithCurrent(MAPSHEET_LETTERS, 'Z')[0]).toBe('Z');
    expect(optionsWithCurrent(MAPSHEET_QUADS, '5')[0]).toBe('5');
  });
});

describe('MapsheetKeyField', () => {
  it('renders Opening number and Mapsheet key parts at Size Small with exact labels and Toggletip', async () => {
    render(<Harness />);

    const openingNumber = screen.getByLabelText('Opening number');
    expect(openingNumber).toHaveAttribute('maxlength', '4');
    expect(openingNumber).toHaveClass('cds--text-input--sm');
    expect(screen.getByText('Last part of the opening, e.g. 123')).toBeInTheDocument();

    expect(screen.getByRole('group', { name: 'Mapsheet key' })).toBeInTheDocument();
    expect(
      screen.getByText('Grid and letter, square, quad and sub-quad, e.g. 92L 045 0.0'),
    ).toBeInTheDocument();

    const grid = screen.getByRole('combobox', { name: 'Grid' });
    const letter = screen.getByRole('combobox', { name: 'Letter' });
    const square = screen.getByLabelText('Square');
    const quad = screen.getByRole('combobox', { name: 'Quad' });
    const subquad = screen.getByRole('combobox', { name: 'Subquad' });

    expect(grid.closest('.cds--dropdown')).toHaveClass('cds--dropdown--sm');
    expect(letter.closest('.cds--dropdown')).toHaveClass('cds--dropdown--sm');
    expect(square).toHaveClass('cds--text-input--sm');
    expect(square).toHaveAttribute('maxlength', '3');
    expect(square).toHaveAttribute('placeholder', 'Square');
    expect(quad.closest('.cds--dropdown')).toHaveClass('cds--dropdown--sm');
    expect(subquad.closest('.cds--dropdown')).toHaveClass('cds--dropdown--sm');

    // Toggletip is closed by default, opens on click, shows exact copy with no "Learn more", and Esc closes it.
    const tipButton = screen.getByRole('button', { name: 'About the mapsheet key' });
    expect(tipButton).toHaveAttribute('aria-expanded', 'false');
    await userEvent.click(tipButton);
    expect(tipButton).toHaveAttribute('aria-expanded', 'true');
    expect(
      screen.getByText(/The mapsheet key is the mapsheet grid, letter, square, quad and sub-quad/),
    ).toBeVisible();
    expect(screen.getByText('Example: 92L 045 0.0 123')).toBeVisible();
    expect(screen.getByText('Grid 92 · Letter L · Square 045')).toBeVisible();
    expect(screen.getByText('Quad 0 · Sub-quad 0 · Opening number 123')).toBeVisible();
    expect(screen.queryByText(/Learn more/i)).not.toBeInTheDocument();

    await userEvent.keyboard('{Escape}');
    await waitFor(() => expect(tipButton).toHaveAttribute('aria-expanded', 'false'));
    expect(tipButton).toHaveFocus();
  });

  it('loads padded values without marking dirty and preserves unexpected legacy options', async () => {
    const initial: OpeningNumberParts = {
      openingNumber1: ' 99Z',
      openingNumber2: '045',
      openingNumber3: '0.0',
      openingNumber4: ' 123',
    };
    render(<Harness initial={initial} />);

    expect(screen.getByTestId('dirty')).toHaveTextContent('false');
    expect(screen.getByLabelText('Opening number')).toHaveValue('123');
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('Z');
    expect(screen.getByLabelText('Square')).toHaveValue('045');
    expect(screen.getByRole('combobox', { name: 'Quad' })).toHaveTextContent('0');
    expect(screen.getByRole('combobox', { name: 'Subquad' })).toHaveTextContent('0');

    // Selecting Grid 92 preserves padded openingNumber4 (" 123").
    await userEvent.click(screen.getByRole('combobox', { name: 'Grid' }));
    await userEvent.click(screen.getByRole('option', { name: '92' }));
    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toEqual({
      openingNumber1: '92Z',
      openingNumber2: '045',
      openingNumber3: '0.0',
      openingNumber4: ' 123',
    });
  });

  it('supports composing and clearing parts via ClearableDropdown and TextInput', async () => {
    render(<Harness />);

    await userEvent.click(screen.getByRole('combobox', { name: 'Grid' }));
    await userEvent.click(screen.getByRole('option', { name: '92' }));
    await userEvent.click(screen.getByRole('combobox', { name: 'Letter' }));
    await userEvent.click(screen.getByRole('option', { name: 'L' }));
    await userEvent.type(screen.getByLabelText('Square'), '045');
    await userEvent.click(screen.getByRole('combobox', { name: 'Quad' }));
    await userEvent.click(screen.getByRole('option', { name: '0' }));
    await userEvent.click(screen.getByRole('combobox', { name: 'Subquad' }));
    await userEvent.click(screen.getByRole('option', { name: '0' }));
    await userEvent.type(screen.getByLabelText('Opening number'), '123');

    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toEqual({
      openingNumber1: '92L',
      openingNumber2: '045',
      openingNumber3: '0.0',
      openingNumber4: '123',
    });

    // Clear Grid via ClearableDropdown × button without opening menu.
    const clearButtons = screen.getAllByRole('button', { name: 'Clear selection' });
    await userEvent.click(clearButtons[0]);
    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toEqual({
      openingNumber1: 'L',
      openingNumber2: '045',
      openingNumber3: '0.0',
      openingNumber4: '123',
    });
  });

  it('renders inline validation error and respects disabled state', () => {
    const { rerender } = render(<Harness invalidText="Mapsheet Grid is invalid." />);

    const errorEl = screen.getByText('Mapsheet Grid is invalid.');
    expect(errorEl).toBeVisible();
    expect(errorEl).not.toHaveClass('cds--form-requirement');
    expect(screen.getByLabelText('Opening number')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Opening number')).toHaveAttribute('aria-describedby', errorEl.id);
    expect(screen.getByLabelText('Square')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Square')).toHaveAttribute('aria-describedby', errorEl.id);
    for (const name of ['Grid', 'Letter', 'Quad', 'Subquad']) {
      const combobox = screen.getByRole('combobox', { name });
      expect(combobox).toHaveAttribute('aria-invalid', 'true');
      expect(combobox).toHaveAttribute('aria-describedby', errorEl.id);
    }
    expect(screen.getByRole('group', { name: 'Mapsheet key' })).not.toHaveClass(
      'results-form-grid__wide',
    );
    expect(
      screen.queryByText('Grid and letter, square, quad and sub-quad, e.g. 92L 045 0.0'),
    ).not.toBeInTheDocument();

    rerender(<Harness disabled />);
    expect(screen.getByLabelText('Opening number')).toBeDisabled();
    expect(screen.getByLabelText('Square')).toBeDisabled();
    expect(screen.getByRole('combobox', { name: 'Grid' })).toBeDisabled();
  });

  it('preserves internal spaces while typing Opening number', async () => {
    render(<Harness />);
    const openingNumber = screen.getByLabelText('Opening number');
    await userEvent.type(openingNumber, '1 2');
    expect(openingNumber).toHaveValue('1 2');
    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toMatchObject({
      openingNumber4: '1 2',
    });
  });

  it('generates unique default control IDs across multiple instances', () => {
    render(
      <>
        <MapsheetKeyField value={EMPTY_OPENING} onChange={() => undefined} />
        <MapsheetKeyField value={EMPTY_OPENING} onChange={() => undefined} />
      </>,
    );
    const inputs = screen.getAllByLabelText('Opening number');
    expect(inputs).toHaveLength(2);
    expect(inputs[0].id).not.toBe(inputs[1].id);
    const grids = screen.getAllByRole('combobox', { name: 'Grid' });
    expect(grids).toHaveLength(2);
    expect(grids[0].closest('.cds--dropdown')?.id).not.toBe(grids[1].closest('.cds--dropdown')?.id);
  });

  it('preserves Grid and Letter boundaries when selecting or clearing Letter on malformed data', async () => {
    render(<Harness initial={{ ...EMPTY_OPENING, openingNumber1: '99ZZ' }} />);

    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99ZZ');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('Letter');

    await userEvent.click(screen.getByRole('combobox', { name: 'Letter' }));
    await userEvent.click(screen.getByRole('option', { name: 'A' }));
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99ZZ');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('A');
    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toMatchObject({
      openingNumber1: '99ZZA',
    });

    await userEvent.click(screen.getByRole('combobox', { name: 'Letter' }));
    await userEvent.click(screen.getByRole('option', { name: 'B' }));
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99ZZ');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('B');
    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toMatchObject({
      openingNumber1: '99ZZB',
    });

    // Clear Letter (second Clear selection button, after Grid).
    await userEvent.click(screen.getAllByRole('button', { name: 'Clear selection' })[1]);
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99ZZ');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('Letter');
    expect(JSON.parse(screen.getByTestId('composed').textContent ?? '{}')).toMatchObject({
      openingNumber1: '99ZZ',
    });
  });

  it('invalidates cached emission after an external clear and reload of the same value', async () => {
    const onChange = vi.fn();
    const { rerender } = render(
      <MapsheetKeyField value={{ ...EMPTY_OPENING, openingNumber1: '99ZZ' }} onChange={onChange} />,
    );

    await userEvent.click(screen.getByRole('combobox', { name: 'Letter' }));
    await userEvent.click(screen.getByRole('option', { name: 'A' }));
    expect(onChange).toHaveBeenLastCalledWith({ ...EMPTY_OPENING, openingNumber1: '99ZZA' });

    // Controlled parent echoes back the emitted tuple; cached boundaries remain active.
    rerender(
      <MapsheetKeyField
        value={{ ...EMPTY_OPENING, openingNumber1: '99ZZA' }}
        onChange={onChange}
      />,
    );
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99ZZ');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('A');

    // External clear invalidates the cached emission.
    rerender(<MapsheetKeyField value={EMPTY_OPENING} onChange={onChange} />);
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('Grid');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('Letter');

    // Reloading the exact previously emitted tuple now re-parses it fresh.
    rerender(
      <MapsheetKeyField
        value={{ ...EMPTY_OPENING, openingNumber1: '99ZZA' }}
        onChange={onChange}
      />,
    );
    expect(screen.getByRole('combobox', { name: 'Grid' })).toHaveTextContent('99ZZA');
    expect(screen.getByRole('combobox', { name: 'Letter' })).toHaveTextContent('Letter');
  });
});
