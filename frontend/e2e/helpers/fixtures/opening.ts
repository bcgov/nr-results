import type { Request } from '@playwright/test';

import { reply, type MockApi } from '../mockApi';

/**
 * Canned answers for one made-up opening, for the mocked write specs
 * (e2e/mocked/opening-writes.spec.ts). Nothing here is environment data: the
 * opening, its client, comments and attachments are invented. Shapes follow the
 * backend views (opening.tombstone.Tombstone, opening.comment.CommentViews,
 * opening.attachment.AttachmentViews, opening.inquiry.OpeningInquiry).
 */

export const OPENING_ID = 1001;

/** The API path of the opening (after `/api`). */
export const OPENING_API = `/v1/results/openings/${OPENING_ID}`;

/** The 13 tombstone keys (backend TombstoneKeys); every write sends them back as its keyCheck. */
export const KEYS = {
  orgUnitNo: '1',
  clientNumber: '00012345',
  clientLocnCode: '00',
  openingNumber1: '93Z',
  openingNumber2: '001',
  openingNumber3: '1.1',
  openingNumber4: '7',
  openingId: String(OPENING_ID),
  licenseeOpeningId: 'E2E-LIC-1',
  forestFileId: 'E2E001',
  cuttingPermitId: '1',
  timberMark: 'E2E01',
  cutBlockId: '7',
};

/** The keyCheck an unchanged tombstone sends (backend TombstoneKeyCheck, legacy performKeyChangedTest). */
export const KEY_CHECK = { openingId: OPENING_ID, loaded: KEYS, current: KEYS };

/**
 * The tombstone. `editEnabled` and `canUpdate` are true for every role, so a
 * read-only role's disabled buttons prove the SPA's own WebADE checks, not the
 * opening's write fence.
 */
export const tombstone = (overrides: Record<string, unknown> = {}) => ({
  keys: KEYS,
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'E2E FOREST PRODUCTS LTD.',
  exhibitAArea: '20.0',
  disturbanceGrossArea: '18.5',
  narArea: '16.0',
  forestCoverArea: '18.5',
  openingGrossArea: '20.0',
  openCategoryCode: 'FTML',
  openingRevisionCount: 7,
  editEnabled: true,
  canUpdate: true,
  ...overrides,
});

/** The shell's own calls: the tombstone, report catalog, and the code lists (empty unless a spec adds one). */
export const shellApi = (): MockApi => ({
  [`GET ${OPENING_API}/tombstone`]: tombstone(),
  'GET /v1/results/reports': [],
  'GET ^/v1/results/code-lists/': [],
});

// ---------------------------------------------------------------- comments (RESULTS130/131/132)

export const COMMENTS_API = `${OPENING_API}/comments`;

const code = (c: string, description: string) => ({
  code: c,
  description,
  effectiveDate: '1990-01-01',
  expiryDate: '9999-12-31',
});

/** RESULTS_CODE_LISTS.GET_SILV_COMM_TYP_FILTER('OPEN'), made up. */
export const COMMENT_TYPES = [code('GENERAL', 'General'), code('STOCKING', 'Stocking')];

export const commentHeader = {
  orgDescription: 'E2E Natural Resource District',
  clientNumber: KEYS.clientNumber,
  clientLocn: KEYS.clientLocnCode,
  clientName: 'E2E FOREST PRODUCTS LTD.',
  openingId: String(OPENING_ID),
  openingNo: '93Z 001 1.1 7',
  forestFileId: KEYS.forestFileId,
  cuttingPermitId: KEYS.cuttingPermitId,
  cutBlockId: KEYS.cutBlockId,
  openCategory: 'FTML',
  status: 'Approved',
  openingLocnName: 'E2E Creek',
  standardsUnitId: '',
  projectId: '',
};

export interface CommentFixture {
  commentId: number;
  type: string;
  commentDate: string;
  commentText: string;
  revisionCount: number;
}

export const COMMENTS: readonly CommentFixture[] = [
  {
    commentId: 501,
    type: 'GENERAL',
    commentDate: '2026-01-15',
    commentText: 'E2E: brushing planned for spring.',
    revisionCount: 4,
  },
  {
    commentId: 502,
    type: 'GENERAL',
    commentDate: '2026-03-02',
    commentText: 'E2E: survey crew booked.',
    revisionCount: 1,
  },
];

/** RESULTS132 view of one comment, or of a blank one (`c` null). */
export const commentDetail = (c: CommentFixture | null, type = 'GENERAL') => ({
  header: commentHeader,
  source: 'OPEN',
  type: c?.type ?? type,
  typeDescription: 'General',
  silvMilestoneType: null,
  commentId: c?.commentId ?? null,
  commentDate: c?.commentDate ?? null,
  updateUserid: c ? 'IDIR\\E2EROLE' : null,
  commentText: c?.commentText ?? null,
  revisionCount: c?.revisionCount ?? null,
  statusLocked: false,
});

/**
 * The comment endpoints over an in-memory store, so a save or delete shows up
 * in the next list or editor load as it would against the server. Writes are
 * left to the spec, which states what each answers.
 */
