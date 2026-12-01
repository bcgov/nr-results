import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import type * as Api from './amalgamationRequestApi';
import type { AmgOpening, Candidate } from './amalgamationRequestApi';
import AmalgamationRequestRoutes from './AmalgamationRequestRoutes';
import { A } from './AmalgamationRequestScreen';

const searchCandidate = vi.fn();
const getCandidate = vi.fn();
const selectPrimary = vi.fn();
const addToList = vi.fn();
const submitAmalgamation = vi.fn();

vi.mock('./amalgamationRequestApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  searchCandidate: (...a: unknown[]) => searchCandidate(...a),
  getCandidate: (...a: unknown[]) => getCandidate(...a),
  selectPrimary: (...a: unknown[]) => selectPrimary(...a),
  addToList: (...a: unknown[]) => addToList(...a),
  submitAmalgamation: (...a: unknown[]) => submitAmalgamation(...a),
}));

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

function tombstone(id: number, status = 'APP'): Tombstone {
  return {
    keys: { ...EMPTY_KEYS, openingId: String(id), orgUnitNo: '10' },
    openingStatusCode: status,
    openingStatusDesc: status === 'APP' ? 'Approved' : 'Amalgamated',
    clientName: 'ACME',
    exhibitAArea: '',
    disturbanceGrossArea: '',
    narArea: '',
    forestCoverArea: '',
    openingGrossArea: '15.0',
    openCategoryCode: '',
    openingRevisionCount: 1,
    editEnabled: true,
    canUpdate: true,
  };
}

function row(id: number, status = 'APP'): AmgOpening {
  return {
    openingId: id,
    orgUnitNo: 10,
    openingStatusCode: status,
    grossArea: `${id}.5`,
    actHarvStartDt: '2020-01-01',
    phDeclaredDt: null,
    rgDeclaredDt: '2026-05',
    fgDeclaredDt: '12',
  };
}

function candidate(id: number, status = 'APP', messages: Candidate['messages'] = []): Candidate {
  return { tombstone: tombstone(id, status), opening: row(id, status), messages };
}

function renderAt(url: string, actions: string[], override: Partial<Me> = {}) {
  const me: Me = {
    userId: 'IDIR\\U',
    displayName: 'U',
    identityProvider: 'IDIR',
    effectiveRole: 'RESULTS_UPDATE',
    roles: ['RESULTS_UPDATE'],
    ministry: true,
    orgUnitNo: 10,
    orgLevel: 'D',
    clientNumber: '',
    clientNumbers: [],
    actions,
    ...override,
  };
  const ctx: MeContextShape = {
    me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MeContext value={ctx}>
      <MemoryRouter initialEntries={[url]}>
        <Routes>
          <Route path="/submission/amalgamation/*" element={<AmalgamationRequestRoutes />} />
        </Routes>
      </MemoryRouter>
    </MeContext>,
  );
}

const ALL = Object.values(A);

async function go(id: number) {
  const box = screen.getByLabelText('Opening Id');
  await userEvent.clear(box);
  await userEvent.type(box, String(id));
  await userEvent.click(screen.getByRole('button', { name: 'Go' }));
  await screen.findByText(String(id), { selector: 'strong' });
}

