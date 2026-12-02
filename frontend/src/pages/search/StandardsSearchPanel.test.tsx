import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type * as StandardsSearchModule from '@/services/standardsSearch';
import type { StandardsSearchRow } from '@/services/standardsSearch';

import StandardsSearchPanel from './StandardsSearchPanel';

const searchStandards = vi.fn();
const getDefaults = vi.fn();

vi.mock('@/services/standardsSearch', async (orig) => ({
  ...(await orig<typeof StandardsSearchModule>()),
  getStandardsSearchDefaults: () => getDefaults(),
  searchStandards: (...args: unknown[]) => searchStandards(...args),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const A = 'RESULTS501STDSSRCHACTION';
const ALL = [`${A}/Details`, `${A}/History`, `${A}/Add New`, `${A}/Select`];

const row = (over: Partial<StandardsSearchRow> = {}): StandardsSearchRow => ({
  standardsRegimeId: 1001,
  standardsRegimeName: 'IDF STANDARD',
  fspId: 55,
  defaultInd: 'Y',
  standardsObjective: 'Timber',
  bgc: 'IDF dk 1 a 01  ',
  clientNumber: '00012345',
  statusDescription: 'Approved',
  expiryDate: '2030-01-01',
  fspIdList: '55,55',
  fspLinks: [
    { fspId: '55', amendmentNumber: '2' },
    { fspId: '55', amendmentNumber: '2' },
  ],
  detailsReadOnly: true,
  ...over,
});

const page = (rows: StandardsSearchRow[], messages: { kind: 'INFO'; text: string }[] = []) => ({
  content: rows,
  page: 0,
  size: 50,
  totalElements: rows.length,
  messages,
  clientNumber: '00012345',
  clientName: 'ACME FOREST',
});

function Where() {
  const l = useLocation();
  return (
    <div data-testid="where">
      {l.pathname}
      {l.search}|{JSON.stringify(l.state)}
    </div>
  );
}

function renderPanel(actions: string[], props: Parameters<typeof StandardsSearchPanel>[0] = {}) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MemoryRouter initialEntries={['/search/standards']}>
      <MeContext value={me}>
        <Routes>
          <Route path="/search/standards" element={<StandardsSearchPanel {...props} />} />
          <Route path="*" element={<Where />} />
        </Routes>
      </MeContext>
    </MemoryRouter>,
  );
}

describe('RESULTS501 Standards Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchStandards.mockReset();
    getDefaults.mockReset();
    getDefaults.mockResolvedValue({ orgUnitNo: '', clientNumber: '00012345', clientName: 'ACME' });
  });

  it('defaults a licensee to their client, editable, and shows its name', async () => {
    renderPanel([]);
    const client = await screen.findByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client).toHaveValue('00012345 — ACME'));
    expect(client).not.toHaveAttribute('readonly');
  });

  it('shows the legacy rule messages the API returns', async () => {
    searchStandards.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.error.user.oneSearchCriteriaRequired',
            severity: 'ERROR',
            message: 'At least one search criteria is required for this search.',
          },
        ],
        422,
      ),
    );
    renderPanel([]);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    expect(
      await screen.findByText('At least one search criteria is required for this search.'),
    ).toBeInTheDocument();
  });

  it('lists rows with the default marker, FSP ids and the resolved client name', async () => {
    searchStandards.mockResolvedValue(page([row()]));
    renderPanel(ALL);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    expect(await screen.findByText('1001 (*)')).toBeInTheDocument();
    expect(screen.getByText('Note: (*) = Default Standards ID')).toBeInTheDocument();
    expect(screen.getByText('1 rows returned')).toBeInTheDocument();
    // The package's resolved client name shows in the client field.
    expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue('00012345 — ACME FOREST');
    expect(screen.getByText('1001 (*)').closest('tr')).toHaveTextContent('55,55');
    // Menu mode: no Select.
    expect(screen.queryByRole('button', { name: 'Select' })).not.toBeInTheDocument();
  });

  it('gates Details, History and Add New on the WebADE button actions', async () => {
    searchStandards.mockResolvedValue(page([row()]));
    renderPanel([]);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await screen.findByText('1001 (*)');
    for (const name of ['Details', 'History', 'Add New']) {
      expect(screen.queryByRole('button', { name })).not.toBeInTheDocument();
    }
  });

  it('Details opens RESULTS505 for a Draft regime without FSP', async () => {
    searchStandards.mockResolvedValue(page([row({ detailsReadOnly: false })]));
    renderPanel(ALL, { entry: 'admin' });
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent('/standards/1001|{"from":"admin"}');
  });

  it('Details opens RESULTS205 (Copy / Save) for an FSP-linked or non-Draft regime', async () => {
    searchStandards.mockResolvedValue(page([row({ detailsReadOnly: true })]));
    renderPanel(ALL, { entry: 'admin' });
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent(
      '/standards/1001/review|{"from":"admin"}',
    );
  });

  it('History opens standards event tracking for the regime', async () => {
    searchStandards.mockResolvedValue(page([row()]));
    renderPanel(ALL);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'History' }));
    expect(screen.getByTestId('where')).toHaveTextContent(
      '/event-tracking/history?type=S&standardsId=1001',
    );
  });

  it('in lookup mode returns the picked row', async () => {
    const r = row();
    searchStandards.mockResolvedValue(page([r]));
    const onSelect = vi.fn();
    renderPanel([], { onSelect });
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith(r);
  });

  it('shows the empty state when nothing matches', async () => {
    searchStandards.mockResolvedValue(page([], [{ kind: 'INFO', text: 'No records found.' }]));
    renderPanel(ALL);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    expect(await screen.findByText('No results found')).toBeInTheDocument();
    expect(screen.queryByText('Note: (*) = Default Standards ID')).not.toBeInTheDocument();
  });
});
