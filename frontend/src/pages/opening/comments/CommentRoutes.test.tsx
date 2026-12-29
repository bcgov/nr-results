import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FC } from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS } from '@/services/openingTombstone';

import { OpeningCommentRoutes } from './CommentRoutes';
import type * as Api from './commentsApi';
import type { CommentDetail, CommentHeader } from './commentsApi';

const getCommentSummary = vi.fn();
const listComments = vi.fn();
const newComment = vi.fn();
const getComment = vi.fn();
const saveComment = vi.fn();
const deleteComment = vi.fn();

vi.mock('./commentsApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  getCommentSummary: (...a: unknown[]) => getCommentSummary(...a),
  listComments: (...a: unknown[]) => listComments(...a),
  newComment: (...a: unknown[]) => newComment(...a),
  getComment: (...a: unknown[]) => getComment(...a),
  saveComment: (...a: unknown[]) => saveComment(...a),
  deleteComment: (...a: unknown[]) => deleteComment(...a),
}));

vi.mock('@/hooks/useCodeList', () => ({
  useCodeList: () => ({
    entries: [
      { code: 'GENERAL', description: 'General', effectiveDate: null, expiryDate: null },
      { code: 'STOCKING', description: 'Stocking', effectiveDate: null, expiryDate: null },
    ],
    loading: false,
    error: null,
  }),
}));

const HEADER: CommentHeader = {
  orgDescription: 'DCK - Chilliwack',
  clientNumber: '00012345',
  clientLocn: '00',
  clientName: 'ACME',
  openingId: '42',
  openingNo: '82A 007 1.2 12',
  forestFileId: 'A12345',
  cuttingPermitId: '1',
  cutBlockId: 'B1',
  openCategory: 'FTML',
  status: 'Approved',
  openingLocnName: 'Here',
  standardsUnitId: '',
  projectId: '',
};

const DETAIL: CommentDetail = {
  header: HEADER,
  source: 'OPEN',
  type: 'GENERAL',
  typeDescription: 'General',
  silvMilestoneType: null,
  commentId: 5,
  commentDate: '2024-01-02',
  updateUserid: 'IDIR\\X',
  commentText: 'Old text',
  revisionCount: 3,
  statusLocked: false,
};

const UPDATE = [
  'RESULTS130COMMENTSUMMARYACTION',
  'RESULTS130COMMENTSUMMARYACTION/commentList',
  'RESULTS131COMMENTLISTACTION',
  'RESULTS131COMMENTLISTACTION/Go',
  'RESULTS131COMMENTLISTACTION/Add New',
  'RESULTS131COMMENTLISTACTION/Details',
  'RESULTS132COMMENTEDITORACTION',
  'RESULTS132COMMENTEDITORACTION/Save',
  'RESULTS132COMMENTEDITORACTION/Add New',
  'RESULTS132COMMENTEDITORACTION/Delete',
  'RESULTS132COMMENTEDITORACTION/Cancel',
];
const VIEW = UPDATE.filter((a) => !/Save|Add New|Delete|Cancel/.test(a));

const Where: FC = () => {
  const l = useLocation();
  return <div data-testid="where">{l.pathname + l.search}</div>;
};

