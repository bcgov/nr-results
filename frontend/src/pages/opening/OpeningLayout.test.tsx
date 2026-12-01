import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm } from '@/context/unsaved/useUnsavedChanges';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type * as OpeningTombstoneModule from '@/services/openingTombstone';
import type { Tombstone } from '@/services/openingTombstone';

import OpeningLayout from './OpeningLayout';
import { OPENING_TAB_SCREENS } from './tabScreens';

const getTombstone = vi.fn();
const searchTombstone = vi.fn();

vi.mock('@/services/openingTombstone', async (orig) => ({
  ...(await orig<typeof OpeningTombstoneModule>()),
  getTombstone: (...a: unknown[]) => getTombstone(...a),
  searchTombstone: (...a: unknown[]) => searchTombstone(...a),
}));

vi.mock('@/services/clients', () => ({ getClientName: vi.fn(async () => 'MY CO') }));

const suggestClients = vi.fn();
vi.mock('@/services/clientSearch', () => ({
  suggestClients: (...a: unknown[]) => suggestClients(...a),
}));

const suggestion = (clientNumber: string, clientLocnCode: string, displayName: string) => ({
  clientNumber,
  clientAcronym: null,
  displayClientNumber: clientNumber,
  clientName: displayName,
  legalFirstName: null,
  legalMiddleName: null,
  displayName,
  clientLocnCode,
  clientLocnName: null,
  city: null,
  clientStatusCode: 'ACT',
});

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({
    entries: [{ code: '1817', description: 'DCK - Chilliwack' }],
    loading: false,
    error: null,
  }),
}));

const T42: Tombstone = {
  keys: {
    orgUnitNo: '1817',
    clientNumber: '00012345',
    clientLocnCode: '00',
    openingNumber1: ' 82A',
    openingNumber2: '007',
    openingNumber3: '1.2',
    openingNumber4: '  12',
    openingId: '42',
    licenseeOpeningId: 'LIC-1',
    forestFileId: 'A12345',
    cuttingPermitId: '1',
    timberMark: 'TM1',
    cutBlockId: 'B1',
  },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME FOREST',
  exhibitAArea: '12.5',
  disturbanceGrossArea: '10.1235',
  narArea: '9.3',
  forestCoverArea: '0.0',
  openingGrossArea: '12.5',
  openCategoryCode: 'FTML',
  openingRevisionCount: 3,
  editEnabled: true,
  canUpdate: true,
};

const MINISTRY: Me = {
  userId: 'IDIR\\X',
  displayName: 'X',
  identityProvider: 'IDIR',
  effectiveRole: 'RESULTS_UPDATE',
  roles: ['RESULTS_UPDATE'],
  ministry: true,
  orgUnitNo: 1817,
  orgLevel: 'D',
  clientNumber: '',
  clientNumbers: [],
  actions: [],
};

const ALL_301 = [
  'RESULTS301OPENINGINQUIRYACTION',
  'RESULTS301OPENINGINQUIRYACTION/Go',
  'RESULTS301OPENINGINQUIRYACTION/Clear',
  'RESULTS301OPENINGINQUIRYACTION/History',
];

const Where: FC = () => {
  const l = useLocation();
  return <div data-testid="where">{l.pathname + l.search}</div>;
};

function renderAt(path: string, actions: string[], me: Me = MINISTRY) {
  const ctx: MeContextShape = {
    me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MemoryRouter initialEntries={[path]}>
      <MeContext.Provider value={ctx}>
        <Routes>
          <Route path="/openings" element={<OpeningLayout />} />
          <Route path="/openings/:openingId/*" element={<OpeningLayout />} />
          <Route path="*" element={<div />} />
        </Routes>
        <Where />
      </MeContext.Provider>
    </MemoryRouter>,
  );
}

// jsdom has no matchMedia; Carbon's Tabs use it for their responsive layout.
beforeAll(() => {
  window.matchMedia ??= ((query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: () => undefined,
    removeListener: () => undefined,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
    dispatchEvent: () => false,
  })) as unknown as typeof window.matchMedia;
});

