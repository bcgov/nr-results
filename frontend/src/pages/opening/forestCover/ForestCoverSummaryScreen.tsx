import {
  Button,
  InlineNotification,
  Link as CarbonLink,
  Pagination,
  SkeletonText,
} from '@carbon/react';
import { useCallback, useEffect, useState, type FC } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';

import {
  deleteForestCover,
  getForestCoverSummary,
  type Fc320Row,
  type Fc320Summary,
} from './forestCoverApi';
import {
  A320_DETAILS,
  A320_FC_MAP,
  A320_HISTORY,
  A320_NEW,
  A320_SEE_COMMENTS,
  CONFIRM_DELETE,
  DELETE_SUCCESS,
  PAGE_SIZE,
  detailPath,
  forestCoverPath,
  newPath,
  summaryCommentsPath,
} from './forestCoverNav';
import { A336, forestCoverMapPath } from '@/pages/maps/mapPaths';
import './ForestCover.scss';

type Message = { kind: 'success' | 'info'; text: string };

/** The grid columns of results320ForestCovSumm.jsp, in order. */
const COLUMNS: { key: keyof Fc320Row; header: string; numeric?: boolean; center?: boolean }[] = [
  { key: 'standardsUnitId', header: 'SU' },
  { key: 'silvPolygonNo', header: 'Polygon ID' },
  { key: 'nonMappedAreaId', header: 'Non-Mapped Area' },
  { key: 'layerNo', header: 'Layer' },
  { key: 'silvPolygonArea', header: 'Polygon Area Gross', numeric: true },
  { key: 'silvPolygonNetArea', header: 'Polygon Area Net', numeric: true },
  { key: 'stockingStatus', header: 'Stocking Stat' },
  { key: 'stockingType', header: 'Stocking Type' },
  { key: 'referenceYear', header: 'Reference Year', center: true },
  { key: 'treeSpecies1', header: 'Species Code 1' },
  { key: 'treeSpecies2', header: 'Species Code 2' },
  { key: 'treeSpecies3', header: 'Species Code 3' },
  { key: 'totalStemsPerHa', header: 'Stems/ha Total', numeric: true },
  { key: 'totalWellSpacedStemsPerHa', header: 'Total Well Spaced', numeric: true },
  { key: 'wellSpacedStemsPerHa', header: 'Well Spaced', numeric: true },
  { key: 'freeGrowingStemsPerHa', header: 'Free Growing', numeric: true },
];

const cellClass = (c: { numeric?: boolean; center?: boolean }) =>
  c.numeric ? 'forest-cover__numeric' : c.center ? 'forest-cover__center' : undefined;

/**
 * RESULTS320 Forest Cover Summary (legacy results320ForestCovSumm.jsp, docs/legacy/screens.md
 * "F320"): the forest cover grid with row Details (RESULTS321 on that polygon), the header (Last
 * Action Date, FORCOVER comments link, Forest Cover Map), and the Delete / New / History links,
 * enabled as Results320ForestCovSummForm computed them (server-side).
 */
