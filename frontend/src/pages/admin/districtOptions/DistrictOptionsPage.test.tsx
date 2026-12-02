import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import DistrictOptionsPage, { SAVE_SUCCESS } from './DistrictOptionsPage';
import type * as ApiModule from './districtOptionsApi';
import { A515, type DistrictOptions, type DistrictOptionsContext } from './districtOptionsApi';

const getContext = vi.fn();
const getOptions = vi.fn();
const saveOptions = vi.fn();

vi.mock('./districtOptionsApi', async (orig) => ({
  ...(await orig<typeof ApiModule>()),
  getDistrictOptionsContext: (...a: unknown[]) => getContext(...a),
  getDistrictOptions: (...a: unknown[]) => getOptions(...a),
  saveDistrictOptions: (...a: unknown[]) => saveOptions(...a),
}));

const CTX = (over: Partial<DistrictOptionsContext> = {}): DistrictOptionsContext => ({
  defaultOrgUnitNo: 10,
  canSelectDistrict: false,
  orgUnits: [
    { code: '10', description: 'DCK - Chilliwack', effectiveDate: null, expiryDate: null },
    { code: '11', description: 'DSQ - Sea to Sky', effectiveDate: null, expiryDate: null },
  ],
  ...over,
});

const OPTS = (over: Partial<DistrictOptions> = {}): DistrictOptions => ({
  orgUnitNo: 10,
  orgUnitCode: 'DCK',
  orgUnitName: 'Chilliwack',
  openingNoGenerate: 'Y',
  inboxNotifierEmail: 'inbox@gov.bc.ca',
  revisionCount: 4,
  canSave: true,
  ...over,
});

const ALL = [A515, `${A515}/Go`, `${A515}/Save`];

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
      <DistrictOptionsPage />
    </MeContext>,
  );
}

const district = () => screen.getByLabelText('District');
const email = () => screen.getByLabelText('District Inbox Email');
const generate = () => screen.getByLabelText('Autogenerate Opening Numbers');
const save = () => screen.getByRole('button', { name: 'Save' });

describe('DistrictOptionsPage (RESULTS515)', () => {
  beforeEach(() => {
    getContext.mockReset();
    getOptions.mockReset();
    saveOptions.mockReset();
  });

  it("loads the user's own district on entry, with the select fixed", async () => {
    getContext.mockResolvedValue(CTX());
    getOptions.mockResolvedValue(OPTS());
    renderPage();
    await waitFor(() => expect(email()).toHaveValue('inbox@gov.bc.ca'));
    expect(getOptions).toHaveBeenCalledWith(10);
    expect(district()).toHaveValue('10');
    expect(district()).toBeDisabled();
    expect(generate()).toBeChecked();
    expect(save()).toBeEnabled();
  });

  it('lets a System Admin pick another district and Go', async () => {
    getContext.mockResolvedValue(CTX({ canSelectDistrict: true }));
    getOptions
      .mockResolvedValueOnce(OPTS())
      .mockResolvedValueOnce(
        OPTS({ orgUnitNo: 11, openingNoGenerate: '', inboxNotifierEmail: '', revisionCount: null }),
      );
    renderPage();
    await waitFor(() => expect(email()).toHaveValue('inbox@gov.bc.ca'));
    expect(district()).toBeEnabled();
    await userEvent.selectOptions(district(), '11');
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    await waitFor(() => expect(email()).toHaveValue(''));
    expect(getOptions).toHaveBeenLastCalledWith(11);
    expect(generate()).not.toBeChecked();
  });

  it('saves the options with the loaded district and revision', async () => {
    getContext.mockResolvedValue(CTX());
    getOptions.mockResolvedValue(OPTS());
    saveOptions.mockResolvedValue(
      OPTS({ openingNoGenerate: 'N', inboxNotifierEmail: 'x@y.ca', revisionCount: 5 }),
    );
    renderPage();
    await waitFor(() => expect(email()).toHaveValue('inbox@gov.bc.ca'));
    await userEvent.click(generate());
    await userEvent.clear(email());
    await userEvent.type(email(), 'x@y.ca');
    await userEvent.click(save());
    expect(saveOptions).toHaveBeenCalledWith({
      searchOrgUnitNo: 10,
      orgUnitNo: 10,
      openingNoGenerate: 'N',
      inboxNotifierEmail: 'x@y.ca',
      revisionCount: 4,
    });
    expect(await screen.findByText(SAVE_SUCCESS)).toBeInTheDocument();
  });

  it('shows the e-mail rule message on the field', async () => {
    getContext.mockResolvedValue(CTX());
    getOptions.mockResolvedValue(OPTS());
    const msg =
      'The email address entered is invalid.  Please ensure invalid characters are not in entry. (i.e. !#$%^&*|)';
    saveOptions.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.error.invalidEmailFormat',
            severity: 'ERROR',
            field: 'inboxNotifierEmail',
            message: msg,
          },
        ],
        422,
      ),
    );
    renderPage();
    await waitFor(() => expect(email()).toHaveValue('inbox@gov.bc.ca'));
    await userEvent.click(save());
    expect(
      (await screen.findAllByText(/The email address entered is invalid\./)).length,
    ).toBeGreaterThan(0);
  });

  it('keeps Save disabled until a district is loaded, and without the Save action', async () => {
    getContext.mockResolvedValue(CTX({ defaultOrgUnitNo: null }));
    renderPage();
    await waitFor(() => expect(getContext).toHaveBeenCalled());
    expect(getOptions).not.toHaveBeenCalled();
    expect(save()).toBeDisabled();
  });

  it('disables Save without the RESULTS515 Save action', async () => {
    getContext.mockResolvedValue(CTX());
    getOptions.mockResolvedValue(OPTS());
    renderPage([A515, `${A515}/Go`]);
    await waitFor(() => expect(email()).toHaveValue('inbox@gov.bc.ca'));
    expect(save()).toBeDisabled();
    expect(
      within(screen.getByRole('form', { name: 'District selection' })).getByRole('button', {
        name: 'Go',
      }),
    ).toBeEnabled();
  });
});
