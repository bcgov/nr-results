import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS } from '@/services/openingTombstone';

import type * as CodeListsModule from '@/services/codeLists';

import type * as ApiModule from './su311Api';
import type { Su311Screen, Su311Unit } from './su311Api';
import SuEditTab, { A, SCREEN } from './SuEditTab';

const getSu311 = vi.fn();
const saveSu = vi.fn();
const addSu = vi.fn();
const saveLayer = vi.fn();

vi.mock('./su311Api', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getSu311: (...a: unknown[]) => getSu311(...a),
  saveSu: (...a: unknown[]) => saveSu(...a),
  addSu: (...a: unknown[]) => addSu(...a),
  saveLayer: (...a: unknown[]) => saveLayer(...a),
}));

vi.mock('@/services/codeLists', async (orig) => ({
  ...(await orig<typeof CodeListsModule>()),
  getCodeList: () => Promise.resolve([]),
}));

const unit = (over: Partial<Su311Unit> = {}): Su311Unit => ({
  stockingStandardUnitId: 7,
  standardsUnitId: 'A',
  netArea: '10',
  expiryDate: '',
  maxAllowSoilDistPct: '5',
  commentYn: 'N',
  fspLinks: [],
  standardsRegimeId: '',
  standardsRegimeName: '',
  varianceInd: '',
  standardsObjective: '',
  geographicDescription: '',
  additionalStandards: '',
  bec: {
    bgcZoneCode: 'CWH',
    bgcSubzoneCode: 'vm',
    bgcVariant: '',
    bgcPhase: '',
    becSiteSeriesCd: '',
    becSiteSeriesPhaseCd: '',
    becSeral: '',
  },
  regenObligationInd: 'Y',
  regenDelayOffsetYrs: '3',
  freeGrowEarlyOffsetYrs: '5',
  freeGrowLateOffsetYrs: '10',
  noRegenEarlyOffsetYrs: '',
  noRegenLateOffsetYrs: '',
  regenDeclaredDate: '',
  freeGrowDeclaredDate: '',
  noRegenDeclaredDate: '',
  revisionCountSsu: 4,
  stockingEcologyId: 11,
  revisionCountSe: 2,
  stdsRegimeIdDisplayOnly: 'N',
  regenDate: '',
  layers: [
    {
      stockingLayerId: 30,
      stockingLayerCode: 'I',
      targetStocking: '1200',
      minHorizontalDistance: '2',
      minPrefStockingStandard: '',
      minStockingStandard: '',
      residualBasalArea: '',
      minPostSpacing: '',
      maxPostSpacing: '',
      maxConifer: '',
      hghtRelativeToComp: '',
      treeSizeUnitCode: '',
      revisionCount: 2,
      preferred: [
        {
          silvTreeSpeciesCode: 'FD',
          speciesDescription: 'FD - DOUGLAS-FIR',
          minHeight: '1',
          revisionCount: 1,
        },
      ],
      acceptable: [],
    },
  ],
  ...over,
});

const data = (mode = 'COR', over: Partial<Su311Screen> = {}): Su311Screen => ({
  openingId: 42,
  mode,
  modeSlug: { COR: 'correction', VAR: 'variation', MIN: 'minor', SPA: 'siteplan' }[mode] ?? '',
  pageTitle: '',
  openingStatusCode: 'APP',
  openingRevisionCount: 3,
  approveDate: '2010-01-01',
  spatialRequired: false,
  openCategoryCode: 'FTML',
  orgUnitName: 'DCK - Chilliwack',
  clientName: 'ACME',
  units: [{ stockingStandardUnitId: 7, standardsUnitId: 'A', standardsRegimeId: '' }],
  selected: unit(),
  amendmentNumber: null,
  savedCommentId: null,
  messages: [],
  ...over,
});

const ALL = [SCREEN, ...Object.values(A)];
const KEY_CHECK = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

const Where = () => {
  const l = useLocation();
  return <div data-testid="where">{`${l.pathname}${l.search}`}</div>;
};

