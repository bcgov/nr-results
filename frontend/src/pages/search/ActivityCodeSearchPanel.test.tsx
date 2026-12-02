import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { ApiRuleFailure } from '@/lib/ruleErrors';
import type * as ActivityCodeSearchModule from '@/services/activityCodeSearch';

import ActivityCodeSearchPanel from './ActivityCodeSearchPanel';

const searchActivityCodes = vi.fn();

vi.mock('@/services/activityCodeSearch', async (orig) => ({
  ...(await orig<typeof ActivityCodeSearchModule>()),
  searchActivityCodes: (...args: unknown[]) => searchActivityCodes(...args),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({
    entries: [{ code: 'PL', description: 'Planting', effectiveDate: null, expiryDate: null }],
    loading: false,
    error: null,
  }),
}));

const ROW = {
  silvBaseCode: 'PL',
  silvTechniqueCode: 'CA',
  silvMethodCode: 'HAND',
  silvActivityMeasurementCode: 'HA',
  description: 'Planting/Container/Hand',
};

describe('SIL67 Activity Code Search', () => {
  beforeEach(() => {
    searchActivityCodes.mockReset();
  });

  it('shows "Base is mandatory." from the API next to the field', async () => {
    searchActivityCodes.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'sil.error.usr.required',
            severity: 'ERROR',
            message: 'Base is mandatory.',
            field: 'silvBaseCode',
          },
        ],
        422,
      ),
    );
    render(<ActivityCodeSearchPanel />);
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect((await screen.findAllByText('Base is mandatory.')).length).toBeGreaterThan(0);
    // Clear takes the error away with the criteria.
    await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
    expect(screen.queryByText('Base is mandatory.')).not.toBeInTheDocument();
  });

  it('lists the combinations and returns the picked row in lookup mode', async () => {
    const onSelect = vi.fn();
    searchActivityCodes.mockResolvedValue({
      content: [ROW],
      page: 0,
      size: 50,
      totalElements: 1,
      messages: [],
    });
    render(<ActivityCodeSearchPanel onSelect={onSelect} />);
    await userEvent.selectOptions(screen.getByLabelText('Base'), 'PL');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('Planting/Container/Hand')).toBeInTheDocument();
    expect(searchActivityCodes).toHaveBeenCalledWith({ silvBaseCode: 'PL' }, 0);
    await userEvent.click(screen.getByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith(ROW);
  });
});
