import {
  Button,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@carbon/react';
import { useEffect, useState, type FC } from 'react';

import ReadOnlyField from '@/components/ReadOnlyField';
import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';

import EventHeader from './EventHeader';
import { EventPager, PAGE_SIZE, pageCount } from './EventPager';
import { getEventDetail, historyPath, type EventDetail, type EventOwner } from './eventTrackingApi';
import { useBack } from './useBack';
import './eventTracking.scss';

/**
 * RESULTS615 Event Tracking Details (legacy results615EventTrackDet.jsp, docs/legacy/screens.md
 * "E615"): one audit event's header (Event Date, Event and, for an opening, Amendment) and its
 * audit trail (RESULTS_AUDIT_DETAIL), 50 per page. Column shows the legacy label
 * (results.column.TABLE.COLUMN) or the raw column name; Identifier is shown for openings only.
 * Geometry changes are listed as column GEOMETRY with the value "Spatial" (docs/audit.md).
 */
const EventDetailScreen: FC<{ owner: EventOwner; eventId: number }> = ({ owner, eventId }) => {
  const back = useBack(historyPath(owner));
  const loadKey = `${owner.type === 'O' ? `O|${owner.openingId}` : `S|${owner.standardsId}`}|${eventId}`;
  const [result, setResult] = useState<{
    key: string;
    detail: EventDetail | null;
    failure: Error | null;
  } | null>(null);
  const [paging, setPaging] = useState({ key: '', page: 0 });

  useEffect(() => {
    let live = true;
    getEventDetail(owner, eventId)
      .then((detail) => {
        if (live) setResult({ key: loadKey, detail, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            key: loadKey,
            detail: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [owner, eventId, loadKey]);

  const backButton = (
    <Button size="sm" kind="secondary" onClick={back}>
      Back
    </Button>
  );
  const header = (count: number | null) => (
    <div className="results-section__header">
      <h2 className="results-section__title">Event Tracking Details</h2>
      <div className="results-section__actions">
        {count != null && (
          <span>
            <strong>{count}</strong> rows returned
          </span>
        )}
        {backButton}
      </div>
    </div>
  );

  if (result?.key !== loadKey) return <SkeletonText paragraph lineCount={6} />;
  if (result.failure || !result.detail) {
    return (
      <section className="results-section event-tracking">
        {header(null)}
        <RuleErrorNotification failure={result.failure} />
      </section>
    );
  }

  const { detail } = result;
  const typeO = owner.type === 'O';
  const rows = detail.rows;
  const pages = pageCount(rows.length);
  const page = paging.key === loadKey ? Math.min(paging.page, pages - 1) : 0;
  const shown = rows.map((r, n) => ({ ...r, n })).slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const pager = (
    <EventPager page={page} pages={pages} onPage={(p) => setPaging({ key: loadKey, page: p })} />
  );

  return (
    <section className="results-section event-tracking">
      {header(rows.length > 0 ? rows.length : null)}
      <EventHeader opening={detail.opening} standards={detail.standards} showObjective={false} />
      <div className="results-form-grid" role="group" aria-label="Event">
        <ReadOnlyField label="Event Date" compact>
          {detail.eventDate}
        </ReadOnlyField>
        <ReadOnlyField label="Event" compact>
          {detail.event}
        </ReadOnlyField>
        {typeO && (
          <ReadOnlyField label="Amendment" compact>
            {detail.amendmentNumber}
          </ReadOnlyField>
        )}
      </div>
      {rows.length === 0 ? (
        // Legacy `results.web.error.usr.noRecord` ("No records found.").
        <NoRecords body="No changes were recorded for this event." />
      ) : (
        <>
          {pager}
          <div className="event-tracking__table-wrap">
            <Table size="md" aria-label="Event details">
              <TableHead>
                <TableRow>
                  <TableHeader>Table</TableHeader>
                  <TableHeader>Column</TableHeader>
                  {typeO && <TableHeader>Identifier</TableHeader>}
                  <TableHeader>Old</TableHeader>
                  <TableHeader>New</TableHeader>
                  <TableHeader className="event-tracking__center">Date/Time</TableHeader>
                  <TableHeader>UserID</TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {shown.map((r) => (
                  <TableRow key={r.n}>
                    <TableCell>{r.tableName}</TableCell>
                    <TableCell>{r.columnLabel}</TableCell>
                    {typeO && <TableCell>{r.businessIdentifier}</TableCell>}
                    <TableCell>{r.oldValue}</TableCell>
                    <TableCell>{r.newValue}</TableCell>
                    <TableCell className="event-tracking__center">{r.entryTimestamp}</TableCell>
                    <TableCell>{r.entryUserid}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
          {pager}
        </>
      )}
    </section>
  );
};

export default EventDetailScreen;