export const commentsApi = (store: Map<number, CommentFixture>): MockApi => ({
  ...shellApi(),
  'GET /v1/results/code-lists/results.lookup.silvCommTypCodesFiltered': COMMENT_TYPES,
  [`GET ${COMMENTS_API}`]: (request: Request) => ({
    header: commentHeader,
    source: 'OPEN',
    type: new URL(request.url()).searchParams.get('type'),
    statusLocked: false,
    rows: [...store.values()].map(({ commentId, type, commentDate, commentText }) => ({
      commentId,
      type,
      commentDate,
      commentText,
    })),
  }),
  [`GET ${COMMENTS_API}/new`]: (request: Request) =>
    commentDetail(null, new URL(request.url()).searchParams.get('type') ?? 'GENERAL'),
  [`GET ^${COMMENTS_API}/(\\d+)$`]: (_request: Request, match: RegExpMatchArray) => {
    const c = store.get(Number(match[1]));
    return c ? commentDetail(c) : reply(404, { message: 'The comment could not be found.' });
  },
});

// ---------------------------------------------------------------- attachments (RESULTS401)

export const ATTACHMENTS_API = `${OPENING_API}/attachments`;

export const ATTACHMENTS = [
  {
    fileId: 9001,
    description: 'E2E site plan',
    fileName: 'e2e-site-plan.pdf',
    fileSizeKb: '12.50',
    mimeTypeCode: 'PDF',
    updateUserid: 'IDIR\\E2EROLE',
    revisionCount: 2,
  },
  {
    fileId: 9002,
    description: 'E2E survey notes',
    fileName: 'e2e-survey.txt',
    fileSizeKb: '0.75',
    mimeTypeCode: 'TXT',
    updateUserid: 'IDIR\\E2EROLE',
    revisionCount: 1,
  },
];

export type AttachmentFixture = (typeof ATTACHMENTS)[number];

export const attachmentList = (rows: readonly AttachmentFixture[]) => ({
  openingId: OPENING_ID,
  rows,
});

// ---------------------------------------------------------------- Opening Inquiry (RESULTS301)

/** RESULTS_301_OPENING_INQUIRY GET (backend OpeningInquiry); '' is NULL. */
export const inquiry = (overrides: Record<string, unknown> = {}) => ({
  openingId: OPENING_ID,
  openingNumber1: KEYS.openingNumber1,
  openingNumber2: KEYS.openingNumber2,
  openingNumber3: KEYS.openingNumber3,
  openingNumber4: KEYS.openingNumber4,
  licenseeOpeningId: KEYS.licenseeOpeningId,
  spExemptInd: 'N',
  openCategoryCode: 'FTML',
  openCategoryDesc: 'Forest Tenure - Major Licensee',
  tenureAdminOrgNo: '1',
  tenureAdminOrgDesc: 'E2E Natural Resource District',
  tenureTypeCode: 'B07',
  tenureTypeDesc: 'E2E Tenure',
  blockStatusSt: 'HC',
  blockStatusDesc: 'Harvesting Completed',
  adminDistrictNo: '1',
  adminDistrictDesc: 'E2E Natural Resource District',
  tsbNumber: '',
  tsbDescriptionDisplay: '',
  tsbDisplayOnly: 'Y',
  mgmtUnitTypeCode: 'U',
  mgmtUnitTypeDesc: 'Timber Supply Area',
  mgmtUnitId: '99',
  mgmtUnitIdDesc: 'E2E TSA',
  actHarvStartDt: '2024-06-01',
  prevStandTypeCode: '',
  prevTreeSpp1Code: '',
  prevTreeSpp2Code: '',
  ageClassCode: '',
  prevHeightClassCode: '',
  prevStockingClassCode: '',
  prevSiteIndex: '18',
  prevSiteIndexSourceCode: '',
  maxAllowPermntAccessPct: '7',
  openingGrossArea: '20.0',
  updateUserid: 'IDIR\\E2EROLE',
  updateTimestamp: '2026-04-01',
  revisionCount: 7,
  distAdminZone: '',
  openingLocnName: 'E2E Creek',
  originalApproval: '2024-01-10',
  postHarvOverdueInd: 'No',
  regenOverdueInd: 'No',
  freeGrowOverdueInd: 'No',
  commentInd: 'Yes',
  openingSpatialDate: '',
  silvMapCategoryCode: '',
  spatialInd: 'No',
  isBcTimberSales: 'N',
  currentAmendment: '',
  milestones: {
    phDeclaredInd: 'N',
    phDeclaredDate: '',
    rgDueDate: '2028-06-01',
    rgDeclaredInd: 'N',
    rgDeclaredDate: '',
    rgOffsetYrs: '4',
    fgDueDate: '2039-06-01',
    fgDeclaredInd: 'N',
    fgDeclaredDate: '',
    fgOffsetYrs: '15',
    extentFeasibleDeclaredInd: 'N',
  },
  frpaAppInd: 'N',
  maps: [],
  messages: [],
  ...overrides,
});

/** The editable 301 fields of {@link inquiry} as the screen loads them (InquiryEdit). */
export const INQUIRY_EDIT = {
  openingNumber1: KEYS.openingNumber1,
  openingNumber2: KEYS.openingNumber2,
  openingNumber3: KEYS.openingNumber3,
  openingNumber4: KEYS.openingNumber4,
  licenseeOpeningId: KEYS.licenseeOpeningId,
  spExemptInd: 'N',
  openingStatusCode: 'APP',
  openCategoryCode: 'FTML',
  distAdminZone: '',
  tsbNumber: '',
  prevStandTypeCode: '',
  prevTreeSpp1Code: '',
  prevTreeSpp2Code: '',
  ageClassCode: '',
  prevHeightClassCode: '',
  prevStockingClassCode: '',
  prevSiteIndex: '18',
  prevSiteIndexSourceCode: '',
  maxAllowPermntAccessPct: '7',
  openingGrossArea: '20.0',
  includeExhibitAInd: 'N',
};
