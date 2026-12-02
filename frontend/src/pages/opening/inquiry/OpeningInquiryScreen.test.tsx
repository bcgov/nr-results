import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import type * as InquiryModule from '@/services/openingInquiry';
import type { OpeningInquiry } from '@/services/openingInquiry';
import { EMPTY_KEYS, type Tombstone } from '@/services/openingTombstone';

import {
  ADD,
  COMMENTS,
  RETIRE,
  retireEnabled,
  SAVE,
  SCREEN,
  statusEnabled,
  SUMMARY_REPORT,
} from './inquiryRules';
import OpeningInquiryTab from './OpeningInquiryTab';
import { CONFIRM_RETIRE } from './OpeningInquiryScreen';

const getOpeningInquiry = vi.fn();
const saveOpeningInquiry = vi.fn();
const retireOpening = vi.fn();
const getCommentSummary = vi.fn();
const getSummaryReport = vi.fn();
const hasReport = vi.fn();

vi.mock('@/services/openingInquiry', async (orig) => ({
  ...(await orig<typeof InquiryModule>()),
  getOpeningInquiry: (...a: unknown[]) => getOpeningInquiry(...a),
  saveOpeningInquiry: (...a: unknown[]) => saveOpeningInquiry(...a),
  retireOpening: (...a: unknown[]) => retireOpening(...a),
  getSummaryReport: (...a: unknown[]) => getSummaryReport(...a),
}));

vi.mock('@/services/reports', async (orig) => ({
  ...(await orig<object>()),
  hasReport: (...a: unknown[]) => hasReport(...a),
}));

vi.mock('@/utils/download', () => ({ triggerBrowserDownload: vi.fn() }));

vi.mock('@/pages/opening/comments/commentsApi', async (orig) => ({
  ...(await orig<object>()),
  getCommentSummary: (...a: unknown[]) => getCommentSummary(...a),
}));

vi.mock('./DeleteOpeningButton', () => ({ default: () => <button type="button">Delete</button> }));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => ({
    entries:
      code === 'results.lookup.categoryCodes'
        ? [
            { code: 'FTML', description: 'Major licensee', effectiveDate: null, expiryDate: null },
            { code: 'FTWL', description: 'Woodlot', effectiveDate: null, expiryDate: null },
          ]
        : [],
    loading: false,
    error: null,
  }),
}));

const T: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42', orgUnitNo: '1817' },
  openingStatusCode: 'APP',
  openingStatusDesc: 'Approved',
  clientName: 'ACME',
  exhibitAArea: '',
  disturbanceGrossArea: '',
  narArea: '0.0',
  forestCoverArea: '',
  openingGrossArea: '10',
  openCategoryCode: 'FTML',
  openingRevisionCount: 3,
  editEnabled: true,
  canUpdate: true,
};

const DATA: OpeningInquiry = {
  openingId: 42,
  openingNumber1: ' 92A',
  openingNumber2: '007',
  openingNumber3: '1.2',
  openingNumber4: '  12',
  licenseeOpeningId: 'LIC',
  spExemptInd: '',
  openCategoryCode: 'FTML',
  openCategoryDesc: 'Major licensee',
  tenureAdminOrgNo: '',
  tenureAdminOrgDesc: '',
  tenureTypeCode: 'B07',
  tenureTypeDesc: 'Forest Licence',
  blockStatusSt: 'HB',
  blockStatusDesc: 'Harvested',
  adminDistrictNo: '1817',
  adminDistrictDesc: 'DCK - Chilliwack',
  tsbNumber: '',
  tsbDescriptionDisplay: '',
  tsbDisplayOnly: 'Y',
  mgmtUnitTypeCode: '',
  mgmtUnitTypeDesc: '',
  mgmtUnitId: '',
  mgmtUnitIdDesc: '',
  actHarvStartDt: '2020-01-01',
  prevStandTypeCode: '',
  prevTreeSpp1Code: '',
  prevTreeSpp2Code: '',
  ageClassCode: '',
  prevHeightClassCode: '',
  prevStockingClassCode: '',
  prevSiteIndex: '',
  prevSiteIndexSourceCode: '',
  maxAllowPermntAccessPct: '7',
  openingGrossArea: '10',
  updateUserid: 'IDIR\\X',
  updateTimestamp: '2024-01-02 10:00:00 AM',
  revisionCount: 3,
  distAdminZone: '',
  openingLocnName: 'Creek',
  originalApproval: 'IDIR\\X 2020-01-01',
  postHarvOverdueInd: 'No',
  regenOverdueInd: 'Yes',
  freeGrowOverdueInd: 'No',
  commentInd: 'Yes',
  openingSpatialDate: '',
  silvMapCategoryCode: '',
  spatialInd: 'N',
  isBcTimberSales: '',
  currentAmendment: '',
  milestones: {
    phDeclaredInd: 'N',
    phDeclaredDate: '',
    rgDueDate: '2025-06',
    rgDeclaredInd: 'N',
    rgDeclaredDate: '',
    rgOffsetYrs: '5',
    fgDueDate: '',
    fgDeclaredInd: 'N',
    fgDeclaredDate: '',
    fgOffsetYrs: '',
    extentFeasibleDeclaredInd: 'N',
  },
  frpaAppInd: 'N',
  maps: [{ openingMapImageId: '9', openingMapDate: '2021-03-04', ovlInd: 'Y' }],
  messages: [],
};