describe('opening shell', () => {
  beforeEach(() => {
    getTombstone.mockReset();
    searchTombstone.mockReset();
    for (const k of Object.keys(OPENING_TAB_SCREENS)) delete OPENING_TAB_SCREENS[k];
  });

  it('loads the tombstone of the URL opening and shows the legacy header fields', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);
    expect(await screen.findByText('Opening 42')).toBeInTheDocument();
    expect(getTombstone).toHaveBeenCalledWith('42');
    expect(screen.getByTestId('tombstone-status')).toHaveTextContent('APP - Approved');
    // The client type-ahead shows the tombstone's client, location and name (legacy Name cell).
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue(
        '00012345 00 — ACME FOREST',
      ),
    );
    expect(screen.getByLabelText('Opening Id')).toHaveValue('42');
    expect(screen.getByLabelText('Licence No')).toHaveValue('A12345');
    expect(screen.getByText('10.1235')).toBeInTheDocument();
    expect(screen.getByText('9.3')).toBeInTheDocument();
    // Placeholder until RESULTS301 is ported.
    expect(screen.getByText(/legacy RESULTS301 Opening Inquiry/)).toBeInTheDocument();
  });

  it('gates each tab by its legacy screen action', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', [...ALL_301, 'RESULTS330LANDSTATUSACTION']);
    await screen.findByText('Opening 42');
    expect(screen.getByRole('tab', { name: 'Opening Inquiry' })).not.toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Land Status' })).not.toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Multi-Tenure' })).toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Projects' })).toBeDisabled();
    expect(screen.getAllByRole('tab')).toHaveLength(9);
  });

  it('switches tabs keeping the opening', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', [...ALL_301, 'RESULTS330LANDSTATUSACTION']);
    await screen.findByText('Opening 42');
    await userEvent.click(screen.getByRole('tab', { name: 'Land Status' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/land-status'),
    );
    expect(screen.getByText(/legacy RESULTS330 Land Status/)).toBeInTheDocument();
    // Same opening: the tombstone is not fetched again.
    expect(getTombstone).toHaveBeenCalledTimes(1);
  });

  it('refuses a tab whose action is not granted', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/multi-tenure', ALL_301);
    expect(await screen.findByText(/not authorized to view Multi-Tenure/)).toBeInTheDocument();
  });

  it('sends a bare opening id to the first tab the user may enter', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42', ['RESULTS521OPENINGPROJECTSACTION']);
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/projects'),
    );
  });

  it('runs Go from the criteria page and opens Opening Inquiry with the result', async () => {
    searchTombstone.mockResolvedValue(T42);
    renderAt('/openings', ALL_301);
    // Ministry district user: org unit defaults to their own (legacy setDefaultValues).
    expect(screen.getByLabelText('Org Unit')).toHaveValue('1817');
    await userEvent.type(screen.getByLabelText('Opening Id'), '42');
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry'),
    );
    expect(searchTombstone).toHaveBeenCalledWith(
      expect.objectContaining({ openingId: '42', orgUnitNo: '1817' }),
      null,
    );
    // The Go result is used as is (no reload by id).
    expect(await screen.findByText('Opening 42')).toBeInTheDocument();
    expect(getTombstone).not.toHaveBeenCalled();
  });

  it('shows the legacy messages when Go fails', async () => {
    searchTombstone.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.tombstone.minimum.criteria',
            severity: 'ERROR',
            message: 'Minimum criteria must be one of: Opening; Opening Id; ...',
          },
        ],
        422,
      ),
    );
    renderAt('/openings', ALL_301);
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    expect(await screen.findByText(/Minimum criteria must be one of/)).toBeInTheDocument();
  });

  it('disables Go without the Go grant and locks a licensee to their client', async () => {
    const licensee: Me = {
      ...MINISTRY,
      ministry: false,
      orgUnitNo: null,
      clientNumber: '00012345',
    };
    renderAt('/openings', ['RESULTS301OPENINGINQUIRYACTION'], licensee);
    expect(screen.getByRole('button', { name: 'Go' })).toBeDisabled();
    // The type-ahead shows the licensee's own client with their name.
    const client = screen.getByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client).toHaveValue('00012345 — MY CO'));
  });

  it("puts a licensee's own client back when another is picked, and takes their own location", async () => {
    const licensee: Me = {
      ...MINISTRY,
      ministry: false,
      orgUnitNo: null,
      clientNumber: '00012345',
    };
    suggestClients.mockResolvedValue([
      suggestion('00099999', '00', 'OTHER CO'),
      suggestion('00012345', '01', 'MY CO'),
    ]);
    renderAt('/openings', ALL_301, licensee);
    const client = () => screen.getByRole('combobox', { name: 'Client' });
    await waitFor(() => expect(client()).toHaveValue('00012345 — MY CO'));

    // Another client (not offered by the server in practice) is refused: their own shows again.
    await userEvent.clear(client());
    await userEvent.type(client(), '000');
    await userEvent.click(await screen.findByText('00099999 00 — OTHER CO'));
    await waitFor(() => expect(client()).toHaveValue('00012345 — MY CO'));

    // One of their own locations is taken.
    await userEvent.clear(client());
    await userEvent.type(client(), '000');
    await userEvent.click(await screen.findByText('00012345 01 — MY CO'));
    await waitFor(() => expect(client()).toHaveValue('00012345 01 — MY CO'));

    // Typing without a pick is not a criterion: leaving the box shows their client again.
    await userEvent.clear(client());
    await userEvent.type(client(), 'acme');
    await userEvent.tab();
    await waitFor(() => expect(client()).toHaveValue('00012345 01 — MY CO'));
  });

  it('History opens event tracking for the opening', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);
    await screen.findByText('Opening 42');
    await userEvent.click(screen.getByRole('button', { name: 'History' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/event-tracking/history?type=O&openingId=42',
      ),
    );
  });

  it('SP Map opens the RESULTS335 live map with the 335 action, else stays disabled', async () => {
    getTombstone.mockResolvedValue(T42);
    const { unmount } = renderAt('/openings/42/inquiry', ALL_301);
    await screen.findByText('Opening 42');
    expect(screen.getByRole('button', { name: 'SP Map' })).toBeDisabled();
    unmount();

    renderAt('/openings/42/inquiry', [...ALL_301, 'RESULTS335SPMAPACTION']);
    await screen.findByText('Opening 42');
    await userEvent.click(screen.getByRole('button', { name: 'SP Map' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/maps/site-plan/42'),
    );
  });

  it('asks before a tab switch would lose unsaved changes', async () => {
    const DirtyScreen: FC = () => {
      useDirtyForm('edit', true);
      return <p>dirty screen</p>;
    };
    OPENING_TAB_SCREENS.inquiry = DirtyScreen;
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', [...ALL_301, 'RESULTS330LANDSTATUSACTION']);
    expect(await screen.findByText('dirty screen')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('tab', { name: 'Land Status' }));
    expect(
      await screen.findByText(/Changes have been made to another section on this screen/),
    ).toBeInTheDocument();
    expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry');
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/land-status'),
    );
  });

  it('marks criteria edited after a load as key-changed', async () => {
    let seen: { dirty: boolean; check: unknown } | null = null;
    const Probe: FC = () => {
      const { criteriaDirty, keyCheck, saveEnabled } = useOpening();
      seen = { dirty: criteriaDirty, check: keyCheck() };
      return <p>{saveEnabled('RESULTS301OPENINGINQUIRYACTION/Go') ? 'can save' : 'no save'}</p>;
    };
    OPENING_TAB_SCREENS.inquiry = Probe;
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);
    expect(await screen.findByText('can save')).toBeInTheDocument();
    expect(seen!.dirty).toBe(false);
    await userEvent.type(screen.getByLabelText('Cut Block'), 'X');
    await waitFor(() => expect(seen!.dirty).toBe(true));
    expect(seen!.check).toEqual({
      openingId: 42,
      loaded: T42.keys,
      current: { ...T42.keys, cutBlockId: 'B1X' },
    });
  });
});
