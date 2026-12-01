import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import type * as ObjectiveSearchModule from '@/services/objectiveSearch';

import { extCodeDescription } from '@/services/codeLists';

import ObjectiveSearchPanel from './ObjectiveSearchPanel';

const searchObjectives = vi.fn();

vi.mock('@/services/objectiveSearch', async (orig) => ({
  ...(await orig<typeof ObjectiveSearchModule>()),
  searchObjectives: (...args: unknown[]) => searchObjectives(...args),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => ({
    entries:
      code === 'results.lookup.baseCodes'
        ? [
            {
              code: 'PL',
              description: 'Planting',
              effectiveDate: '1900-01-01',
              expiryDate: '9999-12-31',
            },
            {
              code: 'SU',
              description: 'Survey',
              effectiveDate: '1900-01-01',
              expiryDate: '9999-12-31',
            },
          ]
        : [],
    loading: false,
    error: null,
  }),
}));

const page = {
  content: [{ silvBaseCode: 'PL', silvObjectiveCode: 'GR', description: 'Planting / Growth' }],
  page: 0,
  size: 50,
  totalElements: 1,
  messages: [],
};

describe('RESULTS120 Objective Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchObjectives.mockReset();
    searchObjectives.mockResolvedValue(page);
  });

  it('searches the chosen base from the menu', async () => {
    render(<ObjectiveSearchPanel persistKey="results:objectiveSearch" />);
    expect(searchObjectives).not.toHaveBeenCalled();
    await userEvent.selectOptions(screen.getByLabelText('Base'), 'SU');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(searchObjectives).toHaveBeenCalledWith({ silvBaseCode: 'SU' }, 0));
    expect(await screen.findByText('Planting / Growth')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Select' })).not.toBeInTheDocument();
  });

  it('auto-searches the 317 base with Base and Search disabled', async () => {
    const onSelect = vi.fn();
    render(<ObjectiveSearchPanel initialBaseCode="PL" onSelect={onSelect} />);
    await waitFor(() => expect(searchObjectives).toHaveBeenCalledWith({ silvBaseCode: 'PL' }, 0));
    expect(searchObjectives).toHaveBeenCalledTimes(1);
    expect(screen.getByLabelText('Base')).toBeDisabled();
    expect(screen.getByLabelText('Base')).toHaveValue('PL');
    expect(screen.getByRole('button', { name: 'Search' })).toBeDisabled();
    await userEvent.click(await screen.findByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith(page.content[0]);
  });

  it('labels bases like legacy getExtCodeDescription', () => {
    const e = {
      code: 'PL',
      description: 'Planting',
      effectiveDate: '1900-01-01',
      expiryDate: '2020-01-01',
    };
    expect(extCodeDescription(e, '2019-12-31')).toBe('PL-Planting');
    expect(extCodeDescription(e, '2020-01-01')).toBe('*PL-Planting');
  });
});
