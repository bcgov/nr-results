import { apiFetch } from '@/services/apiFetch';

import {
  getEventDescription,
  getEventDetail,
  getEventHistory,
  ownerFromQuery,
} from './eventTrackingApi';

vi.mock('@/services/apiFetch', () => ({
  apiFetch: vi.fn(),
}));

const mockedApiFetch = vi.mocked(apiFetch);

const okJson = (body: unknown) =>
  new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  });

describe('eventTrackingApi paths', () => {
  beforeEach(() => {
    mockedApiFetch.mockReset();
  });

  it('calls /v1/results/event-tracking without double /api prefix for opening and standards endpoints', async () => {
    mockedApiFetch
      .mockResolvedValueOnce(okJson({ type: 'O', opening: null, standards: null, rows: [] }))
      .mockResolvedValueOnce(okJson({ description: 'Full text' }))
      .mockResolvedValueOnce(okJson({ type: 'O', opening: null, standards: null, rows: [] }))
      .mockResolvedValueOnce(okJson({ type: 'S', opening: null, standards: null, rows: [] }))
      .mockResolvedValueOnce(okJson({ description: 'Standards text' }))
      .mockResolvedValueOnce(okJson({ type: 'S', opening: null, standards: null, rows: [] }));

    await getEventHistory({ type: 'O', openingId: 42 });
    await getEventDescription(
      { type: 'O', openingId: 42 },
      { auditEventId: 7, stockingEventHistoryId: null },
    );
    await getEventDetail({ type: 'O', openingId: 42 }, 7);

    await getEventHistory({ type: 'S', standardsId: 9 });
    await getEventDescription(
      { type: 'S', standardsId: 9 },
      { auditEventId: 11, stockingEventHistoryId: null },
    );
    await getEventDetail({ type: 'S', standardsId: 9 }, 11);

    expect(mockedApiFetch.mock.calls.map(([path]) => path)).toEqual([
      '/v1/results/event-tracking/openings/42/events',
      '/v1/results/event-tracking/openings/42/events/description?auditEventId=7',
      '/v1/results/event-tracking/openings/42/events/7',
      '/v1/results/event-tracking/standards/9/events',
      '/v1/results/event-tracking/standards/9/events/description?auditEventId=11',
      '/v1/results/event-tracking/standards/9/events/11',
    ]);
  });

  it('reads ownerFromQuery for both opening and standards regime ids', () => {
    expect(ownerFromQuery(new URLSearchParams('type=O&openingId=42'))).toEqual({
      type: 'O',
      openingId: 42,
    });
    expect(ownerFromQuery(new URLSearchParams('type=O&openingId=-282120000'))).toEqual({
      type: 'O',
      openingId: -282120000,
    });
    expect(ownerFromQuery(new URLSearchParams('type=S&standardsRegimeId=9'))).toEqual({
      type: 'S',
      standardsId: 9,
    });
    expect(ownerFromQuery(new URLSearchParams('type=S&standardsId=-9'))).toBeNull();
    expect(ownerFromQuery(new URLSearchParams('type=S&standardsId=x'))).toBeNull();
    expect(ownerFromQuery(new URLSearchParams('openingId=42'))).toBeNull();
  });
});
