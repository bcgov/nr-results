import type { TombstoneKeyCheck } from '@/services/openingTombstone';

import type { Application, Frpa108View, Regime, RegimeRequest, SaveRequest } from './frpa108Api';

/** Legacy screen action; buttons are `${A108}/<label>` (webade-action-grants.csv). */
export const A108 = 'RESULTS108FRPAAPPACTION';
export const A = {
  go: `${A108}/Go`,
  clear: `${A108}/Clear`,
  addNew: `${A108}/Add New`,
  prev: `${A108}/<`,
  next: `${A108}/>`,
  save: `${A108}/Save`,
  submit: `${A108}/Submit`,
  delete: `${A108}/Delete`,
  saveActivity: `${A108}/Save Activity`,
  updateActivity: `${A108}/Update Activity`,
  deleteActivity: `${A108}/Delete Activity`,
  cancel: `${A108}/Cancel`,
  approve: `${A108}/Approve`,
  notApprove: `${A108}/Not Approve`,
  preApprove: `${A108}/Pre-Approve`,
  view: `${A108}/View`,
  forestCover: `${A108}/Forest Cover Details`,
  stockingStandard: `${A108}/Frpa Stocking Standard`,
  selectDisturbance: `${A108}/Select Disturbance`,
  searchMethod: `${A108}/searchMethod`,
  searchTenure: `${A108}/searchTenure`,
  history: `${A108}/History`,
} as const;

/** confirmDelete.js. */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';
/** confirmPreApprove.jsp (the wording says "Amendment" for every inbox type, kept). */
export const CONFIRM_PRE_APPROVE = 'About to Pre-Approve an Amendment. Do you wish to proceed?';
/** descriptionMandatoryCheck alert. */
export const DESCRIPTION_REQUIRED = 'The description field must be entered.';
/** Shown when no application id exists (JSP italic warning). */
export const SAVE_FIRST =
  'FRPA Application must be saved before a Planned Activity Regime can be saved';
/** MaxAttachmentsValidator. */
export const MAX_ATTACHMENTS = 5;

export const ELIGIBILITY: readonly [keyof AppForm, string][] = [
  [
    'obligationMetInd',
    'Obligation cannot be met without significant extra expense due to the damaging event.',
  ],
  ['causeDamageInd', 'Obligation holder did not cause or contribute to the cause of the damage.'],
  [
    'officiallyInducedErrorInd',
    'Obligation holder contributed to the cause of the damage but only as a result of an officially induced error.',
  ],
  [
    'dueDiligenceInd',
    'Obligation holder exercised due diligence in relation to the cause of the damage.',
  ],
];

export const AUTHORIZATION =
  'I am authorized by the holder of these silviculture obligations to make this submission and I confirm that I have the appropriate professional designation to make this submission.';

/** The application part of the form (legacy dataBean fields). */
export interface AppForm {
  disAtuId: string;
  preEventForestCoverDate: string;
  postEventForestCoverDate: string;
  obligationReliefInd: string;
  obligationMetInd: string;
  causeDamageInd: string;
  officiallyInducedErrorInd: string;
  dueDiligenceInd: string;
  authorizationCheckedInd: string;
  rejectComment: string;
}

export const EMPTY_APP_FORM: AppForm = {
  disAtuId: '',
  preEventForestCoverDate: '',
  postEventForestCoverDate: '',
  obligationReliefInd: 'N',
  obligationMetInd: 'N',
  causeDamageInd: 'N',
  officiallyInducedErrorInd: 'N',
  dueDiligenceInd: 'N',
  authorizationCheckedInd: 'N',
  rejectComment: '',
};

export function appFormOf(a: Application | null): AppForm {
  if (!a) return EMPTY_APP_FORM;
  return {
    disAtuId: String(a.disturbance.activityTreatmentUnitId),
    preEventForestCoverDate: a.preEventForestCoverDate,
    postEventForestCoverDate: a.postEventForestCoverDate,
    obligationReliefInd: a.obligationReliefInd || 'N',
    obligationMetInd: a.obligationMetInd || 'N',
    causeDamageInd: a.causeDamageInd || 'N',
    officiallyInducedErrorInd: a.officiallyInducedErrorInd || 'N',
    dueDiligenceInd: a.dueDiligenceInd || 'N',
    authorizationCheckedInd: a.authorizationCheckedInd || 'N',
    rejectComment: a.rejectComment,
  };
}

