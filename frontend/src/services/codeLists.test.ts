import { clearCodeListCache, extCodeDescription, getCodeList, isCurrent } from './codeLists';

vi.mock('@/services/apiFetch', () => ({
  apiFetch: vi.fn(
    async () =>
      new Response(
        JSON.stringify([
          {
            code: 'PL',
            description: 'Planting',
            effectiveDate: '1900-01-01',
            expiryDate: '9999-12-31',
          },
        ]),
      ),
  ),
  readErrorMessage: vi.fn(async () => ''),
}));

describe('code lists', () => {
  beforeEach(() => clearCodeListCache());

  it('caches unfiltered lists and encodes the lookup code', async () => {
    const { apiFetch } = await import('@/services/apiFetch');
    await getCodeList('results.lookup.baseCodes');
    await getCodeList('results.lookup.baseCodes');
    expect(apiFetch).toHaveBeenCalledTimes(1);
    expect(apiFetch).toHaveBeenCalledWith('/v1/results/code-lists/results.lookup.baseCodes');
  });

  it('treats a code as expired on its expiry date, as legacy ExtCodeBean did', () => {
    const e = {
      code: 'X',
      description: 'x',
      effectiveDate: '2020-01-01',
      expiryDate: '2024-05-01',
    };
    expect(isCurrent(e, '2024-04-30')).toBe(true);
    expect(isCurrent(e, '2024-05-01')).toBe(false);
    expect(isCurrent(e, '2020-01-01')).toBe(true);
    expect(extCodeDescription(e, '2024-05-01')).toBe('*X-x');
    expect(extCodeDescription(e, '2024-04-30')).toBe('X-x');
  });
});
