import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';

import type * as Api from './annualSilvApi';
import type { View } from './annualSilvApi';
import AnnualSilvRoutes from './AnnualSilvRoutes';
import {
  A,
  CONFIRM_DELETE,
  applyActivityCode,
  defaultCriteria,
  EMPTY_EDITOR,
} from './annualSilvRules';

const getAccomplishments = vi.fn();
const saveAccomplishment = vi.fn();
const deleteAccomplishment = vi.fn();

vi.mock('./annualSilvApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  getAccomplishments: (...a: unknown[]) => getAccomplishments(...a),
  saveAccomplishment: (...a: unknown[]) => saveAccomplishment(...a),
  deleteAccomplishment: (...a: unknown[]) => deleteAccomplishment(...a),
}));

const LISTS: Record<string, { code: string; description: string }[]> = {
  'sil.lookup.districtOrgUnitCode': [{ code: '1817', description: 'DCK - Chilliwack' }],
  'results.lookup.fiscalCodes': [{ code: '2026', description: 'F2026 - 2025-04-01 to 2026-03-31' }],
  'results.lookup.baseTechMethXref.341': [
    { code: 'PL; ; ', description: 'Planting; ; ' },
    { code: 'SU;RG;GRSSE', description: 'Survey;Regen;Grass' },
  ],
  'results.lookup.baseFundXref.341': [{ code: 'PL;FTL', description: 'Planting;Forest Tenure' }],
};

vi.mock('@/services/codeLists', () => ({
  getCodeList: (code: string) =>
    Promise.resolve(
      (LISTS[code] ?? []).map((e) => ({ ...e, effectiveDate: null, expiryDate: null })),
    ),
}));

function view(patch: Partial<View> = {}): View {
  return {
    header: {
      orgUnitNo: '1817',
      forestFileId: 'A12345',
      fiscalYear: '2026',
      clientAcronym: 'ACME',
      clientNumber: '00012345',
      clientLocnCode: '00',
      clientName: 'ACME LTD',
      forestRegion: '1',
      sbFundInd: 'N',
    },
    rows: [
      {
        silvActivitySummaryId: 5,
        baseCode: 'PL',
        techniqueCode: '',
        methodCode: '',
        fundSourceCode: 'FTL',
        baseDesc: 'PL - Planting',
        techniqueDesc: '',
        methodDesc: '',
        fundSourceDesc: 'FTL - Forest Tenure',
        area: '12.5',
        revisionCount: 3,
      },
    ],
    buttons: { save: true, update: true, delete: true },
    messages: [],
    ...patch,
  };
}

