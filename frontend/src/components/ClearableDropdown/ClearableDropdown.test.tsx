import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';

import ClearableDropdown from './index';

type Option = { value: string; label: string };

const ITEMS: Option[] = [
  { value: 'DPG', label: 'DPG - Prince George' },
  { value: 'DCR', label: 'DCR - Campbell River' },
];

describe('ClearableDropdown', () => {
  it('hides the clear button when no value is selected', () => {
    render(
      <ClearableDropdown<Option | null>
        id="test-org"
        size="sm"
        titleText="Org unit"
        label="Choose an option"
        items={ITEMS}
        selectedItem={null}
        itemToString={(item) => item?.label ?? ''}
        onChange={vi.fn()}
      />,
    );

    expect(screen.getByRole('combobox', { name: 'Org unit' })).toHaveTextContent(
      'Choose an option',
    );
    expect(screen.queryByRole('button', { name: 'Clear selection' })).not.toBeInTheDocument();
  });

  it('clears the selection in one click without opening the menu and restores focus', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();

    render(
      <ClearableDropdown<Option | null>
        id="test-org"
        size="sm"
        titleText="Org unit"
        label="Choose an option"
        items={ITEMS}
        selectedItem={ITEMS[0]}
        itemToString={(item) => item?.label ?? ''}
        onChange={onChange}
      />,
    );

    const clearBtn = screen.getByRole('button', { name: 'Clear selection' });
    expect(clearBtn).toHaveAttribute('aria-label', 'Clear selection');

    await user.click(clearBtn);

    expect(onChange).toHaveBeenCalledWith({ selectedItem: null });
    const combobox = screen.getByRole('combobox', { name: 'Org unit' });
    expect(combobox).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('option')).not.toBeInTheDocument();
    expect(combobox).toHaveFocus();
  });
});
