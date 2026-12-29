import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { historyPath as inboxHistoryPath } from '@/pages/inbox/InboxSearchScreen';
import type { InboxRow } from '@/pages/inbox/inboxApi';

import EventHistoryRoutes, { NO_OWNER } from './EventHistoryRoutes';
import type { EventDetail, EventHistory, EventHistoryRow } from './eventTrackingApi';
import type * as EventTrackingApi from './eventTrackingApi';

const getEventHistory = vi.fn();
const getEventDetail = vi.fn();
const getEventDescription = vi.fn();
vi.mock('./eventTrackingApi', async (orig) => ({
  ...(await orig<typeof EventTrackingApi>()),
  getEventHistory: (...a: unknown[]) => getEventHistory(...a),
  getEventDetail: (...a: unknown[]) => getEventDetail(...a),
  getEventDescription: (...a: unknown[]) => getEventDescription(...a),
}));

const ALL = [
  'RESULTS610EVENTTRACKHISTACTION',
  'RESULTS610EVENTTRACKHISTACTION/Details',
  'RESULTS610EVENTTRACKHISTACTION/Details314',
  'RESULTS610EVENTTRACKHISTDESCRACTION',
  'RESULTS615EVENTTRACKDETACTION',
  'RESULTS314STDSHISTORYDETAILACTION',
];

const row = (over: Partial<EventHistoryRow> = {}): EventHistoryRow => ({
  amendmentNumber: '2',
  eventDateTime: '2020-01-02 01:30PM',
  userName: 'IDIR\\A',
  event: 'Opening Amended',
  description: 'short',
  descriptionTruncated: false,
  xmlFileName: '',
  emailSentInd: 'No',
  sentTo: '',
  auditEventId: 5,
  stockingEventHistoryId: null,
  ...over,
});

const OPENING_HISTORY = (rows: EventHistoryRow[]): EventHistory => ({
  type: 'O',
  opening: {
    openingId: '42',
    cuttingPermitId: 'CP1',
    timberMark: 'TM1',
    cutBlockId: 'B1',
    forestFileId: 'A12345',
    clientNumber: '00001234',
    location: '00',
    clientName: 'ACME',
  },
  standards: null,
  rows,
});

const Where = () => {
  const l = useLocation();
  return <p data-testid="where">{`${l.pathname}${l.search}`}</p>;
};

