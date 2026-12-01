import { Button, Select, SelectItem, Tile } from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import type { FC, FormEvent } from 'react';

import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { useCodeList } from '@/hooks/useCodeList';
import {
  EMPTY_ACTIVITY_CODE_CRITERIA,
  searchActivityCodes,
  type ActivityCodeSearchCriteria,
  type ActivityCodeSearchRow,
} from '@/services/activityCodeSearch';

const COLUMNS: Column<ActivityCodeSearchRow>[] = [
  { key: 'silvBaseCode', header: 'Base' },
  { key: 'silvTechniqueCode', header: 'Technique' },
  { key: 'silvMethodCode', header: 'Method' },
  { key: 'silvActivityMeasurementCode', header: 'Unit' },
  { key: 'description', header: 'Description' },
];

/**
 * SIL67 Activity Code Search (docs/legacy/screens.md "SIL67"). As a menu
 * screen it lists the technique/method combinations of a base; with
 * `onSelect` it is the activity-code lookup (legacy `searchMethod` /
 * `searchActivityCode` sub-search) and each row offers Select. Legacy had
 * no Clear button on this screen.
 */
const ActivityCodeSearchPanel: FC<{
  onSelect?: (row: ActivityCodeSearchRow) => void;
  persistKey?: string;
}> = ({ onSelect, persistKey }) => {
  const s = usePagedSearch<ActivityCodeSearchCriteria, ActivityCodeSearchRow>(
    EMPTY_ACTIVITY_CODE_CRITERIA,
    searchActivityCodes,
    persistKey,
  );
  const bases = useCodeList('sil.lookup.baseCodes');

  const submit = (e: FormEvent) => {
    e.preventDefault();
    void s.search();
  };

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={submit} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="acs-base"
              labelText="Base"
              value={s.criteria.silvBaseCode}
              onChange={(e) => s.set('silvBaseCode', e.target.value)}
              invalid={!!fieldError(s.failure, 'silvBaseCode')}
              invalidText={fieldError(s.failure, 'silvBaseCode')}
            >
              <SelectItem value="" text="" />
              {bases.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={`${o.code} - ${o.description}`} />
              ))}
            </Select>
          </div>
          <RuleErrorNotification failure={s.failure} inline={!!onSelect} />
          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={() => s.clear(EMPTY_ACTIVITY_CODE_CRITERIA)}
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
          `${r.silvBaseCode}-${r.silvTechniqueCode ?? ''}-${r.silvMethodCode ?? ''}-${i}`
        }
      />
    </>
  );
};

export default ActivityCodeSearchPanel;
