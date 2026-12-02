import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

import BgcLookup from '@/components/search/BgcLookup';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { becFromSelection, EMPTY_BEC } from '@/services/bgcSearch';
import type * as BgcModule from '@/services/bgcSearch';

import BgcSearchPanel from './BgcSearchPanel';

const searchBgc = vi.fn();

vi.mock('@/services/bgcSearch', async (orig) => ({
  ...(await orig<typeof BgcModule>()),
  searchBgc: (...args: unknown[]) => searchBgc(...args),
}));

const row = {
  bgcZoneCode: 'IDF',
  bgcSubzoneCode: 'dk',
  bgcVariant: '1',
  bgcPhase: '',
  becSiteSeriesCd: '01',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
  siteSeriesDesc: 'FdPl - Pinegrass',
};

const page = (content: unknown[], messages: unknown[] = []) => ({
  content,
  page: 0,
  size: 50,
  totalElements: content.length,
  messages,
});

describe('SIL52 BGC Zone Search', () => {
  beforeAll(() => {
    // jsdom has no scrollIntoView; Carbon's ComposedModal calls it on blur.
    Element.prototype.scrollIntoView ??= vi.fn();
  });

  beforeEach(() => {
    sessionStorage.clear();
    searchBgc.mockReset();
  });

  it('searches with the seven fields and offers Select in lookup mode', async () => {
    searchBgc.mockResolvedValue(page([row]));
    const onSelect = vi.fn();
    render(<BgcSearchPanel onSelect={onSelect} />);
    await userEvent.type(screen.getByLabelText('BGC Zone'), 'idf');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(searchBgc).toHaveBeenCalledWith({ ...EMPTY_BEC, bgcZoneCode: 'idf' }, 0);
    expect(await screen.findByText('FdPl - Pinegrass')).toBeInTheDocument();
    // Clear empties the fields and the results (every search screen has one).
    await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
    expect(screen.getByLabelText('BGC Zone')).toHaveValue('');
    expect(screen.queryByText('FdPl - Pinegrass')).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('BGC Zone'), 'idf');
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    await screen.findByText('FdPl - Pinegrass');
    expect(screen.getByText('1 rows returned')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith(row);
  });

  it('shows no Select from the menu and the no-records confirmation', async () => {
    searchBgc.mockResolvedValue(page([], [{ kind: 'INFO', text: 'No records found.' }]));
    render(<BgcSearchPanel persistKey="results:bgcSearch" />);
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('No results found')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Select' })).not.toBeInTheDocument();
  });

  it('shows the legacy rule messages', async () => {
    searchBgc.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.error.usr.bgc.partial.entry',
            severity: 'ERROR',
            field: 'bgcZoneCode',
            message: 'The BGC data must be entered in a left to right fashion.',
          },
        ],
        422,
      ),
    );
    render(<BgcSearchPanel />);
    await userEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(
      (await screen.findAllByText('The BGC data must be entered in a left to right fashion.'))
        .length,
    ).toBeGreaterThan(0);
  });

  it('the lookup pre-fills the caller values and returns all seven fields', async () => {
    searchBgc.mockResolvedValue(page([row]));
    const onSelect = vi.fn();
    render(<BgcLookup current={{ ...EMPTY_BEC, bgcZoneCode: 'IDF' }} onSelect={onSelect} />);
    await userEvent.click(screen.getByRole('button', { name: 'Search Series' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByLabelText('BGC Zone')).toHaveValue('IDF');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Search' }));
    await userEvent.click(await within(dialog).findByRole('button', { name: 'Select' }));
    expect(onSelect).toHaveBeenCalledWith({
      bgcZoneCode: 'IDF',
      bgcSubzoneCode: 'dk',
      bgcVariant: '1',
      bgcPhase: '',
      becSiteSeriesCd: '01',
      becSiteSeriesPhaseCd: '',
      becSeral: '',
    });
  });

  it('a pick without a zone clears all seven fields (processBGCSearchResults)', () => {
    expect(becFromSelection({ ...row, bgcZoneCode: '' })).toEqual(EMPTY_BEC);
  });
});