function renderAt(url: string, actions: string[] = ALL) {
  const me: MeContextShape = {
    me: null,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  return render(
    <MemoryRouter initialEntries={[url]}>
      <MeContext.Provider value={me}>
        <Routes>
          <Route path="/event-tracking/history/*" element={<EventHistoryRoutes />} />
          <Route path="*" element={<Where />} />
        </Routes>
      </MeContext.Provider>
    </MemoryRouter>,
  );
}

describe('RESULTS610 Event Tracking History', () => {
  beforeEach(() => {
    getEventHistory.mockReset();
    getEventDetail.mockReset();
    getEventDescription.mockReset();
  });

  it('asks for an owner when the query names none', () => {
    renderAt('/event-tracking/history');
    expect(screen.getByRole('heading', { level: 1, name: 'History' })).toBeInTheDocument();
    expect(screen.getByText(NO_OWNER)).toBeInTheDocument();
    expect(getEventHistory).not.toHaveBeenCalled();
  });

  it('renders breadcrumb, title, 6-field summary card with combined Client, and empty state', async () => {
    getEventHistory.mockResolvedValue({
      type: 'O',
      opening: {
        openingId: '42',
        cuttingPermitId: '',
        timberMark: 'TM1',
        cutBlockId: 'B1',
        forestFileId: 'A12345',
        clientNumber: '00001234',
        location: '00',
        clientName: 'ACME',
      },
      standards: null,
      rows: [],
    });

    renderAt('/event-tracking/history?type=O&openingId=42');
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(screen.getByText('No events have been recorded for this opening.')).toBeInTheDocument();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
    expect(screen.queryByText(/^Total events:/)).not.toBeInTheDocument();
    expect(getEventHistory).toHaveBeenCalledWith({ type: 'O', openingId: 42 });

    expect(screen.getByRole('heading', { level: 1, name: 'History' })).toBeInTheDocument();
    const breadcrumb = screen.getByRole('navigation', { name: 'Breadcrumb' });
    expect(within(breadcrumb).getByRole('link', { name: 'Opening search' })).toHaveAttribute(
      'href',
      '/search/openings',
    );
    expect(within(breadcrumb).getByRole('link', { name: 'Opening 42' })).toHaveAttribute(
      'href',
      '/openings/42/inquiry',
    );
    expect(within(breadcrumb).getByText('History')).toBeInTheDocument();

    const summary = screen.getByRole('group', { name: 'Opening' });
    expect(within(summary).getByText('Opening ID')).toBeInTheDocument();
    expect(within(summary).getByText('Licence number')).toBeInTheDocument();
    expect(within(summary).getByText('Cutting permit')).toBeInTheDocument();
    expect(within(summary).getByText('Cut block')).toBeInTheDocument();
    expect(within(summary).getByText('Timber mark')).toBeInTheDocument();
    expect(within(summary).getByText('Client')).toBeInTheDocument();
    expect(within(summary).getByText('00001234 00 — ACME')).toBeInTheDocument();
    expect(within(summary).getByText('A12345')).toBeInTheDocument();
    expect(within(summary).getByText('No value')).toBeInTheDocument();
    expect(within(summary).getByText('—')).toBeInTheDocument();
  });

  it('shows Total events, 8 sentence-case columns, client-side sorting, and FDS pagination', async () => {
    const events = [
      row({
        auditEventId: 101,
        amendmentNumber: '10',
        eventDateTime: '2025-05-02 01:30PM',
        userName: 'IDIR\\Z',
        event: 'Latest',
      }),
      row({
        auditEventId: 102,
        amendmentNumber: '2',
        eventDateTime: '2025-05-02 09:00AM',
        userName: 'IDIR\\A',
        event: 'Morning',
      }),
      ...Array.from({ length: 13 }, (_, i) =>
        row({
          auditEventId: 200 + i,
          amendmentNumber: '1',
          eventDateTime: `2024-01-${String(20 - i).padStart(2, '0')} 10:00AM`,
          userName: 'IDIR\\M',
          event: `Event ${i + 1}`,
        }),
      ),
    ];
    getEventHistory.mockResolvedValue(OPENING_HISTORY(events));

    renderAt('/event-tracking/history?type=O&openingId=42');
    expect(await screen.findByText('Total events: 15')).toBeInTheDocument();
    const table = screen.getByRole('table', { name: 'Events' });
    expect(table).toHaveClass('cds--data-table--sort');

    const headers = within(table).getAllByRole('columnheader');
    expect(
      headers.map((h) =>
        (h.querySelector('.cds--table-header-label')?.textContent ?? h.textContent)?.trim(),
      ),
    ).toEqual([
      'Amend',
      'Event date/time',
      'User',
      'Event',
      'Description',
      'Submission ID',
      'Email sent',
      'Sent to',
    ]);
    expect(headers[1]).toHaveAttribute('aria-sort', 'descending');

    // Default page size is 10 rows + 1 header row = 11 rows.
    expect(within(table).getAllByRole('row')).toHaveLength(11);
    expect(screen.getByText('1–10 of 15 items')).toBeInTheDocument();

    // Sort by Event date/time toggles to ascending (oldest first).
    await userEvent.click(within(table).getByRole('button', { name: /Event date\/time/ }));
    expect(within(table).getAllByRole('columnheader')[1]).toHaveAttribute('aria-sort', 'ascending');
    expect(within(within(table).getAllByRole('row')[1]).getByText('Event 13')).toBeInTheDocument();

    // Sort by Amend numerically (1, 2, 10 — not 1, 10, 2).
    await userEvent.click(within(table).getByRole('button', { name: /Amend/ }));
    await userEvent.click(within(table).getByRole('button', { name: /Amend/ }));
    expect(within(within(table).getAllByRole('row')[1]).getByText('Latest')).toBeInTheDocument();
    expect(within(within(table).getAllByRole('row')[2]).getByText('Morning')).toBeInTheDocument();

    // Next page shows remaining 5 items.
    await userEvent.click(screen.getByRole('button', { name: 'Next page' }));
    expect(within(table).getAllByRole('row')).toHaveLength(6);
    expect(screen.getByText('11–15 of 15 items')).toBeInTheDocument();

    // Changing page size to 20 resets to page 1 and displays all 15 rows.
    const pageSizeBtn = screen.getByRole('combobox', { name: /Items per page/i });
    await userEvent.click(pageSizeBtn);
    const pageSizeMenu = screen.getByRole('listbox', { name: /Items per page/i });
    expect(
      within(pageSizeMenu)
        .getAllByRole('option')
        .map((o) => o.textContent?.trim()),
    ).toEqual(['10', '20', '50', '100']);
    await userEvent.click(within(pageSizeMenu).getByRole('option', { name: '20' }));
    expect(within(table).getAllByRole('row')).toHaveLength(16);
    expect(screen.getByText('1–15 of 15 items')).toBeInTheDocument();
  });

  it('cuts long descriptions and opens the Event Description popup', async () => {
    getEventHistory.mockResolvedValue(
      OPENING_HISTORY([row({ description: 'x'.repeat(50), descriptionTruncated: true })]),
    );
    getEventDescription.mockResolvedValue('the whole description');
    renderAt('/event-tracking/history?type=O&openingId=42');
    expect(await screen.findByText(`${'x'.repeat(50)}...`)).toBeInTheDocument();
    await userEvent.click(screen.getByText('Comments'));
    expect(await screen.findByDisplayValue('the whole description')).toBeInTheDocument();
    expect(getEventDescription).toHaveBeenCalledWith(
      { type: 'O', openingId: 42 },
      expect.objectContaining({ auditEventId: 5 }),
    );
  });

  it('links an audit event to RESULTS615 and a stocking event to RESULTS314', async () => {
    getEventHistory.mockResolvedValue(
      OPENING_HISTORY([
        row({ event: 'Audit', auditEventId: 5 }),
        row({ event: 'Stocking', auditEventId: null, stockingEventHistoryId: 7 }),
      ]),
    );
    const { unmount } = renderAt('/event-tracking/history?type=O&openingId=42');
    await userEvent.click(await screen.findByText('Stocking'));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/stocking-standards/history/7',
      ),
    );
    unmount();

    getEventDetail.mockResolvedValue({
      type: 'O',
      opening: OPENING_HISTORY([]).opening,
      standards: null,
      eventDate: '2020-01-02 01:30PM',
      event: 'Opening Amended',
      amendmentNumber: '2',
      rows: [
        {
          tableName: 'OPENING_GEOMETRY',
          columnName: 'GEOMETRY',
          columnLabel: 'GEOMETRY',
          businessIdentifier: 'Opening Id: 42',
          oldValue: 'Spatial',
          newValue: 'Spatial',
          entryTimestamp: '2020-01-02 01:30PM',
          entryUserid: 'IDIR\\A',
        },
      ],
    } satisfies EventDetail);
    renderAt('/event-tracking/history?type=O&openingId=42');
    await userEvent.click(await screen.findByText('Audit'));
    expect(await screen.findByText('Event Tracking Details')).toBeInTheDocument();
    expect(getEventDetail).toHaveBeenCalledWith({ type: 'O', openingId: 42 }, 5);
    expect(screen.getByText('Opening Id: 42')).toBeInTheDocument();
    expect(screen.getByText('Amendment')).toBeInTheDocument();

    // Back from RESULTS615 returns to RESULTS610.
    await userEvent.click(screen.getAllByRole('button', { name: 'Back' })[0]);
    expect(await screen.findByRole('heading', { level: 1, name: 'History' })).toBeInTheDocument();
  });

  it('disables the event links without the Details actions', async () => {
    getEventHistory.mockResolvedValue(OPENING_HISTORY([row({ event: 'Audit' })]));
    renderAt('/event-tracking/history?type=O&openingId=42', ['RESULTS610EVENTTRACKHISTACTION']);
    await userEvent.click(await screen.findByText('Audit'));
    expect(getEventDetail).not.toHaveBeenCalled();
  });

  it('shows the standards summary card and 7-column table without Amend', async () => {
    getEventHistory.mockResolvedValue({
      type: 'S',
      opening: null,
      standards: { standardsId: '9', standardsName: 'Regime', objective: 'Timber' },
      rows: [row()],
    } satisfies EventHistory);
    renderAt('/event-tracking/history?type=S&standardsId=9');
    expect(await screen.findByText('Regime')).toBeInTheDocument();
    expect(screen.getByText('Timber')).toBeInTheDocument();
    const table = screen.getByRole('table', { name: 'Events' });
    expect(within(table).getAllByRole('columnheader')).toHaveLength(7);
    expect(within(table).queryByText('Amend')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Standards search' })).toHaveAttribute(
      'href',
      '/search/standards',
    );
  });

  it('Back without an in-app page goes to the opening for type O and standards search for type S', async () => {
    getEventHistory.mockResolvedValue(OPENING_HISTORY([]));
    const first = renderAt('/event-tracking/history?type=O&openingId=42');
    await screen.findByText('No records found');
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry'),
    );
    first.unmount();

    getEventHistory.mockResolvedValue({
      type: 'S',
      opening: null,
      standards: { standardsId: '9', standardsName: 'Regime', objective: 'Timber' },
      rows: [],
    } satisfies EventHistory);
    renderAt('/event-tracking/history?type=S&standardsId=9');
    await screen.findByText('No records found');
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/event-tracking/standards'),
    );
  });

  it('RESULTS615 shows the empty state and hides Identifier for standards', async () => {
    getEventDetail.mockResolvedValue({
      type: 'S',
      opening: null,
      standards: { standardsId: '9', standardsName: 'Regime', objective: 'Timber' },
      eventDate: '2020-01-02',
      event: 'Submitted',
      amendmentNumber: '',
      rows: [],
    } satisfies EventDetail);
    renderAt('/event-tracking/history/details?type=S&standardsId=9&eventId=5');
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(getEventDetail).toHaveBeenCalledWith({ type: 'S', standardsId: 9 }, 5);
    expect(screen.queryByText('Objective')).not.toBeInTheDocument();
    expect(screen.queryByText('Amendment')).not.toBeInTheDocument();
  });
});

describe('Inbox Type link', () => {
  const inboxRow = (over: Partial<InboxRow>) => ({ ...over }) as InboxRow;
  it('opens RESULTS610 for the regime on standards rows, else for the opening', () => {
    expect(inboxHistoryPath(inboxRow({ inboxType: 'Standards', standardsId: '9' }))).toBe(
      '/event-tracking/history?type=S&standardsId=9',
    );
    expect(inboxHistoryPath(inboxRow({ inboxType: 'Amendment', openingId: 42 }))).toBe(
      '/event-tracking/history?type=O&openingId=42',
    );
    expect(inboxHistoryPath(inboxRow({ inboxType: 'Amalgamate', openingId: null }))).toBeNull();
  });
});
