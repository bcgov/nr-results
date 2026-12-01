import {
  Button,
  Checkbox,
  InlineNotification,
  RadioButton,
  SkeletonText,
  TextArea,
} from '@carbon/react';
import { useCallback, useEffect, useMemo, useState, type FC } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import BgcLookup from '@/components/search/BgcLookup';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import StandardsLookup from '@/components/search/StandardsLookup';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { env } from '@/env';
import { useCodeList } from '@/hooks/useCodeList';
import { hasAuthority } from '@/pages/opening/inquiry/inquiryRules';
import { EMPTY_BEC, type BecFields } from '@/services/bgcSearch';

import {
  convertLayers,
  copyLayers,
  deleteLayer,
  deleteSpecies,
  deleteSu,
  discardAmendment,
  getAmendment,
  getRegimeDefaults,
  saveLayer,
  saveRationale,
  saveSpecies,
  saveSu,
  type AmdSpecies,
  type AmdSu,
  type AmendmentScreen as Screen,
  type Approved,
  type LayerValues,
  type WriteResult,
} from './amendmentApi';
import {
  A,
  COPY_CODES,
  LAYER_TABS,
  TEXT,
  addSuEnabled,
  exhibitAShown,
  becChanged,
  convertsToMulti,
  copyEnabled,
  deleteAmendmentEnabled,
  deleteSuEnabled,
  fieldManager,
  saveChildEnabled,
  saveLayerChildEnabled,
  saveSuEnabled,
  showSingleLayer,
  type ButtonContext,
} from './amendmentRules';
import { CompareInput, CompareSelect } from './CompareInput';
import SpeciesSection, { EMPTY_ENTRY, type SpeciesEntry } from './SpeciesSection';
import './Amendment.scss';

/** The SU header form (legacy saveBean p_ fields). */
interface SuForm {
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  standardsRegimeId: string;
  standardsRegimeName: string;
  additionalStandards: string;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
  bec: BecFields;
}

const fromSu = (s: AmdSu): SuForm => ({
  standardsUnitId: s.standardsUnitId,
  netArea: s.netArea,
  maxAllowSoilDistPct: s.maxAllowSoilDistPct,
  standardsRegimeId: s.standardsRegimeId,
  standardsRegimeName: s.standardsRegimeName,
  additionalStandards: s.additionalStandards,
  regenObligationInd: s.regenObligationInd,
  regenDelayOffsetYrs: s.regenDelayOffsetYrs,
  freeGrowEarlyOffsetYrs: s.freeGrowEarlyOffsetYrs,
  freeGrowLateOffsetYrs: s.freeGrowLateOffsetYrs,
  noRegenEarlyOffsetYrs: s.noRegenEarlyOffsetYrs,
  noRegenLateOffsetYrs: s.noRegenLateOffsetYrs,
  bec: s.bec,
});

/** Add_Su: a blank SU with Regen Obligations selected. */
const BLANK_SU: SuForm = {
  standardsUnitId: '',
  netArea: '',
  maxAllowSoilDistPct: '',
  standardsRegimeId: '',
  standardsRegimeName: '',
  additionalStandards: '',
  regenObligationInd: 'Y',
  regenDelayOffsetYrs: '',
  freeGrowEarlyOffsetYrs: '',
  freeGrowLateOffsetYrs: '',
  noRegenEarlyOffsetYrs: '',
  noRegenLateOffsetYrs: '',
  bec: EMPTY_BEC,
};

const EMPTY_LAYER: LayerValues = {
  targetStocking: '',
  minHorizontalDistance: '',
  minPrefStockingStandard: '',
  minStockingStandard: '',
  residualBasalArea: '',
  minPostSpacing: '',
  maxPostSpacing: '',
  maxConifer: '',
  hghtRelativeToComp: '',
  treeSizeUnitCode: '',
};

/** Legacy compare beans after clearCompareBeans (an SU being added compares with blanks). */
const BLANK_APPROVED: Approved = {
  found: false,
  standardsUnitId: '',
  netArea: '',
  maxAllowSoilDistPct: '',
  standardsRegimeId: '',
  regenDelayOffsetYrs: '',
  freeGrowEarlyOffsetYrs: '',
  freeGrowLateOffsetYrs: '',
  noRegenEarlyOffsetYrs: '',
  noRegenLateOffsetYrs: '',
  bec: EMPTY_BEC,
  layer: EMPTY_LAYER,
  preferred: [],
  acceptable: [],
};

const layerValues = (s: Screen | null): LayerValues => {
  const l = s?.layer;
  if (!l) return EMPTY_LAYER;
  return {
    targetStocking: l.targetStocking,
    minHorizontalDistance: l.minHorizontalDistance,
    minPrefStockingStandard: l.minPrefStockingStandard,
    minStockingStandard: l.minStockingStandard,
    residualBasalArea: l.residualBasalArea,
    minPostSpacing: l.minPostSpacing,
    maxPostSpacing: l.maxPostSpacing,
    maxConifer: l.maxConifer,
    hghtRelativeToComp: l.hghtRelativeToComp,
    treeSizeUnitCode: l.treeSizeUnitCode,
  };
};

