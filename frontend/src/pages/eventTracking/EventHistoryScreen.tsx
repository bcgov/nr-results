import {
  Button,
  Link,
  Modal,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextArea,
} from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { openingPath } from '@/routes/openingTabs';

import EventHeader from './EventHeader';
import { EventPager, PAGE_SIZE, pageCount } from './EventPager';
import {
  detailPath,
  getEventDescription,
  getEventHistory,
  type EventHistory,
  type EventHistoryRow,
  type EventOwner,
} from './eventTrackingApi';
import { useBack } from './useBack';
import './eventTracking.scss';

/** RESULTS610 actions (webade-action-grants.csv). */
export const A610 = 'RESULTS610EVENTTRACKHISTACTION';
export const A610_DETAILS = `${A610}/Details`;
export const A610_DETAILS_314 = `${A610}/Details314`;
export const A610_DESCRIPTION = 'RESULTS610EVENTTRACKHISTDESCRACTION';
export const A615 = 'RESULTS615EVENTTRACKDETACTION';
export const A314 = 'RESULTS314STDSHISTORYDETAILACTION';

/** Where Back goes when there is no in-app page to return to. */
export const fallbackBack = (owner: EventOwner) =>
  owner.type === 'O' ? openingPath(owner.openingId) : '/event-tracking/standards';

/**
 * The RESULTS610 Event Description popup (results610EventTrackHistDescr.jsp): the full text in a
 * read-only 50x24 text area, and Close.
 */
