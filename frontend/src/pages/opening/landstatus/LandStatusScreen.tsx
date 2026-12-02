import { Button, SkeletonText } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';

import {
  forestCoverDetailPath,
  getLandStatus,
  type LandStatus,
  type LandStatusRow,
} from './landStatusApi';
import './LandStatusScreen.scss';

/** Legacy FCDetail button action. */
export const FC_DETAIL_ACTION = 'RESULTS330LANDSTATUSACTION/FCDetail';

const INDICATORS = [
  ['postHarvestInd', 'All post-harvest obligations declared met on the opening?'],
  ['regenInd', 'All regeneration obligations declared met on the opening?'],
  ['freeGrowInd', 'All free-growing obligations declared met on the opening?'],
] as const;

type Cell = readonly [label: string, field: keyof LandStatusRow];

/** The four area groups of the legacy grid, column by column. */
const GROUPS: readonly { title: string; cells: readonly Cell[]; total: keyof LandStatusRow }[] = [
  {
    title: 'NP (ha)',
    cells: [
      ['UNN', 'npUnnArea'],
      ['NAT', 'npNatArea'],
      ['FOR', 'npForArea'],
    ],
    total: 'totalNp',
  },
  {
    title: 'NSR (ha)',
    cells: [
      ['NPL', 'nsrNplArea'],
      ['PL', 'nsrPlArea'],
      ['NAT', 'nsrNatArea'],
    ],
    total: 'totalNsr',
  },
  {
    title: 'IMM (ha)',
    cells: [
      ['ART', 'srArtArea'],
      ['NAT', 'srNatArea'],
    ],
    total: 'totalImm',
  },
  {
    title: 'Other (ha)',
    cells: [
      ['MAT', 'matArea'],
      ['NC BR', 'ncBrArea'],
    ],
    total: 'totalOther',
  },
];

const FragmentCells: FC<{ label: string; value: string; testId?: string }> = ({
  label,
  value,
  testId,
}) => (
  <>
    <th scope="row" className="land-status__label">
      {label}
    </th>
    <td className="land-status__value" data-testid={testId}>
      {value}
    </td>
  </>
);

/** One land-status record (legacy pager item). */
const LandStatusRecord: FC<{
  row: LandStatusRow;
  onDetails?: () => void;
}> = ({ row, onDetails }) => (
  <section
    className="results-section land-status__record"
    aria-label={`Status date ${row.openingLandStatusDate}`}
  >
    <ReadOnlyField label="Status Date" compact data-testid="status-date">
      {row.openingLandStatusDate}
    </ReadOnlyField>
    <div className="land-status__grid-wrap">
      <table className="land-status__grid">
        <thead>
          <tr>
            {GROUPS.map((g) => (
              <th key={g.title} colSpan={2} scope="colgroup">
                {g.title}
              </th>
            ))}
            <th colSpan={2} aria-hidden="true" />
          </tr>
        </thead>
        <tbody>
          {[0, 1, 2].map((i) => (
            <tr key={i}>
              {GROUPS.map((g) => {
                const cell = g.cells[i];
                return cell ? (
                  <FragmentCells key={g.title} label={cell[0]} value={row[cell[1]]} />
                ) : (
                  <FragmentCells key={g.title} label="" value="" />
                );
              })}
              <td colSpan={2} />
            </tr>
          ))}
          <tr className="land-status__totals">
            {GROUPS.map((g, gi) => (
              <FragmentCells
                key={g.title}
                label={gi === 0 ? '' : '+'}
                value={row[g.total]}
                testId={g.total}
              />
            ))}
            <td className="land-status__op">=</td>
            <td className="land-status__grand" data-testid="grandTotal">
              {row.grandTotal}
            </td>
          </tr>
          <tr>
            <FragmentCells label="FG (ha)" value={row.fgNormArea} testId="fgNormArea" />
            <td colSpan={8} />
          </tr>
        </tbody>
      </table>
    </div>
    <div className="results-form-actions">
      <Button size="sm" kind="secondary" disabled={!onDetails} onClick={onDetails}>
        Forest Cover Details
      </Button>
    </div>
  </section>
);

