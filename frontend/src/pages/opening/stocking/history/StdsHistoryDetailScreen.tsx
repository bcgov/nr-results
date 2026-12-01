import { Button, SkeletonText } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import ReadOnlyField from '@/components/ReadOnlyField';
import { useOpening } from '@/context/opening/useOpening';

import {
  CompareText,
  coIterate,
  speciesRowKind,
  type CompareInput,
  type SpeciesPair,
} from './compareText';
import {
  getStdsHistoryDetail,
  type StdsHistory314Detail,
  type StdsHistoryEvent,
  type StdsHistoryLayer,
  type StdsHistoryUnit,
} from './historyApi';
import '../StockingStandards.scss';

const EMPTY_LAYER: StdsHistoryLayer = {
  layerId: '',
  layerCode: '',
  targetStocking: '',
  minHorizontal: '',
  minPreferred: '',
  minPostSpacing: '',
  maxPostSpacing: '',
  maxConiferous: '',
  relativeHeight: '',
  treeSizeUnitCode: '',
  residualBasalArea: '',
  minStockingStandard: '',
  species: [],
};

/** Legacy's empty StandardsUnitBean: every field "". */
const EMPTY_UNIT: StdsHistoryUnit = {
  stockingEventHistoryId: '',
  stockingStandardUnitId: '',
  suId: '',
  standardsRegimeId: '',
  netArea: '',
  maxSoilDisturbance: '',
  varianceInd: '',
  regenDelayOffsetYears: '',
  regenObligationInd: '',
  noRegenEarlyOffsetYears: '',
  noRegenLateOffsetYears: '',
  freeGrowingEarlyOffsetYears: '',
  freeGrowingLateOffsetYears: '',
  amendmentRationaleComment: '',
  standardsRegimeName: '',
  expiryDate: '',
  standardsObjective: '',
  geographicDescription: '',
  bgcZoneCode: '',
  bgcSubzoneCode: '',
  bgcVariant: '',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
  singleLayerInd: '',
  layers: [],
};

const EMPTY_EVENT: StdsHistoryEvent = {
  stockingEventHistoryId: '',
  actionCode: '',
  amendmentNumber: '',
  suCount: '',
  totalNar: '',
  submittedByUserId: '',
  esfSubmissionId: '',
  amendmentEventTimestamp: '',
  approvedByUserId: '',
  approvedDate: '',
  actionDescription: '',
};

/** The layer tabs: legacy layerSelected "0" (single, code I) and "4".."1". */
const TABS: readonly { sel: string; code: string; label: string }[] = [
  { sel: '0', code: 'I', label: 'Single' },
  { sel: '4', code: '4', label: 'Layer 4 - Regen' },
  { sel: '3', code: '3', label: 'Layer 3 - Sapling' },
  { sel: '2', code: '2', label: 'Layer 2 - Pole' },
  { sel: '1', code: '1', label: 'Layer 1 - Mature' },
];

/** StandardsHistoryFieldManager.getSuStatus: "(deleted)" / "(added)" when both events exist. */
export function suStatus(
  base: StdsHistoryEvent,
  compare: StdsHistoryEvent,
  baseUnit: StdsHistoryUnit,
  compareUnit: StdsHistoryUnit,
): string {
  if (!base.stockingEventHistoryId || !compare.stockingEventHistoryId) return '';
  if (!baseUnit.stockingStandardUnitId && compareUnit.stockingStandardUnitId) return '(deleted)';
  if (baseUnit.stockingStandardUnitId && !compareUnit.stockingStandardUnitId) return '(added)';
  return '';
}

/** getLayerTabStatus: the SU was converted between single and multi layer. */
export function layerTabStatus(base: StdsHistoryUnit, compare: StdsHistoryUnit): string {
  if (base.singleLayerInd === 'Y' && compare.singleLayerInd === 'N') return '(Multi Layer)';
  if (base.singleLayerInd === 'N' && compare.singleLayerInd === 'Y') return '(Single Layer)';
  return '';
}

const layerOf = (u: StdsHistoryUnit, code: string) =>
  u.layers.find((l) => l.layerCode === code) ?? EMPTY_LAYER;

const EventRow: FC<{ e: StdsHistoryEvent; changed?: boolean; label: string }> = ({
  e,
  changed,
  label,
}) => (
  <tr className={changed ? 'changed' : undefined} aria-label={label}>
    <td className="num">{e.amendmentNumber}</td>
    <td>{e.amendmentEventTimestamp}</td>
    <td>{e.actionDescription}</td>
    <td className="num">{e.suCount}</td>
    <td className="num">{e.totalNar}</td>
    <td>{e.esfSubmissionId}</td>
    <td>{e.submittedByUserId}</td>
    <td>{e.approvedByUserId}</td>
    <td>{e.approvedDate}</td>
  </tr>
);

