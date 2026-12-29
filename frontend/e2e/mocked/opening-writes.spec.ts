import { expect, test, type Locator, type Page, type Request } from '@playwright/test';

import {
  ATTACHMENTS,
  ATTACHMENTS_API,
  COMMENTS,
  COMMENTS_API,
  INQUIRY_EDIT,
  KEY_CHECK,
  OPENING_API,
  OPENING_ID,
  attachmentList,
  commentDetail,
  commentsApi,
  inquiry,
  shellApi,
  tombstone,
  type AttachmentFixture,
  type CommentFixture,
} from '../helpers/fixtures/opening';
import { expectFieldError, ruleFailure, type MockApi } from '../helpers/mockApi';
import { signInAs } from '../helpers/mockSession';
import { pageHeading } from '../helpers/nav';

/**
 * The write flows on an opening (comments RESULTS130/131/132, attachments
 * RESULTS401, Opening Inquiry RESULTS301) as a forged user against a mocked API
 * (helpers/mockSession.ts), so no credentials, backend or test opening are
 * needed. Each test asserts what the screen shows and the exact request it
 * sends; what the server refuses is the backend controller tests' job, so a
 * refusal here is a canned 422.
 *
 * The opening (1001) and every row are made up (helpers/fixtures/opening.ts).
 */

const UPDATE = { roles: ['RESULTS_UPDATE'] };
const VIEW_ONLY = { roles: ['RESULTS_VIEW_ONLY'] };

const COMMENT_LIST = `/openings/${OPENING_ID}/inquiry/comments/list?type=GENERAL`;
const commentEditor = (id: number | 'new') =>
  `/openings/${OPENING_ID}/inquiry/comments/${id}?type=GENERAL`;

/** The next `/api` request with this method and path (after `/api`); start waiting before the click. */
const nextRequest = (page: Page, method: string, path: string): Promise<Request> =>
  page.waitForRequest((r) => r.method() === method && new URL(r.url()).pathname === `/api${path}`);

/** Every write the page sends to the API, to prove a cancelled dialog sent nothing. */
const recordWrites = (page: Page): string[] => {
  const writes: string[] = [];
  page.on('request', (r) => {
    const { pathname } = new URL(r.url());
    if (r.method() !== 'GET' && pathname.startsWith('/api/'))
      writes.push(`${r.method()} ${pathname}`);
  });
  return writes;
};

/** Opens `path` and waits for the shell to have loaded the opening. */
const open = async (page: Page, path: string) => {
  await page.goto(path);
  await expect(pageHeading(page, `Opening ${OPENING_ID}`)).toBeVisible();
};

/** A section of the tab by its `<h2>` title. */
const section = (page: Page, title: string): Locator =>
  page
    .locator('section')
    .filter({ has: page.getByRole('heading', { level: 2, name: title, exact: true }) });

const button = (scope: Page | Locator, name: string) =>
  scope.getByRole('button', { name, exact: true });

/** The error snackbar (NotificationProvider). */
const errorToast = (page: Page, text: string) => page.getByRole('status').filter({ hasText: text });

/** One part of a multipart body. */
interface Part {
  name: string;
  filename?: string;
  contentType?: string;
  content: string;
}

/** Splits a multipart/form-data request into its parts. */
const multipartOf = (request: Request): Part[] => {
  const boundary = /boundary=(.+)$/.exec(request.headers()['content-type'] ?? '')?.[1];
  expect(boundary, 'a multipart/form-data boundary').toBeTruthy();
  const body = request.postDataBuffer()?.toString('latin1') ?? '';
  return body
    .split(`--${boundary}`)
    .slice(1, -1)
    .map((raw) => {
      const split = raw.indexOf('\r\n\r\n');
      const head = raw.slice(0, split);
      return {
        name: /name="([^"]*)"/.exec(head)?.[1] ?? '',
        filename: /filename="([^"]*)"/.exec(head)?.[1],
        contentType: /content-type:\s*(\S+)/i.exec(head)?.[1],
        content: raw.slice(split + 4).replace(/\r\n$/, ''),
      };
    });
};

// ------------------------------------------------------------------------------------------------
// Comments: RESULTS131 list, RESULTS132 editor (docs/legacy/screens.md O131, O132)
// ------------------------------------------------------------------------------------------------

