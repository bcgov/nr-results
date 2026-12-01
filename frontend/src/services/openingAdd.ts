import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';
import type { UiMessage } from '@/services/openingInquiry';

/** RESULTS302 Add New Opening fields (backend opening.add.AddOpeningRequest), as typed. */
export interface AddOpeningForm {
  adminDistrictNo: string;
  openCategoryCode: string;
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
  openingLocnName: string;
  forestFileId: string;
  cuttingPermitId: string;
  cutBlockId: string;
  maxAllowPermntAccessPct: string;
  openingGrossArea: string;
  approveDate: string;
  prevStandTypeCode: string;
  prevTreeSpp1Code: string;
  prevTreeSpp2Code: string;
  ageClassCode: string;
  prevHeightClassCode: string;
  prevStockingClassCode: string;
  prevSiteIndex: string;
  prevSiteIndexSourceCode: string;
  includeExhibitAInd: string;
}

export interface AddOpeningResult {
  openingId: number;
  messages: UiMessage[];
}

/** RESULTS_302_ADD_OPENING SAVE. */
export async function addOpening(form: AddOpeningForm): Promise<AddOpeningResult> {
  const res = await apiFetch('/v1/results/openings', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(form),
  });
  if (!res.ok) throw await toRuleFailure(res, 'The opening could not be saved.');
  return (await res.json()) as AddOpeningResult;
}