const SummaryBody: FC<{ openingId: number }> = ({ openingId }) => {
  const { keyCheck, revisionCount, reload } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const location = useLocation();
  const arrived = (location.state as { message?: unknown } | null)?.message;

  const [data, setData] = useState<Fc320Summary | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<Message[]>(
    typeof arrived === 'string' ? [{ kind: 'success', text: arrived }] : [],
  );
  const [page, setPage] = useState(1);
  const [confirming, setConfirming] = useState(false);

  /**
   * Fresh data (legacy handleGet). Legacy "No records found." when empty is the empty state in
   * place of the table.
   */
  const show = useCallback((next: Fc320Summary, done?: Message) => {
    setData(next);
    setPage(1);
    setMessages((prev) => (done ? [done] : prev.filter((p) => p.kind === 'success')));
  }, []);

  useEffect(() => {
    let live = true;
    getForestCoverSummary(openingId)
      .then((d) => {
        if (live) show(d);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [openingId, show]);

  /** fcDelete (System Admin), then the re-read as legacy handleDelete + handleGet. */
  const remove = async () => {
    setFailure(null);
    setMessages([]);
    try {
      await deleteForestCover(openingId, { keyCheck: keyCheck(), revisionCount });
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
      return;
    }
    try {
      const next = await getForestCoverSummary(openingId);
      show(next, { kind: 'success', text: DELETE_SUCCESS });
      // The tombstone's forest cover area and revision count change.
      await reload();
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  const rows = data?.rows ?? [];
  const shown = rows.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);
  const deleteEnabled = !!data?.deleteEnabled;
  const newEnabled = !!data?.newEnabled && can(A320_NEW);
  const historyEnabled = !!data?.historyEnabled && can(A320_HISTORY);

  return (
    <section className="results-section forest-cover">
      <div className="results-section__header">
        <h2 className="results-section__title">Forest Cover Summary</h2>
        <div className="results-section__actions">
          <Button
            size="sm"
            kind="ghost"
            disabled={loading || !deleteEnabled}
            onClick={() => setConfirming(true)}
          >
            Delete Forest Cover
          </Button>
          <Button
            size="sm"
            kind="ghost"
            disabled={loading || !newEnabled}
            onClick={() => navigate(newPath(openingId))}
          >
            New Forest Cover
          </Button>
          <Button
            size="sm"
            kind="ghost"
            disabled={loading || !historyEnabled}
            onClick={() => navigate(`${forestCoverPath(openingId)}/history`)}
          >
            Forest Cover History
          </Button>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {messages.map((m) => (
        <InlineNotification key={m.text} kind={m.kind} lowContrast hideCloseButton title={m.text} />
      ))}

      {loading ? (
        <SkeletonText paragraph lineCount={4} />
      ) : data && rows.length === 0 ? (
        <NoRecords body="No forest cover has been recorded for this opening." />
      ) : (
        data &&
        rows.length > 0 && (
          <>
            <div className="forest-cover__header">
              <ReadOnlyField label="Last Action Date" compact data-testid="last-action-date">
                {data.lastActionDate}
              </ReadOnlyField>
              <ReadOnlyField label="Comments" compact>
                {can(A320_SEE_COMMENTS) ? (
                  <CarbonLink as={Link} to={summaryCommentsPath(openingId)}>
                    {data.commentInd}
                  </CarbonLink>
                ) : (
                  data.commentInd
                )}
              </ReadOnlyField>
              {/* fcMap: RESULTS336 live map of the current forest cover. */}
              <span>
                <Button
                  size="sm"
                  kind="ghost"
                  disabled={!can(A320_FC_MAP) || !can(A336)}
                  onClick={() => navigate(forestCoverMapPath(openingId))}
                >
                  Forest Cover Map
                </Button>
              </span>
              <span>
                <strong>{rows.length}</strong> rows returned
              </span>
            </div>
            <div className="forest-cover__table-wrap">
              <table className="forest-cover__table">
                <thead>
                  <tr>
                    {COLUMNS.map((c) => (
                      <th key={c.key} scope="col" className={cellClass(c)}>
                        {c.header}
                      </th>
                    ))}
                    <th scope="col">
                      <span className="cds--visually-hidden">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {shown.map((r, i) => (
                    <tr
                      key={`${r.forestCoverId}|${r.forestCoverLayerId}|${r.nonMappedAreaId}|${i}`}
                    >
                      {COLUMNS.map((c) => (
                        <td key={c.key} className={cellClass(c)}>
                          {String(r[c.key])}
                        </td>
                      ))}
                      <td>
                        <Button
                          size="sm"
                          kind="ghost"
                          disabled={!can(A320_DETAILS)}
                          onClick={() =>
                            navigate(detailPath(openingId, { forestCoverId: r.forestCoverId }))
                          }
                        >
                          Details
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {rows.length > PAGE_SIZE && (
              <Pagination
                page={page}
                pageSize={PAGE_SIZE}
                pageSizes={[PAGE_SIZE]}
                totalItems={rows.length}
                onChange={({ page: p }) => setPage(p)}
              />
            )}
          </>
        )
      )}

      {confirming && (
        <ConfirmationModal
          open={confirming}
          onClose={() => setConfirming(false)}
          heading="Delete Forest Cover"
          confirmLabel="Delete"
          danger
          onConfirm={async () => {
            setConfirming(false);
            await remove();
          }}
        >
          {CONFIRM_DELETE}
        </ConfirmationModal>
      )}
    </section>
  );
};

const ForestCoverSummaryScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  if (openingId == null) return null;
  // Tab entry / tombstone Go re-read the summary (legacy handleGet).
  return (
    <SummaryBody key={`${openingId}|${tombstone?.keys.openingId ?? ''}`} openingId={openingId} />
  );
};

export default ForestCoverSummaryScreen;
