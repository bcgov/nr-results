import {
  Button,
  InlineNotification,
  Link as CarbonLink,
  Pagination,
  Select,
  SelectItem,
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
import { A337, activityMapPath } from '@/pages/maps/mapPaths';

import {
  deleteActivity,
  getActivities,
  type ActivityList,
  type ActivityRow,
  type ActivitySort,
} from './activitiesApi';
import {
  A315_SEE_COMMENTS,
  A315_SEE_TRIAL_COMMENTS,
  CONFIRM_REMOVE,
  DELETE_SUCCESS,
  PAGE_SIZE,
  activityButtons,
  detailsPath,
  filterRows,
  type StatusFilter,
} from './activityButtons';
import './Activities.scss';

type Message = { kind: 'success' | 'info'; text: string };

/** Where Copy Regime goes: the RESULTS530/531 copy mode for this opening. */
export const copyRegimePath = (openingId: number) =>
  `/admin/treatment-regimes?copyToOpening=${encodeURIComponent(String(openingId))}`;

const COLUMNS: { key: keyof ActivityRow; header: string; numeric?: boolean }[] = [
  { key: 'resultsInd', header: 'Rslt' },
  { key: 'activityTreatmentUnitId', header: 'ATU ID', numeric: true },
  { key: 'silvBaseCode', header: 'Base' },
  { key: 'silvTechniqueCode', header: 'Tech' },
  { key: 'silvMethodCode', header: 'Method' },
  { key: 'silvObjective', header: 'Objective' },
  { key: 'atuStartDate', header: 'Start Date' },
  { key: 'completionDate', header: 'Completion Date' },
  { key: 'treatmentAmount', header: 'Area', numeric: true },
  { key: 'silvFundSrceCode', header: 'Fund' },
  { key: 'projectId', header: 'Project Id' },
];

/**
 * RESULTS315 Activities (legacy results315Activities.jsp): the opening's activity treatment units with the
 * server sort order, the client-only Activity Status filter, the trial comment link, row Details / Delete and
 * Copy Regime / Add Activity / Add Disturbance (enabled as Results315ActivitiesForm did).
 */
const ActivitiesBody: FC<{ openingId: number }> = ({ openingId }) => {
  const { tombstone, saveEnabled, keyCheck } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const location = useLocation();
  const arrived = (location.state as { message?: string } | null)?.message;

  const [sort, setSort] = useState<ActivitySort>('COMPLETION_DATE');
  const [filter, setFilter] = useState<StatusFilter>('BOTH');
  const [data, setData] = useState<ActivityList | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<Message[]>(
    arrived ? [{ kind: 'success', text: arrived }] : [],
  );
  const [page, setPage] = useState(1);
  const [toDelete, setToDelete] = useState<ActivityRow | null>(null);

  /**
   * Fresh data (legacy handleGet / handleSort). Legacy "No records found." when empty is the empty
   * state in place of the table.
   */
  const show = useCallback((next: ActivityList, done?: Message) => {
    setData(next);
    setSort(next.sortOrder);
    setPage(1);
    setMessages((prev) => (done ? [done] : prev.filter((p) => p.kind === 'success')));
  }, []);

  useEffect(() => {
    let live = true;
    getActivities(openingId, sort)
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
  }, [openingId, sort, show]);

  const buttons = activityButtons(tombstone?.openingStatusCode, tombstone != null, saveEnabled);
  const rows = filterRows(data?.rows ?? [], filter);
  const shown = rows.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);
  const base = `/openings/${openingId}/activities`;

  const remove = async (row: ActivityRow) => {
    setFailure(null);
    setMessages([]);
    try {
      const next = await deleteActivity(openingId, row.activityTreatmentUnitId, {
        keyCheck: keyCheck(),
        revisionCount: row.revisionCount,
      });
      show(next, { kind: 'success', text: DELETE_SUCCESS });
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  return (
    <section className="results-section activities">
      <div className="results-section__header">
        <h2 className="results-section__title">Activities</h2>
      </div>

      <RuleErrorNotification failure={failure} />
      {messages.map((m) => (
        <InlineNotification key={m.text} kind={m.kind} lowContrast hideCloseButton title={m.text} />
      ))}

      <div className="results-form-grid">
        <Select
          id="act-sort"
          labelText="Sort Order"
          value={sort}
          onChange={(e) => {
            setFailure(null);
            setLoading(true);
            setSort(e.target.value as ActivitySort);
          }}
        >
          <SelectItem value="COMPLETION_DATE" text="COMPLETION DATE OF COMPLETED ACTIVITIES" />
          <SelectItem value="DISTURBANCE_DATE" text="DISTURBANCE START DATE" />
        </Select>
        <Select
          id="act-status"
          labelText="Activity Status"
          value={filter}
          onChange={(e) => {
            setFilter(e.target.value as StatusFilter);
            setPage(1);
          }}
        >
          <SelectItem value="BOTH" text="<BOTH>" />
          <SelectItem value="COMPLETE" text="COMPLETE" />
          <SelectItem value="PLANNED" text="PLANNED" />
        </Select>
      </div>

      {loading ? (
        <SkeletonText paragraph lineCount={4} />
      ) : data && data.rows.length === 0 ? (
        <NoRecords body="This opening has no activities or disturbances yet." />
      ) : (
        data &&
        data.rows.length > 0 && (
          <>
            <div className="activities__summary">
              <span>
                <strong>{data.rows.length}</strong> rows returned
              </span>
              <ReadOnlyField label="Trial Comment" compact>
                {can(A315_SEE_TRIAL_COMMENTS) ? (
                  <CarbonLink as={Link} to={`${base}/comments/trial/list?type=SXTRIAL`}>
                    {data.trialComment}
                  </CarbonLink>
                ) : (
                  data.trialComment
                )}
              </ReadOnlyField>
            </div>
            {rows.length === 0 ? (
              <NoRecords compact body="No activities match the selected status." />
            ) : (
              <div className="activities__table-wrap">
                <table className="activities__table">
                  <thead>
                    <tr>
                      {COLUMNS.map((c) => (
                        <th
                          key={c.key}
                          scope="col"
                          className={c.numeric ? 'activities__numeric' : undefined}
                        >
                          {c.header}
                        </th>
                      ))}
                      <th scope="col">Cmt</th>
                      <th scope="col">Map</th>
                      <th scope="col">
                        <span className="cds--visually-hidden">Actions</span>
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {shown.map((r) => (
                      <tr key={r.activityTreatmentUnitId}>
                        {COLUMNS.map((c) => (
                          <td key={c.key} className={c.numeric ? 'activities__numeric' : undefined}>
                            {String(r[c.key])}
                          </td>
                        ))}
                        <td>
                          {can(A315_SEE_COMMENTS) ? (
                            <CarbonLink
                              as={Link}
                              to={`${base}/comments/${r.activityTreatmentUnitId}`}
                            >
                              {r.cmt}
                            </CarbonLink>
                          ) : (
                            r.cmt
                          )}
                        </td>
                        {/* Map: "Y" links to the RESULTS337 live activity map. */}
                        <td>
                          {r.map === 'Y' && can(A337) ? (
                            <CarbonLink
                              as={Link}
                              to={activityMapPath(openingId, r.activityTreatmentUnitId)}
                            >
                              {r.map}
                            </CarbonLink>
                          ) : (
                            r.map
                          )}
                        </td>
                        <td className="activities__row-actions">
                          <Button
                            size="sm"
                            kind="ghost"
                            disabled={!buttons.details}
                            onClick={() => navigate(detailsPath(openingId, r))}
                          >
                            Details
                          </Button>
                          {buttons.showDelete && (
                            <Button
                              size="sm"
                              kind="ghost"
                              disabled={!buttons.delete}
                              onClick={() => setToDelete(r)}
                            >
                              Delete
                            </Button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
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

      <div className="results-form-actions">
        <Button
          kind="secondary"
          disabled={!buttons.copyRegime}
          onClick={() => navigate(copyRegimePath(openingId))}
        >
          Copy Regime
        </Button>
        <Button
          kind="secondary"
          disabled={!buttons.addActivity}
          onClick={() => navigate(`${base}/activity/new`)}
        >
          Add Activity
        </Button>
        <Button
          kind="secondary"
          disabled={!buttons.addDisturbance}
          onClick={() => navigate(`${base}/disturbance/new`)}
        >
          Add Disturbance
        </Button>
      </div>

      {toDelete != null && (
        <ConfirmationModal
          open={toDelete != null}
          onClose={() => setToDelete(null)}
          heading="Delete activity"
          confirmLabel="Delete"
          danger
          onConfirm={async () => {
            const row = toDelete;
            setToDelete(null);
            if (row) await remove(row);
          }}
        >
          {CONFIRM_REMOVE}
        </ConfirmationModal>
      )}
    </section>
  );
};

const ActivitiesScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  if (openingId == null) return null;
  // Tab entry / tombstone Go re-read the list with the default sort and filter (legacy handleGet).
  return (
    <ActivitiesBody key={`${openingId}|${tombstone?.keys.openingId ?? ''}`} openingId={openingId} />
  );
};

export default ActivitiesScreen;