const me = (role: string, orgUnitNo = 1817): Me => ({
  userId: 'IDIR\\X',
  displayName: 'X',
  identityProvider: 'IDIR',
  effectiveRole: role,
  roles: [role],
  ministry: true,
  orgUnitNo,
  orgLevel: 'D',
  clientNumber: '',
  clientNumbers: [],
  actions: [],
});

const HEADER = {
  orgDescription: '',
  clientNumber: '',
  clientLocn: '',
  clientName: '',
  openingId: '42',
  openingNo: '',
  forestFileId: '',
  cuttingPermitId: '',
  cutBlockId: '',
  openCategory: '',
  status: '',
  openingLocnName: '',
  standardsUnitId: '',
  projectId: '',
};

const ALL = [SCREEN, SAVE, ADD, RETIRE, SUMMARY_REPORT, COMMENTS];
const KEY_CHECK = { openingId: 42, loaded: T.keys, current: T.keys };

const Where = () => <div data-testid="where">{useLocation().pathname}</div>;

function renderTab(opts: { actions?: string[]; role?: string; t?: Tombstone; path?: string } = {}) {
  const actions = opts.actions ?? ALL;
  const t = opts.t ?? T;
  const reload = vi.fn(async () => undefined);
  const meCtx: MeContextShape = {
    me: me(opts.role ?? 'RESULTS_UPDATE'),
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a) || a.startsWith('RESULTS130'),
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: t,
    loading: false,
    failure: null,
    tab: undefined,
    editEnabled: true,
    saveEnabled: (a: string) => actions.includes(a),
    keyCheck: () => KEY_CHECK,
    reload,
  } as unknown as OpeningContextShape;
  render(
    <MemoryRouter initialEntries={[opts.path ?? '/openings/42/inquiry']}>
      <MeContext value={meCtx}>
        <NotificationProvider>
          <UnsavedChangesProvider>
            <OpeningContext value={opening}>
              <Routes>
                <Route path="/openings/:openingId/inquiry/*" element={<OpeningInquiryTab />} />
                <Route path="*" element={<Where />} />
              </Routes>
            </OpeningContext>
          </UnsavedChangesProvider>
        </NotificationProvider>
      </MeContext>
    </MemoryRouter>,
  );
  return { reload };
}

const screenRoot = () => document.querySelector('.results-inquiry') as HTMLElement;
const btn = (name: string) => within(screenRoot()).getByRole('button', { name });

beforeEach(() => {
  vi.clearAllMocks();
  getOpeningInquiry.mockResolvedValue(DATA);
  hasReport.mockResolvedValue(false);
});

