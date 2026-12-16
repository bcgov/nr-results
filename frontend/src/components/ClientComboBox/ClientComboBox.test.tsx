import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';

import type * as ClientSearchModule from '@/services/clientSearch';

import ClientComboBox, { type ClientPick } from './index';

const suggestClients = vi.fn();
vi.mock('@/services/clientSearch', async (orig) => ({
  ...(await orig<typeof ClientSearchModule>()),
  suggestClients: (...a: unknown[]) => suggestClients(...a),
}));

const row = (locn: string) => ({
  clientNumber: '00002084',
  clientAcronym: 'LIGNUM',
  displayClientNumber: 'LIGNUM',
  clientName: 'LIGNUM LIMITED',
  legalFirstName: '',
  legalMiddleName: '',
  displayName: 'LIGNUM LIMITED',
  clientLocnCode: locn,
  clientLocnName: '',
  city: 'WILLIAMS LAKE',
  clientStatusCode: 'ACT',
});

const Harness = ({ onPick }: { onPick: (p: ClientPick) => void }) => {
  const [v, setV] = useState<ClientPick>({ clientNumber: '', clientLocnCode: '', clientName: '' });
  return (
    <ClientComboBox
      id="c"
      clientNumber={v.clientNumber}
      clientLocnCode={v.clientLocnCode}
      clientName={v.clientName}
      onChange={(next) => {
        setV(next);
        onPick(next);
      }}
    />
  );
};

describe('ClientComboBox', () => {
  beforeEach(() => suggestClients.mockReset());

  it('suggests client locations after three characters and sets number, location and name on a pick', async () => {
    suggestClients.mockResolvedValue([row('00'), row('01')]);
    const onPick = vi.fn();
    render(<Harness onPick={onPick} />);
    const box = screen.getByRole('combobox', { name: 'Client' });
    await userEvent.type(box, 'li');
    expect(suggestClients).not.toHaveBeenCalled();
    await userEvent.type(box, 'g');
    await waitFor(() => expect(suggestClients).toHaveBeenCalledWith('lig'));
    await userEvent.click(await screen.findByText('00002084 01 — LIGNUM LIMITED (WILLIAMS LAKE)'));
    expect(onPick).toHaveBeenLastCalledWith({
      clientNumber: '00002084',
      clientLocnCode: '01',
      clientName: 'LIGNUM LIMITED',
    });
    expect(box).toHaveValue('00002084 01 — LIGNUM LIMITED (WILLIAMS LAKE)');
  });

  it('takes typed digits as the client number, and other text as no criterion', async () => {
    suggestClients.mockResolvedValue([]);
    const onPick = vi.fn();
    render(<Harness onPick={onPick} />);
    const box = screen.getByRole('combobox', { name: 'Client' });
    await userEvent.type(box, '2084');
    expect(onPick).toHaveBeenLastCalledWith({
      clientNumber: '2084',
      clientLocnCode: '',
      clientName: '',
    });
    await userEvent.clear(box);
    await userEvent.type(box, 'acme');
    expect(onPick).toHaveBeenLastCalledWith({
      clientNumber: '',
      clientLocnCode: '',
      clientName: 'acme',
    });
    expect(box).toHaveValue('acme');
  });

  it('keeps typed client-number digits when the field loses focus', async () => {
    suggestClients.mockResolvedValue([]);
    const onPick = vi.fn();
    render(
      <>
        <Harness onPick={onPick} />
        <button type="button">elsewhere</button>
      </>,
    );
    await userEvent.type(screen.getByRole('combobox', { name: 'Client' }), '00012345');
    await userEvent.click(screen.getByRole('button', { name: 'elsewhere' }));
    expect(onPick).toHaveBeenLastCalledWith({
      clientNumber: '00012345',
      clientLocnCode: '',
      clientName: '',
    });
  });

  it('shows the screen value again when the screen refuses a pick', async () => {
    suggestClients.mockResolvedValue([row('00')]);
    const Locked = () => (
      <ClientComboBox
        id="c"
        clientNumber="00012345"
        clientLocnCode=""
        clientName="ACME FOREST"
        onChange={() => undefined}
      />
    );
    render(<Locked />);
    const box = screen.getByRole('combobox', { name: 'Client' });
    expect(box).toHaveValue('00012345 — ACME FOREST');
    await userEvent.clear(box);
    await userEvent.type(box, 'lig');
    await userEvent.click(await screen.findByText('00002084 00 — LIGNUM LIMITED (WILLIAMS LAKE)'));
    await waitFor(() =>
      expect(screen.getByRole('combobox', { name: 'Client' })).toHaveValue(
        '00012345 — ACME FOREST',
      ),
    );
  });

  it('applies the Carbon sm size class when size="sm" is passed', () => {
    const { container } = render(
      <ClientComboBox
        id="c-sm"
        size="sm"
        helperText="Enter a client number or name"
        onChange={() => undefined}
      />,
    );
    expect(container.querySelector('.cds--combo-box')).toHaveClass('cds--list-box--sm');
    expect(screen.getByText('Enter a client number or name')).toBeInTheDocument();
  });
});