const DescriptionModal: FC<{
  owner: EventOwner;
  row: EventHistoryRow | null;
  onClose: () => void;
}> = ({ owner, row, onClose }) => {
  const [text, setText] = useState<{
    row: EventHistoryRow;
    text: string | null;
    failure: Error | null;
  } | null>(null);

  useEffect(() => {
    if (!row) return;
    let live = true;
    getEventDescription(owner, row)
      .then((t) => {
        if (live) setText({ row, text: t, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setText({ row, text: null, failure: e instanceof Error ? e : new Error(String(e)) });
      });
    return () => {
      live = false;
    };
  }, [owner, row]);

  const current = text && text.row === row ? text : null;
  return (
    <Modal
      open={row != null}
      passiveModal
      modalHeading="Event Description"
      onRequestClose={onClose}
      size="sm"
      className="results-dialog"
    >
      {row != null && current == null && <SkeletonText paragraph lineCount={4} />}
      {current?.failure && <RuleErrorNotification failure={current.failure} inline />}
      {current?.text != null && (
        <TextArea
          id="evt610-description"
          labelText="Description"
          hideLabel
          readOnly
          rows={24}
          cols={50}
          value={current.text}
        />
      )}
      <div className="results-dialog__actions">
        <Button kind="primary" onClick={onClose}>
          Close
        </Button>
      </div>
    </Modal>
  );
};

/**
 * RESULTS610 Event Tracking History (legacy results610EventTrackHist.jsp, docs/legacy/screens.md
 * "E610"): the opening's (type O) or standards regime's (type S) events, newest first, 50 per page
 * with the pager above and below. The Event link opens RESULTS314 for a stocking event history row
 * (Details314), else RESULTS615 (Details). Descriptions over 50 characters show their start, "..."
 * and a Comments link to the Event Description popup. Back returns to the caller.
 */
const EventHistoryScreen: FC<{ owner: EventOwner }> = ({ owner }) => {
  const { can } = useMe();
  const navigate = useNavigate();
  const back = useBack(fallbackBack(owner));
  const loadKey = owner.type === 'O' ? `O|${owner.openingId}` : `S|${owner.standardsId}`;
  const [result, setResult] = useState<{
    key: string;
    history: EventHistory | null;
    failure: Error | null;
  } | null>(null);
  const [paging, setPaging] = useState({ key: '', page: 0 });
  const [popup, setPopup] = useState<EventHistoryRow | null>(null);

  useEffect(() => {
    let live = true;
    getEventHistory(owner)
      .then((history) => {
        if (live) setResult({ key: loadKey, history, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            key: loadKey,
            history: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [owner, loadKey]);

  const backButton = (
    <Button size="sm" kind="secondary" onClick={back}>
      Back
    </Button>
  );

  const header = (count: number | null) => (
    <div className="results-section__header">
      <h2 className="results-section__title">Event Tracking History</h2>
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
  if (result.failure || !result.history) {
    return (
      <section className="results-section event-tracking">
        {header(null)}
        <RuleErrorNotification failure={result.failure} />
      </section>
    );
  }

  const { history } = result;
  const rows = history.rows;
  const pages = pageCount(rows.length);
  const page = paging.key === loadKey ? Math.min(paging.page, pages - 1) : 0;
  const shown = rows.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const typeO = owner.type === 'O';
  const pager = (
    <EventPager page={page} pages={pages} onPage={(p) => setPaging({ key: loadKey, page: p })} />
  );

  const eventLink = (r: EventHistoryRow) => {
    if (r.stockingEventHistoryId != null && owner.type === 'O') {
      const sehId = r.stockingEventHistoryId;
      const enabled = can(A610_DETAILS_314) && can(A314);
      return (
        <Link
          href="#"
          disabled={!enabled}
          onClick={(e) => {
            e.preventDefault();
            if (enabled)
              navigate(`${openingPath(owner.openingId, 'stocking-standards')}/history/${sehId}`);
          }}
        >
          {r.event}
        </Link>
      );
    }
    const eventId = r.auditEventId;
    const enabled = eventId != null && can(A610_DETAILS) && can(A615);
    return (
      <Link
        href="#"
        disabled={!enabled}
        onClick={(e) => {
          e.preventDefault();
          if (enabled) navigate(detailPath(owner, eventId));
        }}
      >
        {r.event}
      </Link>
    );
  };

  return (
    <section className="results-section event-tracking">
      {header(rows.length > 0 ? rows.length : null)}
      <EventHeader opening={history.opening} standards={history.standards} />
      {rows.length === 0 ? (
        // Legacy `results.web.error.usr.noRecord` ("No records found.").
        <NoRecords
          body={
            typeO
              ? 'No events have been recorded for this opening.'
              : 'No events have been recorded for this standards regime.'
          }
        />
      ) : (
        <>
          {pager}
          <div className="event-tracking__table-wrap">
            <Table size="md" aria-label="Events">
              <TableHead>
                <TableRow>
                  {typeO && <TableHeader>Amend.</TableHeader>}
                  <TableHeader>Event Date/Time</TableHeader>
                  <TableHeader>User</TableHeader>
                  <TableHeader>Event</TableHeader>
                  <TableHeader>Description</TableHeader>
                  <TableHeader>Submission ID</TableHeader>
                  <TableHeader>
                    Email Sent
                    <br />
                    Indicator
                  </TableHeader>
                  <TableHeader>Sent To</TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {shown.map((r) => (
                  <TableRow key={`${r.auditEventId ?? ''}-${r.stockingEventHistoryId ?? ''}`}>
                    {typeO && (
                      <TableCell className="event-tracking__center">{r.amendmentNumber}</TableCell>
                    )}
                    <TableCell className="event-tracking__center">{r.eventDateTime}</TableCell>
                    <TableCell>{r.userName}</TableCell>
                    <TableCell>{eventLink(r)}</TableCell>
                    <TableCell>
                      {r.descriptionTruncated ? (
                        <>
                          {r.description}...{' '}
                          <Link
                            href="#"
                            disabled={!can(A610_DESCRIPTION)}
                            onClick={(e) => {
                              e.preventDefault();
                              if (can(A610_DESCRIPTION)) setPopup(r);
                            }}
                          >
                            Comments
                          </Link>
                        </>
                      ) : (
                        r.description
                      )}
                    </TableCell>
                    <TableCell>{r.xmlFileName}</TableCell>
                    <TableCell className="event-tracking__center">{r.emailSentInd}</TableCell>
                    <TableCell>{r.sentTo}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
          {pager}
        </>
      )}
      <DescriptionModal owner={owner} row={popup} onClose={() => setPopup(null)} />
    </section>
  );
};

export default EventHistoryScreen;
