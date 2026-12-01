import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type { CodeEntry } from '@/services/codeLists';

import ActivityCodesPage, { SAVE_SUCCESS } from './ActivityCodesPage';
import type * as ApiModule from './activityCodesApi';
import { A510, type Xref } from './activityCodesApi';

const listXrefs = vi.fn();
const saveXref = vi.fn();

vi.mock('./activityCodesApi', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  listXrefs: (...a: unknown[]) => listXrefs(...a),
  saveXref: (...a: unknown[]) => saveXref(...a),
}));

const code = (c: string, expiryDate: string | null = null): CodeEntry => ({
  code: c,
  description: `${c} desc`,
  effectiveDate: null,
  expiryDate,
});
const LISTS: Record<string, CodeEntry[]> = {
  'results.lookup.baseCodes': [code('PL'), code('OL', '2000-01-01')],
  'results.lookup.techniqueCodes': [code('CA')],
  'results.lookup.methodCodes': [code('HAND')],
  'results.lookup.activityMeasurementCodes': [code('HA')],
};
vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (c: string) => ({ entries: LISTS[c] ?? [], loading: false, error: null }),
}));

const row = (id: number, over: Partial<Xref> = {}): Xref => ({
  silvActivityXrefId: id,
  silvBaseCode: 'PL',
  silvTechniqueCode: 'CA',
  silvMethodCode: '',
  silvActivityMeasureCode: 'HA',
  estimatedUnitCost: '1.5',
  description: 'Planting / Container',
  revisionCount: 2,
  ...over,
});

const ALL = [A510, ...['Go', 'Save', 'Cancel', 'Update'].map((b) => `${A510}/${b}`)];

function renderPage(actions: string[] = ALL) {
  const me: MeContextShape = {
    me: { actions } as unknown as Me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  render(
    <MeContext value={me}>
      <ActivityCodesPage />
    </MeContext>,
  );
}

const criteria = () => screen.getByRole('form', { name: 'Activity code criteria' });
const editForm = () => screen.getByRole('form', { name: 'Activity code' });

describe('ActivityCodesPage (RESULTS510)', () => {
  beforeEach(() => {
    listXrefs.mockReset();
    saveXref.mockReset();
  });

  it('Go lists the xrefs of the base and technique', async () => {
    listXrefs.mockResolvedValue({ silvBaseCode: 'PL', silvTechniqueCode: '', rows: [row(1)] });
    renderPage();
    await userEvent.selectOptions(within(criteria()).getByLabelText('Base'), 'PL');
    await userEvent.click(within(criteria()).getByRole('button', { name: 'Go' }));
    expect(listXrefs).toHaveBeenCalledWith('PL', '');
    expect(await screen.findByText('Planting / Container')).toBeInTheDocument();
    expect(screen.getByText('rows returned').textContent).toContain('rows returned');
  });

  it('marks expired codes and shows the empty state for an empty list', async () => {
    listXrefs.mockResolvedValue({ silvBaseCode: 'OL', silvTechniqueCode: '', rows: [] });
    renderPage();
    expect(within(criteria()).getByRole('option', { name: '*OL-OL desc' })).toBeInTheDocument();
    expect(within(editForm()).getByRole('option', { name: '*OL' })).toBeInTheDocument();
    await userEvent.click(within(criteria()).getByRole('button', { name: 'Go' }));
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(
      screen.getByText('No activity codes match this base and technique.'),
    ).toBeInTheDocument();
  });

  it('shows the legacy rule messages', async () => {
    listXrefs.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'sil.error.usr.required',
            severity: 'ERROR',
            field: 'searchBaseCode',
            message: 'Base is mandatory.',
          },
        ],
        422,
      ),
    );
    renderPage();
    await userEvent.click(within(criteria()).getByRole('button', { name: 'Go' }));
    expect((await screen.findAllByText('Base is mandatory.')).length).toBeGreaterThan(0);
  });

  it('adds a new combination and re-reads the last Go criteria', async () => {
    listXrefs.mockResolvedValue({ silvBaseCode: 'PL', silvTechniqueCode: '', rows: [] });
    saveXref.mockResolvedValue({ silvBaseCode: 'PL', silvTechniqueCode: '', rows: [row(9)] });
    renderPage();
    await userEvent.selectOptions(within(criteria()).getByLabelText('Base'), 'PL');
    await userEvent.click(within(criteria()).getByRole('button', { name: 'Go' }));
    await screen.findByText('No records found');
    // The criteria change without Go does not affect the re-read (legacy: separate form).
    await userEvent.selectOptions(within(criteria()).getByLabelText('Technique'), 'CA');
    const f = within(editForm());
    await userEvent.selectOptions(f.getByLabelText('Base'), 'PL');
    await userEvent.selectOptions(f.getByLabelText('Technique'), 'CA');
    await userEvent.selectOptions(f.getByLabelText('Method'), 'HAND');
    await userEvent.selectOptions(f.getByLabelText('UOM'), 'HA');
    await userEvent.type(f.getByLabelText('Unit Cost'), '12.5');
    await userEvent.click(f.getByRole('button', { name: 'Save' }));
    expect(saveXref).toHaveBeenCalledWith({
      silvActivityXrefId: null,
      revisionCount: null,
      silvBaseCode: 'PL',
      silvTechniqueCode: 'CA',
      silvMethodCode: 'HAND',
      silvActivityMeasureCode: 'HA',
      estimatedUnitCost: '12.5',
      searchBaseCode: 'PL',
      searchTechniqueCode: '',
    });
    expect(await screen.findByText(SAVE_SUCCESS)).toBeInTheDocument();
    expect(f.getByLabelText('Unit Cost')).toHaveValue('');
  });

  it('Update loads the row with the code selects disabled; Cancel clears it', async () => {
    listXrefs.mockResolvedValue({ silvBaseCode: 'PL', silvTechniqueCode: '', rows: [row(1)] });
    saveXref.mockResolvedValue({ silvBaseCode: 'PL', silvTechniqueCode: '', rows: [row(1)] });
    renderPage();
    await userEvent.selectOptions(within(criteria()).getByLabelText('Base'), 'PL');
    await userEvent.click(within(criteria()).getByRole('button', { name: 'Go' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Update' }));
    const f = within(editForm());
    expect(f.getByLabelText('Base')).toBeDisabled();
    expect(f.getByLabelText('UOM')).toBeDisabled();
    expect(f.getByLabelText('Description')).toHaveValue('Planting / Container');
    const cost = f.getByLabelText('Unit Cost');
    await userEvent.clear(cost);
    await userEvent.type(cost, '3');
    await userEvent.click(f.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveXref).toHaveBeenCalledWith(
        expect.objectContaining({
          silvActivityXrefId: 1,
          revisionCount: 2,
          estimatedUnitCost: '3',
        }),
      ),
    );
    await screen.findByText(SAVE_SUCCESS);
    expect(f.getByLabelText('Base')).toBeEnabled();

    await userEvent.click(await screen.findByRole('button', { name: 'Update' }));
    await userEvent.click(f.getByRole('button', { name: 'Cancel' }));
    expect(f.getByLabelText('Base')).toBeEnabled();
    expect(f.getByLabelText('Unit Cost')).toHaveValue('');
  });

  it('disables the buttons without the RESULTS510 actions', () => {
    renderPage([A510]);
    expect(within(criteria()).getByRole('button', { name: 'Go' })).toBeDisabled();
    expect(within(editForm()).getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(within(editForm()).getByRole('button', { name: 'Cancel' })).toBeDisabled();
  });
});
