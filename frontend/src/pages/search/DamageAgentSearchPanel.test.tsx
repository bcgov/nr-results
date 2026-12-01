import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import type * as DamageAgentSearchModule from '@/services/damageAgentSearch';

import DamageAgentSearchPanel from './DamageAgentSearchPanel';

const searchDamageAgents = vi.fn();

vi.mock('@/services/damageAgentSearch', async (orig) => ({
  ...(await orig<typeof DamageAgentSearchModule>()),
  searchDamageAgents: (...args: unknown[]) => searchDamageAgents(...args),
}));

describe('RESULTS125 Damage Agent Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchDamageAgents.mockReset();
  });

  it('searches by code and name and shows the combined description', async () => {
    searchDamageAgents.mockResolvedValue({
      content: [{ silvDamageAgentCode: 'IBM', description: 'IBM - Mountain pine beetle' }],
      page: 0,
      size: 50,
      totalElements: 1,
      messages: [],
    });
    render(<DamageAgentSearchPanel persistKey="results:damageAgentSearch" />);
    await userEvent.type(screen.getByLabelText('Damage Agent Code'), 'ib');
    await userEvent.type(screen.getByLabelText('Damage Agent Name'), 'pine');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() =>
      expect(searchDamageAgents).toHaveBeenCalledWith(
        { damageAgentCode: 'ib', description: 'pine' },
        0,
      ),
    );
    expect(await screen.findByText('IBM - Mountain pine beetle')).toBeInTheDocument();
    expect(screen.getByLabelText('Damage Agent Code')).toHaveAttribute('maxLength', '3');
  });

  it('shows the legacy confirmation when nothing matches', async () => {
    searchDamageAgents.mockResolvedValue({
      content: [],
      page: 0,
      size: 50,
      totalElements: 0,
      messages: [{ kind: 'INFO', text: 'No records found.' }],
    });
    render(<DamageAgentSearchPanel />);
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('No results found')).toBeInTheDocument();
  });
});
