import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_BEC } from '@/services/bgcSearch';
import { EMPTY_KEYS } from '@/services/openingTombstone';

import type * as ApiModule from './amendmentApi';
import type { AmendmentScreen as Screen } from './amendmentApi';
import AmendmentScreen from './AmendmentScreen';
import { A, SCREEN, TEXT } from './amendmentRules';

const getAmendment = vi.fn();
const saveSu = vi.fn();
const deleteSpecies = vi.fn();

vi.mock('./amendmentApi', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getAmendment: (...a: unknown[]) => getAmendment(...a),
  saveSu: (...a: unknown[]) => saveSu(...a),
  deleteSpecies: (...a: unknown[]) => deleteSpecies(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const layerValues = {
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
};

const data = (status = 'AMD'): Screen => ({
  openingId: 42,
  openingStatusCode: status,
  openingRevisionCount: 5,
  amendmentNumber: 3,
  approveDate: '2010-01-01',
  openCategoryCode: 'FTML',
  spatialRequiredInd: 'N',
  submittedByUserid: '',
  submittedDate: '',
  sus: [
    {
      stockingStandardUnitId: 7,
      standardsUnitId: 'A',
      netArea: '12.5',
      maxAllowSoilDistPct: '5',
      standardsRegimeId: '',
      standardsRegimeName: '',
      expiryDate: '',
      standardsObjective: '',
      geographicDescription: '',
      additionalStandards: '',
      regenObligationInd: 'Y',
      regenDelayOffsetYrs: '3',
      freeGrowEarlyOffsetYrs: '5',
      freeGrowLateOffsetYrs: '15',
      noRegenEarlyOffsetYrs: '',
      noRegenLateOffsetYrs: '',
      amendmentRationaleComment: 'Because.',
      varianceInd: 'Y',
      commentYn: 'N',
      stdsRegimeIdDisplayOnly: 'N',
      regenDate: '',
      bec: { ...EMPTY_BEC, bgcZoneCode: 'IDF', bgcSubzoneCode: 'dk' },
      stockingEcologyId: 11,
      revisionCountSsua: 2,
      revisionCountSe: 4,
      revisionCountSsu: 1,
      layerIds: { I: 9 },
    },
  ],
  suIndex: 0,
  declared: { regenDeclaredDate: '', freeGrowDeclaredDate: '', noRegenDeclaredDate: '' },
  layerCode: 'I',
  layer: { stockingLayerId: 9, stockingLayerCode: 'I', revisionCount: 1, ...layerValues },
  preferred: [
    {
      silvTreeSpeciesCode: 'FD',
      speciesDescription: 'FD - DOUGLAS FIR',
      minHeight: '2',
      revisionCount: 1,
    },
    {
      silvTreeSpeciesCode: 'PL',
      speciesDescription: 'PL - LODGEPOLE PINE',
      minHeight: '1',
      revisionCount: 1,
    },
  ],
  acceptable: [],
  approved: {
    found: true,
    standardsUnitId: 'A',
    netArea: '10',
    maxAllowSoilDistPct: '5',
    standardsRegimeId: '',
    regenDelayOffsetYrs: '3',
    freeGrowEarlyOffsetYrs: '5',
    freeGrowLateOffsetYrs: '15',
    noRegenEarlyOffsetYrs: '',
    noRegenLateOffsetYrs: '',
    bec: { ...EMPTY_BEC, bgcZoneCode: 'IDF', bgcSubzoneCode: 'xh' },
    layer: { ...layerValues, targetStocking: '1000' },
    preferred: [{ silvTreeSpeciesCode: 'FD', minHeight: '1.5' }],
    acceptable: [],
  },
  fspLinks: [],
});

const KEY_CHECK = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

function renderScreen(actions: string[] = Object.values(A).filter((a) => typeof a === 'string')) {
  const me: MeContextShape = {
    me: {
      userId: 'IDIR\\X',
      displayName: '',
      identityProvider: 'IDIR',
      effectiveRole: 'RESULTS_UPDATE',
      roles: ['RESULTS_UPDATE'],
      ministry: true,
      orgUnitNo: 1,
      orgLevel: 'D',
      clientNumber: '',
      clientNumbers: [],
      actions,
    },
    isLoading: false,
    error: null,
    can: (a) => a === SCREEN || actions.includes(a),
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: null,
    editEnabled: true,
    saveEnabled: (a: string) => actions.includes(a),
    keyCheck: () => KEY_CHECK,
    reload: vi.fn(async () => undefined),
  } as unknown as OpeningContextShape;
  render(
    <MemoryRouter>
      <MeContext value={me}>
        <NotificationProvider>
          <UnsavedChangesProvider>
            <OpeningContext value={opening}>
              <AmendmentScreen openingId={42} initialSuId={7} />
            </OpeningContext>
          </UnsavedChangesProvider>
        </NotificationProvider>
      </MeContext>
    </MemoryRouter>,
  );
}

const field = (label: string) =>
  screen.getByLabelText(label).closest('.amd312-field') as HTMLElement;

describe('RESULTS312 Stocking Standard Amendment Request', () => {
  beforeEach(() => {
    getAmendment.mockReset();
    saveSu.mockReset();
    deleteSpecies.mockReset();
  });

  it('loads the requested SU and highlights the values that differ from the approved ones', async () => {
    getAmendment.mockResolvedValue(data());
    renderScreen();
    expect(await screen.findByText(TEXT.title)).toBeInTheDocument();
    expect(getAmendment).toHaveBeenCalledWith(42, 7, null);
    expect(field('Net Area To Be Reforested (ha)').dataset.changed).toBe('true');
    expect(field('SU').dataset.changed).toBe('false');
    expect(field('BGC Zone').dataset.changed).toBe('false');
    expect(field('BGC Subzone').dataset.changed).toBe('true');
    expect(field('Well Spaced Trees / ha - Target').dataset.changed).toBe('true');
    // FD is approved with another height; PL is not approved at all.
    expect(screen.getByText('FD - DOUGLAS FIR').dataset.changed).toBe('false');
    expect(screen.getByText('2').dataset.changed).toBe('true');
    expect(screen.getByText('PL - LODGEPOLE PINE').dataset.changed).toBe('true');
  });

  it('highlighting follows the typed value', async () => {
    getAmendment.mockResolvedValue(data());
    renderScreen();
    await screen.findByText(TEXT.title);
    const input = screen.getByLabelText('Net Area To Be Reforested (ha)');
    await userEvent.clear(input);
    await userEvent.type(input, '10');
    expect(field('Net Area To Be Reforested (ha)').dataset.changed).toBe('false');
  });

  it('saves the SU with the screen values and re-reads it', async () => {
    getAmendment.mockResolvedValue(data());
    saveSu.mockResolvedValue({ stockingStandardUnitId: 7, regimeChanged: true });
    renderScreen();
    await screen.findByText(TEXT.title);
    const su = screen.getByRole('region', { name: 'Standards unit' });
    await userEvent.click(within(su).getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(saveSu).toHaveBeenCalled());
    expect(saveSu.mock.calls[0][1]).toMatchObject({
      keyCheck: KEY_CHECK,
      stockingStandardUnitId: 7,
      revisionCountSsua: 2,
      revisionCountSe: 4,
      openingRevisionCount: 5,
      netArea: '12.5',
      regenObligationInd: 'Y',
    });
    expect(await screen.findByText(TEXT.saveSuccess)).toBeInTheDocument();
    expect(screen.getByText(TEXT.regimeChanged)).toBeInTheDocument();
    // regime changed: the layer selection is reset
    expect(getAmendment).toHaveBeenLastCalledWith(42, 7, null);
  });

  it('Include Exhibit A Spatial on a woodlot disables Add, is posted and shows the map message', async () => {
    getAmendment.mockResolvedValue({ ...data(), openCategoryCode: 'FTWL' });
    saveSu.mockResolvedValue({
      stockingStandardUnitId: 7,
      regimeChanged: false,
      exhibitARequested: true,
    });
    renderScreen();
    await screen.findByText(TEXT.title);
    const su = screen.getByRole('region', { name: 'Standards unit' });
    expect(within(su).getByRole('button', { name: 'Add' })).toBeEnabled();
    await userEvent.click(within(su).getByLabelText('Include Exhibit A Spatial'));
    expect(within(su).getByRole('button', { name: 'Add' })).toBeDisabled();
    await userEvent.click(within(su).getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(saveSu).toHaveBeenCalled());
    expect(saveSu.mock.calls[0][1]).toMatchObject({ includeExhibitAInd: 'Y' });
    // Live maps (phase 10): no "Map is being rendered" message after the save.
    expect(await screen.findByText(TEXT.saveSuccess)).toBeInTheDocument();
    expect(screen.queryByText(/Map is being rendered/)).not.toBeInTheDocument();
  });

  it('Include Exhibit A Spatial is not offered outside a woodlot', async () => {
    getAmendment.mockResolvedValue(data());
    renderScreen();
    await screen.findByText(TEXT.title);
    expect(screen.queryByLabelText('Include Exhibit A Spatial')).not.toBeInTheDocument();
  });

  it('shows the legacy message when a save is refused', async () => {
    getAmendment.mockResolvedValue(data());
    saveSu.mockRejectedValue(
      new ApiRuleFailure(
        'The opening status has been modified by another user. Please reselect data.',
        [],
        422,
      ),
    );
    renderScreen();
    await screen.findByText(TEXT.title);
    const su = screen.getByRole('region', { name: 'Standards unit' });
    await userEvent.click(within(su).getByRole('button', { name: 'Save' }));
    expect(
      await screen.findByText(
        'The opening status has been modified by another user. Please reselect data.',
      ),
    ).toBeInTheDocument();
  });

  it('a submitted amendment cannot be edited or deleted', async () => {
    getAmendment.mockResolvedValue(data('SUB'));
    renderScreen();
    await screen.findByText(TEXT.title);
    const su = screen.getByRole('region', { name: 'Standards unit' });
    expect(within(su).getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(within(su).getByRole('button', { name: 'Add' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete Amendment Request' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Convert To Multi Layer' })).toBeDisabled();
  });

  it('view-only users see the screen with every button off', async () => {
    getAmendment.mockResolvedValue(data());
    renderScreen([]);
    await screen.findByText(TEXT.title);
    const su = screen.getByRole('region', { name: 'Standards unit' });
    expect(within(su).getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete Amendment Request' })).toBeDisabled();
  });

  it('deletes a species after the legacy confirmation', async () => {
    getAmendment.mockResolvedValue(data());
    deleteSpecies.mockResolvedValue({ stockingStandardUnitId: 7, regimeChanged: false });
    renderScreen();
    await screen.findByText(TEXT.title);
    const pref = screen.getByRole('region', { name: 'Preferred Species' });
    await userEvent.click(within(pref).getAllByRole('button', { name: 'Delete' })[0]);
    expect(await screen.findByText(TEXT.confirmDelete)).toBeInTheDocument();
    const dialog = screen.getByText(TEXT.confirmDelete).closest('[role="dialog"]') as HTMLElement;
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    await waitFor(() => expect(deleteSpecies).toHaveBeenCalled());
    expect(deleteSpecies.mock.calls[0][1]).toBe(true);
    expect(deleteSpecies.mock.calls[0][2]).toMatchObject({
      stockingLayerId: 9,
      silvTreeSpeciesCode: 'FD',
      revisionCount: 1,
    });
    expect(await screen.findByText(TEXT.deleteSuccess)).toBeInTheDocument();
  });
});
