import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import OpeningLookup from '@/components/search/OpeningLookup';
import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_CRITERIA } from '@/services/openingSearch';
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

const useCodeList = vi.fn((code: string) => {
  if (code === 'sil.lookup.districtOrgUnitCode') {
    return {
      entries: [
        { code: '1001', description: 'DAA - Alpha District' },
        { code: '1002', description: 'DBB - Beta District' },
      ],
      loading: false,
      error: null,
    };
  }
  if (code === 'sil.lookup.openCategory') {
    return {
      entries: [{ code: 'FTML', description: 'Major Licence' }],
      loading: false,
      error: null,
    };
  }
  if (code === 'sil.lookup.openingStatus') {
    return {
      entries: [{ code: 'APP', description: 'Approved' }],
      loading: false,
      error: null,
    };
  }
  return { entries: [], loading: false, error: null };
});

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => useCodeList(code),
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

const getInlineAlert = () =>
  document.querySelector<HTMLElement>('.cds--inline-notification[role="alert"]');

describe('SIL56 Opening search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchOpenings.mockReset();
    useCodeList.mockClear();
  });

  it('renders the modernized title, sentence-case guidance, and form structure', async () => {
    const me: MeContextShape = {
      me: null,
      isLoading: false,
      error: null,
      can: () => false,
      reload: () => undefined,
    };
    const beforeTitle = document.title;
    const { unmount } = render(
      <MemoryRouter>
        <MeContext.Provider value={me}>
          <OpeningSearchPage />
        </MeContext.Provider>
      </MemoryRouter>,
    );
    expect(document.title).toBe('Opening search');
    expect(screen.getByRole('heading', { level: 1, name: 'Opening search' })).toBeInTheDocument();
    expect(
      screen.getByText(
        'Fill in at least one of these fields: Opening, Opening ID, Licensee opening ID, Licence number, Timber mark, or Date type with a date range.',
      ),
    ).toBeInTheDocument();

    // Removed legacy fields (R86).
    expect(screen.queryByText('Block Status')).not.toBeInTheDocument();
    expect(screen.queryByText('Sort By')).not.toBeInTheDocument();
    expect(useCodeList).not.toHaveBeenCalledWith('sil.lookup.blockStatus');

    // Helper texts & accessibility labels.
    expect(
      screen.getByText('Other fields are ignored when Opening ID is entered.'),
    ).toBeInTheDocument();
    expect(screen.getByText('Mapsheet and opening number')).toBeInTheDocument();
    for (let i = 1; i <= 4; i++) {
      expect(screen.getByLabelText(`Opening part ${i}`)).toBeInTheDocument();
    }
    expect(screen.getByText('Enter a client number or name')).toBeInTheDocument();
    expect(screen.getByLabelText('Include viewable categories')).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Clear all' })).toBeInTheDocument();

    unmount();
    expect(document.title).toBe(beforeTitle);
  });

  it('renders Carbon Dropdowns with code - description labels and clears in one click with the Clear selection button', async () => {
    renderPage([]);

    const orgUnit = await screen.findByRole('combobox', { name: 'Org unit' });
    expect(orgUnit).toHaveTextContent('Choose an option');
    expect(screen.queryByRole('button', { name: 'Clear selection' })).not.toBeInTheDocument();

    await userEvent.click(orgUnit);
    // Clean option list with no blank or Clear selection row inside the menu.
    expect(screen.queryByRole('option', { name: 'Clear selection' })).not.toBeInTheDocument();
    expect(screen.getAllByRole('option')[0]).toHaveTextContent('DAA - Alpha District');
    await userEvent.click(screen.getByRole('option', { name: 'DBB - Beta District' }));
    expect(orgUnit).toHaveTextContent('DBB - Beta District');

    // Once selected, an × clear button appears beside the arrow and resets in one click without opening the menu.
    const clearBtn = screen.getByRole('button', { name: 'Clear selection' });
    expect(clearBtn).toHaveAttribute('aria-label', 'Clear selection');
    await userEvent.click(clearBtn);
    expect(orgUnit).toHaveTextContent('Choose an option');
    expect(orgUnit).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('button', { name: 'Clear selection' })).not.toBeInTheDocument();
    expect(screen.queryByRole('option')).not.toBeInTheDocument();

    const category = screen.getByRole('combobox', { name: 'Open category' });
    await userEvent.click(category);
    expect(screen.getByRole('option', { name: 'FTML - Major Licence' })).toBeInTheDocument();
  });

  it('disables From/To until a Date type is chosen and clears them when cleared', async () => {
    renderPage([]);

    const from = await screen.findByLabelText('From');
    const to = screen.getByLabelText('To');
    expect(from).toBeDisabled();
    expect(to).toBeDisabled();
    expect(screen.getAllByText('Select a date type to enter dates')).toHaveLength(2);

    const dateType = screen.getByRole('combobox', { name: 'Date type' });
    await userEvent.click(dateType);
    await userEvent.click(screen.getByRole('option', { name: 'Disturbance' }));

    expect(from).toBeEnabled();
    expect(to).toBeEnabled();
    expect(screen.queryByText('YYYY-MM-DD')).not.toBeInTheDocument();
    expect(screen.queryByText('Select a date type to enter dates')).not.toBeInTheDocument();

    await userEvent.type(from, '2024-01-15');
    await userEvent.type(to, '2024-12-31');
    expect(from).toHaveValue('2024-01-15');
    expect(to).toHaveValue('2024-12-31');

    // Clearing Date type with the × button empties and disables From and To.
    await userEvent.click(screen.getByRole('button', { name: 'Clear selection' }));
    expect(from).toBeDisabled();
    expect(to).toBeDisabled();
    await waitFor(() => {
      expect(from).toHaveValue('');
      expect(to).toHaveValue('');
    });
  });

  it('resets criteria to defaults and clears results when Clear all is clicked', async () => {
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

    renderPage([]);
    await userEvent.type(await screen.findByLabelText('Opening ID'), '42');
    const dateType = screen.getByRole('combobox', { name: 'Date type' });
    await userEvent.click(dateType);
    await userEvent.click(screen.getByRole('option', { name: 'Disturbance' }));
    await userEvent.type(screen.getByLabelText('From'), '2024-01-15');
    await userEvent.type(screen.getByLabelText('To'), '2024-12-31');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('1 rows returned')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Clear all' }));
    expect(screen.queryByText('1 rows returned')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Opening ID')).toHaveValue('');
    expect(dateType).toHaveTextContent('Choose an option');
    expect(screen.getByLabelText('From')).toBeDisabled();
    await waitFor(() => expect(screen.getByLabelText('From')).toHaveValue(''));
    expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue('00012345 — ACME FOREST');
  });

  it('locks a licensee to their own client and shows its name', async () => {
    renderPage([]);
    // The client type-ahead shows the licensee's own client; they may only pick its locations
    // (the server suggests their own clients only, and another client is put back).
    const client = await screen.findByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client).toHaveValue('00012345 — ACME FOREST'));
  });

  it('shows a closable inline notification above the form when minimum criteria are missing', async () => {
    renderPage([]);
    await userEvent.click(await screen.findByRole('button', { name: 'Search' }));

    expect(searchOpenings).not.toHaveBeenCalled();
    await waitFor(() => expect(getInlineAlert()).toBeInTheDocument());
    const alert = getInlineAlert()!;
    expect(alert).toHaveTextContent('Enter more search criteria');
    expect(alert).toHaveTextContent('Fill in one of the fields listed above.');
    expect(alert.parentElement).toHaveFocus();

    // Closing via × dismisses the notification.
    await userEvent.click(screen.getByRole('button', { name: /close notification/i }));
    expect(getInlineAlert()).not.toBeInTheDocument();

    // Re-submitting re-opens and re-focuses it; editing any field closes it automatically.
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(getInlineAlert()).toBeInTheDocument());
    expect(getInlineAlert()!.parentElement).toHaveFocus();
    await userEvent.type(screen.getByLabelText('Licence number'), 'A');
    expect(getInlineAlert()).not.toBeInTheDocument();
  });

  it('shows non-field API rule errors in the top inline notification', async () => {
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
    await userEvent.type(await screen.findByLabelText('Opening ID'), '123');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(getInlineAlert()).toBeInTheDocument());
    const alert = getInlineAlert()!;
    expect(alert).toHaveTextContent('Enter more search criteria');
    expect(alert).toHaveTextContent('Fill in one of the fields listed above.');
  });

  it('shows orgUnitNo field errors inline and falls back to the notification for unmapped fields', async () => {
    searchOpenings.mockRejectedValueOnce(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'sil.error.usr.invalid.value',
            field: 'orgUnitNo',
            severity: 'ERROR',
            message: 'Org Unit is invalid.',
          },
        ],
        422,
      ),
    );
    renderPage([]);
    await userEvent.type(await screen.findByLabelText('Opening ID'), '123');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('Org Unit is invalid.')).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Org unit' })).toHaveFocus();
    expect(getInlineAlert()).not.toBeInTheDocument();

    searchOpenings.mockRejectedValueOnce(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'sil.error.usr.invalid.value',
            field: 'unknownField',
            severity: 'ERROR',
            message: 'Unexpected validation failure.',
          },
        ],
        422,
      ),
    );
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(getInlineAlert()).toBeInTheDocument());
    expect(getInlineAlert()).toHaveTextContent('Unexpected validation failure.');
  });

  it('validates Opening search dates inline on blur and Search, focusing the first invalid field', async () => {
    renderPage([]);
    const dateType = await screen.findByRole('combobox', { name: 'Date type' });
    await userEvent.click(dateType);
    await userEvent.click(screen.getByRole('option', { name: 'Disturbance' }));

    const from = screen.getByLabelText('From');
    const to = screen.getByLabelText('To');

    // Leaving From or To empty on Search shows inline errors and focuses From.
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchOpenings).not.toHaveBeenCalled();
    expect(screen.getAllByText('Enter a date.')).toHaveLength(2);
    expect(from).toHaveFocus();
    expect(getInlineAlert()).not.toBeInTheDocument();

    // Invalid format on blur.
    await userEvent.type(from, 'not-a-date');
    await userEvent.tab();
    expect(screen.getByText('Enter a valid date (YYYY-MM-DD).')).toBeInTheDocument();

    // Out-of-range year on blur.
    await userEvent.clear(from);
    await userEvent.type(from, '1899-05-01');
    await userEvent.tab();
    expect(screen.getByText('Enter a date between 1900 and 2050.')).toBeInTheDocument();

    // Valid From after To shows range error on To and focuses To on Search.
    await userEvent.clear(from);
    await userEvent.type(from, '2024-06-01');
    await userEvent.type(to, '2024-01-01');
    await userEvent.tab();
    expect(screen.getByText('From must be on or before To.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchOpenings).not.toHaveBeenCalled();
    expect(to).toHaveFocus();
    expect(getInlineAlert()).not.toBeInTheDocument();

    // Fixing To allows the search to submit with normalized dates.
    searchOpenings.mockResolvedValue({
      content: [],
      page: 0,
      size: 50,
      totalElements: 0,
      clientName: 'ACME FOREST',
      messages: [],
    });
    await userEvent.clear(to);
    await userEvent.type(to, '2024-06-30');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(searchOpenings).toHaveBeenCalledTimes(1));
    const [sent] = searchOpenings.mock.calls[0] as [Record<string, unknown>, number];
    expect(sent.dateFrom).toBe('2024-06-01');
    expect(sent.dateTo).toBe('2024-06-30');
  });

  it('clears previous results when a follow-up Search fails local validation', async () => {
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
    const openingId = await screen.findByLabelText('Opening ID');
    await userEvent.type(openingId, '42');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('1 rows returned')).toBeInTheDocument();

    // Clearing the qualifying criterion and searching again clears stale rows.
    await userEvent.clear(openingId);
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(getInlineAlert()).toBeInTheDocument());
    expect(screen.queryByText('1 rows returned')).not.toBeInTheDocument();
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
    await userEvent.type(await screen.findByLabelText('Licence number'), 'A1');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('1 rows returned')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Details' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'History' })).not.toBeInTheDocument();
  });

  it('invalidates pre-upgrade session snapshots containing removed blockStatus or sortBy keys', async () => {
    const staleCriteria = {
      ...EMPTY_CRITERIA,
      openingId: '42',
      blockStatus: 'LOG',
      sortBy: 'L',
    };
    sessionStorage.setItem(
      'results:openingSearch',
      JSON.stringify({
        criteria: staleCriteria,
        searched: staleCriteria,
        clientName: 'OLD CLIENT',
        result: {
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
          page: 1,
          size: 50,
          totalElements: 100,
          clientName: 'OLD CLIENT',
          messages: [],
        },
        page: 1,
      }),
    );

    searchOpenings.mockResolvedValue({
      content: [],
      page: 0,
      size: 50,
      totalElements: 0,
      clientName: 'ACME FOREST',
      messages: [],
    });

    renderPage([]);

    expect(await screen.findByLabelText('Opening ID')).toHaveValue('');
    expect(screen.queryByText('100 rows returned')).not.toBeInTheDocument();
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue(
        '00012345 — ACME FOREST',
      ),
    );

    await userEvent.type(screen.getByLabelText('Opening ID'), '99');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));

    await waitFor(() => expect(searchOpenings).toHaveBeenCalledTimes(1));
    const [sentCriteria] = searchOpenings.mock.calls[0] as [Record<string, unknown>, number];
    expect(sentCriteria).not.toHaveProperty('blockStatus');
    expect(sentCriteria).not.toHaveProperty('sortBy');
  });

  it('shows the Opening search title and M5 guidance inside OpeningLookup modal', async () => {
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
          <OpeningLookup onSelect={vi.fn()} />
        </MeContext.Provider>
      </MemoryRouter>,
    );

    await userEvent.click(screen.getByRole('button', { name: 'Search for an opening' }));
    expect(
      await screen.findByRole('heading', { level: 2, name: 'Opening search' }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        'Fill in at least one of these fields: Opening, Opening ID, Licensee opening ID, Licence number, Timber mark, or Date type with a date range.',
      ),
    ).toBeInTheDocument();
  });
});
