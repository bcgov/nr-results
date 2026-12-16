import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import DateField from './index';

describe('DateField', () => {
  it('renders label, placeholder, optional helperText, and sm size class', () => {
    render(
      <DateField
        id="df"
        labelText="From"
        value=""
        onChange={() => undefined}
        helperText="Select a date type to enter dates"
        size="sm"
        disabled
      />,
    );

    const input = screen.getByLabelText('From');
    expect(input).toHaveAttribute('placeholder', 'YYYY-MM-DD');
    expect(input).toBeDisabled();
    expect(input).toHaveClass('cds--date-picker__input--sm');
    expect(screen.getByText('Select a date type to enter dates')).toBeInTheDocument();
  });

  it('forwards typed complete YYYY-MM-DD dates and clears on empty input', async () => {
    const onChange = vi.fn();
    render(<DateField id="df" labelText="From" value="" onChange={onChange} />);

    const input = screen.getByLabelText('From');
    await userEvent.type(input, '2024-05-10');
    expect(onChange).toHaveBeenLastCalledWith('2024-05-10');

    await userEvent.clear(input);
    expect(onChange).toHaveBeenLastCalledWith('');
  });
});
