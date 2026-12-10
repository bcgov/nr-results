import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type * as OpeningSearchModule from '@/services/openingSearch';

import OpeningSearchPage from './OpeningSearchPage';
import OpeningSearchPanel from './OpeningSearchPanel';

const searchOpenings = vi.fn();

vi.mock('@/services/openingSearch', async (orig) => ({
  ...(await orig<typeof OpeningSearchModule>()),
  getOpeningSearchDefaults: vi.fn(async () => ({
    orgUnitNo: '',
    clientNumber: '00012345',
    clientName: 'ACME FOREST',
    sortBy: 'O',
    clientLocked: true,
  })),
  searchOpenings: (...args: unknown[]) => searchOpenings(...args),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

function renderPage(actions: string[]) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MemoryRouter>
      <MeContext.Provider value={me}>
        <OpeningSearchPanel persistKey="results:openingSearch" />
      </MeContext.Provider>
    </MemoryRouter>,
  );
}

describe('SIL56 Opening Tenure Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchOpenings.mockReset();
  });

  it('shows what to fill in before searching', async () => {
    const me: MeContextShape = {
      me: null,
      isLoading: false,
      error: null,
      can: () => false,
      reload: () => undefined,
    };
    render(
      <MemoryRouter>
        <MeContext.Provider value={me}>
          <OpeningSearchPage />
        </MeContext.Provider>
      </MemoryRouter>,
    );
    expect(
      screen.getByText(
        'Fill in at least one of: Opening, Opening ID, Licensee Opening ID, Licence No, Timber Mark, or Date Type with a date range.',
      ),
    ).toBeInTheDocument();
  });

  it('locks a licensee to their own client and shows its name', async () => {
    renderPage([]);
    // The client type-ahead shows the licensee's own client; they may only pick its locations
    // (the server suggests their own clients only, and another client is put back).
    const client = await screen.findByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client).toHaveValue('00012345 — ACME FOREST'));
  });

  it('shows the legacy rule messages the API returns', async () => {
    searchOpenings.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.error.user.searchCriteriaRequired',
            severity: 'ERROR',
            message:
              'At least one of Opening, Licence No, Timber Mark, Date Type & Date Range, Opening ID or Licensee Opening ID must be entered.',
          },
        ],
        422,
      ),
    );
    renderPage([]);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));
    expect(await screen.findByText(/must be entered/)).toBeInTheDocument();
  });

  it('offers Details and History only with those grants', async () => {
    searchOpenings.mockResolvedValue({
      content: [
        {
          forestFileId: 'A12345',
          cuttingPermitId: null,
          timberMark: null,
          cutBlockId: '1',
          opening: ' 82A 007 0.0   12',
          disturbanceGrossArea: 12.5,
          openCategoryCode: 'FTML',
          openingStatusCode: 'APP',
          amendmentInd: 'N',
          openingId: 42,
          licenseeOpeningId: null,
        },
      ],
      page: 0,
      size: 50,
      totalElements: 1,
      clientName: 'ACME FOREST',
      messages: [],
    });
    renderPage(['RESULTS56OPENTENSRCHACTION/Details']);
    await userEvent.type(await screen.findByLabelText('Licence No'), 'A1');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('1 rows returned')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Details' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'History' })).not.toBeInTheDocument();
  });
});