function renderTab(search: string, actions: string[] = ALL) {
  const reload = vi.fn(async () => undefined);
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: null,
    loading: false,
    failure: null,
    tab: undefined,
    editEnabled: true,
    saveEnabled: (a: string) => actions.includes(a),
    keyCheck: () => KEY_CHECK,
    reload,
  } as unknown as OpeningContextShape;
  render(
    <MeContext value={me}>
      <NotificationProvider>
        <UnsavedChangesProvider>
          <OpeningContext value={opening}>
            <MemoryRouter initialEntries={[`/openings/42/stocking-standards/edit${search}`]}>
              <Routes>
                <Route path="/openings/42/stocking-standards/edit/*" element={<SuEditTab />} />
                <Route path="*" element={<Where />} />
              </Routes>
            </MemoryRouter>
          </OpeningContext>
        </UnsavedChangesProvider>
      </NotificationProvider>
    </MeContext>,
  );
  return { reload };
}

const su = () => within(screen.getByRole('form', { name: 'Standards Unit' }));

describe('RESULTS311 Stocking Standard edit', () => {
  beforeEach(() => {
    getSu311.mockReset();
    saveSu.mockReset();
    addSu.mockReset();
    saveLayer.mockReset();
  });

  it('loads the SU of the route in its mode', async () => {
    getSu311.mockResolvedValue(data());
    renderTab('?suId=7&mode=correction');
    expect(
      await screen.findByRole('heading', { name: 'Stocking Standard Correction' }),
    ).toBeInTheDocument();
    expect(getSu311).toHaveBeenCalledWith(42, 7, 'COR');
    expect(su().getByLabelText('SU')).toHaveValue('A');
    expect(screen.getByText('Page 1 of 1')).toBeInTheDocument();
    // COR: the Standards ID is not editable.
    expect(su().getByLabelText('Standards ID')).toBeDisabled();
  });

  it('shows the legacy invalid-mode title for a mode 310 never sends', () => {
    renderTab('?suId=7&mode=new');
    expect(screen.getByText(/INVALID AUDIT CODE/)).toBeInTheDocument();
    expect(getSu311).not.toHaveBeenCalled();
  });

  it('locks SU, soil and obligations in a Minor Amendment, with the Standards ID open', async () => {
    getSu311.mockResolvedValue(data('MIN'));
    renderTab('?suId=7&mode=minor');
    await screen.findByRole('heading', { name: 'Stocking Standard Minor Amendment' });
    expect(su().getByLabelText('SU')).toBeDisabled();
    expect(su().getByLabelText('Max Soil Disturbance (%)')).toBeDisabled();
    expect(su().getByLabelText('Regen Delay')).toBeDisabled();
    expect(su().getByLabelText('Standards ID')).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Add' })).toBeDisabled();
  });

  it('No Regen Obligations clears the regen offsets (clearRegenObligations)', async () => {
    getSu311.mockResolvedValue(data());
    renderTab('?suId=7&mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    await userEvent.click(su().getByLabelText('No Regen Obligations'));
    expect(su().getByLabelText('Regen Delay')).toHaveValue('');
    expect(su().getByLabelText('Regen Delay')).toBeDisabled();
    expect(su().getByLabelText('No Regen Late')).toBeEnabled();
  });

  it('saves the SU and keeps the returned amendment number', async () => {
    getSu311.mockResolvedValue(data('SPA'));
    saveSu.mockResolvedValue(
      data('SPA', { amendmentNumber: 4, messages: [{ kind: 'INFO', text: 'Save successful.' }] }),
    );
    const { reload } = renderTab('?suId=7&mode=siteplan');
    await screen.findByRole('heading', { name: 'Stocking Standard Site Plan Amendment' });
    await userEvent.clear(su().getByLabelText('Net Area To Be Reforested (ha)'));
    await userEvent.type(su().getByLabelText('Net Area To Be Reforested (ha)'), '12.5');
    await userEvent.click(su().getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(saveSu).toHaveBeenCalledWith(
      42,
      7,
      expect.objectContaining({
        keyCheck: KEY_CHECK,
        mode: 'SPA',
        netArea: '12.5',
        revisionCountSsu: 4,
        openingRevisionCount: 3,
        amendmentNumber: null,
      }),
    );
    expect(reload).toHaveBeenCalled();
    await userEvent.click(su().getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveSu).toHaveBeenLastCalledWith(
        42,
        7,
        expect.objectContaining({ amendmentNumber: 4 }),
      ),
    );
  });

  it('shows the legacy rule messages of a refused save', async () => {
    getSu311.mockResolvedValue(data());
    saveSu.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'k',
            severity: 'ERROR',
            field: 'netArea',
            message: 'Net Area To be Reforested is mandatory.',
          },
        ],
        422,
      ),
    );
    renderTab('?suId=7&mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    await userEvent.click(su().getByRole('button', { name: 'Save' }));
    expect(
      (await screen.findAllByText('Net Area To be Reforested is mandatory.')).length,
    ).toBeGreaterThan(0);
  });

  it('Add starts a blank SU on a new page and posts it as a new SU', async () => {
    getSu311.mockResolvedValue(data());
    addSu.mockResolvedValue(data());
    renderTab('?mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    expect(getSu311).toHaveBeenCalledWith(42, null, 'COR');
    await userEvent.click(screen.getByRole('button', { name: 'Add' }));
    expect(screen.getByText('Page 2 of 2')).toBeInTheDocument();
    expect(su().getByLabelText('SU')).toHaveValue('');
    expect(screen.getByLabelText('Regen Obligations')).toBeChecked();
    await userEvent.click(su().getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(addSu).toHaveBeenCalledWith(42, expect.objectContaining({ revisionCountSsu: null })),
    );
  });

  it('Include Exhibit A Spatial shows for a woodlot, disables Add and is posted with Save', async () => {
    getSu311.mockResolvedValue(data('COR', { openCategoryCode: 'FTWL' }));
    saveSu.mockResolvedValue(data('COR', { openCategoryCode: 'FTWL' }));
    renderTab('?suId=7&mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    const box = su().getByLabelText('Include Exhibit A Spatial');
    expect(screen.getByRole('button', { name: 'Add' })).toBeEnabled();
    await userEvent.click(box);
    expect(screen.getByRole('button', { name: 'Add' })).toBeDisabled();
    await userEvent.click(su().getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveSu).toHaveBeenCalledWith(
        42,
        7,
        expect.objectContaining({ includeExhibitAInd: 'Y' }),
      ),
    );
    // Legacy cleared the save bean after a successful save.
    await waitFor(() => expect(su().getByLabelText('Include Exhibit A Spatial')).not.toBeChecked());
  });

  it('Include Exhibit A Spatial is hidden and posted N outside a woodlot', async () => {
    getSu311.mockResolvedValue(data());
    saveSu.mockResolvedValue(data());
    renderTab('?suId=7&mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    expect(su().queryByLabelText('Include Exhibit A Spatial')).not.toBeInTheDocument();
    await userEvent.click(su().getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveSu).toHaveBeenCalledWith(
        42,
        7,
        expect.objectContaining({ includeExhibitAInd: 'N' }),
      ),
    );
  });

  it('Add is off in an Approved Variation and when spatial is required', async () => {
    getSu311.mockResolvedValue(data('VAR'));
    renderTab('?suId=7&mode=variation');
    await screen.findByRole('heading', { name: 'Stocking Standard Approved Variation' });
    expect(screen.getByRole('button', { name: 'Add' })).toBeDisabled();
    expect(su().getByRole('button', { name: 'Delete' })).toBeDisabled();
  });

  it('view-only users get every write disabled', async () => {
    getSu311.mockResolvedValue(data());
    renderTab('?suId=7&mode=correction', [SCREEN]);
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    expect(su().getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Save Comment' })).toBeDisabled();
    expect(screen.getByLabelText('Well Spaced Trees/ha - Target')).toBeDisabled();
  });

  it('saves the shown layer', async () => {
    getSu311.mockResolvedValue(data());
    saveLayer.mockResolvedValue(data());
    renderTab('?suId=7&mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    expect(screen.getByLabelText('Well Spaced Trees/ha - Target')).toHaveValue('1200');
    const layer = within(screen.getByRole('region', { name: 'Layer' }));
    await userEvent.click(layer.getAllByRole('button', { name: 'Save' })[0]);
    await waitFor(() =>
      expect(saveLayer).toHaveBeenCalledWith(
        42,
        7,
        'I',
        expect.objectContaining({ stockingLayerId: 30, revisionCount: 2, targetStocking: '1200' }),
      ),
    );
  });

  it('Back returns to RESULTS310 with the SU', async () => {
    getSu311.mockResolvedValue(data());
    renderTab('?suId=7&mode=correction');
    await screen.findByRole('heading', { name: 'Stocking Standard Correction' });
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    expect(await screen.findByTestId('where')).toHaveTextContent(
      '/openings/42/stocking-standards?suId=7',
    );
  });
});