test.describe('comments (RESULTS131/132)', () => {
  let store: Map<number, CommentFixture>;
  const signIn = (page: Page, extra: MockApi = {}, user = UPDATE) =>
    signInAs(page.context(), user, { ...commentsApi(store), ...extra });

  test.beforeEach(() => {
    store = new Map(COMMENTS.map((c) => [c.commentId, { ...c }]));
  });

  test('the list shows the opening comments of the type', async ({ page }) => {
    await signIn(page);
    const listed = nextRequest(page, 'GET', COMMENTS_API);
    await open(page, COMMENT_LIST);
    const url = new URL((await listed).url());
    expect(Object.fromEntries(url.searchParams)).toEqual({ source: 'OPEN', type: 'GENERAL' });

    const list = section(page, 'Comment List');
    await expect(list.getByText('2', { exact: true })).toBeVisible();
    await expect(list.getByRole('row')).toHaveCount(3);
    for (const c of COMMENTS) {
      await expect(list.getByRole('row').filter({ hasText: c.commentText })).toContainText(
        `${c.type}${c.commentDate}${c.commentText}`,
      );
    }
    await expect(page.getByTestId('header-opening-id')).toHaveText(String(OPENING_ID));
  });

  test('Add New then Save posts the new comment and shows Save successful', async ({ page }) => {
    const text = 'E2E: a new comment typed in the editor.';
    await signIn(page, {
      [`POST ${COMMENTS_API}`]: (request: Request) => {
        const body = request.postDataJSON() as { type: string; commentText: string };
        const added = {
          commentId: 777,
          type: body.type,
          commentDate: '2026-12-02',
          commentText: body.commentText,
          revisionCount: 1,
        };
        store.set(added.commentId, added);
        return commentDetail(added);
      },
    });
    await open(page, COMMENT_LIST);

    // Legacy Add New first validates the type (MAINLINE ADD check), then opens a blank 132.
    const started = nextRequest(page, 'GET', `${COMMENTS_API}/new`);
    await button(section(page, 'Comment List'), 'Add New').click();
    expect(new URL((await started).url()).searchParams.get('type')).toBe('GENERAL');

    const editor = section(page, 'Comment Editor');
    await expect(editor).toBeVisible();
    await expect(page).toHaveURL(new RegExp(`/comments/new\\?type=GENERAL$`));
    await expect(button(editor, 'Delete'), 'nothing to delete yet').toBeDisabled();
    await editor.getByLabel('Comment', { exact: true }).fill(text);

    const posted = nextRequest(page, 'POST', COMMENTS_API);
    await button(editor, 'Save').click();
    expect((await posted).postDataJSON()).toEqual({
      source: 'OPEN',
      type: 'GENERAL',
      revisionCount: null,
      commentText: text,
    });

    // The saved comment reopens under its new id, with legacy "Save successful.".
    await expect(page).toHaveURL(new RegExp(`/comments/777\\?type=GENERAL$`));
    await expect(page.getByText('Save successful.', { exact: true })).toBeVisible();
    await expect(editor.getByLabel('Comment', { exact: true })).toHaveValue(text);
    await expect(button(editor, 'Delete')).toBeEnabled();
  });

  test('editing a comment puts it with its revision count', async ({ page }) => {
    const text = 'E2E: brushing moved to autumn.';
    await signIn(page, {
      [`PUT ${COMMENTS_API}/501`]: (request: Request) => {
        const body = request.postDataJSON() as { commentText: string };
        const saved = { ...store.get(501)!, commentText: body.commentText, revisionCount: 5 };
        store.set(501, saved);
        return commentDetail(saved);
      },
    });
    await open(page, COMMENT_LIST);
    await button(
      page.getByRole('row').filter({ hasText: COMMENTS[0].commentText }),
      'Details',
    ).click();

    const editor = section(page, 'Comment Editor');
    const comment = editor.getByLabel('Comment', { exact: true });
    await expect(comment).toHaveValue(COMMENTS[0].commentText);
    await comment.fill(text);

    const put = nextRequest(page, 'PUT', `${COMMENTS_API}/501`);
    await button(editor, 'Save').click();
    expect((await put).postDataJSON()).toEqual({
      source: 'OPEN',
      type: 'GENERAL',
      revisionCount: 4,
      commentText: text,
    });
    await expect(page.getByText('Save successful.', { exact: true })).toBeVisible();
    await expect(comment).toHaveValue(text);
  });

  test('Delete asks first, then deletes and returns to the list', async ({ page }) => {
    await signIn(page, {
      [`DELETE ${COMMENTS_API}/501`]: () => {
        store.delete(501);
        return {};
      },
    });
    const writes = recordWrites(page);
    await open(page, commentEditor(501));
    const editor = section(page, 'Comment Editor');
    await expect(editor.getByLabel('Comment', { exact: true })).toHaveValue(
      COMMENTS[0].commentText,
    );

    // Legacy confirmDelete(): Cancel keeps the comment and sends nothing.
    await button(editor, 'Delete').click();
    const dialog = page.getByRole('dialog', { name: 'Delete comment' });
    await expect(dialog).toContainText('Are you sure you want to delete?');
    await button(dialog, 'Cancel').click();
    await expect(dialog).toBeHidden();
    expect(writes).toEqual([]);

    await button(editor, 'Delete').click();
    const deleted = nextRequest(page, 'DELETE', `${COMMENTS_API}/501`);
    await button(dialog, 'Delete').click();
    const url = new URL((await deleted).url());
    expect(Object.fromEntries(url.searchParams)).toEqual({ source: 'OPEN', type: 'GENERAL' });

    const list = section(page, 'Comment List');
    await expect(list).toBeVisible();
    await expect(page.getByText('Delete successful.', { exact: true })).toBeVisible();
    await expect(list.getByText(COMMENTS[0].commentText)).toHaveCount(0);
    await expect(list.getByText(COMMENTS[1].commentText)).toBeVisible();
  });

  // The blank-comment rule is legacy server-side form validation (Results132CommentEditorForm,
  // docs/legacy/business-rules-java.md "Comments"); the SPA has no client check and shows the API's.
  test('a blank comment is refused by the API and the message shows on the field', async ({
    page,
  }) => {
    await signIn(page, {
      [`POST ${COMMENTS_API}`]: ruleFailure('Comment field cannot be blank.', 'commentText'),
    });
    await open(page, commentEditor('new'));
    const editor = section(page, 'Comment Editor');
    const comment = editor.getByLabel('Comment', { exact: true });
    await expect(comment).toHaveValue('');

    const posted = nextRequest(page, 'POST', COMMENTS_API);
    await button(editor, 'Save').click();
    expect((await posted).postDataJSON()).toMatchObject({ commentText: '', revisionCount: null });

    await expectFieldError(comment, 'Comment field cannot be blank.');
    await expect(errorToast(page, 'Please correct the following')).toContainText(
      'Comment field cannot be blank.',
    );
    // Still on the blank editor: nothing was saved.
    await expect(page).toHaveURL(new RegExp(`/comments/new\\?type=GENERAL$`));
    await expect(page.getByText('Save successful.', { exact: true })).toHaveCount(0);
  });

  test('a rule failure on save keeps the typed text on the editor', async ({ page }) => {
    const message =
      'Another user has modified this data, please reload data before making changes.';
    const text = 'E2E: an edit that loses the race.';
    await signIn(page, { [`PUT ${COMMENTS_API}/501`]: ruleFailure(message) });
    await open(page, commentEditor(501));
    const editor = section(page, 'Comment Editor');
    const comment = editor.getByLabel('Comment', { exact: true });
    await expect(comment).toHaveValue(COMMENTS[0].commentText);
    await comment.fill(text);

    const put = nextRequest(page, 'PUT', `${COMMENTS_API}/501`);
    await button(editor, 'Save').click();
    expect((await put).postDataJSON()).toMatchObject({ revisionCount: 4, commentText: text });

    await expect(errorToast(page, message)).toBeVisible();
    await expect(comment).toHaveValue(text);
    await expect(page).toHaveURL(new RegExp(`/comments/501\\?type=GENERAL$`));
    await expect(page.getByText('Save successful.', { exact: true })).toHaveCount(0);
  });

  // Legacy verifySelection: STOCKING comments are not added from 131 (screens.md O131).
  test('Add New is disabled for the STOCKING type', async ({ page }) => {
    await signIn(page);
    await open(page, COMMENT_LIST);
    const list = section(page, 'Comment List');
    const addNew = button(list, 'Add New');
    await expect(addNew).toBeEnabled();
    await list.getByLabel('Type', { exact: true }).selectOption('STOCKING');
    await expect(addNew).toBeDisabled();
    await list.getByLabel('Type', { exact: true }).selectOption('GENERAL');
    await expect(addNew).toBeEnabled();
  });
});