const same = (a: object, b: object) => JSON.stringify(a) === JSON.stringify(b);

type Message = { kind: 'success' | 'info' | 'warning'; text: string };
type Confirm =
  | { kind: 'su' }
  | { kind: 'layer' }
  | { kind: 'discard' }
  | { kind: 'species'; preferred: boolean; row: AmdSpecies };

const LAYER_FIELDS: [keyof LayerValues, string, number][] = [
  ['targetStocking', 'Well Spaced Trees / ha - Target', 5],
  ['minHorizontalDistance', 'Min Horiz (m)', 4],
  ['minPrefStockingStandard', 'Min Pref', 5],
  ['minStockingStandard', 'Min', 5],
  ['residualBasalArea', 'Residual Basal Area (m2/ha) Min', 5],
  ['minPostSpacing', 'Post Spacing Density (st/ha) Min', 10],
  ['maxPostSpacing', 'Post Spacing Density (st/ha) Max', 10],
  ['maxConifer', 'Max Coniferous (st/ha)', 10],
  ['hghtRelativeToComp', 'Height Relative to Comp(cm/%)', 3],
];

const BEC_FIELDS: [keyof BecFields, string, number][] = [
  ['bgcZoneCode', 'BGC Zone', 4],
  ['bgcSubzoneCode', 'BGC Subzone', 3],
  ['bgcVariant', 'Variant', 1],
  ['bgcPhase', 'Phase', 1],
  ['becSiteSeriesCd', 'Site Series', 4],
  ['becSiteSeriesPhaseCd', 'Site Phase', 3],
  ['becSeral', 'Seral', 4],
];

/**
 * RESULTS312 Stocking Standard Amendment Request (results312SsAmendRqst.jsp +
 * results312SsAmendRqstInclude.jsp + results312Tabs.jsp): edits the opening's
 * major amendment (the *_AMD copy) SU by SU, each value shown in the legacy
 * "changed" style when it differs from the approved stocking standard.
 */
