import {
  Button,
  Checkbox,
  InlineNotification,
  RadioButton,
  RadioButtonGroup,
  SkeletonText,
  TextArea,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useMemo, useState, type FC } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import ReadOnlyField from '@/components/ReadOnlyField';
import BecFieldsInput from '@/components/search/BecFieldsInput';
import BgcLookup from '@/components/search/BgcLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import StandardsLookup from '@/components/search/StandardsLookup';
import { useMe } from '@/context/me/useMe';
import { useErrorToast } from '@/context/notification/useErrorToast';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { env } from '@/env';
import { EMPTY_BEC, type BecFields } from '@/services/bgcSearch';

import {
  addSu,
  convertLayers,
  copyLayers,
  deleteLayer,
  deleteSpecies,
  deleteSu,
  getRegime,
  getSu311,
  saveComment,
  saveLayer,
  saveSpecies,
  saveSu,
  type LayerValues,
  type Su311Layer,
  type Su311Screen,
  type Su311Species,
  type Su311Unit,
} from './su311Api';
import {
  LAYER_LABELS,
  MODE_SLUGS,
  PAGE_TITLES,
  addSuAllowed,
  childEditsAllowed,
  clearRegenObligations,
  convertDirection,
  copyEnabled,
  defaultLayer,
  exhibitAShown,
  fieldLocks,
  isSingleLayer,
  type Su311Code,
} from './su311Rules';
import { BLANK_SPECIES, LayerFields, SpeciesList, type SpeciesForm } from './Su311Parts';
import './SuEditTab.scss';

/** Legacy screen action; buttons are `${SCREEN}/<label>`. */
export const SCREEN = 'RESULTS311APPVARACTION';
export const A = {
  saveSu: `${SCREEN}/Save_Su`,
  addSu: `${SCREEN}/Add_Su`,
  deleteSu: `${SCREEN}/Delete_Su`,
  saveLayer: `${SCREEN}/Save Layer`,
  cancelLayer: `${SCREEN}/Cancel Layer`,
  deleteLayer: `${SCREEN}/Delete Layer`,
  toMulti: `${SCREEN}/Convert To Multi`,
  toSingle: `${SCREEN}/Convert To Single`,
  copy: `${SCREEN}/Copy Layers`,
  savePreferred: `${SCREEN}/Save Preferred`,
  saveAcceptable: `${SCREEN}/Save Acceptable`,
  deletePreferred: `${SCREEN}/Delete Preferred`,
  deleteAcceptable: `${SCREEN}/Delete Acceptable`,
  saveComment: `${SCREEN}/Save Comment`,
  searchStandards: `${SCREEN}/searchStandards`,
  searchBgc: `${SCREEN}/searchBgc`,
} as const;

export const CONFIRM_DELETE = 'Are you sure you want to delete?';

const FORM_SU = 'su311-su';
const FORM_LAYER = 'su311-layer';
const FORM_PREF = 'su311-preferred';
const FORM_ACC = 'su311-acceptable';
const FORM_COMMENT = 'su311-comment';

/** The SU form (legacy saveBean). */
interface SuForm {
  standardsUnitId: string;
  netArea: string;
  maxAllowSoilDistPct: string;
  newStandardsRegimeId: string;
  standardsRegimeName: string;
  bec: BecFields;
  regenObligationInd: string;
  regenDelayOffsetYrs: string;
  freeGrowEarlyOffsetYrs: string;
  freeGrowLateOffsetYrs: string;
  noRegenEarlyOffsetYrs: string;
  noRegenLateOffsetYrs: string;
}

/** handleAddSu: a blank SU with Regen Obligations selected. */
const BLANK_SU: SuForm = {
  standardsUnitId: '',
  netArea: '',
  maxAllowSoilDistPct: '',
  newStandardsRegimeId: '',
  standardsRegimeName: '',
  bec: EMPTY_BEC,
  regenObligationInd: 'Y',
  regenDelayOffsetYrs: '',
  freeGrowEarlyOffsetYrs: '',
  freeGrowLateOffsetYrs: '',
  noRegenEarlyOffsetYrs: '',
  noRegenLateOffsetYrs: '',
};