// ------------------------------------------------------------------------------------------------
// Attachments: RESULTS401 (docs/legacy/screens.md O401)
// ------------------------------------------------------------------------------------------------

test.describe('attachments (RESULTS401)', () => {
  const ATTACHMENTS_PATH = `/openings/${OPENING_ID}/attachments`;
  let rows: AttachmentFixture[];
  const signIn = (page: Page, extra: MockApi = {}, user = UPDATE) =>
    signInAs(page.context(), user, {
      ...shellApi(),
      [`GET ${ATTACHMENTS_API}`]: () => attachmentList(rows),
      ...extra,
    });

  test.beforeEach(() => {
    rows = ATTACHMENTS.map((a) => ({ ...a }));
  });

  const rowOf = (page: Page, description: string) =>
    section(page, 'Attachments').getByRole('row').filter({ hasText: description });

  test('the list shows the attachments', async ({ page }) => {
    await signIn(page);
    await open(page, ATTACHMENTS_PATH);
    const list = section(page, 'Attachments');
    await expect(list.getByRole('row')).toHaveCount(3);
    await expect(rowOf(page, 'E2E site plan')).toContainText('e2e-site-plan.pdf');
    await expect(rowOf(page, 'E2E site plan')).toContainText('12.50 KB');
    await expect(rowOf(page, 'E2E survey notes')).toContainText('e2e-survey.txt');
    await expect(rowOf(page, 'E2E survey notes')).toContainText('0.75 KB');
  });

  test('an upload posts multipart with the description and the file', async ({ page }) => {
    const description = 'E2E planting prescription';
    const content = 'RESULTS mocked e2e attachment\n';
    await signIn(page, {
      [`POST ${ATTACHMENTS_API}`]: () => {
        rows.push({
          fileId: 9003,
          description,
          fileName: 'e2e-prescription.txt',
          fileSizeKb: '0.03',
          mimeTypeCode: 'TXT',
          updateUserid: 'IDIR\\E2EROLE',
          revisionCount: 1,
        });
        return attachmentList(rows);
      },
    });
    await open(page, ATTACHMENTS_PATH);
    const screen = section(page, 'Attachments');
    await screen.getByLabel('Description', { exact: true }).fill(description);
    await screen.locator('input[type="file"]').setInputFiles({
      name: 'e2e-prescription.txt',
      mimeType: 'text/plain',
      buffer: Buffer.from(content),
    });
    await expect(screen.getByText('e2e-prescription.txt', { exact: true })).toBeVisible();

    const posted = nextRequest(page, 'POST', ATTACHMENTS_API);
    await button(screen, 'Save').click();
    const request = await posted;
    expect(request.headers()['content-type']).toMatch(/^multipart\/form-data; boundary=/);
    const parts = multipartOf(request);
    expect(parts.map((p) => p.name)).toEqual(['request', 'file']);
    expect(parts[0].contentType).toBe('application/json');
    expect(JSON.parse(parts[0].content)).toEqual({
      description,
      revisionCount: null,
      keyCheck: KEY_CHECK,
    });
    expect(parts[1]).toMatchObject({
      filename: 'e2e-prescription.txt',
      contentType: 'text/plain',
      content,
    });

    await expect(page.getByText('Save successful.', { exact: true })).toBeVisible();
    await expect(rowOf(page, description)).toContainText('e2e-prescription.txt');
    // The edit row is cleared for the next attachment.
    await expect(screen.getByLabel('Description', { exact: true })).toHaveValue('');
  });

  test('Update posts the new description with the row revision and no file', async ({ page }) => {
    await signIn(page, {
      [`POST ${ATTACHMENTS_API}/9001`]: (request: Request) => {
        const json = multipartOf(request).find((p) => p.name === 'request')!.content;
        rows[0] = {
          ...rows[0],
          description: (JSON.parse(json) as { description: string }).description,
          revisionCount: 3,
        };
        return attachmentList(rows);
      },
    });
    await open(page, ATTACHMENTS_PATH);
    const screen = section(page, 'Attachments');
    await button(rowOf(page, 'E2E site plan'), 'Update').click();
    const description = screen.getByLabel('Description', { exact: true });
    await expect(description).toHaveValue('E2E site plan');
    await expect(screen.getByText('File Name (replaces e2e-site-plan.pdf)')).toBeVisible();
    await description.fill('E2E site plan, amended');

    const posted = nextRequest(page, 'POST', `${ATTACHMENTS_API}/9001`);
    await button(screen, 'Save').click();
    const parts = multipartOf(await posted);
    expect(parts.map((p) => p.name)).toEqual(['request']);
    expect(JSON.parse(parts[0].content)).toEqual({
      description: 'E2E site plan, amended',
      revisionCount: 2,
      keyCheck: KEY_CHECK,
    });
    await expect(page.getByText('Save successful.', { exact: true })).toBeVisible();
    await expect(rowOf(page, 'E2E site plan, amended')).toBeVisible();
  });

  test('Delete asks first, then deletes with the row revision', async ({ page }) => {
    await signIn(page, {
      [`DELETE ${ATTACHMENTS_API}/9001`]: () => {
        rows = rows.filter((r) => r.fileId !== 9001);
        return attachmentList(rows);
      },
    });
    const writes = recordWrites(page);
    await open(page, ATTACHMENTS_PATH);
    const row = rowOf(page, 'E2E site plan');

    // Legacy confirmDelete(): Cancel keeps the attachment and sends nothing.
    await button(row, 'Delete').click();
    const dialog = page.getByRole('dialog', { name: 'Delete attachment' });
    await expect(dialog).toContainText('Are you sure you want to delete?');
    await button(dialog, 'Cancel').click();
    await expect(dialog).toBeHidden();
    expect(writes).toEqual([]);

    await button(row, 'Delete').click();
    const deleted = nextRequest(page, 'DELETE', `${ATTACHMENTS_API}/9001`);
    await button(dialog, 'Delete').click();
    expect((await deleted).postDataJSON()).toEqual({ revisionCount: 2, keyCheck: KEY_CHECK });

    await expect(row).toHaveCount(0);
    await expect(rowOf(page, 'E2E survey notes')).toBeVisible();
  });

  // The only client-side check: the 4 MB limit is shown as soon as the file is picked (legacy
  // MAX_FILE_UPLOAD_SIZE, business-rules-java.md "Attachments"); the server applies it too.
  test('a file over 4 MB is flagged when picked', async ({ page }) => {
    await signIn(page);
    await open(page, ATTACHMENTS_PATH);
    const screen = section(page, 'Attachments');
    await screen.locator('input[type="file"]').setInputFiles({
      name: 'e2e-too-big.bin',
      mimeType: 'application/octet-stream',
      buffer: Buffer.alloc(4 * 1024 * 1024 + 1),
    });
    await expect(
      screen.getByText('Uploaded attachments cannot be larger than 4 MB.', { exact: true }),
    ).toBeVisible();
  });

  // Description required is legacy server-side validation (Results401AttachmentsForm); the SPA
  // sends the save and shows the API's message on the field.
  test('a missing description is refused by the API and shown on the field', async ({ page }) => {
    await signIn(page, {
      [`POST ${ATTACHMENTS_API}`]: ruleFailure('Description is required.', 'description'),
    });
    await open(page, ATTACHMENTS_PATH);
    const screen = section(page, 'Attachments');
    await screen.locator('input[type="file"]').setInputFiles({
      name: 'e2e-undescribed.txt',
      mimeType: 'text/plain',
      buffer: Buffer.from('no description\n'),
    });

    const posted = nextRequest(page, 'POST', ATTACHMENTS_API);
    await button(screen, 'Save').click();
    const parts = multipartOf(await posted);
    expect(JSON.parse(parts[0].content)).toMatchObject({ description: '' });

    const description = screen.getByLabel('Description', { exact: true });
    await expectFieldError(description, 'Description is required.');
    await expect(page.getByText('Save successful.', { exact: true })).toHaveCount(0);
    await expect(screen.getByRole('row')).toHaveCount(3);
  });
});

