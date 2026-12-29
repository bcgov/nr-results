import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useEffect, type FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm } from '@/context/unsaved/useUnsavedChanges';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { env } from '@/env';
import type * as OpeningTombstoneModule from '@/services/openingTombstone';
import type { Tombstone } from '@/services/openingTombstone';

import OpeningLayout from './OpeningLayout';
import { OPENING_TAB_SCREENS } from './tabScreens';

const getTombstone = vi.fn();
const searchTombstone = vi.fn();
const hasReport = vi.fn();
const getSummaryReport = vi.fn();
const retireOpening = vi.fn();
const deleteOpening = vi.fn();

vi.mock('@/services/openingTombstone', async (orig) => ({
  ...(await orig<typeof OpeningTombstoneModule>()),
  getTombstone: (...a: unknown[]) => getTombstone(...a),
  searchTombstone: (...a: unknown[]) => searchTombstone(...a),
}));

vi.mock('@/services/reports', () => ({
  hasReport: (...a: unknown[]) => hasReport(...a),
}));

vi.mock('@/services/openingInquiry', async (orig) => ({
  ...(await orig<object>()),
  getSummaryReport: (...a: unknown[]) => getSummaryReport(...a),
  retireOpening: (...a: unknown[]) => retireOpening(...a),
}));

vi.mock('@/services/openingDelete', () => ({
  deleteOpening: (...a: unknown[]) => deleteOpening(...a),
}));