/** mapNewSaveBeanValues, then setBean's clearStaleRegenValues. */
function formOf(u: Su311Unit): SuForm {
  const f: SuForm = {
    standardsUnitId: u.standardsUnitId,
    netArea: u.netArea,
    maxAllowSoilDistPct: u.maxAllowSoilDistPct,
    newStandardsRegimeId: u.standardsRegimeId,
    standardsRegimeName: u.standardsRegimeName,
    bec: u.bec,
    regenObligationInd: u.regenObligationInd,
    regenDelayOffsetYrs: u.regenDelayOffsetYrs,
    freeGrowEarlyOffsetYrs: u.freeGrowEarlyOffsetYrs,
    freeGrowLateOffsetYrs: u.freeGrowLateOffsetYrs,
    noRegenEarlyOffsetYrs: u.noRegenEarlyOffsetYrs,
    noRegenLateOffsetYrs: u.noRegenLateOffsetYrs,
  };
  return u.regenObligationInd === 'N'
    ? clearRegenObligations(f, 'N')
    : { ...f, noRegenEarlyOffsetYrs: '', noRegenLateOffsetYrs: '' };
}

const BLANK_LAYER: LayerValues = {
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

const layerValues = (l: Su311Layer | null): LayerValues =>
  l
    ? {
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
      }
    : BLANK_LAYER;

const same = <T extends object>(a: T, b: T) => JSON.stringify(a) === JSON.stringify(b);

type Pending =
  | { kind: 'su' }
  | { kind: 'layer' }
  | { kind: 'species'; list: 'preferred' | 'acceptable'; row: Su311Species };

/** The RESULTS501 / FSP links (legacy fspLnkAction.do). */
const FspLinks: FC<{ links: Su311Unit['fspLinks'] }> = ({ links }) => {
  const base = env.VITE_FSPTS_URL;
  return (
    <>
      {links.map((l, i) => (
        <span key={`${l.fspId}-${l.amendmentNumber}`}>
          {i > 0 && ','}
          {base ? (
            <a
              href={`${base}?fsp_id=${encodeURIComponent(l.fspId)}&fsp_amendment_number=${encodeURIComponent(l.amendmentNumber)}`}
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
    </>
  );
};

/**
 * RESULTS311 Stocking Standard - Correction / Approved Variation / Minor Amendment / Site Plan Amendment
 * (legacy results311AppVar.jsp + results311tabs.jsp). Mounted by RESULTS310 at
 * `stocking-standards/edit?suId=&mode=` (mode correction | variation | minor | siteplan). Back returns to 310.
 *
 * "Include Exhibit A Spatial" shows for woodlot categories (displayExhibitASpatial); checking it disables Add
 * (disableAdd) and Save copies the prime block's Exhibit A polygon into the SU geometry.
 */
const SuEditBody: FC<{ openingId: number; mode: Su311Code; suId: number | null }> = ({
  openingId,
  mode: routeMode,
  suId,
}) => {
  const { saveEnabled, keyCheck, reload } = useOpening();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const [, setParams] = useSearchParams();

  const [screen, setScreen] = useState<Su311Screen | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [amendmentNumber, setAmendmentNumber] = useState<number | null>(null);
  const [adding, setAdding] = useState(false);
  const [suBase, setSuBase] = useState<SuForm>(BLANK_SU);
  const [su, setSu] = useState<SuForm>(BLANK_SU);
  const [additional, setAdditional] = useState('');
  const [layerCode, setLayerCode] = useState('');
  const [layerForm, setLayerForm] = useState<LayerValues>(BLANK_LAYER);
  const [pref, setPref] = useState<SpeciesForm>(BLANK_SPECIES);
  const [acc, setAcc] = useState<SpeciesForm>(BLANK_SPECIES);
  const [copyTo, setCopyTo] = useState<string[]>([]);
  /** StockingStandardCommentsContainer: the rationale held per SU for this visit (starts empty). */
  const [comments, setComments] = useState<Record<number, { id: number | null; text: string }>>({});
  /** The rationale as typed, per SU, until saved. */
  const [drafts, setDrafts] = useState<Record<number, string>>({});
  const [pending, setPending] = useState<Pending | null>(null);
  const [includeExhibitA, setIncludeExhibitA] = useState(false);

  const mode = (screen?.mode as Su311Code | undefined) ?? routeMode;
  const unit = adding ? null : (screen?.selected ?? null);
  const layer = unit?.layers.find((l) => l.stockingLayerCode === layerCode) ?? null;
  const codes = unit?.layers.map((l) => l.stockingLayerCode) ?? [];
  const single = isSingleLayer(codes);
  const ssuKey = unit?.stockingStandardUnitId ?? -1;
  const commentText = drafts[ssuKey] ?? comments[ssuKey]?.text ?? '';
  const setCommentText = (t: string) => setDrafts((d) => ({ ...d, [ssuKey]: t }));

  useDirtyForm(FORM_SU, !same(su, suBase));
  useDirtyForm(FORM_LAYER, !same(layerForm, layerValues(layer)));
  useDirtyForm(FORM_PREF, pref.code !== '' && pref.revisionCount == null);
  useDirtyForm(FORM_ACC, acc.code !== '' && acc.revisionCount == null);
  useDirtyForm(
    FORM_COMMENT,
    unit != null && commentText !== (comments[unit.stockingStandardUnitId]?.text ?? ''),
  );

  /** Shows fresh data (legacy handleGet), keeping the layer tab when it still applies. */
  const show = useCallback(
    (next: Su311Screen, keepLayer?: string) => {
      setScreen(next);
      setAdding(false);
      const f = next.selected ? formOf(next.selected) : BLANK_SU;
      setSuBase(f);
      setSu(f);
      setAdditional(next.selected?.additionalStandards ?? '');
      const c = next.selected?.layers.map((l) => l.stockingLayerCode) ?? [];
      const sel =
        keepLayer && (c.includes(keepLayer) || !isSingleLayer(c)) ? keepLayer : defaultLayer(c);
      setLayerCode(sel);
      setLayerForm(
        layerValues(next.selected?.layers.find((l) => l.stockingLayerCode === sel) ?? null),
      );
      setPref(BLANK_SPECIES);
      setAcc(BLANK_SPECIES);
      setCopyTo([]);
      setIncludeExhibitA(false);
      setMessages(next.messages.map((m) => m.text));
      if (
        next.modeSlug &&
        next.modeSlug !== Object.keys(MODE_SLUGS).find((k) => MODE_SLUGS[k] === routeMode)
      ) {
        // handleGet's MIN to SPA upgrade is kept for the rest of the visit (legacy bucket).
        setParams(
          (p) => {
            p.set('mode', next.modeSlug);
            return p;
          },
          { replace: true },
        );
      }
    },
    [routeMode, setParams],
  );

  useEffect(() => {
    let live = true;
    getSu311(openingId, suId, routeMode)
      .then((s) => {
        if (live) show(s);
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
    // suId and routeMode are the visit's first values (fixed props): one load per visit.
  }, [openingId, suId, routeMode, show]);

  const declared = {
    regen: unit?.regenDeclaredDate ?? '',
    freeGrow: unit?.freeGrowDeclaredDate ?? '',
    noRegen: unit?.noRegenDeclaredDate ?? '',
  };
  const locks = fieldLocks(mode, declared);
  const spatial = screen?.spatialRequired ?? false;
  const showExhibitA = exhibitAShown(screen?.openCategoryCode);
  const listSize = (screen?.units.length ?? 0) + (adding ? 1 : 0);
  const saveSuOn = !busy && saveEnabled(A.saveSu) && listSize >= 1;
  const addOn =
    !busy &&
    saveEnabled(A.addSu) &&
    saveEnabled(A.saveSu) &&
    addSuAllowed(mode, spatial) &&
    !adding &&
    !(showExhibitA && includeExhibitA);
  const deleteOn =
    !busy &&
    unit != null &&
    saveEnabled(A.deleteSu) &&
    saveEnabled(A.saveSu) &&
    addSuAllowed(mode, spatial);
  const child = !busy && unit != null && saveEnabled(A.saveSu) && childEditsAllowed(mode);
  const layerChild = child && layer != null;

  /** Runs a write; on success shows the fresh screen and refreshes the header. */
  const run = async (
    call: () => Promise<Su311Screen>,
    after?: (s: Su311Screen) => void,
    keepLayer?: string,
  ) => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      const next = await call();
      show(next, keepLayer);
      after?.(next);
      if (next.selected && next.selected.stockingStandardUnitId !== suId) {
        setParams(
          (p) => {
            p.set('suId', String(next.selected?.stockingStandardUnitId));
            return p;
          },
          { replace: true },
        );
      }
      await reload();
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const keepAmendment = (s: Su311Screen) => setAmendmentNumber(s.amendmentNumber);

  const doSaveSu = () => {
    const req = {
      keyCheck: keyCheck(),
      mode,
      amendmentNumber,
      openingRevisionCount: screen?.openingRevisionCount ?? null,
      revisionCountSsu: unit?.revisionCountSsu ?? null,
      stockingEcologyId: unit?.stockingEcologyId ?? null,
      revisionCountSe: unit?.revisionCountSe ?? null,
      standardsUnitId: su.standardsUnitId,
      netArea: su.netArea,
      maxAllowSoilDistPct: su.maxAllowSoilDistPct,
      newStandardsRegimeId: su.newStandardsRegimeId,
      bec: su.bec,
      regenObligationInd: su.regenObligationInd,
      regenDelayOffsetYrs: su.regenDelayOffsetYrs,
      freeGrowEarlyOffsetYrs: su.freeGrowEarlyOffsetYrs,
      freeGrowLateOffsetYrs: su.freeGrowLateOffsetYrs,
      noRegenEarlyOffsetYrs: su.noRegenEarlyOffsetYrs,
      noRegenLateOffsetYrs: su.noRegenLateOffsetYrs,
      includeExhibitAInd: showExhibitA && includeExhibitA ? 'Y' : 'N',
    };
    const regimeChanged = su.newStandardsRegimeId !== (unit?.standardsRegimeId ?? '');
    void run(
      () => (unit ? saveSu(openingId, unit.stockingStandardUnitId, req) : addSu(openingId, req)),
      keepAmendment,
      regimeChanged ? undefined : layerCode,
    );
  };

  /** handleAddSu: a new page with a blank SU (Regen Obligations selected, no declared dates). */
  const startAdd = () => {
    setFailure(null);
    setMessages([]);
    setAdding(true);
    setSu(BLANK_SU);
    setSuBase(BLANK_SU);
    setAdditional('');
    setLayerCode('');
    setLayerForm(BLANK_LAYER);
    setPref(BLANK_SPECIES);
    setAcc(BLANK_SPECIES);
    setCopyTo([]);
  };

  /** processStandardResults: the picked regime, and its obligations unless No Regen is declared. */
  const pickRegime = async (id: string, name: string) => {
    setSu((s) => ({ ...s, newStandardsRegimeId: id, standardsRegimeName: name }));
    try {
      const r = await getRegime(openingId, id);
      if (declared.noRegen) return;
      setAdditional(r.additionalStandards);
      setSu((s) => ({
        ...s,
        regenObligationInd: r.regenObligationInd,
        freeGrowEarlyOffsetYrs: r.freeGrowEarlyOffsetYrs,
        freeGrowLateOffsetYrs: r.freeGrowLateOffsetYrs,
        noRegenEarlyOffsetYrs: r.noRegenEarlyOffsetYrs,
        noRegenLateOffsetYrs: r.noRegenLateOffsetYrs,
        regenDelayOffsetYrs: declared.regen ? s.regenDelayOffsetYrs : r.regenDelayOffsetYrs,
      }));
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  const selectLayer = (code: string) => {
    setLayerCode(code);
    setLayerForm(layerValues(unit?.layers.find((l) => l.stockingLayerCode === code) ?? null));
    setPref(BLANK_SPECIES);
    setAcc(BLANK_SPECIES);
    setCopyTo([]);
  };

  const opRev = screen?.openingRevisionCount ?? null;
  const ssu = unit?.stockingStandardUnitId ?? 0;
  const selectedLayerCode = layerCode || 'I';

  const doSaveLayer = () =>
    void run(
      () =>
        saveLayer(openingId, ssu, selectedLayerCode, {
          keyCheck: keyCheck(),
          mode,
          amendmentNumber,
          openingRevisionCount: opRev,
          stockingLayerId: layer?.stockingLayerId ?? null,
          revisionCount: layer?.revisionCount ?? null,
          ...layerForm,
        }),
      keepAmendment,
      selectedLayerCode,
    );

  const doConvert = () => {
    const direction = convertDirection(layerCode);
    void run(
      () =>
        convertLayers(openingId, ssu, {
          keyCheck: keyCheck(),
          mode,
          openingRevisionCount: opRev,
          stockingLayerId: layer?.stockingLayerId ?? null,
          direction,
        }),
      undefined,
      direction === 'MULTI' ? '4' : 'I',
    );
  };

  const doCopy = () =>
    void run(
      () =>
        copyLayers(openingId, ssu, {
          keyCheck: keyCheck(),
          mode,
          stockingLayerId: layer?.stockingLayerId ?? null,
          copyToLayers: copyTo,
        }),
      undefined,
      layerCode,
    );

  const doSaveSpecies = (list: 'preferred' | 'acceptable') => {
    const f = list === 'preferred' ? pref : acc;
    void run(
      () =>
        saveSpecies(openingId, ssu, selectedLayerCode, list, {
          keyCheck: keyCheck(),
          mode,
          amendmentNumber,
          openingRevisionCount: opRev,
          stockingLayerId: layer?.stockingLayerId ?? null,
          silvTreeSpeciesCodeNew: f.code,
          silvTreeSpeciesCodeOld: f.oldCode,
          minHeight: f.minHeight,
          revisionCount: f.revisionCount,
        }),
      keepAmendment,
      layerCode,
    );
  };

  const doSaveComment = () => {
    if (!unit) return;
    const held = comments[unit.stockingStandardUnitId];
    const id = unit.stockingStandardUnitId;
    const text = commentText;
    void run(
      () =>
        saveComment(openingId, id, {
          keyCheck: keyCheck(),
          mode,
          amendmentNumber,
          revisionCountSsu: unit.revisionCountSsu,
          silvicultureCommentId: held?.id ?? null,
          commentText: text,
        }),
      (s) => {
        setComments((c) => ({ ...c, [id]: { id: s.savedCommentId, text } }));
        setDrafts((d) => {
          const n = { ...d };
          delete n[id];
          return n;
        });
      },
      layerCode,
    );
  };

  const confirmPending = async () => {
    const p = pending;
    setPending(null);
    if (!p || !unit) return;
    if (p.kind === 'su') {
      const id = unit.stockingStandardUnitId;
      await run(() =>
        deleteSu(openingId, id, {
          keyCheck: keyCheck(),
          mode,
          amendmentNumber,
          openingRevisionCount: opRev,
          revisionCountSsu: unit.revisionCountSsu,
          revisionCountSe: unit.revisionCountSe,
        }),
      );
      setComments((c) => {
        const n = { ...c };
        delete n[id];
        return n;
      });
    } else if (p.kind === 'layer') {
      await run(
        () =>
          deleteLayer(openingId, ssu, selectedLayerCode, {
            keyCheck: keyCheck(),
            mode,
            openingRevisionCount: opRev,
            stockingLayerId: layer?.stockingLayerId ?? null,
            revisionCount: layer?.revisionCount ?? null,
          }),
        undefined,
        layerCode,
      );
    } else {
      await run(
        () =>
          deleteSpecies(openingId, ssu, selectedLayerCode, p.list, {
            keyCheck: keyCheck(),
            mode,
            openingRevisionCount: opRev,
            stockingLayerId: layer?.stockingLayerId ?? null,
            silvTreeSpeciesCode: p.row.silvTreeSpeciesCode,
            revisionCount: p.row.revisionCount,
          }),
        undefined,
        layerCode,
      );
    }
  };

  const back = () =>
    navigate({ pathname: '..', search: suId != null ? `?suId=${suId}` : '' }, { relative: 'path' });

  const setObligation = (v: 'Y' | 'N') => setSu((s) => clearRegenObligations(s, v));
  const text = (field: keyof SuForm, label: string, max: number, enabled = true) => (
    <TextInput
      id={`su311-${field}`}
      labelText={label}
      maxLength={max}
      value={su[field] as string}
      disabled={!enabled}
      invalid={!!fieldError(failure, field)}
      invalidText={fieldError(failure, field)}
      onChange={(e) => setSu((s) => ({ ...s, [field]: e.target.value }))}
    />
  );

  const pageTitle = PAGE_TITLES[mode];
  const pageNo = adding
    ? listSize
    : Math.max(
        1,
        (screen?.units.findIndex(
          (u) => u.stockingStandardUnitId === unit?.stockingStandardUnitId,
        ) ?? 0) + 1,
      );

  return (
    <section className="results-section su311">
      <div className="results-section__header">
        <h2 className="results-section__title">Stocking Standard {pageTitle}</h2>
        <div className="results-section__actions">
          {!loading && screen && (
            <span className="su311__page">
              Page {listSize === 0 ? 0 : pageNo} of {listSize}
            </span>
          )}
          <Button kind="secondary" size="sm" onClick={() => confirmDiscard(back)}>
            Back
          </Button>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {messages.map((m) => (
        <InlineNotification key={m} kind="info" lowContrast hideCloseButton title={m} />
      ))}

      {loading ? (
        <SkeletonText paragraph lineCount={6} />
      ) : (
        screen && (
          <>
            <div className="results-form-grid">
              <ReadOnlyField label="Org Unit" compact>
                {screen.orgUnitName}
              </ReadOnlyField>
              <ReadOnlyField label="Name" compact>
                {screen.clientName}
              </ReadOnlyField>
            </div>

            <form
              aria-label="Standards Unit"
              className="results-section su311__su"
              onSubmit={(e) => {
                e.preventDefault();
                confirmDiscard(doSaveSu, FORM_SU);
              }}
            >
              <div className="results-form-grid">
                {text('standardsUnitId', 'SU', 4, locks.childPanels)}
                {text('netArea', 'Net Area To Be Reforested (ha)', 8)}
                <ReadOnlyField label="Expiry Date">{unit?.expiryDate}</ReadOnlyField>
                {text('maxAllowSoilDistPct', 'Max Soil Disturbance (%)', 4, locks.childPanels)}
                <ReadOnlyField label="Comment">{unit?.commentYn}</ReadOnlyField>
                <ReadOnlyField label="FSP ID">
                  <FspLinks links={unit?.fspLinks ?? []} />
                </ReadOnlyField>
                <div className="results-field-with-lookup">
                  {text('newStandardsRegimeId', 'Standards ID', 10, locks.standardsRegimeId)}
                  {locks.standardsRegimeId && (
                    <StandardsLookup
                      disabled={!can(A.searchStandards) || busy}
                      onSelect={(r) =>
                        void pickRegime(String(r.standardsRegimeId), r.standardsRegimeName ?? '')
                      }
                    />
                  )}
                </div>
                <ReadOnlyField label="Standards Name">{su.standardsRegimeName}</ReadOnlyField>
                <ReadOnlyField label="Amended">{unit ? unit.varianceInd || 'N' : ''}</ReadOnlyField>
                <ReadOnlyField label="Objective">{unit?.standardsObjective}</ReadOnlyField>
                <ReadOnlyField label="Geographic">{unit?.geographicDescription}</ReadOnlyField>
              </div>
              <BecFieldsInput
                idPrefix="su311-bec"
                value={su.bec}
                failure={failure}
                onChange={(bec) => setSu((s) => ({ ...s, bec }))}
                lookup={
                  <BgcLookup
                    current={su.bec}
                    disabled={!can(A.searchBgc) || busy}
                    onSelect={(bec) => setSu((s) => ({ ...s, bec }))}
                  />
                }
              />
              <div className="results-section">
                <h3 className="results-section__subtitle">Obligations (years)</h3>
                <RadioButtonGroup
                  name="su311-obligation"
                  legendText="Obligation"
                  valueSelected={su.regenObligationInd}
                  disabled={!locks.offsetRadios}
                  onChange={(v) => setObligation(v === 'N' ? 'N' : 'Y')}
                >
                  <RadioButton id="su311-obl-y" labelText="Regen Obligations" value="Y" />
                  <RadioButton id="su311-obl-n" labelText="No Regen Obligations" value="N" />
                </RadioButtonGroup>
                <div className="results-form-grid">
                  {text(
                    'regenDelayOffsetYrs',
                    'Regen Delay',
                    2,
                    locks.regenOffset && su.regenObligationInd !== 'N',
                  )}
                  {text(
                    'freeGrowEarlyOffsetYrs',
                    'Free Growing Early',
                    2,
                    locks.regenEarlyLate && su.regenObligationInd !== 'N',
                  )}
                  {text(
                    'freeGrowLateOffsetYrs',
                    'Free Growing Late',
                    2,
                    locks.regenEarlyLate && su.regenObligationInd !== 'N',
                  )}
                  {text(
                    'noRegenEarlyOffsetYrs',
                    'No Regen Early',
                    2,
                    locks.noRegenEarlyLate && su.regenObligationInd === 'N',
                  )}
                  {text(
                    'noRegenLateOffsetYrs',
                    'No Regen Late',
                    2,
                    locks.noRegenEarlyLate && su.regenObligationInd === 'N',
                  )}
                </div>
              </div>
              <ReadOnlyField label="Additional Standards" compact className="su311__wrap">
                {additional}
              </ReadOnlyField>
              {showExhibitA && (
                <Checkbox
                  id="su311-includeExhibitAInd"
                  labelText="Include Exhibit A Spatial"
                  checked={includeExhibitA}
                  disabled={busy}
                  onChange={(_, { checked }) => setIncludeExhibitA(checked)}
                />
              )}
              <div className="results-form-actions">
                <Button type="submit" size="md" disabled={!saveSuOn}>
                  Save
                </Button>
                <Button
                  type="button"
                  size="md"
                  kind="secondary"
                  disabled={!addOn}
                  onClick={() => confirmDiscard(startAdd)}
                >
                  Add
                </Button>
                <Button
                  type="button"
                  size="md"
                  kind="danger--tertiary"
                  disabled={!deleteOn}
                  onClick={() => setPending({ kind: 'su' })}
                >
                  Delete
                </Button>
              </div>
            </form>

            {unit && (
              <section className="results-section su311__layers" aria-label="Layer">
                {!single && (
                  <div className="su311__copy">
                    <span className="cds--label">Copy to</span>
                    {['4', '3', '2', '1'].map((c) => (
                      <Checkbox
                        key={c}
                        id={`su311-copy-${c}`}
                        labelText={c}
                        checked={copyTo.includes(c)}
                        disabled={c === layerCode}
                        onChange={(_, { checked }) =>
                          setCopyTo((l) => (checked ? [...l, c] : l.filter((x) => x !== c)))
                        }
                      />
                    ))}
                    <Button
                      size="sm"
                      kind="tertiary"
                      disabled={
                        busy ||
                        !can(A.copy) ||
                        !copyEnabled(layer as unknown as Record<string, string>)
                      }
                      onClick={doCopy}
                    >
                      Copy Layers
                    </Button>
                  </div>
                )}
                <div className="su311__tabs" role="tablist">
                  {(single ? ['I'] : ['4', '3', '2', '1']).map((c) => (
                    <Button
                      key={c}
                      role="tab"
                      aria-selected={c === layerCode || (single && c === 'I')}
                      size="sm"
                      kind={c === layerCode ? 'primary' : 'ghost'}
                      disabled={single}
                      onClick={() => confirmDiscard(() => selectLayer(c), FORM_LAYER)}
                    >
                      {LAYER_LABELS[c]}
                    </Button>
                  ))}
                </div>
                <LayerFields
                  value={layerForm}
                  failure={failure}
                  enabled={child}
                  onChange={setLayerForm}
                />
                <div className="results-form-actions">
                  <Button size="sm" disabled={!child || !can(A.saveLayer)} onClick={doSaveLayer}>
                    Save
                  </Button>
                  <Button
                    size="sm"
                    kind="secondary"
                    disabled={!child || !can(A.cancelLayer)}
                    onClick={() => setLayerForm(layerValues(layer))}
                  >
                    Cancel
                  </Button>
                  <Button
                    size="sm"
                    kind="danger--tertiary"
                    disabled={!layerChild || !can(A.deleteLayer)}
                    onClick={() => confirmDiscard(() => setPending({ kind: 'layer' }), FORM_LAYER)}
                  >
                    Delete
                  </Button>
                  <Button
                    size="sm"
                    kind="tertiary"
                    disabled={
                      !layerChild ||
                      !can(convertDirection(layerCode) === 'MULTI' ? A.toMulti : A.toSingle)
                    }
                    onClick={doConvert}
                  >
                    {convertDirection(layerCode) === 'MULTI'
                      ? 'Convert To Multi Layer'
                      : 'Convert To Single Layer'}
                  </Button>
                </div>

                {(['preferred', 'acceptable'] as const).map((list) => (
                  <SpeciesList
                    key={list}
                    list={list}
                    rows={layer ? layer[list] : []}
                    form={list === 'preferred' ? pref : acc}
                    setForm={list === 'preferred' ? setPref : setAcc}
                    failure={failure}
                    entryEnabled={child}
                    saveEnabled={
                      layerChild && can(list === 'preferred' ? A.savePreferred : A.saveAcceptable)
                    }
                    rowsEnabled={child}
                    deleteEnabled={
                      child && can(list === 'preferred' ? A.deletePreferred : A.deleteAcceptable)
                    }
                    onSave={() => doSaveSpecies(list)}
                    onDelete={(row) =>
                      confirmDiscard(
                        () => setPending({ kind: 'species', list, row }),
                        list === 'preferred' ? FORM_PREF : FORM_ACC,
                      )
                    }
                  />
                ))}
              </section>
            )}

            <section className="results-section su311__comment" aria-label="Rationale">
              <TextArea
                id="su311-rationale"
                labelText={`${pageTitle} Rationale`}
                rows={10}
                value={commentText}
                disabled={!unit || !saveEnabled(A.saveComment)}
                invalid={!!fieldError(failure, 'commentText')}
                invalidText={fieldError(failure, 'commentText')}
                onChange={(e) => setCommentText(e.target.value)}
              />
              <div className="results-form-actions">
                <Button
                  size="sm"
                  disabled={busy || !unit || !saveEnabled(A.saveComment)}
                  onClick={() => confirmDiscard(doSaveComment, FORM_COMMENT)}
                >
                  Save Comment
                </Button>
              </div>
            </section>
          </>
        )
      )}

      {pending != null && (
        <ConfirmationModal
          open={pending != null}
          onClose={() => setPending(null)}
          heading="Delete"
          confirmLabel="Delete"
          danger
          onConfirm={confirmPending}
        >
          {CONFIRM_DELETE}
        </ConfirmationModal>
      )}
    </section>
  );
};

/**
 * RESULTS311 tab body: reads `?suId=&mode=`; an unknown mode is legacy's "INVALID AUDIT CODE" page title.
 */
const SuEditTab: FC = () => {
  const { openingId } = useOpening();
  const [params] = useSearchParams();
  const modeParam = params.get('mode') ?? '';
  const mode = MODE_SLUGS[modeParam];
  const suParam = params.get('suId');
  const suId = suParam && /^\d+$/.test(suParam) ? Number(suParam) : null;
  const [initial] = useState({ mode, suId });
  // An unknown mode is an error snackbar (inline only without a NotificationProvider).
  const invalidMode = useMemo(
    () =>
      mode
        ? null
        : new Error(`INVALID AUDIT CODE in Results311AppVarForm.getPageTitle: [${modeParam}]`),
    [mode, modeParam],
  );
  const toasted = useErrorToast(openingId == null ? null : invalidMode);
  if (openingId == null) return null;
  if (!mode) {
    if (toasted) return null;
    return (
      <InlineNotification kind="error" lowContrast hideCloseButton title={invalidMode?.message} />
    );
  }
  // The visit keeps its first SU and mode; later URL updates (upgrade, saved SU) must not remount it.
  return (
    <SuEditBody
      key={openingId}
      openingId={openingId}
      mode={initial.mode ?? mode}
      suId={initial.suId}
    />
  );
};

export default SuEditTab;