// ------------------------------------------------------------------------------------------------
// Opening Inquiry: RESULTS301 (docs/legacy/screens.md O301, Figma Inquiry-01..07)
// ------------------------------------------------------------------------------------------------

test.describe('Opening inquiry (RESULTS301)', () => {
  const APPROVAL = { roles: ['RESULTS_APPROVAL'], orgUnitNo: 1 };
  const INQUIRY_PATH = `/openings/${OPENING_ID}/inquiry`;
  const signIn = (page: Page, extra: MockApi = {}, user = UPDATE) =>
    signInAs(page.context(), user, {
      ...shellApi(),
      [`GET ${OPENING_API}/inquiry`]: inquiry(),
      ...extra,
    });

  test('the screen loads the opening in 5 cards with header Save changes and Actions menu', async ({
    page,
  }) => {
    await signIn(page);
    const loaded = nextRequest(page, 'GET', `${OPENING_API}/inquiry`);
    await open(page, INQUIRY_PATH);
    await loaded;
    await expect(page.getByRole('link', { name: 'Opening search' })).toHaveAttribute(
      'href',
      '/search/openings',
    );
    const screen = section(page, 'Opening inquiry');
    await expect(screen.getByLabel('Licensee opening ID', { exact: true })).toHaveValue(
      'E2E-LIC-1',
    );
    await expect(screen.getByLabel('Opening gross area (ha)', { exact: true })).toHaveValue('20.0');
    await expect(screen.getByLabel('Site index', { exact: true })).toHaveValue('18');
    await expect(screen).toContainText('B07 - E2E Tenure');
    await expect(screen).toContainText('HC - Harvesting Completed');
    await expect(page.getByTestId('tombstone-status')).toHaveText('Approved');
    // UPDATE may Save changes and Create an opening, not Retire or Delete (omitted from menu).
    await expect(button(page, 'Save changes')).toBeEnabled();
    await button(page, 'Actions').click();
    const menu = page.getByRole('menu', { name: 'Opening actions' });
    await expect(menu.getByRole('menuitem', { name: 'Create an opening' })).toBeVisible();
    await expect(menu.getByRole('menuitem', { name: 'Retire' })).toHaveCount(0);
    await expect(menu.getByRole('menuitem', { name: 'Delete' })).toHaveCount(0);
  });

  test('Save changes puts the edited fields and shows success toast', async ({ page }) => {
    let saved = false;
    await signIn(page, {
      [`PUT ${OPENING_API}/inquiry`]: () => {
        saved = true;
        return inquiry({
          openingGrossArea: '21.5',
          revisionCount: 8,
          messages: [{ kind: 'INFO', text: 'Save successful.' }],
        });
      },
      // After a write the shell reloads the tombstone; its new revision re-fetches the screen.
      [`GET ${OPENING_API}/tombstone`]: () => tombstone(saved ? { openingRevisionCount: 8 } : {}),
      [`GET ${OPENING_API}/inquiry`]: () =>
        inquiry(saved ? { openingGrossArea: '21.5', revisionCount: 8 } : {}),
    });
    await open(page, INQUIRY_PATH);
    const screen = section(page, 'Opening inquiry');
    const gross = screen.getByLabel('Opening gross area (ha)', { exact: true });
    await expect(gross).toHaveValue('20.0');
    await gross.fill('21.5');

    const put = nextRequest(page, 'PUT', `${OPENING_API}/inquiry`);
    const refetched = nextRequest(page, 'GET', `${OPENING_API}/inquiry`);
    await button(page, 'Save changes').click();
    expect((await put).postDataJSON()).toEqual({
      ...INQUIRY_EDIT,
      openingGrossArea: '21.5',
      revisionCount: 7,
      keyCheck: KEY_CHECK,
    });
    await refetched;

    await expect(page.getByText('Opening saved', { exact: true })).toBeVisible();
    await expect(page.getByText(`Changes to opening ${OPENING_ID} were saved.`)).toBeVisible();
    await expect(page.getByText('Save successful.', { exact: true })).toHaveCount(0);
    await expect(gross).toHaveValue('21.5');
  });

  test('a rule failure on save shows on the field and in the header inline banner (no toast)', async ({
    page,
  }) => {
    const message = 'Gross Area must be between 0 and 9999999.9999.';
    await signIn(page, {
      [`PUT ${OPENING_API}/inquiry`]: ruleFailure(message, 'openingGrossArea'),
    });
    await open(page, INQUIRY_PATH);
    const screen = section(page, 'Opening inquiry');
    const gross = screen.getByLabel('Opening gross area (ha)', { exact: true });
    await expect(gross).toHaveValue('20.0');
    await gross.fill('-3');

    const put = nextRequest(page, 'PUT', `${OPENING_API}/inquiry`);
    await button(page, 'Save changes').click();
    expect((await put).postDataJSON()).toMatchObject({ openingGrossArea: '-3', revisionCount: 7 });

    await expectFieldError(gross, message);
    await expect(page.getByRole('alert').filter({ hasText: message })).toBeVisible();
    // No top-right toast for save errors.
    await expect(page.getByText('Opening saved', { exact: true })).toHaveCount(0);
    // The typed value stays for the user to correct.
    await expect(gross).toHaveValue('-3');
  });

  test('Retire updates status tag to Retired, disables Save changes, shows toast and RET banner', async ({
    page,
  }) => {
    let retired = false;
    await signIn(
      page,
      {
        [`POST ${OPENING_API}/retire`]: () => {
          retired = true;
          return inquiry({
            revisionCount: 8,
            messages: [{ kind: 'INFO', text: 'Save successful.' }],
          });
        },
        [`GET ${OPENING_API}/tombstone`]: () =>
          tombstone(
            retired
              ? { openingStatusCode: 'RET', openingStatusDesc: 'Retired', openingRevisionCount: 8 }
              : {},
          ),
      },
      APPROVAL,
    );
    await open(page, INQUIRY_PATH);
    await button(page, 'Actions').click();
    await page.getByRole('menuitem', { name: 'Retire' }).click();
    const dialog = page.getByRole('dialog', { name: `Opening ${OPENING_ID}` });
    await expect(dialog.getByText('Retire this opening?')).toBeVisible();
    await expect(dialog).toContainText('Headquarters and you are notified by email.');
    const retiredReq = nextRequest(page, 'POST', `${OPENING_API}/retire`);
    await button(dialog, 'Retire opening').click();
    await retiredReq;

    await expect(page.getByTestId('tombstone-status')).toHaveText('Retired');
    await expect(button(page, 'Save changes')).toBeDisabled();
    await expect(page.getByText('Opening retired', { exact: true })).toBeVisible();
    await expect(page.getByText('This opening is retired.', { exact: true })).toBeVisible();
    await button(page, 'Actions').click();
    const menu = page.getByRole('menu', { name: 'Opening actions' });
    await expect(menu.getByRole('menuitem', { name: 'Retire' })).toHaveCount(0);
    await expect(menu.getByRole('menuitem', { name: 'Delete' })).toHaveCount(0);
  });

  test('AMG opening shows amalgamated info banner and disables Save changes (no toast)', async ({
    page,
  }) => {
    await signIn(page, {
      [`GET ${OPENING_API}/tombstone`]: tombstone({
        openingStatusCode: 'AMG',
        openingStatusDesc: 'Amalgamate',
      }),
    });
    await open(page, INQUIRY_PATH);
    await expect(page.getByTestId('tombstone-status')).toHaveText('Amalgamate');
    await expect(page.getByText('This opening is amalgamated.', { exact: true })).toBeVisible();
    await expect(button(page, 'Save changes')).toBeDisabled();
    await expect(errorToast(page, 'amalgamated')).toHaveCount(0);
  });

  test('Delete refusal closes modal and shows header error banner; Delete success redirects to Opening search', async ({
    page,
  }) => {
    let allow = false;
    await signIn(
      page,
      {
        [`DELETE ${OPENING_API}`]: () =>
          allow
            ? {}
            : ruleFailure('Opening cannot be deleted because there are active Forest Covers.'),
        'GET /v1/results/openings/search': { rows: [], totalCount: 0, page: 0, pageSize: 10 },
      },
      APPROVAL,
    );
    await open(page, INQUIRY_PATH);

    // Refusal path: modal closes, error banner appears under title.
    await button(page, 'Actions').click();
    await page.getByRole('menuitem', { name: 'Delete' }).click();
    let dialog = page.getByRole('dialog', { name: `Opening ${OPENING_ID}` });
    await expect(dialog.getByText('Delete this opening?')).toBeVisible();
    await expect(dialog).toContainText('attachments and FRPA 108 applications');
    await button(dialog, 'Delete opening').click();
    await expect(dialog).toBeHidden();
    await expect(
      page.getByRole('alert').filter({ hasText: `Opening ${OPENING_ID} can't be deleted.` }),
    ).toContainText('Opening cannot be deleted because there are active Forest Covers.');

    // Success path: redirects to /search/openings with success toast.
    allow = true;
    await button(page, 'Actions').click();
    await page.getByRole('menuitem', { name: 'Delete' }).click();
    dialog = page.getByRole('dialog', { name: `Opening ${OPENING_ID}` });
    await expect(dialog.getByText('Delete this opening?')).toBeVisible();
    await button(dialog, 'Delete opening').click();
    await expect(page).toHaveURL(/\/search\/openings$/);
    await expect(page.getByText(`Opening ${OPENING_ID} deleted.`)).toBeVisible();
  });
});