const ME: Me = {
  userId: 'IDIR\\M',
  displayName: 'M',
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

function renderAt(actions: string[]) {
  const ctx: MeContextShape = {
    me: { ...ME, actions },
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MeContext value={ctx}>
      <MemoryRouter initialEntries={['/submission/annual-silviculture']}>
        <Routes>
          <Route path="/submission/annual-silviculture/*" element={<AnnualSilvRoutes />} />
        </Routes>
      </MemoryRouter>
    </MeContext>,
  );
}

const ALL = Object.values(A);

async function goLoaded() {
  getAccomplishments.mockResolvedValue(view());
  renderAt(ALL);
  await screen.findByRole('option', { name: 'F2026 - 2025-04-01 to 2026-03-31' });
  await userEvent.type(screen.getByLabelText('Licence'), 'a12345');
  await userEvent.selectOptions(screen.getByLabelText('Fiscal Year Ending'), '2026');
  await userEvent.click(screen.getByRole('button', { name: 'Go' }));
  await screen.findByTestId('row-5');
}

describe('RESULTS341 Annual Silviculture Accomplishments', () => {
  beforeEach(() => vi.clearAllMocks());

  it('defaults the district to the user org unit below HQ', () => {
    expect(defaultCriteria(ME).orgUnitNo).toBe('1817');
    expect(defaultCriteria({ ...ME, orgLevel: 'H' }).orgUnitNo).toBe('');
  });

  it('Go sends the criteria and shows the client and the grid', async () => {
    await goLoaded();
    expect(getAccomplishments).toHaveBeenCalledWith({
      orgUnitNo: '1817',
      forestFileId: 'a12345',
      fiscalYear: '2026',
    });
    expect(screen.getByTestId('annual341-client')).toHaveTextContent('ACME 00');
    expect(screen.getByTestId('annual341-name')).toHaveTextContent('ACME LTD');
    expect(within(screen.getByTestId('row-5')).getByText('PL - Planting')).toBeInTheDocument();
  });

  it('Clear unloads the licence and empties the licence field', async () => {
    await goLoaded();
    await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
    expect(screen.queryByTestId('row-5')).not.toBeInTheDocument();
    expect(screen.getByLabelText('Licence')).toHaveValue('');
  });

  it('Save sends the editor with the loaded header and shows the confirmation', async () => {
    await goLoaded();
    saveAccomplishment.mockResolvedValue(
      view({ messages: [{ kind: 'INFO', text: 'Save successful.' }] }),
    );
    await userEvent.selectOptions(screen.getByLabelText('Base'), 'PL');
    await userEvent.selectOptions(screen.getByLabelText('Funding Source'), 'FTL');
    await userEvent.type(screen.getByLabelText('Area (ha)'), '4.5');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveAccomplishment).toHaveBeenCalledWith(null, {
        orgUnitNo: '1817',
        forestFileId: 'A12345',
        fiscalYear: '2026',
        baseCode: 'PL',
        techniqueCode: '',
        methodCode: '',
        fundSourceCode: 'FTL',
        area: '4.5',
        revisionCount: null,
      }),
    );
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(screen.getByLabelText('Area (ha)')).toHaveValue('');
  });

  it('Update loads the row into the editor and Save updates it with its revision', async () => {
    await goLoaded();
    saveAccomplishment.mockResolvedValue(view());
    await userEvent.click(
      within(screen.getByTestId('row-5')).getByRole('button', { name: 'Update' }),
    );
    expect(screen.getByLabelText('Area (ha)')).toHaveValue('12.5');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveAccomplishment).toHaveBeenCalledWith(
        5,
        expect.objectContaining({ revisionCount: 3, area: '12.5' }),
      ),
    );
  });

  it('Delete asks the legacy confirmation first', async () => {
    await goLoaded();
    deleteAccomplishment.mockResolvedValue(view({ rows: [] }));
    await userEvent.click(
      within(screen.getByTestId('row-5')).getByRole('button', { name: 'Delete' }),
    );
    expect(screen.getByText(CONFIRM_DELETE)).toBeInTheDocument();
    const dialog = screen.getByText(CONFIRM_DELETE).closest('[role="dialog"]') as HTMLElement;
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    await waitFor(() => expect(deleteAccomplishment).toHaveBeenCalled());
  });

  it('buttons follow the server rule and the WebADE actions', async () => {
    getAccomplishments.mockResolvedValue(
      view({ buttons: { save: false, update: false, delete: false } }),
    );
    renderAt([A.go]);
    await screen.findByRole('option', { name: 'F2026 - 2025-04-01 to 2026-03-31' });
    await userEvent.type(screen.getByLabelText('Licence'), 'A1');
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    await screen.findByTestId('row-5');
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(
      within(screen.getByTestId('row-5')).getByRole('button', { name: 'Update' }),
    ).toBeDisabled();
    expect(
      within(screen.getByTestId('row-5')).getByRole('button', { name: 'Delete' }),
    ).toBeDisabled();
  });

  it('the SIL67 pick copies base, technique and method', () => {
    expect(
      applyActivityCode(EMPTY_EDITOR, {
        silvBaseCode: 'SU',
        silvTechniqueCode: 'RG',
        silvMethodCode: null,
      }),
    ).toMatchObject({ baseCode: 'SU', techniqueCode: 'RG', methodCode: '' });
  });
});
