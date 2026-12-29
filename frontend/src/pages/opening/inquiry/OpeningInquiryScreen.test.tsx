import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createRef, useCallback, useState, type FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { NotificationProvider } from '@/context/notification/NotificationProvider';
import {
  OpeningContext,
  type OpeningContextShape,
  type OpeningHeaderNotice,
  type OpeningHeaderSave,
} from '@/context/opening/OpeningContext';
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
import { RETIRE_CONFIRM_BODY, RetireOpeningModal } from './RetireOpeningModal';

const getOpeningInquiry = vi.fn();
const saveOpeningInquiry = vi.fn();
const retireOpening = vi.fn();
const getCommentSummary = vi.fn();

vi.mock('@/services/openingInquiry', async (orig) => ({
  ...(await orig<typeof InquiryModule>()),
  getOpeningInquiry: (...a: unknown[]) => getOpeningInquiry(...a),
  saveOpeningInquiry: (...a: unknown[]) => saveOpeningInquiry(...a),
  retireOpening: (...a: unknown[]) => retireOpening(...a),
}));

vi.mock('@/pages/opening/comments/commentsApi', async (orig) => ({
  ...(await orig<object>()),
  getCommentSummary: (...a: unknown[]) => getCommentSummary(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: (code: string) => ({
    entries:
      code === 'results.lookup.categoryCodes'
        ? [
            { code: 'FTML', description: 'Major licensee', effectiveDate: null, expiryDate: null },
            { code: 'FTWL', description: 'Woodlot', effectiveDate: null, expiryDate: null },
          ]
        : code === 'results.lookup.tsbNumberCodes'
          ? [{ code: '01', description: 'TSB One', effectiveDate: null, expiryDate: null }]
          : [],
    loading: false,
    error: null,
  }),
}));

const T: Tombstone = {
  keys: { ...EMPTY_KEYS, openingId: '42', orgUnitNo: '1817', cutBlockId: 'BLK1' },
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
  spExemptInd: 'N',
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
  isBcTimberSales: 'N',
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

const Where = () => <div data-testid="where">{useLocation().pathname + useLocation().search}</div>;

function renderTab(
  opts: {
    actions?: string[];
    role?: string;
    t?: Tombstone;
    path?: string;
    state?: unknown;
  } = {},
) {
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

  const Wrapper: FC = () => {
    const [headerSave, setHeaderSave] = useState<OpeningHeaderSave | null>(null);
    const [headerNotice, setHeaderNotice] = useState<OpeningHeaderNotice | null>(null);
    const clearHeaderNotice = useCallback(() => setHeaderNotice(null), []);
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
      headerSave,
      setHeaderSave,
      headerNotice,
      setHeaderNotice,
      clearHeaderNotice,
    } as unknown as OpeningContextShape;
    return (
      <OpeningContext value={opening}>
        {headerSave && (
          <button
            type="button"
            disabled={headerSave.disabled || headerSave.busy}
            onClick={headerSave.onSave}
          >
            Save changes
          </button>
        )}
        {headerNotice && (
          <div data-testid="header-notice" data-kind={headerNotice.kind}>
            <span>{headerNotice.title}</span>
            {headerNotice.messages?.map((m) => (
              <span key={m}>{m}</span>
            ))}
          </div>
        )}
        <Routes>
          <Route path="/openings/:openingId/inquiry/*" element={<OpeningInquiryTab />} />
          <Route path="*" element={<Where />} />
        </Routes>
      </OpeningContext>
    );
  };

  const entry = opts.state
    ? { pathname: opts.path ?? '/openings/42/inquiry', state: opts.state }
    : (opts.path ?? '/openings/42/inquiry');

  render(
    <MemoryRouter initialEntries={[entry]}>
      <MeContext value={meCtx}>
        <NotificationProvider>
          <UnsavedChangesProvider>
            <Wrapper />
          </UnsavedChangesProvider>
        </NotificationProvider>
      </MeContext>
    </MemoryRouter>,
  );
  return { reload };
}

beforeEach(() => {
  vi.clearAllMocks();
  getOpeningInquiry.mockResolvedValue(DATA);
});

describe('RESULTS301 Opening inquiry cards & conditional fields', () => {
  it('renders 5 white cards with sentence-case labels, Yes/No, named comments link, and em-dash empty values', async () => {
    renderTab();
    expect(await screen.findByDisplayValue('LIC')).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 2, name: 'Opening inquiry' })).toBeInTheDocument();
    for (const card of [
      'Opening',
      'Administration',
      'Key dates',
      'Pre-harvest stand label',
      'Maps',
    ]) {
      expect(screen.getByRole('region', { name: card })).toBeInTheDocument();
    }
    expect(screen.getByText('B07 - Forest Licence')).toBeInTheDocument();
    expect(screen.getByText('Yes', { selector: '.results-inquiry__overdue' })).toBeInTheDocument();
    expect(screen.getByText('2021-03-04')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Yes (view comments)' })).toBeInTheDocument();
    // Non-SysAdmin sees SP exempt as read-only label + Yes/No text (no dropdown).
    const openingCard = screen.getByRole('region', { name: 'Opening' });
    expect(within(openingCard).queryByRole('combobox', { name: /SP exempt/ })).toBeNull();
    expect(within(openingCard).getByText('SP exempt')).toBeInTheDocument();
    expect(within(openingCard).getByText('No')).toBeInTheDocument();
    // Old bottom action buttons and old report button are removed.
    expect(screen.queryByRole('button', { name: 'Save' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Delete' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Add' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Retire' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Opening Summary Report' })).toBeNull();
  });

  it('shows empty state copy when opening has no maps', async () => {
    getOpeningInquiry.mockResolvedValue({ ...DATA, maps: [] });
    renderTab();
    expect(await screen.findByText('No maps for this opening')).toBeInTheDocument();
    expect(
      screen.getByText('No site plan or forest cover maps exist for this opening.'),
    ).toBeInTheDocument();
  });

  it('marks required fields with aria-required and enforces conditional Inquiry-01b fields', async () => {
    getOpeningInquiry.mockResolvedValue({
      ...DATA,
      openCategoryCode: 'FTWL',
      tsbDisplayOnly: 'N',
      frpaAppInd: 'Y',
    });
    renderTab({ role: 'RESULTS_SYSTEM_ADMIN' });
    const openingCard = await screen.findByRole('region', { name: 'Opening' });
    const adminCard = screen.getByRole('region', { name: 'Administration' });
    const standCard = screen.getByRole('region', { name: 'Pre-harvest stand label' });

    // Required aria-required attributes.
    expect(within(openingCard).getByRole('combobox', { name: /Opening category/ })).toHaveAttribute(
      'aria-required',
      'true',
    );
    expect(within(openingCard).getByRole('combobox', { name: /SP exempt/ })).toHaveAttribute(
      'aria-required',
      'true',
    );
    expect(within(standCard).getByLabelText(/Opening gross area \(ha\)/)).toHaveAttribute(
      'aria-required',
      'true',
    );

    // Conditional Exhibit A checkbox for *WL category.
    expect(
      within(openingCard).getByRole('checkbox', { name: 'Include Exhibit A spatial' }),
    ).toBeInTheDocument();

    // Conditional Opening status dropdown with Tag when statusEnabled.
    const statusBtn = within(openingCard).getByRole('combobox', { name: 'Opening status' });
    expect(statusBtn).toHaveTextContent('Approved');
    await userEvent.click(statusBtn);
    expect(await within(openingCard).findByText('APP - Approved')).toBeInTheDocument();
    expect(within(openingCard).getByText('FG - Free growing')).toBeInTheDocument();

    // Conditional TSB dropdown when tsbDisplayOnly === 'N'.
    expect(within(adminCard).getByRole('combobox', { name: 'TSB' })).toBeInTheDocument();

    // Conditional FRPA 108 named link when frpaAppInd === 'Y'.
    const frpaLink = within(openingCard).getByRole('link', { name: 'Yes (view application)' });
    expect(frpaLink).toHaveAttribute('href', '/submission/frpa-108?openingId=42');
  });

  it('hides Opening status, Exhibit A, TSB dropdown, and FRPA 108 when conditions do not apply', async () => {
    renderTab({ role: 'RESULTS_UPDATE' });
    const openingCard = await screen.findByRole('region', { name: 'Opening' });
    const adminCard = screen.getByRole('region', { name: 'Administration' });
    expect(within(openingCard).queryByRole('combobox', { name: 'Opening status' })).toBeNull();
    expect(
      within(openingCard).queryByRole('checkbox', { name: 'Include Exhibit A spatial' }),
    ).toBeNull();
    expect(within(adminCard).queryByRole('combobox', { name: 'TSB' })).toBeNull();
    expect(within(openingCard).queryByRole('link', { name: 'Yes (view application)' })).toBeNull();
  });

  it('saves via header Save changes, shows success toast (no inline Save successful.), and reloads', async () => {
    saveOpeningInquiry.mockResolvedValue({
      ...DATA,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });
    const { reload } = renderTab();
    const gross = await screen.findByLabelText(/Opening gross area \(ha\)/);
    await userEvent.clear(gross);
    await userEvent.type(gross, '12.5');
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));
    await waitFor(() => expect(saveOpeningInquiry).toHaveBeenCalled());
    const [id, edit, rc, kc] = saveOpeningInquiry.mock.calls[0] as unknown[];
    expect(id).toBe(42);
    expect((edit as { openingGrossArea: string }).openingGrossArea).toBe('12.5');
    expect(rc).toBe(3);
    expect(kc).toEqual(KEY_CHECK);
    expect(await screen.findByText('Opening saved')).toBeInTheDocument();
    expect(screen.getByText('Changes to opening 42 were saved.')).toBeInTheDocument();
    expect(screen.queryByText('Save successful.')).toBeNull();
    expect(reload).toHaveBeenCalled();
  });

  it('converts 302 arrival Save successful. message to the modern success toast', async () => {
    renderTab({
      state: { inquiryMessages: [{ kind: 'INFO', text: 'Save successful.' }] },
    });
    expect(await screen.findByText('Opening saved')).toBeInTheDocument();
    expect(screen.getByText('Changes to opening 42 were saved.')).toBeInTheDocument();
    expect(screen.queryByText('Save successful.')).toBeNull();
  });

  it('shows field errors inline and error notice in header (not a toast) when save fails', async () => {
    saveOpeningInquiry.mockRejectedValue(
      new ApiRuleFailure(
        'Opening Gross Area is not within the allowed range.',
        [
          {
            key: 'results.web.usr.database.gross.area.tolerance',
            severity: 'ERROR',
            field: 'openingGrossArea',
            message: 'Opening Gross Area is not within the allowed range.',
          },
        ],
        422,
      ),
    );
    renderTab();
    await screen.findByDisplayValue('LIC');
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }));
    const notice = await screen.findByTestId('header-notice');
    expect(notice).toHaveAttribute('data-kind', 'error');
    expect(
      within(notice).getByText('Opening Gross Area is not within the allowed range.'),
    ).toBeInTheDocument();
    expect(screen.queryByRole('status')).toBeNull();
  });

  it('disables header Save changes for a retired opening', async () => {
    renderTab({ t: { ...T, openingStatusCode: 'RET' } });
    await screen.findByDisplayValue('LIC');
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeDisabled();
  });

  it('the comments link opens the RESULTS130 summary', async () => {
    getCommentSummary.mockResolvedValue({ header: HEADER, types: [] });
    renderTab();
    await screen.findByDisplayValue('LIC');
    await userEvent.click(screen.getByRole('link', { name: 'Yes (view comments)' }));
    expect(await screen.findByRole('heading', { name: 'Comment Summary' })).toBeInTheDocument();
  });

  it('renders RESULTS130 at /openings/42/inquiry/comments', async () => {
    getCommentSummary.mockResolvedValue({ header: HEADER, types: [] });
    renderTab({ path: '/openings/42/inquiry/comments' });
    expect(await screen.findByRole('heading', { name: 'Comment Summary' })).toBeInTheDocument();
    expect(getOpeningInquiry).not.toHaveBeenCalled();
  });
});