describe('RESULTS345 Opening Amalgamation', () => {
  beforeEach(() => vi.clearAllMocks());

  it('builds the primary and list and submits them, then clears everything', async () => {
    renderAt('/submission/amalgamation', ALL);
    searchCandidate.mockResolvedValueOnce(candidate(1));
    await go(1);
    selectPrimary.mockResolvedValue(row(1));
    await userEvent.click(screen.getByRole('button', { name: 'Select as Primary' }));
    await screen.findByTestId('Primary Opening-1');
    expect(selectPrimary).toHaveBeenCalledWith({
      openingId: 1,
      primaryOpeningId: null,
      openingIds: [],
    });
    expect(screen.getByRole('button', { name: 'Select as Primary' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Submit Amalgamation' })).toBeDisabled();

    searchCandidate.mockResolvedValueOnce(candidate(2));
    await go(2);
    addToList.mockResolvedValue(row(2));
    await userEvent.click(screen.getByRole('button', { name: 'Add to Amalgamation List' }));
    await screen.findByTestId('Amalgamation List-2');
    expect(addToList).toHaveBeenCalledWith({ openingId: 2, primaryOpeningId: 1, openingIds: [] });

    submitAmalgamation.mockResolvedValue({
      newOpeningId: 900,
      amalgamationId: 70,
      messages: [
        { kind: 'INFO', text: 'Save successful.' },
        {
          kind: 'INFO',
          text: 'Amalgamation submission succeeded. Request now under review by the district manager.',
        },
      ],
    });
    await userEvent.click(screen.getByRole('button', { name: 'Submit Amalgamation' }));
    await waitFor(() => expect(submitAmalgamation).toHaveBeenCalledWith(1, [2]));
    expect(
      await screen.findByText(
        'Amalgamation submission succeeded. Request now under review by the district manager.',
      ),
    ).toBeInTheDocument();
    expect(screen.queryByTestId('Primary Opening-1')).not.toBeInTheDocument();
    expect(screen.queryByTestId('Amalgamation List-2')).not.toBeInTheDocument();
  });

  it('a non-APP opening shows the legacy confirmation and cannot be selected', async () => {
    renderAt('/submission/amalgamation', ALL);
    searchCandidate.mockResolvedValueOnce(
      candidate(3, 'AMG', [
        {
          kind: 'INFO',
          text: 'Only Openings with a status of APP can be selected for amalgamation.',
        },
      ]),
    );
    await go(3);
    expect(
      screen.getByText('Only Openings with a status of APP can be selected for amalgamation.'),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Select as Primary' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Add to Amalgamation List' })).toBeDisabled();
  });

  it('shows the server rule message when the district differs', async () => {
    getCandidate.mockResolvedValue(candidate(4));
    renderAt('/submission/amalgamation?openingId=4', ALL);
    await screen.findByText('4', { selector: 'strong' });
    expect(getCandidate).toHaveBeenCalledWith(4);
    addToList.mockRejectedValue(
      new ApiRuleFailure(
        'Rule failure',
        [
          {
            key: 'results.web.error.usr.app.district.not.same',
            severity: 'ERROR',
            message: 'Openings must belong to the same district in order to be amalgamated',
          },
        ],
        422,
      ),
    );
    await userEvent.click(screen.getByRole('button', { name: 'Add to Amalgamation List' }));
    expect(
      await screen.findByText(
        'Openings must belong to the same district in order to be amalgamated',
      ),
    ).toBeInTheDocument();
  });

  it('Remove takes an opening out of the list; buttons follow the WebADE actions', async () => {
    renderAt('/submission/amalgamation', [A.go, A.addToList]);
    searchCandidate.mockResolvedValueOnce(candidate(5));
    await go(5);
    expect(screen.getByRole('button', { name: 'Select as Primary' })).toBeDisabled();
    addToList.mockResolvedValue(row(5));
    await userEvent.click(screen.getByRole('button', { name: 'Add to Amalgamation List' }));
    const listed = await screen.findByTestId('Amalgamation List-5');
    expect(within(listed).getByRole('button', { name: 'Remove' })).toBeDisabled();
  });

  it('Remove is enabled with its action', async () => {
    renderAt('/submission/amalgamation', ALL);
    searchCandidate.mockResolvedValueOnce(candidate(6));
    await go(6);
    addToList.mockResolvedValue(row(6));
    await userEvent.click(screen.getByRole('button', { name: 'Add to Amalgamation List' }));
    const listed = await screen.findByTestId('Amalgamation List-6');
    await userEvent.click(within(listed).getByRole('button', { name: 'Remove' }));
    expect(screen.queryByTestId('Amalgamation List-6')).not.toBeInTheDocument();
  });

  it('takes the client and location from the type-ahead into the criteria; Clear empties it', async () => {
    suggestClients.mockResolvedValue([suggestion('00012345', '01', 'ACME')]);
    renderAt('/submission/amalgamation', ALL);
    const client = () => screen.getByRole('combobox', { name: 'Client' });
    await userEvent.type(client(), 'acm');
    await userEvent.click(await screen.findByText('00012345 01 — ACME'));
    await waitFor(() => expect(client()).toHaveValue('00012345 01 — ACME'));

    searchCandidate.mockResolvedValueOnce(candidate(1));
    await userEvent.click(screen.getByRole('button', { name: 'Go' }));
    await screen.findByText('1', { selector: 'strong' });
    expect(searchCandidate).toHaveBeenCalledWith(
      expect.objectContaining({ clientNumber: '00012345', clientLocnCode: '01' }),
      null,
    );

    await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
    await waitFor(() => expect(client()).toHaveValue(''));
  });

  it('keeps a licensee to their own client', async () => {
    suggestClients.mockResolvedValue([
      suggestion('00099999', '00', 'OTHER CO'),
      suggestion('00012345', '01', 'MY CO'),
    ]);
    renderAt('/submission/amalgamation', ALL, { ministry: false, clientNumber: '00012345' });
    const client = () => screen.getByRole('combobox', { name: 'Client' });
    expect(client()).toHaveValue('00012345');

    await userEvent.clear(client());
    await userEvent.type(client(), '000');
    await userEvent.click(await screen.findByText('00099999 00 — OTHER CO'));
    await waitFor(() => expect(client()).toHaveValue('00012345'));

    await userEvent.clear(client());
    await userEvent.type(client(), '000');
    await userEvent.click(await screen.findByText('00012345 01 — MY CO'));
    await waitFor(() => expect(client()).toHaveValue('00012345 01 — MY CO'));
  });
});
