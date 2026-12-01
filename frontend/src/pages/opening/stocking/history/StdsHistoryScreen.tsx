import { Button, SkeletonText } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';

import { A313_DETAILS } from '../stockingButtons';
import { getStdsHistory, type StdsHistory313Row } from './historyApi';
import '../StockingStandards.scss';

/** Legacy pg:pager maxPageItems. */
export const PAGE_SIZE = 50;

/**
 * RESULTS313 Stocking Standards History (legacy results313StdsHistory.jsp, docs/legacy/screens.md
 * "S313"): the opening's stocking standard events (STOCKING_EVENT_HISTORY snapshots), newest first,
 * 50 per page; Details opens RESULTS314 for the event.
 */
const StdsHistoryScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const loadKey = `${openingId ?? ''}|${tombstone?.keys.openingId ?? ''}`;
  const [result, setResult] = useState<{
    key: string;
    rows: StdsHistory313Row[] | null;
    failure: Error | null;
  } | null>(null);
  const [paging, setPaging] = useState({ key: '', page: 0 });

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    getStdsHistory(openingId)
      .then((rows) => {
        if (live) setResult({ key: loadKey, rows, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            key: loadKey,
            rows: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [openingId, loadKey]);

  const loading = openingId != null && result?.key !== loadKey;
  if (loading) return <SkeletonText paragraph lineCount={6} />;
  if (result?.failure) return <RuleErrorNotification failure={result.failure} />;
  const rows = result?.rows ?? [];
  const pages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE));
  const page = paging.key === loadKey ? Math.min(paging.page, pages - 1) : 0;
  const shown = rows.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const canDetails = can(A313_DETAILS);

  const pager = (
    <nav className="stds-history__pager" aria-label="Result pages">
      Result Pages:{' '}
      {page > 0 && (
        <Button size="sm" kind="ghost" onClick={() => setPaging({ key: loadKey, page: page - 1 })}>
          Prev
        </Button>
      )}
      {Array.from({ length: pages }, (_, i) => (
        <Button
          key={i}
          size="sm"
          kind={i === page ? 'primary' : 'ghost'}
          aria-current={i === page ? 'page' : undefined}
          onClick={() => setPaging({ key: loadKey, page: i })}
        >
          {i + 1}
        </Button>
      ))}
      {page < pages - 1 && (
        <Button size="sm" kind="ghost" onClick={() => setPaging({ key: loadKey, page: page + 1 })}>
          Next
        </Button>
      )}
    </nav>
  );

  return (
    <section className="results-section stds-history">
      <div className="results-section__header">
        <h2 className="results-section__title">Stocking Standards History</h2>
        <Button
          size="sm"
          kind="secondary"
          onClick={() => navigate(`/openings/${openingId}/stocking-standards`)}
        >
          Back
        </Button>
      </div>
      {rows.length === 0 ? (
        // Legacy `results.web.error.usr.noRecord` ("No records found.").
        <NoRecords body="No stocking standard events have been recorded for this opening." />
      ) : (
        <>
          <p>
            <strong>{rows.length}</strong> rows returned
          </p>
          {pager}
          <table className="stds-history__table" aria-label="Stocking standard events">
            <thead>
              <tr>
                <th rowSpan={2}>Amend #</th>
                <th rowSpan={2}>Event Date/Time</th>
                <th rowSpan={2}>Action</th>
                <th rowSpan={2}># SUs</th>
                <th rowSpan={2}>Total NAR</th>
                <th rowSpan={2}>ESF Submission Id</th>
                <th colSpan={2}>User Id</th>
                <th rowSpan={2}>Approved Date</th>
                <th rowSpan={2} aria-label="Details" />
              </tr>
              <tr>
                <th>Submitted By</th>
                <th>Approved By</th>
              </tr>
            </thead>
            <tbody>
              {shown.map((r) => (
                <tr key={r.stockingEventHistoryId}>
                  <td className="num">{r.amendmentNumber}</td>
                  <td>{r.amendEventTimestamp}</td>
                  <td>{r.actionDescription}</td>
                  <td className="num">{r.suCount}</td>
                  <td className="num">{r.totalNar}</td>
                  <td>{r.esfSubmissionId}</td>
                  <td>{r.submittedBy}</td>
                  <td>{r.approvedBy}</td>
                  <td>{r.approveDate}</td>
                  <td>
                    <Button
                      size="sm"
                      kind="ghost"
                      disabled={!canDetails}
                      onClick={() =>
                        navigate(
                          `/openings/${openingId}/stocking-standards/history/${r.stockingEventHistoryId}`,
                        )
                      }
                    >
                      Details
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {pager}
        </>
      )}
    </section>
  );
};

export default StdsHistoryScreen;