describe('RetireOpeningModal (Inquiry-05)', () => {
  it('shows rev. 4 handoff copy, focuses Cancel, retires, reloads, and shows success toast', async () => {
    const reload = vi.fn(async () => undefined);
    const onClose = vi.fn();
    const onRetired = vi.fn();
    const onRefused = vi.fn();
    const triggerRef = createRef<HTMLButtonElement>();
    retireOpening.mockResolvedValue({
      ...DATA,
      messages: [{ kind: 'INFO', text: 'Save successful.' }],
    });

    const opening = {
      openingId: 42,
      tombstone: T,
      keyCheck: () => KEY_CHECK,
      reload,
    } as unknown as OpeningContextShape;

    render(
      <MemoryRouter>
        <NotificationProvider>
          <OpeningContext value={opening}>
            <button ref={triggerRef} type="button">
              Trigger
            </button>
            <RetireOpeningModal
              open
              onClose={onClose}
              onRetired={onRetired}
              onRefused={onRefused}
              triggerRef={triggerRef}
            />
          </OpeningContext>
        </NotificationProvider>
      </MemoryRouter>,
    );

    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Opening 42')).toBeInTheDocument();
    expect(within(dialog).getByText('Retire this opening?')).toBeInTheDocument();
    expect(within(dialog).getByText(RETIRE_CONFIRM_BODY)).toBeInTheDocument();
    const cancel = within(dialog).getByRole('button', { name: 'Cancel' });
    await waitFor(() => expect(cancel).toHaveFocus());

    await userEvent.click(within(dialog).getByRole('button', { name: 'Retire opening' }));
    await waitFor(() => expect(retireOpening).toHaveBeenCalledWith(42, 3, KEY_CHECK));
    expect(onRetired).toHaveBeenCalledWith([]);
    expect(reload).toHaveBeenCalled();
    expect(onClose).toHaveBeenCalled();
    expect(await screen.findByText('Opening retired')).toBeInTheDocument();
    expect(screen.getByText('Opening 42 is now retired.')).toBeInTheDocument();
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
});
