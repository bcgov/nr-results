import { Button, Link as CarbonLink, SkeletonText } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';

import { getForestCoverHistory, type Fc329Row } from './forestCoverApi';
import { A329_DETAILS, A329_MAP, forestCoverPath, historyDetailPath } from './forestCoverNav';
import { A336, forestCoverMapPath } from '@/pages/maps/mapPaths';
import './ForestCover.scss';

/**
 * RESULTS329 Forest Cover History (legacy results329ForestCoverHist.jsp, docs/legacy/screens.md
 * "F329"): one row per land status snapshot, newest first. Details opens RESULTS321 (row 0 the
 * current forest cover, any other the archived one of its date) when the snapshot has forest
 * cover ("No Details Available" otherwise). Map opens the RESULTS336 live map of the snapshot's
 * forest cover (legacy linked only rows with a rendered image).
 */
const HistoryBody: FC<{ openingId: number }> = ({ openingId }) => {
  const { can } = useMe();
  const navigate = useNavigate();
  const [rows, setRows] = useState<Fc329Row[] | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);

  useEffect(() => {
    let live = true;
    getForestCoverHistory(openingId)
      .then((r) => {
        if (live) setRows(r);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      });
    return () => {
      live = false;
    };
  }, [openingId]);

  return (
    <section className="results-section forest-cover">
      <div className="results-section__header">
        <h2 className="results-section__title">Forest Cover History</h2>
        <div className="results-section__actions">
          <Button size="sm" kind="ghost" onClick={() => navigate(forestCoverPath(openingId))}>
            Back
          </Button>
        </div>
      </div>
      <RuleErrorNotification failure={failure} />
      {rows == null && !failure && <SkeletonText paragraph lineCount={4} />}
      {rows != null && rows.length === 0 && (
        <NoRecords body="No forest cover history has been recorded for this opening." />
      )}
      {rows != null && rows.length > 0 && (
        <>
          <p>
            <strong>{rows.length}</strong> rows returned
          </p>
          <div className="forest-cover__table-wrap">
            <table className="forest-cover__table">
              <thead>
                <tr>
                  <th scope="col" className="forest-cover__center">
                    Date
                  </th>
                  <th scope="col" className="forest-cover__numeric">
                    NP (ha)
                  </th>
                  <th scope="col" className="forest-cover__numeric">
                    NSR (ha)
                  </th>
                  <th scope="col" className="forest-cover__numeric">
                    IMM (ha)
                  </th>
                  <th scope="col" className="forest-cover__numeric">
                    Other (ha)
                  </th>
                  <th scope="col" className="forest-cover__center">
                    Total
                  </th>
                  <th scope="col" className="forest-cover__center">
                    Map
                  </th>
                  <th scope="col">
                    <span className="cds--visually-hidden">Details</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r, i) => (
                  <tr key={`${r.fcDate}|${i}`}>
                    <td className="forest-cover__center">{r.fcDate}</td>
                    <td className="forest-cover__numeric">{r.np} +</td>
                    <td className="forest-cover__numeric">{r.nsr} +</td>
                    <td className="forest-cover__numeric">{r.imm} +</td>
                    <td className="forest-cover__numeric">{r.other}</td>
                    <td className="forest-cover__center">= {r.total}</td>
                    {/* Map: RESULTS336 live map of the snapshot's forest cover (row 0 the
                        current one), offered wherever the snapshot has forest cover. */}
                    <td className="forest-cover__center">
                      {r.history !== '' && can(A329_MAP) && can(A336) ? (
                        <CarbonLink
                          as={Link}
                          to={forestCoverMapPath(openingId, i === 0 ? null : r.landStatusDate)}
                        >
                          Yes
                        </CarbonLink>
                      ) : r.history !== '' ? (
                        'Yes'
                      ) : (
                        'No'
                      )}
                    </td>
                    <td className="forest-cover__center">
                      {r.history === '' ? (
                        'No Details Available'
                      ) : can(A329_DETAILS) ? (
                        <CarbonLink
                          as={Link}
                          to={historyDetailPath(openingId, i, r.landStatusDate)}
                        >
                          Details
                        </CarbonLink>
                      ) : (
                        'Details'
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </section>
  );
};

const ForestCoverHistoryScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  if (openingId == null) return null;
  return (
    <HistoryBody key={`${openingId}|${tombstone?.keys.openingId ?? ''}`} openingId={openingId} />
  );
};

export default ForestCoverHistoryScreen;