/** Legacy pg:index: "[Prev] 1 2 ... [Next]", one record per page. */
const Pager: FC<{ count: number; index: number; onChange: (page: number) => void }> = ({
  count,
  index,
  onChange,
}) => (
  <nav className="land-status__pager" aria-label="Land status records">
    {index > 0 && (
      <Button size="sm" kind="ghost" onClick={() => onChange(index - 1)}>
        Prev
      </Button>
    )}
    {Array.from({ length: count }, (_, i) => (
      <Button
        key={i}
        size="sm"
        kind={i === index ? 'primary' : 'ghost'}
        aria-label={`Page ${i + 1}`}
        aria-current={i === index ? 'page' : undefined}
        onClick={() => onChange(i)}
      >
        {i + 1}
      </Button>
    ))}
    {index < count - 1 && (
      <Button size="sm" kind="ghost" onClick={() => onChange(index + 1)}>
        Next
      </Button>
    )}
  </nav>
);

/**
 * RESULTS330 Land Status (legacy results330LandStatus.jsp): read-only. The
 * three "all obligations declared met" indicators, then the opening's land
 * status history one record per page, newest first, each with a "Forest Cover
 * Details" button (RESULTS321 at that date).
 */
const LandStatusScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  const { can } = useMe();
  const navigate = useNavigate();
  const loadedId = tombstone?.keys.openingId;

  // The response for one load key (opening id + loaded tombstone): while the key differs, it is loading.
  const loadKey = `${openingId ?? ''}|${loadedId ?? ''}`;
  const [result, setResult] = useState<{
    key: string;
    data: LandStatus | null;
    failure: Error | null;
  } | null>(null);
  const [paging, setPaging] = useState<{ key: string; page: number }>({ key: '', page: 0 });

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    // Reload when the shown opening changes (tab entry or tombstone Go).
    getLandStatus(openingId)
      .then((data) => {
        if (live) setResult({ key: loadKey, data, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            key: loadKey,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [openingId, loadKey]);

  const loading = openingId != null && result?.key !== loadKey;
  const data = loading ? null : (result?.data ?? null);
  const failure = loading ? null : (result?.failure ?? null);
  const page = paging.key === loadKey ? paging.page : 0;
  const setPage = (p: number) => setPaging({ key: loadKey, page: p });

  const rows = data?.rows ?? [];
  const index = Math.min(page, Math.max(rows.length - 1, 0));
  const row = rows[index];
  const canDetails = can(FC_DETAIL_ACTION) && openingId != null;

  let body;
  if (loading) body = <SkeletonText paragraph lineCount={6} />;
  else if (failure) body = <RuleErrorNotification failure={failure} />;
  else if (!data) body = null;
  else if (!row)
    // Legacy `results.web.error.usr.noRecord` ("No records found.") when the opening has no rows.
    body = <NoRecords body="No land status has been recorded for this opening." />;
  else
    body = (
      <>
        <div className="results-form-grid">
          {INDICATORS.map(([field, label]) => (
            <ReadOnlyField key={field} label={label} compact data-testid={field}>
              {data[field]}
            </ReadOnlyField>
          ))}
        </div>
        <LandStatusRecord
          row={row}
          onDetails={
            canDetails
              ? () => navigate(forestCoverDetailPath(openingId, index, row.openingLandStatusDate))
              : undefined
          }
        />
      </>
    );

  return (
    <section className="results-section land-status">
      <div className="results-section__header">
        <h2 className="results-section__title">Land Status</h2>
        {row && (
          <div className="results-section__actions">
            <span>
              <strong>{rows.length}</strong> rows returned
            </span>
            {rows.length > 1 && <Pager count={rows.length} index={index} onChange={setPage} />}
          </div>
        )}
      </div>
      {body}
    </section>
  );
};

export default LandStatusScreen;
