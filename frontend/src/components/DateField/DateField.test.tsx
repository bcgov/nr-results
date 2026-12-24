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
    expect(input).toHaveAttribute('autocomplete', 'off');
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

  it('forwards minDate, maxDate, and onBlur, and preserves out-of-range typed input', async () => {
    const onChange = vi.fn();
    const onBlur = vi.fn();
    render(
      <DateField
        id="df"
        labelText="From"
        value=""
        minDate="1900-01-01"
        maxDate="2050-12-31"
        onChange={onChange}
        onBlur={onBlur}
      />,
    );

    const input = screen.getByLabelText('From');
    await userEvent.click(input);
    // Out-of-range dates in the calendar are disabled by flatpickr.
    const calendar = document.querySelector('.flatpickr-calendar');
    expect(calendar).not.toBeNull();

    await userEvent.type(input, '1899-05-10');
    expect(onChange).not.toHaveBeenCalledWith('1899-05-10');
    expect(input).toHaveValue('1899-05-10');

    await userEvent.tab();
    expect(onBlur).toHaveBeenCalledTimes(1);
  });

  it('disables calendar days before minDate and after maxDate', async () => {
    render(
      <DateField
        id="df"
        labelText="From"
        value="2024-05-15"
        minDate="2024-05-10"
        maxDate="2024-05-20"
        onChange={() => undefined}
      />,
    );

    await userEvent.click(screen.getByLabelText('From'));
    const day = (label: string) => document.querySelector(`.flatpickr-day[aria-label$="${label}"]`);
    expect(day('May 9, 2024')).toHaveClass('flatpickr-disabled');
    expect(day('May 10, 2024')).not.toHaveClass('flatpickr-disabled');
    expect(day('May 20, 2024')).not.toHaveClass('flatpickr-disabled');
    expect(day('May 21, 2024')).toHaveClass('flatpickr-disabled');
  });
});
