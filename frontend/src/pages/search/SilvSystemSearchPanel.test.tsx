import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import SilvSystemSearchPanel from './SilvSystemSearchPanel';

const searchSilvSystems = vi.fn();

vi.mock('@/services/silvSystemSearch', () => ({
  searchSilvSystems: (...args: unknown[]) => searchSilvSystems(...args),
}));

const row = {
  silvSystemCode: 'CCRES',
  silvSystemVariantCode: null,
  silvCutPhaseCode: 'R',
  description: 'Clearcut with Reserves / Regeneration',
};

describe('SIL35 Silviculture System Search', () => {
  beforeEach(() => searchSilvSystems.mockReset());

  it('loads the list without criteria and returns the picked row', async () => {
    searchSilvSystems.mockResolvedValue({
      content: [row],
      page: 0,
      size: 50,
      totalElements: 1,
      messages: [],
    });
    const onSelect = vi.fn();
    render(<SilvSystemSearchPanel onSelect={onSelect} />);
    expect(await screen.findByText('Clearcut with Reserves / Regeneration')).toBeInTheDocument();
    expect(searchSilvSystems).toHaveBeenCalledTimes(1);
    expect(searchSilvSystems).toHaveBeenCalledWith(0);
    expect(screen.getByText('1 rows returned')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith(row);
  });

  it('shows the legacy confirmation when there are no rows', async () => {
    searchSilvSystems.mockResolvedValue({
      content: [],
      page: 0,
      size: 50,
      totalElements: 0,
      messages: [{ kind: 'INFO', text: 'No records found.' }],
    });
    render(<SilvSystemSearchPanel />);
    expect(await screen.findByText('No results found')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Select' })).not.toBeInTheDocument();
  });
});