vi.mock('@/utils/download', () => ({ triggerBrowserDownload: vi.fn() }));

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
  forestCoverArea: '',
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
  'RESULTS301OPENINGINQUIRYACTION/Summary Report',
  'RESULTS301OPENINGINQUIRYACTION/Add',
  'RESULTS301OPENINGINQUIRYACTION/Delete',
  'RESULTS301OPENINGINQUIRYACTION/Retire',
  'RESULTS610EVENTTRACKHISTACTION',
  'RESULTS302ADDOPENINGACTION',
  'RESULTS335SPMAPACTION',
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
        <NotificationProvider>
          <Routes>
            <Route path="/openings" element={<OpeningLayout />} />
            <Route path="/openings/:openingId/*" element={<OpeningLayout />} />
            <Route path="/search/openings" element={<div>Search page</div>} />
            <Route path="*" element={<div />} />
          </Routes>
          <Where />
        </NotificationProvider>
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
    hasReport.mockReset();
    getSummaryReport.mockReset();
    retireOpening.mockReset();
    deleteOpening.mockReset();
    hasReport.mockResolvedValue(false);
    delete env.VITE_MAPVIEW_URL;
    for (const k of Object.keys(OPENING_TAB_SCREENS)) delete OPENING_TAB_SCREENS[k];
  });

  it('loads the opening with breadcrumb, name-only status tag, summary fields, and em-dash empty area', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Opening 42' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Opening search' })).toHaveAttribute(
      'href',
      '/search/openings',
    );
    expect(getTombstone).toHaveBeenCalledWith('42');
    // Name-only status tag (no code prefix).
    expect(screen.getByTestId('tombstone-status')).toHaveTextContent(/^Approved$/);
    expect(screen.getByRole('combobox', { name: 'Org unit' })).toHaveTextContent(
      'DCK - Chilliwack',
    );
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue(
        '00012345 00 — ACME FOREST',
      ),
    );
    expect(screen.getByLabelText('Opening ID')).toHaveValue('42');
    expect(screen.getByLabelText('Licensee opening ID')).toHaveValue('LIC-1');
    expect(screen.getByText('ID the licensee uses for this opening')).toBeInTheDocument();
    expect(screen.getByLabelText('Opening number')).toHaveValue('12');
    expect(screen.getByRole('group', { name: 'Mapsheet key' })).toBeInTheDocument();
    expect(screen.getByLabelText('Licence number')).toHaveValue('A12345');
    expect(screen.getByLabelText('Cutting permit')).toHaveValue('1');
    expect(screen.getByLabelText('Cut block')).toHaveValue('B1');
    expect(screen.getByLabelText('Timber mark')).toHaveValue('TM1');
    expect(screen.getByText('10.1235')).toBeInTheDocument();
    expect(screen.getByText('9.3')).toBeInTheDocument();
    // Blank forest cover area falls back to em-dash with screen-reader "No value".
    expect(screen.getByText('No value')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Clear' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Go' })).toBeInTheDocument();
    // Old tombstone buttons removed.
    expect(screen.queryByRole('button', { name: 'SP Map' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Map View' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'FTA' })).toBeNull();
    // Placeholder until a screen is registered.
    expect(screen.getByText(/legacy RESULTS301 Opening Inquiry/)).toBeInTheDocument();
  });

  it('hides Download report, Actions menu, and Save changes on bare /openings', async () => {
    hasReport.mockResolvedValue(true);
    renderAt('/openings', ALL_301);
    expect(await screen.findByRole('heading', { level: 1, name: 'Openings' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Download report' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Opening actions' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Save changes' })).toBeNull();
    expect(screen.queryByRole('link', { name: 'Opening search' })).toBeNull();
  });

  it('shows Download report combo button when report catalog has opening_summary_4 and downloads PDF', async () => {
    hasReport.mockResolvedValue(true);
    getSummaryReport.mockResolvedValue({
      blob: new Blob(['%PDF']),
      filename: 'opening_summary_4.pdf',
    });
    const { triggerBrowserDownload } = await import('@/utils/download');
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);
    const dl = await screen.findByRole('button', { name: 'Download report' });
    await userEvent.click(dl);
    expect(getSummaryReport).toHaveBeenCalledWith(42);
    await waitFor(() =>
      expect(triggerBrowserDownload).toHaveBeenCalledWith(
        expect.any(Blob),
        'opening_summary_4.pdf',
      ),
    );
  });

  it('shows only permitted/applicable menu items with no disabled items or orphan dividers', async () => {
    hasReport.mockResolvedValue(true);
    getTombstone.mockResolvedValue(T42);
    // UPDATE role cannot Delete or Retire; Map view unset; FTA always hidden.
    renderAt('/openings/42/inquiry', ALL_301, MINISTRY);
    const trigger = await screen.findByRole('button', { name: 'Opening actions' });
    await userEvent.click(trigger);

    const menu = await screen.findByRole('menu', { name: 'Opening actions' });
    const items = within(menu).getAllByRole('menuitem');
    expect(items.map((el) => el.textContent)).toEqual([
      'Site plan map',
      'History',
      'Create an opening',
    ]);
    // Only 1 divider (between nav group and Create an opening); none trailing.
    expect(within(menu).getAllByRole('separator')).toHaveLength(1);
    expect(within(menu).queryByText('Delete')).toBeNull();
    expect(within(menu).queryByText('Retire')).toBeNull();
    expect(within(menu).queryByText('Map view')).toBeNull();
    expect(within(menu).queryByText('FTA')).toBeNull();
  });

  it('shows Map view when VITE_MAPVIEW_URL is set, plus Delete/Retire for eligible APPROVAL/SA', async () => {
    env.VITE_MAPVIEW_URL = 'https://mapview.example/?runWorkflow=Startup';
    hasReport.mockResolvedValue(true);
    getTombstone.mockResolvedValue(T42);
    const approver: Me = {
      ...MINISTRY,
      effectiveRole: 'RESULTS_APPROVAL',
      roles: ['RESULTS_APPROVAL'],
      orgUnitNo: 1817,
    };
    renderAt('/openings/42/inquiry', ALL_301, approver);
    const trigger = await screen.findByRole('button', { name: 'Opening actions' });
    await userEvent.click(trigger);

    const menu = await screen.findByRole('menu', { name: 'Opening actions' });
    const items = within(menu).getAllByRole('menuitem');
    expect(items.map((el) => el.textContent)).toEqual([
      'Site plan map',
      'Map view',
      'History',
      'Create an opening',
      'Delete',
      'Retire',
    ]);
    expect(within(menu).getAllByRole('separator')).toHaveLength(2);
    const mapViewLink = within(menu).getByRole('menuitem', { name: 'Map view' });
    expect(mapViewLink).toHaveAttribute('href', 'https://mapview.example/?runWorkflow=Startup');
    expect(mapViewLink).toHaveAttribute('target', '_blank');
    expect(within(menu).getByRole('menuitem', { name: 'Delete' })).toHaveClass(
      'results-opening-actions__item--danger',
    );
    expect(within(menu).getByRole('menuitem', { name: 'Retire' })).toHaveClass(
      'results-opening-actions__item--danger',
    );
  });

  it('hides Delete and Retire on RET/AMG and hides Retire on SUB', async () => {
    hasReport.mockResolvedValue(true);
    const sa: Me = {
      ...MINISTRY,
      effectiveRole: 'RESULTS_SYSTEM_ADMIN',
      roles: ['RESULTS_SYSTEM_ADMIN'],
      orgUnitNo: null,
    };

    getTombstone.mockResolvedValue({
      ...T42,
      openingStatusCode: 'RET',
      openingStatusDesc: 'Retired',
    });
    const { unmount } = renderAt('/openings/42/inquiry', ALL_301, sa);
    expect(await screen.findByText('This opening is retired.')).toBeInTheDocument();
    expect(screen.getByText("You can view it, but changes can't be saved.")).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Opening actions' }));
    let menu = await screen.findByRole('menu', { name: 'Opening actions' });
    expect(within(menu).queryByRole('menuitem', { name: 'Delete' })).toBeNull();
    expect(within(menu).queryByRole('menuitem', { name: 'Retire' })).toBeNull();
    unmount();

    getTombstone.mockResolvedValue({
      ...T42,
      openingStatusCode: 'AMG',
      openingStatusDesc: 'Amalgamate',
    });
    const second = renderAt('/openings/42/inquiry', ALL_301, sa);
    expect(await screen.findByText('This opening is amalgamated.')).toBeInTheDocument();
    expect(screen.getByText("You can view it, but changes can't be saved.")).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Opening actions' }));
    menu = await screen.findByRole('menu', { name: 'Opening actions' });
    expect(within(menu).queryByRole('menuitem', { name: 'Delete' })).toBeNull();
    expect(within(menu).queryByRole('menuitem', { name: 'Retire' })).toBeNull();
    second.unmount();

    getTombstone.mockResolvedValue({
      ...T42,
      openingStatusCode: 'SUB',
      openingStatusDesc: 'Submitted',
    });
    renderAt('/openings/42/inquiry', ALL_301, sa);
    await userEvent.click(await screen.findByRole('button', { name: 'Opening actions' }));
    menu = await screen.findByRole('menu', { name: 'Opening actions' });
    expect(within(menu).getByRole('menuitem', { name: 'Delete' })).toBeInTheDocument();
    expect(within(menu).queryByRole('menuitem', { name: 'Retire' })).toBeNull();
  });

  it('supports arrow navigation and Escape returning focus to the menu trigger', async () => {
    hasReport.mockResolvedValue(true);
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301, MINISTRY);
    const trigger = await screen.findByRole('button', { name: 'Opening actions' });
    await userEvent.click(trigger);

    const menu = await screen.findByRole('menu', { name: 'Opening actions' });
    const [first, second, third] = within(menu).getAllByRole('menuitem');
    await waitFor(() => expect(first).toHaveFocus());
    await userEvent.keyboard('{ArrowDown}');
    expect(second).toHaveFocus();
    await userEvent.keyboard('{ArrowDown}');
    expect(third).toHaveFocus();
    await userEvent.keyboard('{ArrowDown}');
    expect(first).toHaveFocus();
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('menu', { name: 'Opening actions' })).toBeNull();
    expect(trigger).toHaveFocus();
  });

  it('gates each tab by its legacy screen action with sentence-case labels', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', [...ALL_301, 'RESULTS330LANDSTATUSACTION']);
    await screen.findByRole('heading', { level: 1, name: 'Opening 42' });
    expect(screen.getByRole('tab', { name: 'Opening inquiry' })).not.toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Land status' })).not.toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Multi-tenure' })).toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Projects' })).toBeDisabled();
    expect(screen.getAllByRole('tab')).toHaveLength(9);
  });

  it('switches tabs keeping the opening and shows Save changes only on Opening inquiry', async () => {
    const SaveProbe: FC = () => {
      const { setHeaderSave } = useOpening();
      useEffect(() => {
        setHeaderSave({ disabled: false, busy: false, onSave: vi.fn() });
        return () => setHeaderSave(null);
      }, [setHeaderSave]);
      return <p>probe</p>;
    };
    OPENING_TAB_SCREENS.inquiry = SaveProbe;
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', [...ALL_301, 'RESULTS330LANDSTATUSACTION']);
    expect(await screen.findByRole('button', { name: 'Save changes' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('tab', { name: 'Land status' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/land-status'),
    );
    expect(screen.queryByRole('button', { name: 'Save changes' })).toBeNull();
    expect(getTombstone).toHaveBeenCalledTimes(1);
  });

  it('refuses a tab whose action is not granted', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/multi-tenure', ALL_301);
    expect(
      await screen.findByText(/not authorized to view Multi-tenure/, { selector: 'p' }),
    ).toBeInTheDocument();
  });

  it('sends a bare opening id to the first tab the user may enter', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42', ['RESULTS521OPENINGPROJECTSACTION']);
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/projects'),
    );
  });

  it('runs Go from the criteria page and opens Opening inquiry with the result', async () => {
    searchTombstone.mockResolvedValue(T42);
    renderAt('/openings', ALL_301);
    // Ministry district user: org unit defaults to their own (legacy setDefaultValues).
    expect(screen.getByRole('combobox', { name: 'Org unit' })).toHaveTextContent(
      'DCK - Chilliwack',
    );
    await userEvent.type(screen.getByLabelText('Opening ID'), '42');
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry'),
    );
    expect(searchTombstone).toHaveBeenCalledWith(
      expect.objectContaining({ openingId: '42', orgUnitNo: '1817' }),
      null,
    );
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Opening 42' }),
    ).toBeInTheDocument();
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

    await userEvent.clear(client());
    await userEvent.type(client(), '000');
    await userEvent.click(await screen.findByText('00099999 00 — OTHER CO'));
    await waitFor(() => expect(client()).toHaveValue('00012345 — MY CO'));

    await userEvent.clear(client());
    await userEvent.type(client(), '000');
    await userEvent.click(await screen.findByText('00012345 01 — MY CO'));
    await waitFor(() => expect(client()).toHaveValue('00012345 01 — MY CO'));

    await userEvent.clear(client());
    await userEvent.type(client(), 'acme');
    await userEvent.tab();
    await waitFor(() => expect(client()).toHaveValue('00012345 01 — MY CO'));
  });

  it('History menu item opens event tracking for the opening', async () => {
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);
    await userEvent.click(await screen.findByRole('button', { name: 'Actions' }));
    await userEvent.click(await screen.findByRole('menuitem', { name: 'History' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/event-tracking/history?type=O&openingId=42',
      ),
    );
  });

  it('Site plan map menu item opens RESULTS335 when granted and is omitted otherwise', async () => {
    getTombstone.mockResolvedValue(T42);
    const { unmount } = renderAt(
      '/openings/42/inquiry',
      ALL_301.filter((a) => a !== 'RESULTS335SPMAPACTION'),
    );
    await userEvent.click(await screen.findByRole('button', { name: 'Actions' }));
    expect(screen.queryByRole('menuitem', { name: 'Site plan map' })).toBeNull();
    unmount();

    renderAt('/openings/42/inquiry', ALL_301);
    await userEvent.click(await screen.findByRole('button', { name: 'Actions' }));
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Site plan map' }));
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
    await userEvent.click(screen.getByRole('tab', { name: 'Land status' }));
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
    await userEvent.type(screen.getByLabelText('Cut block'), 'X');
    await waitFor(() => expect(seen!.dirty).toBe(true));
    expect(seen!.check).toEqual({
      openingId: 42,
      loaded: T42.keys,
      current: { ...T42.keys, cutBlockId: 'B1X' },
    });
  });

  it('wires Delete refusal from Actions menu to closable error banner under the title', async () => {
    deleteOpening.mockRejectedValue(
      new ApiRuleFailure(
        'Opening cannot be deleted because there are active Forest Covers.',
        [
          {
            key: 'results.web.error.opening.delete',
            severity: 'ERROR',
            message: 'Opening cannot be deleted because there are active Forest Covers.',
          },
        ],
        422,
      ),
    );
    const approver: Me = {
      ...MINISTRY,
      effectiveRole: 'RESULTS_APPROVAL',
      roles: ['RESULTS_APPROVAL'],
      orgUnitNo: 1817,
    };
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301, approver);
    await userEvent.click(await screen.findByRole('button', { name: 'Actions' }));
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Delete' }));
    const dialog = await screen.findByRole('dialog', { name: 'Opening 42' });
    expect(within(dialog).getByText('Delete this opening?')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete opening' }));
    expect(await screen.findByText("Opening 42 can't be deleted.")).toBeInTheDocument();
    expect(
      screen.getByText('Opening cannot be deleted because there are active Forest Covers.'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: 'Opening 42' })).toBeNull();
  });

  it('supports negative legacy opening IDs in the URL and context', async () => {
    const negTombstone: Tombstone = {
      ...T42,
      keys: { ...T42.keys, openingId: '-282120000' },
    };
    let seenId: number | null = null;
    const Probe: FC = () => {
      seenId = useOpening().openingId;
      return <p data-testid="neg-id">{String(seenId)}</p>;
    };
    OPENING_TAB_SCREENS.inquiry = Probe;
    getTombstone.mockResolvedValue(negTombstone);
    renderAt('/openings/-282120000/inquiry', ALL_301);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Opening -282120000' }),
    ).toBeInTheDocument();
    expect(getTombstone).toHaveBeenCalledWith('-282120000');
    expect(await screen.findByTestId('neg-id')).toHaveTextContent('-282120000');
    expect(screen.getByRole('button', { name: 'Actions' })).toBeInTheDocument();
  });

  it('asks before navigating away via the Opening search breadcrumb with unsaved changes', async () => {
    const DirtyScreen: FC = () => {
      useDirtyForm('edit', true);
      return <p>dirty screen</p>;
    };
    OPENING_TAB_SCREENS.inquiry = DirtyScreen;
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);
    expect(await screen.findByText('dirty screen')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Opening search' }));
    expect(
      await screen.findByText(/Changes have been made to another section on this screen/),
    ).toBeInTheDocument();
    expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry');
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry');
    await userEvent.click(screen.getByRole('link', { name: 'Opening search' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Continue' }));
    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/search/openings'));
  });

  it('checks dirty forms before opening Retire on non-inquiry tabs', async () => {
    const DirtyTenure: FC = () => {
      useDirtyForm('tenure-edit', true);
      return <p>dirty tenure</p>;
    };
    OPENING_TAB_SCREENS['multi-tenure'] = DirtyTenure;
    const approver: Me = {
      ...MINISTRY,
      effectiveRole: 'RESULTS_APPROVAL',
      roles: ['RESULTS_APPROVAL'],
      orgUnitNo: 1817,
    };
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/multi-tenure', [...ALL_301, 'RESULTS305MULTITENUREACTION'], approver);
    expect(await screen.findByText('dirty tenure')).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Actions' }));
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Retire' }));
    expect(
      await screen.findByText(/Changes have been made to another section on this screen/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: 'Opening 42' })).toBeNull();
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }));
    const dialog = await screen.findByRole('dialog', { name: 'Opening 42' });
    expect(within(dialog).getByText('Retire this opening?')).toBeInTheDocument();

    // Cancelling Retire keeps dirty registrations so a later tab switch still warns.
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('dialog', { name: 'Opening 42' })).toBeNull();
    await userEvent.click(screen.getByRole('tab', { name: 'Opening inquiry' }));
    expect(
      await screen.findByText(/Changes have been made to another section on this screen/),
    ).toBeInTheDocument();
  });

  it('refocuses the header error banner even when two notices share the same focusKey', async () => {
    const NoticeProbe: FC = () => {
      const { setHeaderNotice } = useOpening();
      return (
        <>
          <button
            type="button"
            onClick={() =>
              setHeaderNotice({
                kind: 'error',
                title: 'Save failed.',
                closable: true,
                focusKey: 1,
              })
            }
          >
            Trigger save error
          </button>
          <button
            type="button"
            onClick={() =>
              setHeaderNotice({
                kind: 'error',
                title: "Opening 42 can't be deleted.",
                closable: true,
                focusKey: 1,
              })
            }
          >
            Trigger delete error
          </button>
        </>
      );
    };
    OPENING_TAB_SCREENS.inquiry = NoticeProbe;
    getTombstone.mockResolvedValue(T42);
    renderAt('/openings/42/inquiry', ALL_301);

    const saveBtn = await screen.findByRole('button', { name: 'Trigger save error' });
    await userEvent.click(saveBtn);
    const noticeContainer = document.querySelector('.results-opening__notice-focus') as HTMLElement;
    expect(noticeContainer).toHaveFocus();

    const deleteBtn = screen.getByRole('button', { name: 'Trigger delete error' });
    deleteBtn.focus();
    expect(deleteBtn).toHaveFocus();
    await userEvent.click(deleteBtn);
    expect(noticeContainer).toHaveFocus();
  });
});
