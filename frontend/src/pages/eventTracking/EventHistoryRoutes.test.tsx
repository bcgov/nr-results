import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type MeContextShape } from '@/context/me/MeContext';
import { historyPath as inboxHistoryPath } from '@/pages/inbox/InboxSearchScreen';
import type { InboxRow } from '@/pages/inbox/inboxApi';

import EventHistoryRoutes, { NO_OWNER } from './EventHistoryRoutes';
import type { EventDetail, EventHistory, EventHistoryRow } from './eventTrackingApi';
import type * as EventTrackingApi from './eventTrackingApi';
import { ownerFromQuery } from './eventTrackingApi';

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

  it('reads the owner from the query (standardsRegimeId from 501 too)', () => {
    expect(ownerFromQuery(new URLSearchParams('type=O&openingId=42'))).toEqual({
      type: 'O',
      openingId: 42,
    });
    expect(ownerFromQuery(new URLSearchParams('type=S&standardsRegimeId=9'))).toEqual({
      type: 'S',
      standardsId: 9,
    });
    expect(ownerFromQuery(new URLSearchParams('type=S&standardsId=x'))).toBeNull();
    expect(ownerFromQuery(new URLSearchParams('openingId=42'))).toBeNull();
  });

  it('asks for an owner when the query names none', () => {
    renderAt('/event-tracking/history');
    expect(screen.getByText(NO_OWNER)).toBeInTheDocument();
    expect(getEventHistory).not.toHaveBeenCalled();
  });

  it('shows the opening header and rows, and the empty state when empty', async () => {
    getEventHistory.mockResolvedValue(OPENING_HISTORY([]));
    renderAt('/event-tracking/history?type=O&openingId=42');
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(screen.getByText('No events have been recorded for this opening.')).toBeInTheDocument();
    expect(getEventHistory).toHaveBeenCalledWith({ type: 'O', openingId: 42 });
    expect(screen.getByText('ACME')).toBeInTheDocument();
    expect(screen.getByText('A12345')).toBeInTheDocument();
  });

  it('pages 50 rows with the pager above and below', async () => {
    getEventHistory.mockResolvedValue(
      OPENING_HISTORY(Array.from({ length: 51 }, (_, i) => row({ auditEventId: i + 1 }))),
    );
    renderAt('/event-tracking/history?type=O&openingId=42');
    const table = await screen.findByRole('table', { name: 'Events' });
    expect(within(table).getAllByRole('row')).toHaveLength(51);
    expect(screen.getAllByRole('navigation', { name: 'Result pages' })).toHaveLength(2);
    await userEvent.click(screen.getAllByRole('button', { name: 'Next' })[0]);
    expect(within(table).getAllByRole('row')).toHaveLength(2);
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

    // Back returns to RESULTS610.
    await userEvent.click(screen.getAllByRole('button', { name: 'Back' })[0]);
    expect(await screen.findByText('Event Tracking History')).toBeInTheDocument();
  });

  it('disables the event links without the Details actions', async () => {
    getEventHistory.mockResolvedValue(OPENING_HISTORY([row({ event: 'Audit' })]));
    renderAt('/event-tracking/history?type=O&openingId=42', ['RESULTS610EVENTTRACKHISTACTION']);
    await userEvent.click(await screen.findByText('Audit'));
    expect(getEventDetail).not.toHaveBeenCalled();
  });

  it('shows the standards header without the Amend. column', async () => {
    getEventHistory.mockResolvedValue({
      type: 'S',
      opening: null,
      standards: { standardsId: '9', standardsName: 'Regime', objective: 'Timber' },
      rows: [row()],
    } satisfies EventHistory);
    renderAt('/event-tracking/history?type=S&standardsId=9');
    expect(await screen.findByText('Regime')).toBeInTheDocument();
    expect(screen.getByText('Timber')).toBeInTheDocument();
    expect(screen.queryByText('Amend.')).not.toBeInTheDocument();
  });

  it('Back without an in-app page goes to the opening', async () => {
    getEventHistory.mockResolvedValue(OPENING_HISTORY([]));
    renderAt('/event-tracking/history?type=O&openingId=42');
    await screen.findByText('No records found');
    await userEvent.click(screen.getByRole('button', { name: 'Back' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent('/openings/42/inquiry'),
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