const AmendmentScreen: FC<{ openingId: number; initialSuId: number | null }> = ({
  openingId,
  initialSuId,
}) => {
  const { saveEnabled, keyCheck, reload } = useOpening();
  const { me, can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const sizeUnits = useCodeList('results.lookup.treeSizeUnitCodes');
  const species = useCodeList('results.lookup.silvTreeSpCodes');

  const [data, setData] = useState<Screen | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [busy, setBusy] = useState(false);
  const [adding, setAdding] = useState(false);
  const [su, setSu] = useState<SuForm>(BLANK_SU);
  const [suBase, setSuBase] = useState<SuForm>(BLANK_SU);
  const [radioClicked, setRadioClicked] = useState(false);
  const [layer, setLayer] = useState<LayerValues>(EMPTY_LAYER);
  const [pref, setPref] = useState<SpeciesEntry>(EMPTY_ENTRY);
  const [acc, setAcc] = useState<SpeciesEntry>(EMPTY_ENTRY);
  const [rationale, setRationale] = useState('');
  const [copyTo, setCopyTo] = useState<string[]>([]);
  const [confirm, setConfirm] = useState<Confirm | null>(null);
  const [includeExhibitA, setIncludeExhibitA] = useState(false);

  const current: AmdSu | null =
    !adding && data && data.suIndex >= 0 ? data.sus[data.suIndex] : null;
  const approved = adding ? BLANK_APPROVED : (data?.approved ?? BLANK_APPROVED);
  const layerCode = adding ? 'I' : (data?.layerCode ?? 'I');
  const layerIds = useMemo(() => current?.layerIds ?? {}, [current]);

  useDirtyForm('amd312-su', !same(su, suBase));
  useDirtyForm('amd312-layer', !same(layer, layerValues(adding ? null : data)));
  useDirtyForm('amd312-preferred', !same(pref, EMPTY_ENTRY));
  useDirtyForm('amd312-acceptable', !same(acc, EMPTY_ENTRY));
  useDirtyForm('amd312-rationale', rationale !== (current?.amendmentRationaleComment ?? ''));

  /** Legacy handleGet: fresh data, child forms cleared. */
  const show = useCallback((next: Screen, done: Message[] = []) => {
    setData(next);
    setAdding(false);
    const s = next.suIndex >= 0 ? next.sus[next.suIndex] : null;
    const form = s ? fromSu(s) : BLANK_SU;
    setSu(form);
    setSuBase(form);
    setRadioClicked(false);
    setLayer(layerValues(next));
    setPref(EMPTY_ENTRY);
    setAcc(EMPTY_ENTRY);
    setRationale(s?.amendmentRationaleComment ?? '');
    setCopyTo([]);
    setIncludeExhibitA(false);
    const m = [...done];
    if (!s || s.revisionCountSsua == null) m.push({ kind: 'info', text: TEXT.noRecords });
    setMessages(m);
  }, []);

  const load = useCallback(
    async (suId: number | null, layerTab: string | null, done: Message[] = []) => {
      try {
        show(await getAmendment(openingId, suId, layerTab), done);
        setFailure(null);
      } catch (e) {
        setFailure(e instanceof Error ? e : new Error(String(e)));
      }
    },
    [openingId, show],
  );

  useEffect(() => {
    let live = true;
    getAmendment(openingId, initialSuId, null)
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
  }, [openingId, initialSuId, show]);

  const ctx: ButtonContext = useMemo(
    () => ({
      status: data?.openingStatusCode ?? '',
      update: hasAuthority(me, 'RESULTS_UPDATE'),
      saveEnabled,
      can,
      spatialRequired: data?.spatialRequiredInd === 'Y',
      listSize: (data?.sus.length ?? 0) + (adding ? 1 : 0),
      ssuId: current?.stockingStandardUnitId ?? null,
      layerIdExists: layerIds[layerCode] != null,
    }),
    [data, me, saveEnabled, can, adding, current, layerIds, layerCode],
  );
  const fm = fieldManager(
    adding || !data
      ? { regenDeclaredDate: '', freeGrowDeclaredDate: '', noRegenDeclaredDate: '' }
      : data.declared,
  );
  const on = (enabled: boolean) => enabled && !busy;

  /** Runs a write, then re-reads (legacy commit + handleGet). */
  const run = async (
    write: () => Promise<WriteResult>,
    next: (r: WriteResult) => {
      suId: number | null;
      layer: string | null;
      done: Message[];
    },
    onError?: () => void,
  ) => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      const r = await write();
      const n = next(r);
      await load(n.suId, n.layer, n.done);
      await reload();
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
      onError?.();
    } finally {
      setBusy(false);
    }
  };

  const kc = keyCheck();
  const rc = data?.openingRevisionCount ?? 0;
  const ssu = current?.stockingStandardUnitId ?? null;
  const saved: Message = { kind: 'success', text: TEXT.saveSuccess };
  const deleted: Message = { kind: 'success', text: TEXT.deleteSuccess };
  const stay = (done: Message[]) => () => ({ suId: ssu, layer: layerCode, done });

  // ── SU header ──

  const setField = (k: keyof SuForm) => (v: string) => setSu((s) => ({ ...s, [k]: v }));

  /** clearRegenObligations: the inactive group is blanked and disabled. */
  const pickObligation = (v: 'Y' | 'N') => {
    setRadioClicked(true);
    setSu((s) =>
      v === 'N'
        ? {
            ...s,
            regenObligationInd: 'N',
            regenDelayOffsetYrs: '',
            freeGrowEarlyOffsetYrs: '',
            freeGrowLateOffsetYrs: '',
          }
        : { ...s, regenObligationInd: 'Y', noRegenEarlyOffsetYrs: '', noRegenLateOffsetYrs: '' },
    );
  };

  /** processStandardResults: the regime's values; the regen delay only while regen is not declared. */
  const pickRegime = async (regimeId: string, name: string) => {
    setSu((s) => ({ ...s, standardsRegimeId: regimeId, standardsRegimeName: name }));
    try {
      const d = await getRegimeDefaults(openingId, regimeId);
      const regenFree = adding || !data || data.declared.regenDeclaredDate === '';
      setSu((s) => ({
        ...s,
        freeGrowEarlyOffsetYrs: d.freeGrowEarlyOffsetYrs,
        freeGrowLateOffsetYrs: d.freeGrowLateOffsetYrs,
        noRegenEarlyOffsetYrs: d.noRegenEarlyOffsetYrs,
        noRegenLateOffsetYrs: d.noRegenLateOffsetYrs,
        additionalStandards: d.additionalStandards,
        regenObligationInd: d.regenObligationInd,
        regenDelayOffsetYrs: regenFree ? d.regenDelayOffsetYrs : s.regenDelayOffsetYrs,
      }));
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  const showExhibitA = exhibitAShown(data?.openCategoryCode);

  const doSaveSu = () =>
    void run(
      () =>
        saveSu(openingId, {
          keyCheck: kc,
          stockingStandardUnitId: ssu,
          revisionCountSsua: current?.revisionCountSsua ?? null,
          stockingEcologyId: current?.stockingEcologyId ?? null,
          revisionCountSe: current?.revisionCountSe ?? null,
          openingRevisionCount: rc,
          standardsUnitId: su.standardsUnitId,
          netArea: su.netArea,
          maxAllowSoilDistPct: su.maxAllowSoilDistPct,
          standardsRegimeId: su.standardsRegimeId,
          regenObligationInd: su.regenObligationInd,
          regenDelayOffsetYrs: su.regenDelayOffsetYrs,
          freeGrowEarlyOffsetYrs: su.freeGrowEarlyOffsetYrs,
          freeGrowLateOffsetYrs: su.freeGrowLateOffsetYrs,
          noRegenEarlyOffsetYrs: su.noRegenEarlyOffsetYrs,
          noRegenLateOffsetYrs: su.noRegenLateOffsetYrs,
          bec: su.bec,
          includeExhibitAInd: showExhibitA && includeExhibitA ? 'Y' : 'N',
        }),
      (r) => ({
        suId: r.stockingStandardUnitId,
        layer: r.regimeChanged ? null : layerCode,
        // Legacy added "Map is being rendered..." (exhibit.waiting) after an Exhibit A copy; the
        // maps are live now (phase 10), so it is not shown.
        done: [
          saved,
          ...(r.regimeChanged ? [{ kind: 'warning', text: TEXT.regimeChanged } as Message] : []),
        ],
      }),
    );

  const addSu = () => {
    setAdding(true);
    setSu(BLANK_SU);
    setSuBase(BLANK_SU);
    setRadioClicked(false);
    setLayer(EMPTY_LAYER);
    setPref(EMPTY_ENTRY);
    setAcc(EMPTY_ENTRY);
    setRationale('');
    setMessages([]);
    setFailure(null);
  };

  const doDeleteSu = () => {
    if (!current || !data) return;
    const index = data.suIndex;
    const rest = data.sus.filter(
      (s) => s.stockingStandardUnitId !== current.stockingStandardUnitId,
    );
    // Legacy: the last page goes back to page 1, otherwise the same page.
    const target = index === data.sus.length - 1 ? rest[0] : rest[index];
    void run(
      () =>
        deleteSu(openingId, {
          keyCheck: kc,
          stockingStandardUnitId: current.stockingStandardUnitId,
          revisionCountSsua: current.revisionCountSsua,
          revisionCountSe: current.revisionCountSe,
          openingRevisionCount: rc,
        }),
      () => ({ suId: target?.stockingStandardUnitId ?? null, layer: null, done: [deleted] }),
    );
  };

  // ── layer ──

  const layerReq = () => ({
    keyCheck: kc,
    stockingStandardUnitId: ssu ?? 0,
    stockingLayerCode: layerCode,
    stockingLayerId: data?.layer?.stockingLayerId ?? layerIds[layerCode] ?? null,
    revisionCount: data?.layer?.revisionCount ?? null,
    openingRevisionCount: rc,
  });

  const doSaveLayer = () =>
    void run(() => saveLayer(openingId, { ...layerReq(), ...layer }), stay([saved]));
  const doDeleteLayer = () => void run(() => deleteLayer(openingId, layerReq()), stay([deleted]));
  const toMulti = convertsToMulti(layerCode);
  const doConvert = () =>
    void run(
      () => convertLayers(openingId, toMulti, layerReq()),
      () => ({ suId: ssu, layer: toMulti ? '4' : 'I', done: [saved] }),
    );
  const doCopy = () =>
    void run(
      () =>
        copyLayers(openingId, {
          keyCheck: kc,
          stockingStandardUnitId: ssu ?? 0,
          stockingLayerId: data?.layer?.stockingLayerId ?? null,
          copyToLayers: COPY_CODES.filter((c) => copyTo.includes(c)),
        }),
      stay([saved]),
    );

  // ── species ──

  const doSaveSpecies = (preferred: boolean) => {
    const e = preferred ? pref : acc;
    void run(
      () =>
        saveSpecies(openingId, preferred, {
          keyCheck: kc,
          stockingStandardUnitId: ssu ?? 0,
          stockingLayerCode: layerCode,
          stockingLayerId: layerIds[layerCode] ?? null,
          silvTreeSpeciesCodeNew: e.code,
          silvTreeSpeciesCodeOld: e.codeOld,
          minHeight: e.minHeight,
          revisionCount: e.revisionCount,
          openingRevisionCount: rc,
        }),
      stay([saved]),
      // Legacy finally block cleared the acceptable entry, also after a preferred save (defect kept).
      () => setAcc(EMPTY_ENTRY),
    );
  };

  const doDeleteSpecies = (preferred: boolean, row: AmdSpecies) =>
    void run(
      () =>
        deleteSpecies(openingId, preferred, {
          keyCheck: kc,
          stockingStandardUnitId: ssu ?? 0,
          stockingLayerId: layerIds[layerCode] ?? null,
          silvTreeSpeciesCode: row.silvTreeSpeciesCode,
          revisionCount: row.revisionCount,
          openingRevisionCount: rc,
        }),
      stay([deleted]),
    );

  // ── rationale / discard ──

  const doSaveRationale = () =>
    void run(
      () =>
        saveRationale(openingId, {
          keyCheck: kc,
          stockingStandardUnitId: ssu,
          revisionCountSsua: current?.revisionCountSsua ?? null,
          openingRevisionCount: rc,
          amendmentRationaleComment: rationale,
        }),
      stay([saved]),
    );

  const doDiscard = async () => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      await discardAmendment(openingId, { keyCheck: kc, openingRevisionCount: rc });
      await reload();
      // Legacy: "Save successful." then forward to RESULTS310.
      void navigate('..', { state: { message: TEXT.saveSuccess } });
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const go = (suId: number | null, tab: string | null) =>
    confirmDiscard(() => {
      setMessages([]);
      void load(suId, tab);
    });

  if (loading) return <SkeletonText paragraph lineCount={8} />;

  const pages = (data?.sus.length ?? 0) + (adding ? 1 : 0);
  const page = adding ? pages - 1 : (data?.suIndex ?? -1);
  const pagerOn = can(A.next) && !busy;
  const toPage = (i: number) => {
    const target = data?.sus[i];
    if (target) go(target.stockingStandardUnitId, null);
  };
  const single = showSingleLayer(layerIds);
  const becDiff = becChanged(su.bec, approved.bec);
  const regenDisabled = !fm.regenDelay || (radioClicked && su.regenObligationInd !== 'Y');
  const fgDisabled = !fm.freeGrow || (radioClicked && su.regenObligationInd !== 'Y');
  const nrDisabled = !fm.noRegen || (radioClicked && su.regenObligationInd === 'Y');
  const fspBase = env.VITE_FSPTS_URL;
  const printSearch = new URLSearchParams();
  if (ssu != null) printSearch.set('suId', String(ssu));
  printSearch.set('layer', layerCode);

  return (
    <section className="results-section amd312">
      <div className="results-section__header">
        <h2 className="results-section__title">{TEXT.title}</h2>
        <div className="results-section__actions">
          <Link to={{ pathname: 'print', search: `?${printSearch.toString()}` }} target="_blank">
            Printer Friendly
          </Link>
          {pages > 0 && (
            <nav className="amd312__pager" aria-label="Standards units">
              <Button
                size="sm"
                kind="ghost"
                disabled={!pagerOn || page <= 0}
                onClick={() => toPage(0)}
              >
                |&lt;
              </Button>
              <Button
                size="sm"
                kind="ghost"
                disabled={!pagerOn || page <= 0}
                onClick={() => toPage(page - 1)}
              >
                &lt;
              </Button>
              <span>
                {page + 1} of {pages}
              </span>
              <Button
                size="sm"
                kind="ghost"
                disabled={!pagerOn || page >= (data?.sus.length ?? 0) - 1}
                onClick={() => toPage(page + 1)}
              >
                &gt;
              </Button>
              <Button
                size="sm"
                kind="ghost"
                disabled={!pagerOn || page >= (data?.sus.length ?? 0) - 1}
                onClick={() => toPage((data?.sus.length ?? 1) - 1)}
              >
                &gt;|
              </Button>
            </nav>
          )}
          <Button
            size="sm"
            kind="secondary"
            disabled={!can(A.back)}
            onClick={() => void navigate('..')}
          >
            Back
          </Button>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {messages.map((m) =>
        // Legacy handleGet "No records found." (SU without an amendment record): the empty state.
        m.kind === 'info' && m.text === TEXT.noRecords ? (
          <NoRecords
            key={m.text}
            compact
            body="No amendment has been recorded for this standards unit yet."
          />
        ) : (
          <InlineNotification
            key={m.text}
            kind={m.kind}
            lowContrast
            hideCloseButton
            title={m.text}
          />
        ),
      )}

      {/* SU header (form 0) */}
      <section className="results-section amd312__su" aria-label="Standards unit">
        <div className="results-form-grid">
          <CompareInput
            id="amd312-su"
            field="standardsUnitId"
            label="SU"
            value={su.standardsUnitId}
            approved={approved.standardsUnitId}
            onChange={setField('standardsUnitId')}
            maxLength={4}
            failure={failure}
          />
          <CompareInput
            id="amd312-nar"
            field="netArea"
            label="Net Area To Be Reforested (ha)"
            value={su.netArea}
            approved={approved.netArea}
            onChange={setField('netArea')}
            maxLength={8}
            right
            failure={failure}
          />
          <ReadOnlyField label="Expiry Date">
            {adding ? '' : (current?.expiryDate ?? '')}
          </ReadOnlyField>
          <CompareInput
            id="amd312-soil"
            field="maxAllowSoilDistPct"
            label="Max Soil Disturbance (%)"
            value={su.maxAllowSoilDistPct}
            approved={approved.maxAllowSoilDistPct}
            onChange={setField('maxAllowSoilDistPct')}
            maxLength={4}
            right
            failure={failure}
          />
          <ReadOnlyField label="Comment">{adding ? '' : (current?.commentYn ?? '')}</ReadOnlyField>
          <ReadOnlyField label="FSP ID">
            {(adding ? [] : (data?.fspLinks ?? [])).map((l, i) => (
              // An FSP can repeat (one XREF row per FSP amendment): the slot is the key.
              // eslint-disable-next-line @eslint-react/no-array-index-key
              <span key={`${l.fspId}-${i}`}>
                {i > 0 && ', '}
                {fspBase ? (
                  <a
                    href={`${fspBase}?fsp_id=${encodeURIComponent(l.fspId)}&fsp_amendment_number=${encodeURIComponent(l.amendmentNumber)}`}
                    target="_blank"
                    rel="noreferrer"
                  >
                    {l.fspId}
                  </a>
                ) : (
                  l.fspId
                )}
              </span>
            ))}
          </ReadOnlyField>
          <div className="results-field-with-lookup">
            <CompareInput
              id="amd312-regime"
              field="standardsRegimeId"
              label="Standards ID"
              value={su.standardsRegimeId}
              approved={approved.standardsRegimeId}
              onChange={setField('standardsRegimeId')}
              maxLength={10}
              disabled={!fm.standardsId}
              failure={failure}
            />
            {fm.standardsId && (
              <StandardsLookup
                disabled={!can(A.searchStandards) || busy}
                onSelect={(row) =>
                  void pickRegime(String(row.standardsRegimeId), row.standardsRegimeName ?? '')
                }
              />
            )}
          </div>
          <ReadOnlyField label="Standards Name">{su.standardsRegimeName}</ReadOnlyField>
          <ReadOnlyField label="Amended">{current ? current.varianceInd || 'N' : ''}</ReadOnlyField>
          <ReadOnlyField label="Objective">
            {adding ? '' : (current?.standardsObjective ?? '')}
          </ReadOnlyField>
          <ReadOnlyField label="Geographic" className="results-form-grid__wide">
            {adding ? '' : (current?.geographicDescription ?? '')}
          </ReadOnlyField>
        </div>
        <div className="results-form-grid" role="group" aria-label="BEC">
          {BEC_FIELDS.map(([k, label, max], n) => {
            const input = (
              <CompareInput
                key={k}
                id={`amd312-bec-${k}`}
                field={k}
                label={label}
                value={su.bec[k]}
                approved={approved.bec[k]}
                changed={becDiff[k]}
                maxLength={max}
                failure={failure}
                onChange={(v) => setSu((s) => ({ ...s, bec: { ...s.bec, [k]: v } }))}
              />
            );
            // The BGC lookup sits beside the last BEC field, in one cell.
            return n < BEC_FIELDS.length - 1 ? (
              input
            ) : (
              <div key={k} className="results-field-with-lookup">
                {input}
                <BgcLookup
                  current={su.bec}
                  disabled={!can(A.searchBgc) || busy}
                  onSelect={(bec) => setSu((s) => ({ ...s, bec }))}
                />
              </div>
            );
          })}
        </div>

        <table className="amd312__obligations">
          <thead>
            <tr>
              <th scope="col">
                <span className="cds--visually-hidden">Obligation</span>
              </th>
              <th scope="col">Regen Delay</th>
              <th scope="col">Free Growing Early</th>
              <th scope="col">Free Growing Late</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <th scope="row">
                <RadioButton
                  id="amd312-regen-y"
                  name="amd312-obligation"
                  labelText="Regen Obligations"
                  value="Y"
                  checked={su.regenObligationInd === 'Y'}
                  disabled={!fm.radios}
                  onChange={() => pickObligation('Y')}
                />
              </th>
              <td>
                <CompareInput
                  id="amd312-delay"
                  field="regenDelayOffsetYrs"
                  label="Regen Delay"
                  right
                  value={su.regenDelayOffsetYrs}
                  approved={approved.regenDelayOffsetYrs}
                  maxLength={2}
                  disabled={regenDisabled}
                  failure={failure}
                  onChange={setField('regenDelayOffsetYrs')}
                />
              </td>
              <td>
                <CompareInput
                  id="amd312-fg-early"
                  field="freeGrowEarlyOffsetYrs"
                  label="Early"
                  right
                  value={su.freeGrowEarlyOffsetYrs}
                  approved={approved.freeGrowEarlyOffsetYrs}
                  maxLength={2}
                  disabled={fgDisabled}
                  failure={failure}
                  onChange={setField('freeGrowEarlyOffsetYrs')}
                />
              </td>
              <td>
                <CompareInput
                  id="amd312-fg-late"
                  field="freeGrowLateOffsetYrs"
                  label="Late"
                  right
                  value={su.freeGrowLateOffsetYrs}
                  approved={approved.freeGrowLateOffsetYrs}
                  maxLength={2}
                  disabled={fgDisabled}
                  failure={failure}
                  onChange={setField('freeGrowLateOffsetYrs')}
                />
              </td>
            </tr>
            <tr>
              <th scope="row">
                <RadioButton
                  id="amd312-regen-n"
                  name="amd312-obligation"
                  labelText="No Regen Obligations"
                  value="N"
                  checked={su.regenObligationInd === 'N'}
                  disabled={!fm.radios}
                  onChange={() => pickObligation('N')}
                />
              </th>
              <td />
              <td>
                <CompareInput
                  id="amd312-nr-early"
                  field="noRegenEarlyOffsetYrs"
                  label="Early"
                  right
                  value={su.noRegenEarlyOffsetYrs}
                  approved={approved.noRegenEarlyOffsetYrs}
                  maxLength={2}
                  disabled={nrDisabled}
                  failure={failure}
                  onChange={setField('noRegenEarlyOffsetYrs')}
                />
              </td>
              <td>
                <CompareInput
                  id="amd312-nr-late"
                  field="noRegenLateOffsetYrs"
                  label="Late"
                  right
                  value={su.noRegenLateOffsetYrs}
                  approved={approved.noRegenLateOffsetYrs}
                  maxLength={2}
                  disabled={nrDisabled}
                  failure={failure}
                  onChange={setField('noRegenLateOffsetYrs')}
                />
              </td>
            </tr>
          </tbody>
        </table>
        <ReadOnlyField label="Additional Standards" compact className="amd312__wrap">
          {su.additionalStandards}
        </ReadOnlyField>
        {showExhibitA && (
          <Checkbox
            id="amd312-includeExhibitAInd"
            labelText="Include Exhibit A Spatial"
            checked={includeExhibitA}
            disabled={busy}
            onChange={(_, { checked }) => setIncludeExhibitA(checked)}
          />
        )}
        <div className="results-form-actions">
          <Button
            size="md"
            disabled={!on(saveSuEnabled(ctx))}
            onClick={() => confirmDiscard(doSaveSu, 'amd312-su')}
          >
            Save
          </Button>
          <Button
            size="md"
            kind="secondary"
            disabled={!on(addSuEnabled(ctx)) || (showExhibitA && includeExhibitA)}
            onClick={() => confirmDiscard(addSu)}
          >
            Add
          </Button>
          <Button
            size="md"
            kind="danger--tertiary"
            disabled={!on(deleteSuEnabled(ctx))}
            onClick={() => setConfirm({ kind: 'su' })}
          >
            Delete
          </Button>
        </div>
      </section>

      {/* Layer (results312Tabs.jsp + layer form) */}
      <section className="results-section amd312__layer" aria-label="Layer">
        {!single && (
          <div className="amd312__copy">
            {COPY_CODES.map((c) => (
              <Checkbox
                key={c}
                id={`amd312-copy-${c}`}
                labelText={c}
                checked={copyTo.includes(c)}
                disabled={c === layerCode}
                onChange={(_, { checked }) =>
                  setCopyTo((l) => (checked ? [...l, c] : l.filter((x) => x !== c)))
                }
              />
            ))}
            <Button size="sm" disabled={!on(copyEnabled(ctx, layer))} onClick={doCopy}>
              Copy Layers
            </Button>
          </div>
        )}
        <nav className="amd312__tabs" aria-label="Layers">
          {LAYER_TABS.map(([code, label]) => {
            const active = code === layerCode || (code === 'I' && single);
            // Only the layers of a multi-layer SU are links; "Single" never is (legacy nesting).
            const link = !active && !single && code !== 'I';
            return link ? (
              <Button
                key={code}
                size="sm"
                kind="ghost"
                disabled={!can(A.tab(code)) || busy}
                onClick={() => go(ssu, code)}
              >
                {label}
              </Button>
            ) : (
              <span
                key={code}
                className={active ? 'amd312__tab--active' : 'amd312__tab'}
                aria-current={active ? 'true' : undefined}
              >
                {label}
              </span>
            );
          })}
        </nav>
        <div className="results-form-grid">
          {LAYER_FIELDS.map(([k, label, max]) => (
            <CompareInput
              key={k}
              id={`amd312-layer-${k}`}
              field={k}
              label={label}
              value={layer[k]}
              approved={approved.layer[k]}
              maxLength={max}
              right
              failure={failure}
              onChange={(v) => setLayer((l) => ({ ...l, [k]: v }))}
            />
          ))}
          <CompareSelect
            id="amd312-layer-unit"
            label="(cm/%)"
            value={layer.treeSizeUnitCode}
            approved={approved.layer.treeSizeUnitCode}
            codes={sizeUnits.entries.map((e) => e.code)}
            onChange={(v) => setLayer((l) => ({ ...l, treeSizeUnitCode: v }))}
          />
        </div>
        <div className="results-form-actions">
          <Button
            size="sm"
            disabled={!on(saveChildEnabled(ctx, A.saveLayer))}
            onClick={() => confirmDiscard(doSaveLayer, 'amd312-layer')}
          >
            Save
          </Button>
          <Button
            size="sm"
            kind="secondary"
            disabled={!on(saveChildEnabled(ctx, A.cancelLayer))}
            onClick={() => setLayer(layerValues(data))}
          >
            Cancel
          </Button>
          <Button
            size="sm"
            kind="danger--tertiary"
            disabled={!on(saveLayerChildEnabled(ctx, A.deleteLayer))}
            onClick={() => confirmDiscard(() => setConfirm({ kind: 'layer' }))}
          >
            Delete
          </Button>
          <Button
            size="sm"
            kind="secondary"
            disabled={
              !on(saveLayerChildEnabled(ctx, toMulti ? A.convertToMulti : A.convertToSingle))
            }
            onClick={doConvert}
          >
            {toMulti ? 'Convert To Multi Layer' : 'Convert To Single Layer'}
          </Button>
        </div>
      </section>

      <SpeciesSection
        list="Preferred"
        rows={data?.preferred ?? []}
        approved={approved.preferred}
        codes={species.entries}
        entry={pref}
        onEntry={setPref}
        failure={failure}
        dropDownEnabled={pref.code === '' && saveChildEnabled(ctx, A.savePreferred)}
        saveEnabled={on(saveLayerChildEnabled(ctx, A.savePreferred))}
        cancelEnabled={on(saveLayerChildEnabled(ctx, A.cancelPreferred))}
        updateEnabled={on(saveChildEnabled(ctx, A.updatePreferred))}
        deleteEnabled={on(saveChildEnabled(ctx, A.deletePreferred))}
        onSave={() => confirmDiscard(() => doSaveSpecies(true), 'amd312-preferred')}
        onCancel={() => setPref(EMPTY_ENTRY)}
        onDelete={(row) =>
          confirmDiscard(() => setConfirm({ kind: 'species', preferred: true, row }))
        }
      />
      <SpeciesSection
        list="Acceptable"
        rows={data?.acceptable ?? []}
        approved={approved.acceptable}
        codes={species.entries}
        entry={acc}
        onEntry={setAcc}
        failure={failure}
        dropDownEnabled={acc.code === '' && saveChildEnabled(ctx, A.saveAcceptable)}
        saveEnabled={on(saveLayerChildEnabled(ctx, A.saveAcceptable))}
        cancelEnabled={on(saveLayerChildEnabled(ctx, A.cancelAcceptable))}
        updateEnabled={on(saveChildEnabled(ctx, A.updateAcceptable))}
        deleteEnabled={on(saveChildEnabled(ctx, A.deleteAcceptable))}
        onSave={() => confirmDiscard(() => doSaveSpecies(false), 'amd312-acceptable')}
        onCancel={() => setAcc(EMPTY_ENTRY)}
        onDelete={(row) =>
          confirmDiscard(() => setConfirm({ kind: 'species', preferred: false, row }))
        }
      />

      <section className="results-section amd312__rationale" aria-label="Amendment Rationale">
        <TextArea
          id="amd312-rationale"
          labelText="Amendment Rationale"
          rows={10}
          value={rationale}
          onChange={(e) => setRationale(e.target.value)}
        />
        <div className="results-form-actions">
          <Button
            size="sm"
            disabled={!on(saveChildEnabled(ctx, A.save))}
            onClick={() => confirmDiscard(doSaveRationale, 'amd312-rationale')}
          >
            Save
          </Button>
        </div>
      </section>

      <div className="results-form-actions">
        <Button
          size="md"
          kind="secondary"
          disabled={!can(A.back)}
          onClick={() => void navigate('..')}
        >
          Back
        </Button>
        <Button
          size="md"
          kind="danger"
          disabled={!on(deleteAmendmentEnabled(ctx))}
          onClick={() => confirmDiscard(() => setConfirm({ kind: 'discard' }))}
        >
          Delete Amendment Request
        </Button>
      </div>

      <div className="results-form-grid">
        <ReadOnlyField label="Submitted By" compact>
          {data?.submittedByUserid ?? ''}
        </ReadOnlyField>
        <ReadOnlyField label="Submitted Date" compact>
          {data?.submittedDate ?? ''}
        </ReadOnlyField>
      </div>

      {confirm != null && (
        <ConfirmationModal
          open
          onClose={() => setConfirm(null)}
          heading={confirm.kind === 'discard' ? 'Delete Amendment Request' : 'Delete'}
          confirmLabel="Delete"
          danger
          onConfirm={() => {
            const c = confirm;
            setConfirm(null);
            if (c.kind === 'su') doDeleteSu();
            else if (c.kind === 'layer') doDeleteLayer();
            else if (c.kind === 'discard') void doDiscard();
            else doDeleteSpecies(c.preferred, c.row);
          }}
        >
          {TEXT.confirmDelete}
        </ConfirmationModal>
      )}
    </section>
  );
};

export default AmendmentScreen;