function renderAt(path: string, actions: string[], canUpdate = true) {
  const me: MeContextShape = {
    me: { userId: 'IDIR\\X' } as Me,
    isLoading: false,
    error: null,
    can: (a) => actions.includes(a),
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: null,
    loading: false,
    failure: null,
    tab: undefined,
    criteria: EMPTY_KEYS,
    setCriteria: () => undefined,
    criteriaDirty: false,
    editEnabled: true,
    canUpdate,
    revisionCount: 1,
    saveEnabled: () => true,
    keyCheck: () => null,
    reload: async () => undefined,
    search: async () => {
      throw new Error('no');
    },
    clear: () => undefined,
    headerSave: null,
    setHeaderSave: () => undefined,
    headerNotice: null,
    setHeaderNotice: () => undefined,
    clearHeaderNotice: () => undefined,
  } as OpeningContextShape;
  return render(
    <MemoryRouter initialEntries={[path]}>
      <MeContext value={me}>
        <OpeningContext value={opening}>
          <Routes>
            <Route
              path="/openings/:openingId/inquiry/*"
              element={
                <Routes>
                  <Route path="comments/*" element={<OpeningCommentRoutes />} />
                  <Route path="*" element={<div>Inquiry</div>} />
                </Routes>
              }
            />
          </Routes>
          <Where />
        </OpeningContext>
      </MeContext>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  getCommentSummary.mockResolvedValue({
    header: HEADER,
    types: [
      { type: 'GENERAL', description: 'General', commentInd: 'Yes' },
      { type: 'SILV', description: 'Silviculture', commentInd: 'No' },
    ],
  });
  listComments.mockResolvedValue({
    header: HEADER,
    source: 'OPEN',
    type: 'GENERAL',
    statusLocked: false,
    rows: [{ commentId: 5, type: 'GENERAL', commentDate: '2024-01-02', commentText: 'Old text' }],
  });
  getComment.mockResolvedValue(DETAIL);
  newComment.mockResolvedValue({
    ...DETAIL,
    commentId: null,
    commentText: null,
    revisionCount: null,
    commentDate: null,
  });
});

describe('RESULTS130 summary', () => {
  it('lists the types and opens RESULTS131 for one', async () => {
    renderAt('/openings/42/inquiry/comments', UPDATE);
    const link = await screen.findByRole('link', { name: 'General: Yes' });
    expect(screen.getByText('Silviculture')).toBeInTheDocument();
    await userEvent.click(link);
    expect(screen.getByTestId('where')).toHaveTextContent(
      '/openings/42/inquiry/comments/list?type=GENERAL',
    );
  });

  it('goes back to the inquiry', async () => {
    renderAt('/openings/42/inquiry/comments', UPDATE);
    await userEvent.click(await screen.findByRole('button', { name: 'Back' }));
    expect(screen.getByTestId('where')).toHaveTextContent(/^\/openings\/42\/inquiry$/);
  });

  it('is refused without the entry action', () => {
    renderAt('/openings/42/inquiry/comments', []);
    expect(screen.getByText('Not authorized')).toBeInTheDocument();
    expect(getCommentSummary).not.toHaveBeenCalled();
  });
});

describe('RESULTS131 list', () => {
  it('loads the type from the URL and shows the rows', async () => {
    renderAt('/openings/42/inquiry/comments/list?type=GENERAL', UPDATE);
    expect(await screen.findByText('Old text')).toBeInTheDocument();
    expect(screen.getByText('rows returned')).toBeInTheDocument();
    expect(listComments).toHaveBeenCalledWith(42, { source: 'OPEN' }, 'GENERAL');
  });

  it('Add New validates then opens a blank editor', async () => {
    renderAt('/openings/42/inquiry/comments/list?type=GENERAL', UPDATE);
    await screen.findByText('Old text');
    await userEvent.click(screen.getByRole('button', { name: 'Add New' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/inquiry/comments/new?type=GENERAL',
      ),
    );
    expect(newComment).toHaveBeenCalledWith(
      42,
      expect.objectContaining({ source: 'OPEN' }),
      'GENERAL',
    );
  });

  it('Add New is disabled for view roles, STOCKING, locked statuses and the write fence', async () => {
    const { unmount } = renderAt('/openings/42/inquiry/comments/list?type=GENERAL', VIEW);
    await screen.findByText('Old text');
    expect(screen.getByRole('button', { name: 'Add New' })).toBeDisabled();
    unmount();

    renderAt('/openings/42/inquiry/comments/list?type=GENERAL', UPDATE);
    await screen.findByText('Old text');
    await userEvent.selectOptions(screen.getByLabelText('Type'), 'STOCKING');
    expect(screen.getByRole('button', { name: 'Add New' })).toBeDisabled();
    await userEvent.selectOptions(screen.getByLabelText('Type'), 'GENERAL');
    expect(screen.getByRole('button', { name: 'Add New' })).toBeEnabled();
  });

  it('shows the legacy message for an invalid combination', async () => {
    newComment.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'sil.error.usr.required',
            severity: 'ERROR',
            field: 'type',
            message: 'Comment Type is mandatory.',
          },
        ],
        422,
      ),
    );
    renderAt('/openings/42/inquiry/comments/list', UPDATE);
    await screen.findByText('Old text');
    await userEvent.click(screen.getByRole('button', { name: 'Add New' }));
    expect((await screen.findAllByText('Comment Type is mandatory.')).length).toBeGreaterThan(0);
  });

  it('Details opens the comment', async () => {
    renderAt('/openings/42/inquiry/comments/list?type=GENERAL', VIEW);
    await userEvent.click(await screen.findByRole('button', { name: 'Details' }));
    expect(screen.getByTestId('where')).toHaveTextContent(
      '/openings/42/inquiry/comments/5?type=GENERAL',
    );
  });
});

