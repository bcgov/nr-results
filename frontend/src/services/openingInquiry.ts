import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';
import { toDownload, type ReportDownload } from '@/services/reports';

/** A confirmation legacy showed after a write (backend struct.v1.UiMessage). */
export interface UiMessage {
  kind: 'INFO' | 'ERROR';
  text: string;
}

/** RESULTS301 milestone texts (GET_MILESTONE_INFORMATION). */
export interface InquiryMilestones {
  phDeclaredInd: string;
  phDeclaredDate: string;
  rgDueDate: string;
  rgDeclaredInd: string;
  rgDeclaredDate: string;
  rgOffsetYrs: string;
  fgDueDate: string;
  fgDeclaredInd: string;
  fgDeclaredDate: string;
  fgOffsetYrs: string;
  extentFeasibleDeclaredInd: string;
}

/** One OVL map image (cursor P_RESULTS). */
export interface InquiryMapImage {
  /** Null for the live current-overlay row (no rendered image; maps are drawn live, Q12). */
  openingMapImageId: string | null;
  openingMapDate: string;
  ovlInd: string;
}

/** RESULTS_301_OPENING_INQUIRY GET (backend opening.inquiry.OpeningInquiry); '' = NULL. */
export interface OpeningInquiry {
  openingId: number;
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
  licenseeOpeningId: string;
  spExemptInd: string;
  openCategoryCode: string;
  openCategoryDesc: string;
  tenureAdminOrgNo: string;
  tenureAdminOrgDesc: string;
  tenureTypeCode: string;
  tenureTypeDesc: string;
  blockStatusSt: string;
  blockStatusDesc: string;
  adminDistrictNo: string;
  adminDistrictDesc: string;
  tsbNumber: string;
  tsbDescriptionDisplay: string;
  tsbDisplayOnly: string;
  mgmtUnitTypeCode: string;
  mgmtUnitTypeDesc: string;
  mgmtUnitId: string;
  mgmtUnitIdDesc: string;
  actHarvStartDt: string;
  prevStandTypeCode: string;
  prevTreeSpp1Code: string;
  prevTreeSpp2Code: string;
  ageClassCode: string;
  prevHeightClassCode: string;
  prevStockingClassCode: string;
  prevSiteIndex: string;
  prevSiteIndexSourceCode: string;
  maxAllowPermntAccessPct: string;
  openingGrossArea: string;
  updateUserid: string;
  updateTimestamp: string;
  revisionCount: number | null;
  distAdminZone: string;
  openingLocnName: string;
  originalApproval: string;
  postHarvOverdueInd: string;
  regenOverdueInd: string;
  freeGrowOverdueInd: string;
  commentInd: string;
  openingSpatialDate: string;
  silvMapCategoryCode: string;
  spatialInd: string;
  isBcTimberSales: string;
  currentAmendment: string;
  milestones: InquiryMilestones;
  frpaAppInd: string;
  maps: InquiryMapImage[];
  messages: UiMessage[];
}

/** The editable 301 fields (backend OpeningInquirySaveRequest without keyCheck/revision). */
export interface InquiryEdit {
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
  licenseeOpeningId: string;
  spExemptInd: string;
  openingStatusCode: string;
  openCategoryCode: string;
  distAdminZone: string;
  tsbNumber: string;
  prevStandTypeCode: string;
  prevTreeSpp1Code: string;
  prevTreeSpp2Code: string;
  ageClassCode: string;
  prevHeightClassCode: string;
  prevStockingClassCode: string;
  prevSiteIndex: string;
  prevSiteIndexSourceCode: string;
  maxAllowPermntAccessPct: string;
  openingGrossArea: string;
  includeExhibitAInd: string;
}

const base = (openingId: number) => `/v1/results/openings/${encodeURIComponent(String(openingId))}`;

export async function getOpeningInquiry(openingId: number): Promise<OpeningInquiry> {
  const res = await apiFetch(`${base(openingId)}/inquiry`);
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be loaded.');
  return (await res.json()) as OpeningInquiry;
}

export async function saveOpeningInquiry(
  openingId: number,
  edit: InquiryEdit,
  revisionCount: number | null,
  keyCheck: TombstoneKeyCheck | null,
): Promise<OpeningInquiry> {
  const res = await apiFetch(`${base(openingId)}/inquiry`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ...edit, revisionCount, keyCheck }),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be saved.');
  return (await res.json()) as OpeningInquiry;
}

export async function retireOpening(
  openingId: number,
  revisionCount: number | null,
  keyCheck: TombstoneKeyCheck | null,
): Promise<OpeningInquiry> {
  const res = await apiFetch(`${base(openingId)}/retire`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ revisionCount, keyCheck }),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be retired.');
  return (await res.json()) as OpeningInquiry;
}

/** The report RESULTS301 "Opening Summary Report" runs (legacy JCRS opening_summary_4, docs/reports.md). */
export const SUMMARY_REPORT_ID = 'opening_summary_4';

/**
 * The Opening Details (summary) report of the opening as PDF, run by the API with the prompts legacy
 * put on the JCRS URL (opening id, admin district).
 */
export async function getSummaryReport(openingId: number): Promise<ReportDownload> {
  const res = await apiFetch(`${base(openingId)}/summary-report`, { headers: { Accept: '*/*' } });
  return toDownload(res, `${SUMMARY_REPORT_ID}.pdf`);
}
