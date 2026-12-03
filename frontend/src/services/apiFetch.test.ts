import { apiFetch, readXsrfToken } from './apiFetch';

vi.mock('@/context/auth/refreshSession', () => ({ ensureSessionFresh: vi.fn(async () => {}) }));
vi.mock('@/services/keycloak', () => ({ getFreshAccessToken: vi.fn(async () => 'tok') }));
vi.mock('@/context/org/useOrg', () => ({ getActiveOrgClientNumber: vi.fn(() => null) }));

const sentHeaders = (fetchMock: ReturnType<typeof vi.fn>): Headers =>
  (fetchMock.mock.calls[0][1] as RequestInit).headers as Headers;

describe('apiFetch CSRF header', () => {
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetchMock = vi.fn(async () => new Response('{}'));
    vi.stubGlobal('fetch', fetchMock);
    document.cookie = 'other=1';
    document.cookie = 'XSRF-TOKEN=abc%3D123';
  });

  afterEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
    vi.unstubAllGlobals();
  });

  it('reads the token from the XSRF-TOKEN cookie', () => {
    expect(readXsrfToken()).toBe('abc=123');
  });

  it.each(['POST', 'PUT', 'DELETE', 'PATCH', 'post'])('echoes the token on %s', async (method) => {
    await apiFetch('/v1/x', { method });
    expect(sentHeaders(fetchMock).get('X-XSRF-TOKEN')).toBe('abc=123');
    expect(sentHeaders(fetchMock).get('Authorization')).toBe('Bearer tok');
  });

  it('sends no token on a GET', async () => {
    await apiFetch('/v1/x');
    expect(sentHeaders(fetchMock).has('X-XSRF-TOKEN')).toBe(false);
  });

  it('sends no header when there is no cookie yet', async () => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT';
    await apiFetch('/v1/x', { method: 'POST' });
    expect(sentHeaders(fetchMock).has('X-XSRF-TOKEN')).toBe(false);
  });
});
