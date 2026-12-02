import { expect, type Locator, type Request, type Route } from '@playwright/test';

/**
 * Canned API answers for the mocked specs (e2e/mocked/), which run as forged users
 * and so cannot use a real backend. Nothing here is environment data: every id and
 * row is made up, and a spec states the answers it relies on.
 *
 * A key is `<METHOD> <path>`, where path is the API path after `/api` (e.g.
 * `GET /v1/results/me`), either exact or a RegExp source when it starts with `^`.
 * The value is the JSON body, or a function of the request returning one (or a
 * full {status, json} answer). GET /v1/results/me is always the forged user's.
 */
export type MockAnswer = unknown | { status: number; json?: unknown };
export type MockHandler = MockAnswer | ((request: Request, match: RegExpMatchArray) => MockAnswer);
export type MockApi = Record<string, MockHandler>;

/** A full answer, as opposed to a bare JSON body. */
export const reply = (status: number, json?: unknown) => ({ __reply: true, status, json });

/** A file download answer (a report, an attachment's content). */
export const file = (body: string | Buffer, filename: string, contentType: string) => ({
  __file: true,
  body,
  contentType,
  headers: { 'Content-Disposition': `attachment; filename="${filename}"` },
});

type Full = ReturnType<typeof reply>;
type File = ReturnType<typeof file>;
const isFile = (a: unknown): a is File =>
  typeof a === 'object' && a !== null && (a as File).__file === true;
const isFull = (a: unknown): a is Full =>
  typeof a === 'object' && a !== null && (a as Full).__reply === true;

/**
 * The legacy rule-failure body the API answers a refused save with (RestExceptionHandler
 * ruleResponse: ApiError with ApiRuleError subErrors; src/lib/ruleErrors.ts reads them).
 */
export const ruleFailure = (message: string, field?: string) =>
  reply(422, {
    message,
    subErrors: [{ key: 'e2e.rule', severity: 'ERROR', field: field ?? null, message }],
  });

const find = (api: MockApi, method: string, path: string) => {
  const exact = api[`${method} ${path}`];
  if (exact !== undefined) return { handler: exact, match: [path] as RegExpMatchArray };
  for (const [key, handler] of Object.entries(api)) {
    const space = key.indexOf(' ');
    if (key.slice(0, space) !== method) continue;
    const pattern = key.slice(space + 1);
    if (!pattern.startsWith('^')) continue;
    const match = new RegExp(pattern).exec(path);
    if (match) return { handler, match };
  }
  return undefined;
};

/**
 * Answers one `/api/` call. Unlisted GETs answer 404 (a screen shows its error
 * state rather than crashing on a made-up shape); unlisted writes answer 405, so
 * a spec that did not expect a write fails on it.
 */
export const answerMockApi = async (route: Route, me: unknown, api: MockApi): Promise<void> => {
  const request = route.request();
  const method = request.method();
  const path = new URL(request.url()).pathname.replace(/^\/api/, '');

  if (method === 'GET' && path === '/v1/results/me') {
    await route.fulfill({ json: me });
    return;
  }
  const found = find(api, method, path);
  if (!found) {
    await route.fulfill(
      method === 'GET'
        ? { status: 404, json: { message: `No mock for GET ${path}.` } }
        : { status: 405, json: { message: `No mock for ${method} ${path}: unexpected write.` } },
    );
    return;
  }
  const answer =
    typeof found.handler === 'function'
      ? (found.handler as (r: Request, m: RegExpMatchArray) => MockAnswer)(request, found.match)
      : found.handler;
  if (isFile(answer)) {
    await route.fulfill({
      body: answer.body,
      contentType: answer.contentType,
      headers: answer.headers,
    });
  } else if (isFull(answer)) {
    await route.fulfill({ status: answer.status, json: answer.json ?? {} });
  } else {
    await route.fulfill({ json: answer ?? {} });
  }
};

/**
 * Asserts `field` shows `message` as its error. Carbon's TextInput links it through
 * `aria-errormessage` (not `aria-describedby`, so the accessible description misses
 * it); its DatePickerInput links nothing, so the message is looked for in the
 * field's own form item instead.
 */
export const expectFieldError = async (field: Locator, message: string): Promise<void> => {
  await expect(field).toHaveAttribute('aria-invalid', 'true');
  const id = await field.getAttribute('aria-errormessage');
  const error = id
    ? field.page().locator(`[id="${id}"]`)
    : field
        .locator('xpath=ancestor::*[contains(@class, "cds--form-item")][1]')
        .locator('.cds--form-requirement');
  await expect(error).toHaveText(message);
};
