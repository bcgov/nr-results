import { Button, TextInput, Tile } from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import type { FC, FormEvent } from 'react';

import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import {
  EMPTY_DAMAGE_AGENT_CRITERIA,
  searchDamageAgents,
  type DamageAgentSearchCriteria,
  type DamageAgentSearchRow,
} from '@/services/damageAgentSearch';

const COLUMNS: Column<DamageAgentSearchRow>[] = [{ key: 'description', header: 'Description' }];

/**
 * RESULTS125 Damage Agent Search (docs/legacy/screens.md "RESULTS125").
 * Menu only in legacy (no screen requested it as a sub-search), so there is
 * no lookup; `onSelect` is accepted for symmetry with the other searches.
 */
const DamageAgentSearchPanel: FC<{
  onSelect?: (row: DamageAgentSearchRow) => void;
  persistKey?: string;
}> = ({ onSelect, persistKey }) => {
  const s = usePagedSearch<DamageAgentSearchCriteria, DamageAgentSearchRow>(
    EMPTY_DAMAGE_AGENT_CRITERIA,
    searchDamageAgents,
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
            <TextInput
              id="da-code"
              labelText="Damage Agent Code"
              value={s.criteria.damageAgentCode}
              onChange={(e) => s.set('damageAgentCode', e.target.value)}
              maxLength={3}
            />
            <TextInput
              id="da-description"
              labelText="Damage Agent Name"
              value={s.criteria.description}
              onChange={(e) => s.set('description', e.target.value)}
              maxLength={120}
            />
          </div>
          <RuleErrorNotification failure={s.failure} inline={!!onSelect} />
          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={() => s.clear(EMPTY_DAMAGE_AGENT_CRITERIA)}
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
        rowKey={(r, i) => `${r.silvDamageAgentCode}-${i}`}
      />
    </>
  );
};

export default DamageAgentSearchPanel;