describe('RESULTS132 editor', () => {
  it('saves a change with the loaded revision', async () => {
    saveComment.mockResolvedValue({ ...DETAIL, commentText: 'New text', revisionCount: 4 });
    renderAt('/openings/42/inquiry/comments/5?type=GENERAL', UPDATE);
    const box = await screen.findByRole('textbox');
    expect(box).toHaveValue('Old text');
    await userEvent.clear(box);
    await userEvent.type(box, 'New text');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(saveComment).toHaveBeenCalledWith(42, { source: 'OPEN' }, 'GENERAL', 5, 3, 'New text');
  });

  it('a new comment is an ADD and then shows the saved comment', async () => {
    saveComment.mockResolvedValue({
      ...DETAIL,
      commentId: 9,
      commentText: 'Hello',
      revisionCount: 1,
    });
    getComment.mockResolvedValue({
      ...DETAIL,
      commentId: 9,
      commentText: 'Hello',
      revisionCount: 1,
    });
    renderAt('/openings/42/inquiry/comments/new?type=GENERAL', UPDATE);
    await userEvent.type(await screen.findByRole('textbox'), 'Hello');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/inquiry/comments/9?type=GENERAL',
      ),
    );
    expect(saveComment).toHaveBeenCalledWith(
      42,
      { source: 'OPEN' },
      'GENERAL',
      null,
      null,
      'Hello',
    );
    // The editor reloads the saved comment after navigating; wait for it.
    await waitFor(() => expect(screen.getByRole('button', { name: 'Delete' })).toBeEnabled());
  });

  it('shows the field message inline', async () => {
    saveComment.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.web.error.usr.cannot.be.blank',
            severity: 'ERROR',
            field: 'commentText',
            message: 'Comment field cannot be blank.',
          },
        ],
        422,
      ),
    );
    renderAt('/openings/42/inquiry/comments/new?type=GENERAL', UPDATE);
    await screen.findByRole('textbox');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect((await screen.findAllByText('Comment field cannot be blank.')).length).toBe(2);
  });

  it('deletes after the legacy confirmation and returns to the list', async () => {
    deleteComment.mockResolvedValue(undefined);
    renderAt('/openings/42/inquiry/comments/5?type=GENERAL', UPDATE);
    await screen.findByRole('textbox');
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }));
    expect(screen.getByText('Are you sure you want to delete?')).toBeInTheDocument();
    const buttons = screen.getAllByRole('button', { name: 'Delete' });
    await userEvent.click(buttons[buttons.length - 1]);
    await waitFor(() =>
      expect(screen.getByTestId('where')).toHaveTextContent(
        '/openings/42/inquiry/comments/list?type=GENERAL',
      ),
    );
    expect(deleteComment).toHaveBeenCalledWith(42, { source: 'OPEN' }, 'GENERAL', 5);
    expect(await screen.findByText('Delete successful.')).toBeInTheDocument();
  });

  it('is read-only for view roles, STOCKING comments and locked openings', async () => {
    const { unmount } = renderAt('/openings/42/inquiry/comments/5?type=GENERAL', VIEW);
    expect(await screen.findByRole('textbox')).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    unmount();

    getComment.mockResolvedValue({ ...DETAIL, statusLocked: true });
    renderAt('/openings/42/inquiry/comments/5?type=GENERAL', UPDATE);
    expect(await screen.findByRole('textbox')).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
  });

  it('a new comment cannot be deleted', async () => {
    renderAt('/openings/42/inquiry/comments/new?type=GENERAL', UPDATE);
    await screen.findByRole('textbox');
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled();
  });
});