// ------------------------------------------------------------------------------------------------
// Read-only role: VIEW_ONLY holds the screens' view actions only (webade-action-grants.csv)
// ------------------------------------------------------------------------------------------------

test.describe('RESULTS_VIEW_ONLY', () => {
  // The opening itself is editable (editEnabled, canUpdate), so only the role's grants disable.
  test('comments: the list offers no Add New, the editor no writes', async ({ page }) => {
    const store = new Map(COMMENTS.map((c) => [c.commentId, { ...c }]));
    const writes = recordWrites(page);
    await signInAs(page.context(), VIEW_ONLY, commentsApi(store));
    await open(page, COMMENT_LIST);

    const list = section(page, 'Comment List');
    await expect(list.getByRole('row')).toHaveCount(3);
    await expect(button(list, 'Add New')).toBeDisabled();
    await expect(button(list, 'Go')).toBeEnabled();

    await button(
      list.getByRole('row').filter({ hasText: COMMENTS[0].commentText }),
      'Details',
    ).click();
    const editor = section(page, 'Comment Editor');
    await expect(editor.getByLabel('Comment', { exact: true })).toHaveValue(
      COMMENTS[0].commentText,
    );
    await expect(editor.getByLabel('Comment', { exact: true })).toBeDisabled();
    for (const name of ['Save', 'Add New', 'Delete', 'Cancel']) {
      await expect(button(editor, name), `${name} is disabled`).toBeDisabled();
    }
    await expect(button(editor, 'Back')).toBeEnabled();
    expect(writes).toEqual([]);
  });

  test('attachments: no Save, Cancel, Update or Delete; View stays', async ({ page }) => {
    await signInAs(page.context(), VIEW_ONLY, {
      ...shellApi(),
      [`GET ${ATTACHMENTS_API}`]: attachmentList(ATTACHMENTS),
    });
    await open(page, `/openings/${OPENING_ID}/attachments`);
    const screen = section(page, 'Attachments');
    await expect(screen.getByRole('row')).toHaveCount(3);
    await expect(button(screen, 'Save')).toBeDisabled();
    await expect(button(screen, 'Cancel')).toBeDisabled();
    const row = screen.getByRole('row').filter({ hasText: 'E2E site plan' });
    await expect(button(row, 'Update')).toBeDisabled();
    await expect(button(row, 'Delete')).toBeDisabled();
    await expect(button(row, 'View')).toBeEnabled();
  });

  test('Opening inquiry: Save changes is disabled and Add, Retire, Delete are omitted', async ({
    page,
  }) => {
    await signInAs(page.context(), VIEW_ONLY, {
      ...shellApi(),
      [`GET ${OPENING_API}/inquiry`]: inquiry(),
    });
    await open(page, `/openings/${OPENING_ID}/inquiry`);
    const screen = section(page, 'Opening inquiry');
    await expect(screen.getByLabel('Opening gross area (ha)', { exact: true })).toHaveValue('20.0');
    await expect(button(page, 'Save changes')).toBeDisabled();
    await button(page, 'Actions').click();
    const menu = page.getByRole('menu', { name: 'Opening actions' });
    await expect(menu.getByRole('menuitem', { name: 'Create an opening' })).toHaveCount(0);
    await expect(menu.getByRole('menuitem', { name: 'Retire' })).toHaveCount(0);
    await expect(menu.getByRole('menuitem', { name: 'Delete' })).toHaveCount(0);
  });
});
