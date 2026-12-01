import type { RegimeLayers, RegimeLayer, RegimeView } from '@/pages/inbox/standards/standardsApi';

import type { HeaderRequest, LayerRequest, Std505Screen } from './std505Api';

/** The section 1 form: the header request with the client names the list shows. */
export interface HeaderForm extends Omit<HeaderRequest, 'clientNumbers' | 'revisionCount'> {
  clients: { clientNumber: string; clientName: string }[];
}

export const headerForm = (s: Std505Screen): HeaderForm => {
  const h = s.regime?.header;
  if (!h) {
    const d = s.defaults;
    return {
      standardsRegimeName: '',
      mofDefaultStandardInd: 'N',
      standardsObjective: '',
      regulationCode: '',
      geographicDescription: '',
      effectiveDate: '',
      expiryDate: '',
      regenObligationInd: d?.regenObligationInd ?? 'Y',
      regenDelayOffsetYrs: '',
      freeGrowingEarlyOffsetYrs: '',
      freeGrowingLateOffsetYrs: '',
      noRegenEarlyOffsetYrs: '',
      noRegenLateOffsetYrs: '',
      additionalStandards: '',
      // setDefaults moved the user's org unit into the selected list only when it was offered.
      orgUnitNos: (d?.orgUnitNos ?? []).filter((n) =>
        s.orgUnitOptions.some((o) => o.code === String(n)),
      ),
      clients: (d?.clients ?? []).map((c) => ({
        clientNumber: c.clientNumber,
        clientName: c.clientName,
      })),
    };
  }
  return {
    standardsRegimeName: h.standardsRegimeName,
    mofDefaultStandardInd: h.mofDefaultStandardInd || 'N',
    standardsObjective: h.standardsObjective,
    regulationCode: h.regulationCode,
    geographicDescription: h.geographicDescription,
    effectiveDate: h.effectiveDate,
    expiryDate: h.expiryDate,
    regenObligationInd: h.regenObligationInd || 'Y',
    regenDelayOffsetYrs: h.regenDelayOffsetYrs,
    freeGrowingEarlyOffsetYrs: h.freeGrowingEarlyOffsetYrs,
    freeGrowingLateOffsetYrs: h.freeGrowingLateOffsetYrs,
    noRegenEarlyOffsetYrs: h.noRegenEarlyOffsetYrs,
    noRegenLateOffsetYrs: h.noRegenLateOffsetYrs,
    additionalStandards: h.additionalStandards,
    orgUnitNos: s.regime?.orgUnits.map((o) => o.orgUnitNo) ?? [],
    clients:
      s.regime?.clients.map((c) => ({ clientNumber: c.clientNumber, clientName: c.clientName })) ??
      [],
  };
};

export const headerRequest = (f: HeaderForm, revisionCount: number | null): HeaderRequest => {
  const { clients, ...rest } = f;
  return { ...rest, clientNumbers: clients.map((c) => c.clientNumber), revisionCount };
};

/**
 * Legacy clearObligationFields1 (Yes) / clearObligationFields2 (No): the other group is blanked and locked; No
 * pre-fills Early "1" and Late "2".
 */
export const setObligation = (f: HeaderForm, ind: 'Y' | 'N'): HeaderForm =>
  ind === 'Y'
    ? {
        ...f,
        regenObligationInd: 'Y',
        regenDelayOffsetYrs: '',
        freeGrowingEarlyOffsetYrs: '',
        freeGrowingLateOffsetYrs: '',
        noRegenEarlyOffsetYrs: '',
        noRegenLateOffsetYrs: '',
      }
    : {
        ...f,
        regenObligationInd: 'N',
        regenDelayOffsetYrs: '',
        freeGrowingEarlyOffsetYrs: '',
        freeGrowingLateOffsetYrs: '',
        noRegenEarlyOffsetYrs: '1',
        noRegenLateOffsetYrs: '2',
      };

/** Legacy getIsSingleLayer: a single layer id, or no layer at all. */
export const isSingleLayer = (l: RegimeLayers): boolean =>
  l.singleId !== null ||
  (l.layer1Id === null && l.layer2Id === null && l.layer3Id === null && l.layer4Id === null);

/** Single layer: only the Single tab is a link; multi layer: only Layers 4-1. */
export const tabEnabled = (r: RegimeView | null, code: string): boolean => {
  const single = r ? isSingleLayer(r.layers) : true;
  return code === 'I' ? single : !single;
};

export type LayerForm = Omit<LayerRequest, 'revisionCount' | 'standardsRevisionCount'>;

export const layerForm = (l: RegimeLayer | null): LayerForm => ({
  targetStocking: l?.targetStocking ?? '',
  minHorizontalDistance: l?.minHorizontalDistance ?? '',
  minPrefStockingStandard: l?.minPrefStockingStandard ?? '',
  minStockingStandard: l?.minStockingStandard ?? '',
  residualBasalArea: l?.residualBasalArea ?? '',
  minPostSpacing: l?.minPostSpacing ?? '',
  maxPostSpacing: l?.maxPostSpacing ?? '',
  maxConifer: l?.maxConifer ?? '',
  hghtRelativeToComp: l?.hghtRelativeToComp ?? '',
  treeSizeUnitCode: l?.treeSizeUnitCode ?? '',
});

export const sameForm = <T extends object>(a: T, b: T): boolean =>
  JSON.stringify(a) === JSON.stringify(b);