export const sameForm = (a: AppForm, b: AppForm) =>
  (Object.keys(a) as (keyof AppForm)[]).every((k) => a[k] === b[k]);

export function saveRequest(
  f: AppForm,
  a: Application | null,
  keyCheck: TombstoneKeyCheck | null,
): SaveRequest {
  return {
    applicationId: a?.applicationId ?? null,
    revisionCount: a?.revisionCount ?? null,
    disAtuId: f.disAtuId,
    preEventForestCoverDate: f.preEventForestCoverDate,
    postEventForestCoverDate: f.postEventForestCoverDate,
    obligationReliefInd: f.obligationReliefInd,
    obligationMetInd: f.obligationMetInd,
    causeDamageInd: f.causeDamageInd,
    officiallyInducedErrorInd: f.officiallyInducedErrorInd,
    dueDiligenceInd: f.dueDiligenceInd,
    authorizationCheckedInd: f.authorizationCheckedInd,
    keyCheck,
  };
}

/** The planned activity regime editor (legacy p_silv_* fields). */
export interface RegimeForm {
  regime: Regime | null;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvFundSourceCode: string;
  treatmentAmount: string;
  fundingCost: string;
  activityLicenseeId: string;
}

export const EMPTY_REGIME: RegimeForm = {
  regime: null,
  silvBaseCode: '',
  silvTechniqueCode: '',
  silvMethodCode: '',
  silvFundSourceCode: '',
  treatmentAmount: '',
  fundingCost: '',
  activityLicenseeId: '',
};

/** Update Activity (handleUpdate): the row's values into the editor. */
export const regimeFormOf = (r: Regime): RegimeForm => ({
  regime: r,
  silvBaseCode: r.baseCode,
  silvTechniqueCode: r.techniqueCode,
  silvMethodCode: r.methodCode,
  silvFundSourceCode: r.fundSourceCode,
  treatmentAmount: r.treatmentAmount,
  fundingCost: r.plannedTreatmentCost,
  activityLicenseeId: r.activityLicenseeId,
});

export const regimeDirty = (f: RegimeForm) =>
  f.regime
    ? JSON.stringify(regimeFormOf(f.regime)) !== JSON.stringify(f)
    : JSON.stringify(EMPTY_REGIME) !== JSON.stringify(f);

export const regimeRequest = (
  f: RegimeForm,
  keyCheck: TombstoneKeyCheck | null,
): RegimeRequest => ({
  regimeId: f.regime?.regimeId ?? null,
  regimeRevisionCount: f.regime?.revisionCount ?? null,
  silvBaseCode: f.silvBaseCode,
  silvTechniqueCode: f.silvTechniqueCode,
  silvMethodCode: f.silvMethodCode,
  silvFundSourceCode: f.silvFundSourceCode,
  treatmentAmount: f.treatmentAmount,
  fundingCost: f.fundingCost,
  activityLicenseeId: f.activityLicenseeId,
  keyCheck,
});

/**
 * Sil67 processMethodSearchResults: the picked base / technique / method are taken only when the
 * editor's base is blank or the same base.
 */
export function applyActivityCode(
  f: RegimeForm,
  row: { silvBaseCode: string; silvTechniqueCode: string | null; silvMethodCode: string | null },
): RegimeForm {
  if (!row.silvBaseCode) return f;
  if (f.silvBaseCode !== '' && f.silvBaseCode !== row.silvBaseCode) return f;
  return {
    ...f,
    silvBaseCode: row.silvBaseCode,
    silvTechniqueCode: row.silvTechniqueCode ?? '',
    silvMethodCode: row.silvMethodCode ?? '',
  };
}

/** getPreviousIsEnabled / getNextIsEnabled (paging is off in approve/reject mode). */
export const canPrevious = (v: Frpa108View | null, approveMode: boolean) =>
  !approveMode && !!v && v.numberOfApps > 0 && (v.selectedRecord ?? 1) > 1;
export const canNext = (v: Frpa108View | null, approveMode: boolean) =>
  !approveMode && !!v && v.numberOfApps > 0 && (v.selectedRecord ?? 1) < v.numberOfApps;

/** The status shown: "CODE - Description" when an application exists. */
export const statusText = (a: Application | null) => (a ? `${a.statusCode} - ${a.statusDesc}` : '');
