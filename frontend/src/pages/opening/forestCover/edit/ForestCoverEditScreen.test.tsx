import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS } from '@/services/openingTombstone';

import type * as ApiModule from './fc328Api';
import type { Fc328Polygon, Fc328Screen } from './fc328Api';
import { applyToggle, blankPolygon } from './fc328Rules';
import ForestCoverEditScreen, { SAVE, SCREEN } from './ForestCoverEditScreen';

const getForestCoverEdit = vi.fn();
const saveForestCover = vi.fn();

vi.mock('./fc328Api', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getForestCoverEdit: (...a: unknown[]) => getForestCoverEdit(...a),
  saveForestCover: (...a: unknown[]) => saveForestCover(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({ entries: [], loading: false, error: null }),
}));

const polygon = (id: string, no: string): Fc328Polygon => ({
  ...applyToggle(blankPolygon()),
  forestCoverId: id,
  added: false,
  polygonNo: no,
  polygonArea: '12.5',
  referenceYear: '2020',
});

const data = (over: Partial<Fc328Screen> = {}): Fc328Screen => ({
  openingId: 42,
  newForestCover: false,
  openingStatusCode: 'APP',
  openCategoryCode: 'FTML',
  exhibitAApplies: false,
  locked: false,
  suOptions: [{ stockingStandardUnitId: '501', standardsUnitId: 'A' }],
  polygons: [polygon('10', 'P1'), polygon('11', 'P2')],
  polygonIndex: 1,
  ...over,
});

const KEY_CHECK = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

function renderScreen(
  path = '/openings/42/forest-cover/edit?forestCoverId=11',
  actions = [SCREEN, SAVE],
) {
  const reload = vi.fn(async () => undefined);
  const me = {
    me: null,
    isLoading: false,
    error: null,
    can: (a: string) => actions.includes(a),
    reload: () => undefined,
  } as unknown as MeContextShape;
  const opening = {
    openingId: 42,
    tombstone: null,
    saveEnabled: (a: string) => actions.includes(a),
    keyCheck: () => KEY_CHECK,
    reload,
  } as unknown as OpeningContextShape;
  render(
    <MeContext value={me}>
      <NotificationProvider>
        <UnsavedChangesProvider>
          <OpeningContext value={opening}>
            <MemoryRouter initialEntries={[path]}>
              <Routes>
                <Route path="/openings/42/forest-cover/edit" element={<ForestCoverEditScreen />} />
                <Route
                  path="/openings/42/forest-cover/edit/new"
                  element={<ForestCoverEditScreen />}
                />
              </Routes>
            </MemoryRouter>
          </OpeningContext>
        </UnsavedChangesProvider>
      </NotificationProvider>
    </MeContext>,
  );
  return { reload };
}

const root = () => document.querySelector('.fc328') as HTMLElement;
const btn = (name: string) => within(root()).getAllByRole('button', { name })[0];

describe('RESULTS328 Forest Cover Edit', () => {
  beforeEach(() => {
    getForestCoverEdit.mockReset();
    saveForestCover.mockReset();
  });

  it('opens an existing forest cover on the asked polygon, number and area read-only', async () => {
    getForestCoverEdit.mockResolvedValue(data());
    renderScreen();
    expect(await screen.findByText('2 of 2 polygons')).toBeInTheDocument();
    expect(getForestCoverEdit).toHaveBeenCalledWith(42, '11', false);
    expect(screen.getByText('P2')).toBeInTheDocument();
    expect(screen.queryByRole('textbox', { name: 'Polygon' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Add Polygon' })).not.toBeInTheDocument();
    await userEvent.click(btn('|<'));
    expect(screen.getByText('P1')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Convert to Multi-layer' })).toBeEnabled();
  });

  it('a new forest cover has editable polygon fields and Add / Delete Polygon', async () => {
    getForestCoverEdit.mockResolvedValue(
      data({ newForestCover: true, polygons: [blankPolygon()], polygonIndex: 0 }),
    );
    renderScreen('/openings/42/forest-cover/edit/new');
    expect(await screen.findByRole('textbox', { name: 'Polygon' })).toBeInTheDocument();
    expect(getForestCoverEdit).toHaveBeenCalledWith(42, null, true);
    await userEvent.click(btn('Add Polygon'));
    expect(screen.getByText('2 of 2 polygons')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add Layer' })).toBeInTheDocument();
  });

  it('Save is disabled without the Save action or when locked', async () => {
    getForestCoverEdit.mockResolvedValue(data({ locked: true }));
    renderScreen();
    await screen.findByText('2 of 2 polygons');
    expect(btn('Save Forest Cover')).toBeDisabled();
  });

  it('saves the whole forest cover and stays on the screen with the legacy message', async () => {
    getForestCoverEdit.mockResolvedValue(data());
    saveForestCover.mockResolvedValue({
      screen: data(),
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    const { reload } = renderScreen();
    await screen.findByText('2 of 2 polygons');
    await userEvent.clear(screen.getByLabelText('Reference Year'));
    await userEvent.type(screen.getByLabelText('Reference Year'), '2021');
    await userEvent.click(btn('Save Forest Cover'));
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    const [id, req] = saveForestCover.mock.calls[0] as [number, ApiModule.Fc328SaveRequest];
    expect(id).toBe(42);
    expect(req.newForestCover).toBe(false);
    expect(req.polygonIndex).toBe(1);
    expect(req.polygons).toHaveLength(2);
    expect(req.polygons[1].referenceYear).toBe('2021');
    expect(req.keyCheck).toEqual(KEY_CHECK);
    expect(reload).toHaveBeenCalled();
  });

  it('shows the legacy messages and the field error', async () => {
    getForestCoverEdit.mockResolvedValue(data());
    saveForestCover.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.error.usr.field.reentry',
            severity: 'ERROR',
            field: 'polygons[1].reEntryYear',
            message:
              'The Re-Entry Year must be greater than or equal to the Reference Year Polygon P2',
          },
        ],
        422,
      ),
    );
    renderScreen();
    await screen.findByText('2 of 2 polygons');
    await userEvent.click(btn('Save Forest Cover'));
    await waitFor(() =>
      expect(
        screen.getAllByText(
          'The Re-Entry Year must be greater than or equal to the Reference Year Polygon P2',
        ).length,
      ).toBe(2),
    );
  });
});
