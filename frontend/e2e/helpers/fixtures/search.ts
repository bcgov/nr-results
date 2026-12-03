import type { Page, Request } from '@playwright/test';

import { reply, type MockApi } from '../mockApi';
import type { MockUser } from '../mockSession';

/**
 * Canned answers for the search screens (e2e/mocked/searches.spec.ts). Every code,
 * id, client and row is made up; nothing here is environment data.
 */

/** May open every search: the Search menu (ADMIN) and Projects Search (PROJECT_UPDATE). */
export const SEARCH_USER: MockUser = { roles: ['RESULTS_SYSTEM_ADMIN', 'RESULTS_PROJECT_UPDATE'] };

const code = (c: string, description: string, expiryDate: string | null = null) => ({
  code: c,
  description,
  effectiveDate: '2000-01-01',
  expiryDate,
});

/**
 * GET /v1/results/code-lists/<lookup> (backend codes.CodeEntry), by lookup code.
 * Lists a screen asks for but no test needs answer empty.
 */
export const CODE_LISTS: Record<string, ReturnType<typeof code>[]> = {
  'sil.lookup.districtOrgUnitCode': [
    code('1001', 'DAA - Alpha Made-up District'),
    code('1002', 'DBB - Beta Made-up District'),
  ],
  'sil.lookup.orgunit': [
    code('1001', 'DAA - Alpha Made-up District'),
    code('1002', 'DBB - Beta Made-up District'),
  ],
  'sil.lookup.blockStatus': [code('HB', 'Harvested'), code('PB', 'Planned')],
  'sil.lookup.openCategory': [code('FTML', 'Made-up Major Licence')],
  'sil.lookup.openingStatus': [code('APP', 'Approved'), code('DFT', 'Draft')],
  'results.lookup.categoryCodes': [code('FTML', 'Made-up Major Licence')],
  // Admin zones are "<org unit>|<zone>" (ResultsCodesManager.getAdminZones()).
  'results.lookup.allAdminZones': [code('1001|ZA', 'Alpha Zone'), code('1002|ZB', 'Beta Zone')],
  'results.lookup.baseCodes': [
    code('PL', 'Planting'),
    code('SU', 'Survey'),
    code('XX', 'Retired Base', '2001-01-01'),
  ],
  'sil.lookup.baseCodes': [code('PL', 'Planting'), code('SU', 'Survey')],
  'results.lookup.techniqueCodes': [code('CP', 'Container Planting')],
  'results.lookup.methodCodes': [code('HAND', 'Hand')],
  'results.lookup.silvFundSrceCodes': [code('BCT', 'Made-up Fund')],
  'results.lookup.silvTreeSpCodes': [code('FDI', 'Interior Douglas-fir'), code('PLI', 'Pine')],
  'results.lookup.stndsRegStatCodes': [code('APP', 'Approved'), code('DFT', 'Draft')],
  'results.lookup.projectStatus': [code('P', 'Planned'), code('C', 'Complete')],
};

export const codeListApi: MockApi = {
  'GET ^/v1/results/code-lists/([^/]+)$': (_r: Request, m: RegExpMatchArray) =>
    CODE_LISTS[decodeURIComponent(m[1])] ?? [],
};

/** One page of a legacy search (backend struct.v1.PagedResult), 50 rows per page. */
export const paged = <T>(
  content: T[],
  extra: { page?: number; totalElements?: number; [k: string]: unknown } = {},
) => ({
  content,
  page: 0,
  size: 50,
  totalElements: content.length,
  messages: [],
  ...extra,
});

/**
 * A 422 business-rule refusal as the backend sends it (RestExceptionHandler.ruleResponse:
 * ApiError with `subErrors` of ApiRuleError, `message` the first rule's text), which
 * lib/ruleErrors.ts toRuleFailure reads. One rule per [message, field?] pair.
 */
export const rules = (...items: [message: string, field?: string][]) =>
  reply(422, {
    status: 'UNPROCESSABLE_ENTITY',
    message: items[0][0],
    subErrors: items.map(([message, field]) => ({
      key: 'e2e.rule',
      severity: 'ERROR',
      ...(field ? { field } : {}),
      message,
    })),
  });

/** The next request to `/api<path>` with `method`; `path` is matched exactly on the pathname. */
export const nextCall = (page: Page, method: string, path: string): Promise<Request> =>
  page.waitForRequest((r) => r.method() === method && new URL(r.url()).pathname === `/api${path}`);

/** The `page` query parameter of a search request. */
export const pageParam = (r: Request): string | null => new URL(r.url()).searchParams.get('page');

/**
 * Counts the requests to `/api<path>` with `method` from now on, so a test can show
 * nothing was sent (read `.count` after a locator wait has settled the screen).
 */
export const countCalls = (page: Page, method: string, path: string) => {
  const counter = { count: 0 };
  page.on('request', (r) => {
    if (r.method() === method && new URL(r.url()).pathname === `/api${path}`) counter.count += 1;
  });
  return counter;
};

/** `n` copies of a row made by `make(i)`, for paging. */
export const rowsOf = <T>(n: number, make: (i: number) => T): T[] =>
  Array.from({ length: n }, (_, i) => make(i));
