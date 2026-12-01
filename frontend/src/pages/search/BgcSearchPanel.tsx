import { Button, Tile } from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import type { FC, FormEvent } from 'react';

import BecFieldsInput from '@/components/search/BecFieldsInput';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { EMPTY_BEC, searchBgc, type BecFields, type BgcSearchRow } from '@/services/bgcSearch';

const COLUMNS: Column<BgcSearchRow>[] = [
  { key: 'bgcZoneCode', header: 'BGC Zone' },
  { key: 'bgcSubzoneCode', header: 'BGC Subzone' },
  { key: 'bgcVariant', header: 'BGC Variant' },
  { key: 'bgcPhase', header: 'BGC Phase' },
  { key: 'becSiteSeriesCd', header: 'BEC Site Series' },
  { key: 'becSiteSeriesPhaseCd', header: 'BEC Site Series Phase' },
  { key: 'becSeral', header: 'BEC Seral' },
  { key: 'siteSeriesDesc', header: 'Notes' },
];

/**
 * SIL52 BGC Zone/Sub Zone Search (docs/legacy/screens.md "SIL52"). As a menu
 * screen it lists current BGC zones / site series; with `onSelect` it is the
 * `searchBgc` lookup of 110/311/312/501/505/530 and each row offers Select.
 * `initialCriteria` pre-fills the seven fields from the caller, as legacy's
 * session `BECControlTagBean` did. There is no Clear button (as legacy).
 */
const BgcSearchPanel: FC<{
  onSelect?: (row: BgcSearchRow) => void;
  persistKey?: string;
  initialCriteria?: BecFields;
}> = ({ onSelect, persistKey, initialCriteria }) => {
  const s = usePagedSearch<BecFields, BgcSearchRow>(
    initialCriteria ?? EMPTY_BEC,
    searchBgc,
    persistKey,
  );

  const submit = (e: FormEvent) => {
    e.preventDefault();
    void s.search();
  };

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={submit} noValidate>
          <div className="results-search__field-grid">
            <BecFieldsInput
              idPrefix="bgc"
              value={s.criteria}
              onChange={(next) => s.setCriteria(next)}
              failure={s.failure}
            />
          </div>
          <RuleErrorNotification failure={s.failure} inline={!!onSelect} />
          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={() => s.clear(EMPTY_BEC)}
              disabled={s.loading}
            >
              Clear
            </Button>
            <Button type="submit" size="md" disabled={s.loading} renderIcon={SearchIcon}>
              {s.loading ? 'Searching...' : 'Search'}
            </Button>
          </div>
        </form>
      </Tile>
      <SearchResultsTable
        columns={COLUMNS}
        result={s.result}
        loading={s.loading}
        onPage={(p) => void s.goToPage(p)}
        onSelect={onSelect}
        rowKey={(r, i) =>
          `${r.bgcZoneCode}-${r.bgcSubzoneCode}-${r.bgcVariant}-${r.bgcPhase}-${r.becSiteSeriesCd}-${r.becSiteSeriesPhaseCd}-${r.becSeral}-${i}`
        }
      />
    </>
  );
};

export default BgcSearchPanel;