const SpeciesTable: FC<{
  title: string;
  table: 'preferred' | 'acceptable';
  pairs: SpeciesPair[];
  baseLayerId: string;
  normalChanged: boolean;
}> = ({ title, table, pairs, baseLayerId, normalChanged }) => {
  const shown = pairs.filter((p) => speciesRowKind(p, table) !== 'hidden');
  if (shown.length === 0) {
    return (
      <NoRecords compact body={`No ${title.toLowerCase()} have been recorded for this layer.`} />
    );
  }
  return (
    <table className="stds-history__species" aria-label={title}>
      <thead>
        <tr>
          <th>{title}</th>
          <th className="num">Min Height</th>
        </tr>
      </thead>
      <tbody>
        {shown.map((p) => {
          const kind = speciesRowKind(p, table);
          const b = p.base;
          const c = p.compare;
          const name = (s: { speciesCode: string; speciesDesc: string }) =>
            `${s.speciesCode} - ${s.speciesDesc}`;
          let cell;
          if (kind === 'movedOut' && c) {
            cell = (
              <>
                {name(c)} <span className="changed">()</span>
              </>
            );
          } else if (kind === 'movedIn' && b) {
            cell = <span className="changed">{name(b)}</span>;
          } else if (b && c) {
            cell = name(b);
          } else if (b) {
            cell = <span className="changed">{name(b)}</span>;
          } else if (c) {
            cell = (
              <>
                {name(c)} {baseLayerId && <span className="changed">()</span>}
              </>
            );
          }
          const height: CompareInput = {
            base: b?.minHeight ?? '',
            compare: c?.minHeight ?? '',
            baseId: b?.speciesCode ?? '',
            compareId: c?.speciesCode ?? '',
            baseLayerId,
            normalChanged,
          };
          return (
            <tr key={`${b?.speciesCode ?? ''}|${c?.speciesCode ?? ''}`}>
              <td>{cell}</td>
              <td className="num">
                <CompareText {...height} />
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
};

/**
 * RESULTS314 Stocking Standard History Details (legacy results314StdsHistoryDetail.jsp +
 * results314Tabs.jsp, docs/legacy/screens.md "S314"): one archived SU of the selected event
 * against the previous event, with the CompareSSHistTextTag rule (previous value, then the
 * current value in red italics when it differs), the SU pager and the layer tabs.
 */
const StdsHistoryDetailScreen: FC = () => {
  const { openingId } = useOpening();
  const { eventId = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();
  const suId = params.get('suId');
  const loadKey = `${openingId ?? ''}|${eventId}|${suId ?? ''}`;
  const [result, setResult] = useState<{
    key: string;
    data: StdsHistory314Detail | null;
    failure: Error | null;
  } | null>(null);
  const [tab, setTab] = useState<{ key: string; sel: string } | null>(null);

  useEffect(() => {
    if (openingId == null || !eventId) return;
    let live = true;
    getStdsHistoryDetail(openingId, eventId, suId)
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
  }, [openingId, eventId, suId, loadKey]);

  const loading = openingId != null && result?.key !== loadKey;
  if (loading) return <SkeletonText paragraph lineCount={8} />;
  if (result?.failure) return <RuleErrorNotification failure={result.failure} />;
  const d = result?.data;
  if (!d || openingId == null) return null;

  const base = d.base ?? EMPTY_EVENT;
  const compare = d.compare ?? EMPTY_EVENT;
  const bu = d.baseUnit ?? EMPTY_UNIT;
  const cu = d.compareUnit ?? EMPTY_UNIT;

  // Default tab: single, or layer 4 when the base SU is multi-layer (action handleGet).
  const sel = tab?.key === loadKey ? tab.sel : bu.singleLayerInd === 'N' ? '4' : '0';
  const code = TABS.find((t) => t.sel === sel)?.code ?? 'I';
  const hasSingle = bu.singleLayerInd === 'Y' || cu.singleLayerInd === 'Y';
  const hasMulti = bu.singleLayerInd === 'N' || cu.singleLayerInd === 'N';
  const toSingle = bu.singleLayerInd === 'Y' && cu.singleLayerInd === 'N';
  const toMulti = bu.singleLayerInd === 'N' && cu.singleLayerInd === 'Y';
  // baseTextStyle: layer values red after a conversion, on the tab of the new structure.
  const layerRed = (toSingle && sel === '0') || (toMulti && sel !== '0');

  const bl = layerOf(bu, code);
  const cl = layerOf(cu, code);
  const su = (field: keyof StdsHistoryUnit, br = false): CompareInput => ({
    base: String(bu[field] ?? ''),
    compare: String(cu[field] ?? ''),
    baseId: bu.stockingEventHistoryId,
    compareId: cu.stockingEventHistoryId,
    br,
  });
  const ly = (field: keyof StdsHistoryLayer): CompareInput => ({
    base: String(bl[field] ?? ''),
    compare: String(cl[field] ?? ''),
    baseId: bl.layerId,
    compareId: cl.layerId,
    baseLayerId: bl.layerId,
    normalChanged: layerRed,
  });

  // The SU pager over suIds; on entry legacy had no position, so show the SU on screen.
  const shownSu = suId ?? (bu.stockingStandardUnitId || cu.stockingStandardUnitId);
  const index = d.suIds.indexOf(shownSu);
  const goSu = (i: number) => setParams({ suId: d.suIds[i] });
  const pairs = coIterate(bl.species, cl.species);
  const rationale = (e: StdsHistoryEvent) =>
    e.amendmentNumber
      ? `Amendment Rationale(${e.amendmentNumber} - ${e.actionDescription})`
      : `Amendment Rationale(${e.actionDescription})`;

  return (
    <section className="results-section stds-history">
      <div className="results-section__header">
        <h2 className="results-section__title">Stocking Standard History Details</h2>
        <Button
          size="sm"
          kind="secondary"
          onClick={() => navigate(`/openings/${openingId}/stocking-standards/history`)}
        >
          Back
        </Button>
      </div>

      <table className="stds-history__table" aria-label="Stocking events">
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
          </tr>
          <tr>
            <th>Submitted By</th>
            <th>Approved By</th>
          </tr>
        </thead>
        <tbody>
          <EventRow e={compare} label="Previous event" />
          <EventRow e={base} changed label="Selected event" />
        </tbody>
      </table>

      <nav className="stds-history__pager" aria-label="Standards units">
        <span data-testid="pager-position">
          {index + 1} of {d.suIds.length}
        </span>
        <Button size="sm" kind="ghost" disabled={index <= 0} onClick={() => goSu(0)}>
          |&lt;
        </Button>
        <Button size="sm" kind="ghost" disabled={index <= 0} onClick={() => goSu(index - 1)}>
          &lt;
        </Button>
        <Button
          size="sm"
          kind="ghost"
          disabled={index >= d.suIds.length - 1}
          onClick={() => goSu(index + 1)}
        >
          &gt;
        </Button>
        <Button
          size="sm"
          kind="ghost"
          disabled={index >= d.suIds.length - 1}
          onClick={() => goSu(d.suIds.length - 1)}
        >
          &gt;|
        </Button>
      </nav>

      <div className="results-form-grid" role="group" aria-label="Standards unit">
        <ReadOnlyField label="SU" compact>
          <CompareText {...su('suId')} testId="su" />
          <span className="changed" data-testid="su-status">
            {suStatus(base, compare, bu, cu)}
          </span>
        </ReadOnlyField>
        <ReadOnlyField label="Net Area To Be Reforested (ha)" compact>
          <CompareText {...su('netArea')} testId="nar" />
        </ReadOnlyField>
        <ReadOnlyField label="Max Soil Disturbance" compact>
          {bu.maxSoilDisturbance !== '' && (
            <span>
              <CompareText {...su('maxSoilDisturbance')} />%
            </span>
          )}
        </ReadOnlyField>
        <ReadOnlyField label="Standards ID" compact>
          <CompareText {...su('standardsRegimeId')} />
        </ReadOnlyField>
        <ReadOnlyField label="Name" compact>
          <CompareText {...su('standardsRegimeName', true)} />
        </ReadOnlyField>
        <ReadOnlyField label="Expiry Date" compact>
          <CompareText {...su('expiryDate', true)} />
        </ReadOnlyField>
        <ReadOnlyField label="Objective" compact>
          <CompareText {...su('standardsObjective', true)} />
        </ReadOnlyField>
        <ReadOnlyField label="Geographic" compact>
          <CompareText {...su('geographicDescription', true)} />
        </ReadOnlyField>
      </div>

      <table aria-label="BEC">
        <thead>
          <tr>
            <th>BGC Zone</th>
            <th>BGC Subzone</th>
            <th>Variant</th>
            <th>Phase</th>
            <th>Site Series</th>
            <th>Site Phase</th>
            <th>Seral</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>
              <CompareText {...su('bgcZoneCode')} />
            </td>
            <td>
              <CompareText {...su('bgcSubzoneCode')} />
            </td>
            <td>
              <CompareText {...su('bgcVariant')} />
            </td>
            <td>
              <CompareText {...su('bgcPhase')} />
            </td>
            <td>
              <CompareText {...su('becSiteSeriesCd')} />
            </td>
            <td>
              <CompareText {...su('becSiteSeriesPhaseCd')} />
            </td>
            <td>
              <CompareText {...su('becSeral')} />
            </td>
          </tr>
        </tbody>
      </table>

      <table aria-label="Obligations">
        <thead>
          <tr>
            <th />
            <th />
            <th className="num">Regen</th>
            <th className="num">Early</th>
            <th className="num">Late</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <th scope="row">Regen Obligations</th>
            <td>{bu.regenObligationInd === 'Y' ? '◉' : '○'}</td>
            <td className="num">
              <CompareText {...su('regenDelayOffsetYears')} />
            </td>
            <td className="num">
              <CompareText {...su('freeGrowingEarlyOffsetYears')} />
            </td>
            <td className="num">
              <CompareText {...su('freeGrowingLateOffsetYears')} />
            </td>
          </tr>
          <tr>
            <th scope="row">No Regen Obligations</th>
            <td>{bu.regenObligationInd === 'Y' ? '○' : '◉'}</td>
            <td />
            <td className="num">
              <CompareText {...su('noRegenEarlyOffsetYears')} />
            </td>
            <td className="num">
              <CompareText {...su('noRegenLateOffsetYears')} />
            </td>
          </tr>
        </tbody>
      </table>

      <div className="stds-history__tabs" role="tablist" aria-label="Layers">
        {TABS.map((t) => {
          const linked = t.sel === '0' ? hasSingle : hasMulti;
          const red = t.sel === '0' ? toSingle : toMulti;
          const active = t.sel === sel;
          return (
            <Button
              key={t.sel}
              role="tab"
              size="sm"
              kind={active ? 'primary' : 'ghost'}
              aria-selected={active}
              className={red ? 'changed' : undefined}
              disabled={!active && !linked}
              onClick={() => setTab({ key: loadKey, sel: t.sel })}
            >
              {t.label}
            </Button>
          );
        })}
        <span data-testid="layer-tab-status">{layerTabStatus(bu, cu)}</span>
      </div>

      <table aria-label="Layer">
        <thead>
          <tr>
            <th />
            <th className="num">Well Spaced Trees / ha</th>
            <th className="num">Residual Basal Area (m2/ha)</th>
            <th className="num">Post Spacing Density (st/ha)</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <th scope="row">Target:</th>
            <td className="num">
              <CompareText {...ly('targetStocking')} testId="target" />
            </td>
            <td />
            <td />
          </tr>
          <tr>
            <th scope="row">Min Horiz (m):</th>
            <td className="num">
              <CompareText {...ly('minHorizontal')} />
            </td>
            <td />
            <td />
          </tr>
          <tr>
            <th scope="row">Min Pref:</th>
            <td className="num">
              <CompareText {...ly('minPreferred')} />
            </td>
            <td />
            <td />
          </tr>
          <tr>
            <th scope="row">Min:</th>
            <td className="num">
              <CompareText {...ly('minStockingStandard')} />
            </td>
            <td className="num">
              <CompareText {...ly('residualBasalArea')} />
            </td>
            <td className="num">
              <CompareText {...ly('minPostSpacing')} />
            </td>
          </tr>
          <tr>
            <th scope="row">Max:</th>
            <td />
            <td />
            <td className="num">
              <CompareText {...ly('maxPostSpacing')} />
            </td>
          </tr>
          <tr>
            <th scope="row">Max Coniferous (st/ha):</th>
            <td>
              <CompareText {...ly('maxConiferous')} />
            </td>
            <th scope="row">Height Relative to Comp(cm/%):</th>
            <td>
              <CompareText {...ly('relativeHeight')} /> <CompareText {...ly('treeSizeUnitCode')} />
            </td>
          </tr>
        </tbody>
      </table>

      <SpeciesTable
        title="Preferred Species"
        table="preferred"
        pairs={pairs}
        baseLayerId={bl.layerId}
        normalChanged={layerRed}
      />
      <SpeciesTable
        title="Acceptable Species"
        table="acceptable"
        pairs={pairs}
        baseLayerId={bl.layerId}
        normalChanged={layerRed}
      />

      <table aria-label="Amendment Rationale">
        <thead>
          <tr>
            <th>{rationale(compare)}</th>
            <th className="changed">{rationale(base)}</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>{cu.amendmentRationaleComment}</td>
            <td className="changed">{bu.amendmentRationaleComment}</td>
          </tr>
        </tbody>
      </table>
    </section>
  );
};

export default StdsHistoryDetailScreen;