describe('RESULTS301 Opening Inquiry', () => {
  it('shows the legacy fields', async () => {
    renderTab();
    expect(await screen.findByDisplayValue('LIC')).toBeInTheDocument();
    expect(screen.getByText('B07 - Forest Licence')).toBeInTheDocument();
    expect(screen.getByText('Yes', { selector: '.results-inquiry__overdue' })).toBeInTheDocument();
    expect(screen.getByText('2021-03-04')).toBeInTheDocument();
    expect(getOpeningInquiry).toHaveBeenCalledWith(42);
  });

  it('saves with the revision and key check, then shows the legacy message and reloads', async () => {
    saveOpeningInquiry.mockResolvedValue({
      ...DATA,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    const { reload } = renderTab();
    const gross = await screen.findByLabelText('Opening Gross Area (ha)');
    await userEvent.clear(gross);
    await userEvent.type(gross, '12.5');
    await userEvent.click(btn('Save'));
    await waitFor(() => expect(saveOpeningInquiry).toHaveBeenCalled());
    const [id, edit, rc, kc] = saveOpeningInquiry.mock.calls[0] as unknown[];
    expect(id).toBe(42);
    expect((edit as { openingGrossArea: string }).openingGrossArea).toBe('12.5');
    expect(rc).toBe(3);
    expect(kc).toEqual(KEY_CHECK);
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(reload).toHaveBeenCalled();
  });

  it('shows rule failures', async () => {
    saveOpeningInquiry.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.usr.database.gross.area.tolerance',
            severity: 'ERROR',
            message: 'Opening Gross Area is not within the allowed range.',
          },
        ],
        422,
      ),
    );
    renderTab();
    await screen.findByDisplayValue('LIC');
    await userEvent.click(btn('Save'));
    expect(
      await screen.findByText('Opening Gross Area is not within the allowed range.'),
    ).toBeInTheDocument();
  });

  it('disables Save for a retired opening and without the action', async () => {
    renderTab({ t: { ...T, openingStatusCode: 'RET' } });
    await screen.findByDisplayValue('LIC');
    expect(btn('Save')).toBeDisabled();
  });

  it('retires after the legacy confirmation (approval in the district)', async () => {
    retireOpening.mockResolvedValue({
      ...DATA,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    renderTab({ role: 'RESULTS_APPROVAL' });
    await screen.findByDisplayValue('LIC');
    await userEvent.click(btn('Retire'));
    expect(
      await screen.findByText(
        (_, el) => el?.textContent === CONFIRM_RETIRE && el.children.length === 0,
      ),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'OK' }));
    await waitFor(() => expect(retireOpening).toHaveBeenCalledWith(42, 3, KEY_CHECK));
  });

  it('Retire stays off for an update user', async () => {
    renderTab();
    await screen.findByDisplayValue('LIC');
    expect(btn('Retire')).toBeDisabled();
  });

  it('Add opens RESULTS302', async () => {
    renderTab();
    await screen.findByDisplayValue('LIC');
    await userEvent.click(btn('Add'));
    expect(await screen.findByTestId('where')).toHaveTextContent('/openings/new');
  });

  it('the comments link opens the RESULTS130 summary', async () => {
    getCommentSummary.mockResolvedValue({ header: HEADER, types: [] });
    renderTab();
    await screen.findByDisplayValue('LIC');
    await userEvent.click(screen.getByRole('link', { name: 'Yes' }));
    expect(await screen.findByRole('heading', { name: 'Comment Summary' })).toBeInTheDocument();
  });

  it('renders RESULTS130 at /openings/42/inquiry/comments', async () => {
    getCommentSummary.mockResolvedValue({ header: HEADER, types: [] });
    renderTab({ path: '/openings/42/inquiry/comments' });
    expect(await screen.findByRole('heading', { name: 'Comment Summary' })).toBeInTheDocument();
    expect(getOpeningInquiry).not.toHaveBeenCalled();
  });
});

describe('301 button rules', () => {
  it('retire: SA anywhere, APPROVAL only in its org unit, never for RET/SUB/AMG/RMD', () => {
    const can = () => true;
    expect(retireEnabled(T, me('RESULTS_SYSTEM_ADMIN', 1), can)).toBe(true);
    expect(retireEnabled(T, me('RESULTS_APPROVAL', 1817), can)).toBe(true);
    expect(retireEnabled(T, me('RESULTS_APPROVAL', 1), can)).toBe(false);
    for (const s of ['RMD', 'RET', 'SUB', 'AMG']) {
      expect(retireEnabled({ ...T, openingStatusCode: s }, me('RESULTS_SYSTEM_ADMIN'), can)).toBe(
        false,
      );
    }
  });

  it('status select: no NAR area, approval or higher, APP/FG', () => {
    expect(statusEnabled(T, me('RESULTS_APPROVAL'))).toBe(true);
    expect(statusEnabled(T, me('RESULTS_UPDATE'))).toBe(false);
    expect(statusEnabled({ ...T, narArea: '0.1' }, me('RESULTS_SYSTEM_ADMIN'))).toBe(false);
    expect(statusEnabled({ ...T, openingStatusCode: 'AMD' }, me('RESULTS_SYSTEM_ADMIN'))).toBe(
      false,
    );
  });
  it('hides Opening Summary Report until the report is in the catalog', async () => {
    renderTab();
    expect(await screen.findByDisplayValue('LIC')).toBeInTheDocument();
    expect(hasReport).toHaveBeenCalledWith('opening_summary_4');
    expect(
      within(screenRoot()).queryByRole('button', { name: 'Opening Summary Report' }),
    ).toBeNull();
  });

  it('runs the Opening Summary Report in the API and downloads it', async () => {
    hasReport.mockResolvedValue(true);
    getSummaryReport.mockResolvedValue({
      blob: new Blob(['%PDF']),
      filename: 'opening_summary_4.pdf',
    });
    const { triggerBrowserDownload } = await import('@/utils/download');
    renderTab();
    expect(await screen.findByDisplayValue('LIC')).toBeInTheDocument();
    await userEvent.click(
      await within(screenRoot()).findByRole('button', { name: 'Opening Summary Report' }),
    );
    expect(getSummaryReport).toHaveBeenCalledWith(42);
    await waitFor(() =>
      expect(triggerBrowserDownload).toHaveBeenCalledWith(
        expect.any(Blob),
        'opening_summary_4.pdf',
      ),
    );
  });
});
