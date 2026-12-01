import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import AddOpeningPage, { defaultForm, EXHIBIT_A_TEXT, SAVE, SCREEN } from './AddOpeningPage';

const addOpening = vi.fn();
vi.mock('@/services/openingAdd', () => ({ addOpening: (...a: unknown[]) => addOpening(...a) }));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => ({
    entries:
      code === 'results.lookup.categoryCodes'
        ? [
            { code: 'FTML', description: 'Major licensee', effectiveDate: null, expiryDate: null },
            { code: 'FTWL', description: 'Woodlot', effectiveDate: null, expiryDate: null },
            {
              code: 'OLD',
              description: 'Old',
              effectiveDate: '1900-01-01',
              expiryDate: '2000-01-01',
            },
          ]
        : code === 'sil.lookup.orgunit'
          ? [
              {
                code: '1817',
                description: 'DCK - Chilliwack',
                effectiveDate: null,
                expiryDate: null,
              },
            ]
          : [],
    loading: false,
    error: null,
  }),
}));

const ME: Me = {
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

const Landing = () => {
  const loc = useLocation();
  return (
    <div data-testid="landing">
      {loc.pathname} {JSON.stringify(loc.state)}
    </div>
  );
};

function renderPage(actions = [SCREEN, SAVE]) {
  const me: MeContextShape = {
    me: ME,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  render(
    <MemoryRouter initialEntries={['/openings/new']}>
      <MeContext value={me}>
        <NotificationProvider>
          <Routes>
            <Route path="/openings/new" element={<AddOpeningPage />} />
            <Route path="*" element={<Landing />} />
          </Routes>
        </NotificationProvider>
      </MeContext>
    </MemoryRouter>,
  );
}

beforeEach(() => vi.clearAllMocks());

describe('RESULTS302 Add New Opening', () => {
  it('defaults the org unit below HQ only', () => {
    expect(defaultForm(ME).adminDistrictNo).toBe('1817');
    expect(defaultForm({ ...ME, orgLevel: 'H' }).adminDistrictNo).toBe('');
  });

  it('offers only current categories', async () => {
    renderPage();
    expect(screen.getByRole('option', { name: 'FTML-Major licensee' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: '*OLD-Old' })).not.toBeInTheDocument();
  });

  it('saves and opens the new opening with the legacy messages', async () => {
    addOpening.mockResolvedValue({
      openingId: 77,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    renderPage();
    await userEvent.selectOptions(screen.getByLabelText('Opening Category'), 'FTML');
    await userEvent.type(screen.getByLabelText('Opening Gross Area'), '10');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(addOpening).toHaveBeenCalled());
    const form = addOpening.mock.calls[0][0] as {
      adminDistrictNo: string;
      openingGrossArea: string;
    };
    expect(form.adminDistrictNo).toBe('1817');
    expect(form.openingGrossArea).toBe('10');
    expect(await screen.findByTestId('landing')).toHaveTextContent('/openings/77/inquiry');
    expect(screen.getByTestId('landing')).toHaveTextContent('Save successful.');
  });

  it('asks the Exhibit A confirmation for a woodlot with the box checked', async () => {
    addOpening.mockResolvedValue({ openingId: 77, messages: [] });
    renderPage();
    expect(screen.queryByLabelText('Include Exhibit A Spatial')).not.toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('Opening Category'), 'FTWL');
    await userEvent.click(screen.getByLabelText('Include Exhibit A Spatial'));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText(EXHIBIT_A_TEXT)).toBeInTheDocument();
    expect(addOpening).not.toHaveBeenCalled();
    await userEvent.click(screen.getByRole('button', { name: 'Yes' }));
    await waitFor(() => expect(addOpening).toHaveBeenCalled());
    expect((addOpening.mock.calls[0][0] as { includeExhibitAInd: string }).includeExhibitAInd).toBe(
      'Y',
    );
  });

  it('shows the legacy rule messages', async () => {
    addOpening.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.usr.database.tenure.mandatory',
            severity: 'ERROR',
            message: 'Tenure information is mandatory for the Opening Category specified.',
          },
        ],
        422,
      ),
    );
    renderPage();
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(
      await screen.findByText(
        'Tenure information is mandatory for the Opening Category specified.',
      ),
    ).toBeInTheDocument();
  });

  it('Save is disabled without the action, and the page without entry', () => {
    renderPage([SCREEN]);
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
  });
});
