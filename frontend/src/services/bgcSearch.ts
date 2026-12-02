import { postSearch } from '@/services/paged';

/**
 * The seven BEC fields legacy screens shared (BECInterfaceBean /
 * `<resultsTags:becFieldsContainer>`); also the SIL52 criteria (backend BecFields).
 */
export interface BecFields {
  bgcZoneCode: string;
  bgcSubzoneCode: string;
  bgcVariant: string;
  bgcPhase: string;
  becSiteSeriesCd: string;
  becSiteSeriesPhaseCd: string;
  becSeral: string;
}

export const EMPTY_BEC: BecFields = {
  bgcZoneCode: '',
  bgcSubzoneCode: '',
  bgcVariant: '',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
};

/** One SIL52 row: the seven BEC values plus the Notes column. */
export interface BgcSearchRow extends BecFields {
  siteSeriesDesc: string;
}

export const searchBgc = (criteria: BecFields, page: number) =>
  postSearch<BecFields, BgcSearchRow>('/v1/results/bgc-search', criteria, page);

/**
 * What a caller does with a SIL52 pick (e.g. Results110StdUnitSrchAction
 * .processBGCSearchResults): all seven fields are cleared, then the seven
 * returned values are copied when a zone was returned.
 */
export function becFromSelection(row: BgcSearchRow): BecFields {
  if (!row.bgcZoneCode) return { ...EMPTY_BEC };
  return {
    bgcZoneCode: row.bgcZoneCode,
    bgcSubzoneCode: row.bgcSubzoneCode,
    bgcVariant: row.bgcVariant,
    bgcPhase: row.bgcPhase,
    becSiteSeriesCd: row.becSiteSeriesCd,
    becSiteSeriesPhaseCd: row.becSiteSeriesPhaseCd,
    becSeral: row.becSeral,
  };
}

/** The seven values of any object carrying BEC fields (e.g. a screen's criteria). */
export const pickBec = (o: BecFields): BecFields => ({
  bgcZoneCode: o.bgcZoneCode,
  bgcSubzoneCode: o.bgcSubzoneCode,
  bgcVariant: o.bgcVariant,
  bgcPhase: o.bgcPhase,
  becSiteSeriesCd: o.becSiteSeriesCd,
  becSiteSeriesPhaseCd: o.becSiteSeriesPhaseCd,
  becSeral: o.becSeral,
});
