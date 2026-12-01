import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import type * as ClientSearchModule from '@/services/clientSearch';
import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import type * as StdUnitModule from '@/services/standardsUnitSearch';
import type * as RouterModule from 'react-router-dom';

import StandardsUnitSearchPanel from './StandardsUnitSearchPanel';

const searchStandardsUnits = vi.fn();
const suggestClients = vi.fn();

vi.mock('@/services/clientSearch', async (orig) => ({
  ...(await orig<typeof ClientSearchModule>()),
  suggestClients: (...a: unknown[]) => suggestClients(...a),
}));

const client = (clientNumber: string, name: string, clientLocnCode: string) => ({
  clientNumber,
  clientAcronym: null,
  displayClientNumber: clientNumber,
  clientName: name,
  legalFirstName: null,
  legalMiddleName: null,
  displayName: name,
  clientLocnCode,
  clientLocnName: null,
  city: null,
  clientStatusCode: 'ACT',
});
const navigate = vi.fn();

vi.mock('react-router-dom', async (orig) => ({
  ...(await orig<typeof RouterModule>()),
  useNavigate: () => navigate,
}));

vi.mock('@/services/standardsUnitSearch', async (orig) => ({
  ...(await orig<typeof StdUnitModule>()),
  getStandardsUnitSearchDefaults: vi.fn(async () => ({
    orgUnitNo: '1817',
    clientNumber: '00012345',
    clientName: 'ACME FOREST',
    sortBy: 'O',
    clientLocked: true,
  })),
  searchStandardsUnits: (...args: unknown[]) => searchStandardsUnits(...args),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const row = {
  forestFileId: 'A12345',
  cuttingPermitId: '01',
  timberMark: 'TM1',
  cutBlockId: 'B1',
  opening: '93A 012 1.2 34',
  openingNumber: '34',
  standardsRegimeId: 77,
  standardsUnitId: 'A',
  stockingLayerCode: 'I',
  netArea: 12.5,
  regenDelayOffsetYrs: 4,
  freeGrowingEarlyOffsetYrs: 8,
  freeGrowingLateOffsetYrs: 15,
  targetStocking: 1200,
  minStockingStandard: 700,
  preferredSpecies: 'FD PL',
  openCategoryCode: 'FTML',
  openingId: 555,
};

function renderPanel(actions: string[]) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MemoryRouter>
      <MeContext value={me}>
        <StandardsUnitSearchPanel persistKey="results:standardsUnitSearch" />
      </MeContext>
    </MemoryRouter>,
  );
}

describe('RESULTS110 Standards Unit Search', () => {
  beforeEach(() => {
    sessionStorage.clear();
    searchStandardsUnits.mockReset();
    navigate.mockReset();
  });

  it('defaults the client for a licensee, locks it and shows its name', async () => {
    renderPanel([]);
    const client = await screen.findByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client).toHaveValue('00012345 — ACME FOREST'));
  });

  it('searches, shows the confirmation and rows, and Details opens RESULTS310', async () => {
    searchStandardsUnits.mockResolvedValue({
      content: [row],
      page: 0,
      size: 50,
      totalElements: 1,
      messages: [
        { kind: 'INFO', text: 'Standards ID was entered, all other criteria have been ignored.' },
      ],
      clientName: 'ACME FOREST',
    });
    renderPanel(['RESULTS110STDUNITSRCHACTION/Details']);
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue(
        '00012345 — ACME FOREST',
      ),
    );
    await userEvent.type(screen.getByLabelText('Standards ID'), '77');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    const [criteria, page] = searchStandardsUnits.mock.calls[0] as [
      Record<string, unknown>,
      number,
    ];
    expect(page).toBe(0);
    expect(criteria).toMatchObject({
      standardsId: '77',
      orgUnitNo: '1817',
      clientNumber: '00012345',
      sortBy: 'O',
      bgcZoneCode: '',
    });
    expect(
      await screen.findByText('Standards ID was entered, all other criteria have been ignored.'),
    ).toBeInTheDocument();
    expect(screen.getByText('93A 012 1.2 34')).toBeInTheDocument();
    expect(screen.getByText('FD PL')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Details' }));
    expect(navigate).toHaveBeenCalledWith('/openings/555/stocking-standards?su=A');
  });

  it('hides Details without the legacy Details grant', async () => {
    searchStandardsUnits.mockResolvedValue({
      content: [row],
      page: 0,
      size: 50,
      totalElements: 1,
      messages: [],
      clientName: '',
    });
    renderPanel([]);
    await userEvent.type(screen.getByLabelText('Opening ID'), '555');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('93A 012 1.2 34')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Details' })).not.toBeInTheDocument();
  });

  it('Clear restores the defaults', async () => {
    renderPanel([]);
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue(
        '00012345 — ACME FOREST',
      ),
    );
    await userEvent.type(screen.getByLabelText('BGC Zone'), 'IDF');
    // A licensee may take a location of their own client.
    suggestClients.mockResolvedValue([client('00012345', 'ACME FOREST', '01')]);
    const box = screen.getByRole('combobox', { name: 'Client' });
    await userEvent.clear(box);
    await userEvent.type(box, 'acme');
    await userEvent.click(await screen.findByText('00012345 01 — ACME FOREST'));
    expect(box).toHaveValue('00012345 01 — ACME FOREST');
    await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
    expect(screen.getByLabelText('BGC Zone')).toHaveValue('');
    // The location is blanked; the licensee's own client stays.
    expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue('00012345 — ACME FOREST');
  });

  it('puts the own client back when a licensee picks another client', async () => {
    searchStandardsUnits.mockResolvedValue({
      content: [],
      page: 0,
      size: 50,
      totalElements: 0,
      messages: [],
      clientName: 'ACME FOREST',
    });
    renderPanel([]);
    const box = await screen.findByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(box).toHaveValue('00012345 — ACME FOREST'));
    suggestClients.mockResolvedValue([client('00099999', 'OTHER CO', '00')]);
    await userEvent.clear(box);
    await userEvent.type(box, 'oth');
    await userEvent.click(await screen.findByText('00099999 00 — OTHER CO'));
    await userEvent.type(screen.getByLabelText('Opening ID'), '555');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    // The search still goes out with the licensee's own client.
    const [criteria] = searchStandardsUnits.mock.calls[0] as [Record<string, unknown>];
    expect(criteria).toMatchObject({ clientNumber: '00012345', clientLocnCode: '' });
  });
});
