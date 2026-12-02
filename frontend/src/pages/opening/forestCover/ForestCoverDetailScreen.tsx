import { Button, InlineNotification, Link as CarbonLink, SkeletonText } from '@carbon/react';
import { useEffect, useState, type FC, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';

import {
  getForestCoverDetail,
  type Fc321Detail,
  type Fc321Layer,
  type Fc321Query,
} from './forestCoverApi';
import {
  A321_EDIT,
  A321_SEE_COMMENTS,
  RESULT_SET_CHANGED,
  editPath,
  forestCoverPath,
  polygonCommentsPath,
} from './forestCoverNav';
import './ForestCover.scss';

const Field: FC<{ label: string; children: ReactNode; testId?: string }> = ({
  label,
  children,
  testId,
}) => (
  <ReadOnlyField label={label} compact data-testid={testId}>
    {children}
  </ReadOnlyField>
);

/** Legacy pg:vcrNavigator: "n of m" with |< < > >|, one polygon per page. */
const Vcr: FC<{ index: number; count: number; onMove: (i: number) => void }> = ({
  index,
  count,
  onMove,
}) => (
  <nav className="forest-cover__pager" aria-label="Polygons">
    <span data-testid="pager-position">
      {count === 0 ? 0 : index + 1} of {count}
    </span>
    <Button size="sm" kind="ghost" disabled={index <= 0} onClick={() => onMove(0)}>
      |&lt;
    </Button>
    <Button size="sm" kind="ghost" disabled={index <= 0} onClick={() => onMove(index - 1)}>
      &lt;
    </Button>
    <Button size="sm" kind="ghost" disabled={index >= count - 1} onClick={() => onMove(index + 1)}>
      &gt;
    </Button>
    <Button size="sm" kind="ghost" disabled={index >= count - 1} onClick={() => onMove(count - 1)}>
      &gt;|
    </Button>
  </nav>
);

/** One layer section of results321Layer.jsp: species, the layer's stems, damage agents. */
const LayerSection: FC<{ layer: Fc321Layer }> = ({ layer }) => (
  <section className="forest-cover__layer" aria-label={`Layer ${layer.code}`}>
    <h3 className="results-section__subtitle">
      Layer {layer.code} {layer.description}
    </h3>
    {layer.species.length === 0 ? (
      <NoRecords compact body="No species have been recorded for this layer." />
    ) : (
      <div className="forest-cover__table-wrap">
        <table className="forest-cover__table">
          <thead>
            <tr>
              <th scope="col">
                <span className="cds--visually-hidden">Order</span>
              </th>
              <th scope="col">Species</th>
              <th scope="col" className="forest-cover__numeric">
                %
              </th>
              <th scope="col" className="forest-cover__numeric">
                Average Age
              </th>
              <th scope="col" className="forest-cover__numeric">
                Average Height
              </th>
            </tr>
          </thead>
          <tbody>
            {layer.species.map((s, i) => (
              <tr key={`${s.speciesOrder}|${i}`}>
                <td className="forest-cover__numeric">{s.speciesOrder}</td>
                <td>{s.treeSpecies}</td>
                <td className="forest-cover__numeric">{s.treeSpeciesPct}</td>
                <td className="forest-cover__numeric">{s.avgAge}</td>
                <td className="forest-cover__numeric">{s.avgHeight}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    )}
    {layer.values.map((v) => (
      <div key={v.forestCoverLayerId} className="results-form-grid">
        <Field label="Crown Closure">{v.crownClosurePct}</Field>
        <Field label="Basal Area">{v.basalArea}</Field>
        <Field label="Stems/ha Total">{v.totalStemsPerHa}</Field>
        <Field label="Total Well Spaced">{v.totalWellSpacedStemsPerHa}</Field>
        <Field label="Well Spaced">{v.wellSpacedStemsPerHa}</Field>
        <Field label="Free Growing">{v.freeGrowingStemsPerHa}</Field>
      </div>
    ))}
    {layer.damageAgents.length === 0 ? (
      <NoRecords compact body="No damage agents have been recorded for this layer." />
    ) : (
      <div className="forest-cover__table-wrap">
        <table className="forest-cover__table">
          <thead>
            <tr>
              <th scope="col">Damage Agent</th>
              <th scope="col" className="forest-cover__numeric">
                %
              </th>
              <th scope="col" className="forest-cover__numeric">
                Area
              </th>
            </tr>
          </thead>
          <tbody>
            {layer.damageAgents.map((d, i) => (
              <tr key={`${d.silvDamageAgent}|${i}`}>
                <td>{d.silvDamageAgent}</td>
                <td className="forest-cover__numeric">{d.incidencePct}</td>
                <td className="forest-cover__numeric">{d.incidenceArea}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    )}
  </section>
);

/**
 * RESULTS321 Forest Cover Detail (legacy results321OpenForestCov.jsp, docs/legacy/screens.md
 * "F321"): read-only, one polygon per page with the VCR pager. `?forestCoverId=` positions the
 * pager (320 Details), `?landStatusDate=YYYY-MM-DD` shows the archived forest cover of that day
 * (329 / 330 Details). Edit opens RESULTS328 on the polygon (current forest cover only).
 */
const DetailBody: FC<{
  openingId: number;
  landStatusDate: string | null;
  forestCoverId: number | null;
}> = ({ openingId, landStatusDate, forestCoverId }) => {
  const { can } = useMe();
  const navigate = useNavigate();
  const location = useLocation();
  const arrived = (location.state as { message?: unknown } | null)?.message;

  /** What the next read asks for: on entry the URL's polygon, then the VCR offset + list size. */
  const [query, setQuery] = useState<Fc321Query>(() => ({ landStatusDate, forestCoverId }));
  const [result, setResult] = useState<{
    q: Fc321Query;
    data: Fc321Detail | null;
    failure: Error | null;
  } | null>(null);

  useEffect(() => {
    let live = true;
    getForestCoverDetail(openingId, query)
      .then((data) => {
        if (live) setResult({ q: query, data, failure: null });
      })
      .catch((e: unknown) => {
        if (live)
          setResult({
            q: query,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          });
      });
    return () => {
      live = false;
    };
  }, [openingId, query]);

  const loading = result?.q !== query;
  const data = loading ? null : (result?.data ?? null);
  const failure = loading ? null : (result?.failure ?? null);
  const polygon = data && data.index >= 0 ? data.polygons[data.index] : null;

  const move = (i: number) =>
    setQuery({ landStatusDate, index: i, expectedCount: data?.polygons.length ?? null });

  const editEnabled = !!data?.editEnabled && can(A321_EDIT) && polygon != null;
  const historical = !!data?.landStatusDate;

  return (
    <section className="results-section forest-cover">
      <div className="results-section__header">
        <h2 className="results-section__title">Forest Cover Detail</h2>
        <div className="results-section__actions">
          <Button size="sm" kind="ghost" onClick={() => navigate(forestCoverPath(openingId))}>
            Back
          </Button>
          <Button
            size="sm"
            kind="ghost"
            disabled={!editEnabled}
            onClick={() => polygon && navigate(editPath(openingId, polygon.forestCoverId))}
          >
            Edit
          </Button>
        </div>
      </div>

      {historical && (
        <p className="forest-cover__muted" data-testid="historical">
          Forest cover as of {data?.landStatusDate}
        </p>
      )}

      {typeof arrived === 'string' && (
        <InlineNotification kind="success" lowContrast hideCloseButton title={arrived} />
      )}
      <RuleErrorNotification failure={failure} />

      {loading ? (
        <SkeletonText paragraph lineCount={8} />
      ) : (
        data && (
          <>
            {data.resultSetChanged && (
              <InlineNotification
                kind="info"
                lowContrast
                hideCloseButton
                title={RESULT_SET_CHANGED}
              />
            )}
            {!polygon ? (
              <NoRecords body="No forest cover polygons have been recorded for this opening." />
            ) : (
              <>
                <Vcr index={data.index} count={data.polygons.length} onMove={move} />
                <div className="results-form-grid">
                  <Field label="Last Action Date">{polygon.lastActionDate}</Field>
                  <Field label="Comments" testId="comment-ind">
                    {polygon.commentInd === 'Yes' && can(A321_SEE_COMMENTS) ? (
                      <CarbonLink
                        as={Link}
                        to={polygonCommentsPath(openingId, polygon.forestCoverId)}
                      >
                        {polygon.commentInd}
                      </CarbonLink>
                    ) : (
                      polygon.commentInd
                    )}
                  </Field>
                  <Field label="SU">{polygon.standardsUnitId}</Field>
                  <Field label="Forest Cover ID" testId="forest-cover-id">
                    {polygon.forestCoverId}
                  </Field>
                  <Field label="Polygon" testId="polygon-no">
                    {polygon.silvPolygonNo}
                  </Field>
                  <Field label="Gross Area(ha)">{polygon.silvPolygonArea}</Field>
                  <Field label="Net Area(ha)">{polygon.silvPolygonNetArea}</Field>
                  <Field label="Reference Year">{polygon.referenceYear}</Field>
                  <Field label="Reserve Type">{polygon.silvReserve}</Field>
                  <Field label="Reserve Objective">{polygon.silvReserveObjective}</Field>
                  <Field label="Site Class">{polygon.siteClass}</Field>
                  <Field label="Site Index">{polygon.siteIndex}</Field>
                  <Field label="Site Index Source">{polygon.siteIndexSource}</Field>
                  <Field label="Stocking Status">{polygon.stockingStatus}</Field>
                  <Field label="Stocking Type">{polygon.stockingType}</Field>
                  <Field label="SI Species">{polygon.treeSpecies}</Field>
                  <Field label="Tree Cover Pattern">{polygon.treeCoverPattern}</Field>
                  <Field label="Re-Entry Year">{polygon.reentryYear}</Field>
                </div>

                <section className="forest-cover__group" aria-label="Non Mapped Area">
                  <h3 className="results-section__subtitle">Non Mapped Area</h3>
                  {data.nonMappedAreas.length === 0 ? (
                    <NoRecords compact body="This polygon has no non-mapped areas." />
                  ) : (
                    <div className="forest-cover__table-wrap">
                      <table className="forest-cover__table">
                        <thead>
                          <tr>
                            <th scope="col">Id</th>
                            <th scope="col" className="forest-cover__numeric">
                              Area
                            </th>
                            <th scope="col">Status</th>
                            <th scope="col">Type</th>
                          </tr>
                        </thead>
                        <tbody>
                          {data.nonMappedAreas.map((n) => (
                            <tr key={n.nonMappedAreaId}>
                              <td>{n.nonMappedAreaId}</td>
                              <td className="forest-cover__numeric">{n.nonMappedArea}</td>
                              <td>{n.stockingStatusCode}</td>
                              <td>{n.stockingTypeCode}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </section>

                {data.layers
                  .filter((l) => l.show)
                  .map((l) => (
                    <LayerSection key={l.code} layer={l} />
                  ))}
              </>
            )}
          </>
        )
      )}
    </section>
  );
};

const ForestCoverDetailScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  const [params] = useSearchParams();
  if (openingId == null) return null;
  const landStatusDate = params.get('landStatusDate');
  const fcId = params.get('forestCoverId');
  const forestCoverId = fcId && /^\d+$/.test(fcId) ? Number(fcId) : null;
  // Entry, tombstone Go or a new URL re-read from the start (legacy handleGet + setListItemIndex).
  return (
    <DetailBody
      key={`${openingId}|${tombstone?.keys.openingId ?? ''}|${landStatusDate ?? ''}|${fcId ?? ''}`}
      openingId={openingId}
      landStatusDate={landStatusDate}
      forestCoverId={forestCoverId}
    />
  );
};

export default ForestCoverDetailScreen;
