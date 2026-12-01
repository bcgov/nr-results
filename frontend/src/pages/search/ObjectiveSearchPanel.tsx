import { Button, Select, SelectItem, Tile } from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import { useEffect, useRef, type FC, type FormEvent } from 'react';

import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import { useCodeList } from '@/hooks/useCodeList';
import { extCodeDescription } from '@/services/codeLists';
import {
  EMPTY_OBJECTIVE_CRITERIA,
  searchObjectives,
  type ObjectiveSearchCriteria,
  type ObjectiveSearchRow,
} from '@/services/objectiveSearch';

const COLUMNS: Column<ObjectiveSearchRow>[] = [
  { key: 'silvBaseCode', header: 'Base' },
  { key: 'silvObjectiveCode', header: 'Objective' },
  { key: 'description', header: 'Description' },
];

/**
 * Legacy ExtCodeBean.getExtCodeDescription(): "*" for an entry that is not
 * valid now (now after effective and before expiry), then "code-description".
 */
interface Props {
  /** Lookup mode (legacy RESULTS317 searchObjective1/2/3): rows offer Select. */
  onSelect?: (row: ObjectiveSearchRow) => void;
  persistKey?: string;
  /**
   * The calling activity's base code (legacy RESULTS317 ActivityBean.silvBaseCode).
   * When set, the search runs at once with it and Base and Search are disabled
   * (legacy Results120FieldManager.from317).
   */
  initialBaseCode?: string;
}

/** RESULTS120 Objective Search (docs/legacy/screens.md "RESULTS120"). */
const ObjectiveSearchPanel: FC<Props> = ({ onSelect, persistKey, initialBaseCode }) => {
  const from317 = !!initialBaseCode;
  const s = usePagedSearch<ObjectiveSearchCriteria, ObjectiveSearchRow>(
    from317 ? { silvBaseCode: initialBaseCode } : EMPTY_OBJECTIVE_CRITERIA,
    searchObjectives,
    from317 ? undefined : persistKey,
  );
  const bases = useCodeList('results.lookup.baseCodes');
  const autoSearchedRef = useRef(false);
  const { search } = s;

  useEffect(() => {
    if (!from317 || autoSearchedRef.current) return;
    autoSearchedRef.current = true;
    void search();
  }, [from317, search]);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!from317) void s.search();
  };

  return (
    <>
      <Tile className="results-search__tile">
        <form className="results-search__form" onSubmit={submit} noValidate>
          <div className="results-search__field-grid">
            <Select
              id="obj-base"
              labelText="Base"
              value={s.criteria.silvBaseCode}
              onChange={(e) => s.set('silvBaseCode', e.target.value)}
              disabled={from317}
            >
              <SelectItem value="" text="" />
              {from317 && !bases.entries.some((b) => b.code === initialBaseCode) && (
                <SelectItem value={initialBaseCode} text={initialBaseCode} />
              )}
              {bases.entries.map((b) => (
                <SelectItem key={b.code} value={b.code} text={extCodeDescription(b)} />
              ))}
            </Select>
          </div>
          <RuleErrorNotification failure={s.failure} inline={!!onSelect} />
          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={() => s.clear(EMPTY_OBJECTIVE_CRITERIA)}
              disabled={s.loading || from317}
            >
              Clear
            </Button>
            <Button type="submit" size="md" disabled={s.loading || from317} renderIcon={SearchIcon}>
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
        rowKey={(r, i) => `${r.silvBaseCode}-${r.silvObjectiveCode}-${i}`}
      />
    </>
  );
};

export default ObjectiveSearchPanel;
