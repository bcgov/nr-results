import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import { postSearch, type PagedResult } from '@/services/paged';

/** RESULTS501 criteria (backend StandardsSearchRequest). */
export interface StandardsSearchCriteria {
  orgUnitNo: string;
  /** Client number or acronym (legacy clientDisplayField.id). */
  clientNumber: string;
  standardsRegimeId: string;
  standardsRegimeName: string;
  fspId: string;
  defaultInd: '' | 'Y' | 'N';
  standardsObjective: string;
  geographicDescription: string;
  preferredSpecies: string;
  acceptableSpecies: string;
  standardsRegimeStatusCode: string;
  bgcZoneCode: string;
  bgcSubzoneCode: string;
  bgcVariant: string;
  bgcPhase: string;
  becSiteSeriesCd: string;
  /** The BEC row's "Site Phase" (BEC_SITE_TYPE). */
  becSiteSeriesPhaseCd: string;
  becSeral: string;
}

export const EMPTY_STANDARDS_CRITERIA: StandardsSearchCriteria = {
  orgUnitNo: '',
  clientNumber: '',
  standardsRegimeId: '',
  standardsRegimeName: '',
  fspId: '',
  defaultInd: '',
  standardsObjective: '',
  geographicDescription: '',
  preferredSpecies: '',
  acceptableSpecies: '',
  standardsRegimeStatusCode: '',
  bgcZoneCode: '',
  bgcSubzoneCode: '',
  bgcVariant: '',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
};

export interface FspLink {
  fspId: string;
  /** Latest amendment number; may be blank. */
  amendmentNumber: string;
}

/** One RESULTS501 row: one per regime x client x FSP, so a regime can repeat. */
export interface StandardsSearchRow {
  standardsRegimeId: number;
  standardsRegimeName: string | null;
  fspId: number | null;
  defaultInd: string | null;
  standardsObjective: string | null;
  bgc: string | null;
  clientNumber: string | null;
  statusDescription: string | null;
  expiryDate: string | null;
  fspIdList: string;
  fspLinks: FspLink[];
  /**
   * Legacy Details routing: true opened the RESULTS205 read-only view (regime has an FSP
   * or is not Draft); false opened the RESULTS505 editor.
   */
  detailsReadOnly: boolean;
}

export interface StandardsSearchResult extends PagedResult<StandardsSearchRow> {
  /** The client number the client field resolved (number or acronym). */
  clientNumber: string;
  /** Legacy p_client_name, shown beside the client. */
  clientName: string;
}

export interface StandardsSearchDefaults {
  orgUnitNo: string;
  clientNumber: string;
  clientName: string;
}

export const searchStandards = (criteria: StandardsSearchCriteria, page: number) =>
  postSearch<StandardsSearchCriteria, StandardsSearchRow>(
    '/v1/results/standards-search',
    criteria,
    page,
  ) as Promise<StandardsSearchResult>;

export async function getStandardsSearchDefaults(): Promise<StandardsSearchDefaults> {
  const res = await apiFetch('/v1/results/standards-search/defaults');
  if (!res.ok) throw await toRuleFailure(res, 'Unable to load defaults.');
  return (await res.json()) as StandardsSearchDefaults;
}
