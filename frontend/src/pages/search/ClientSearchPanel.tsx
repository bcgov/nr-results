import { Button, TextInput, Tile } from '@carbon/react';
import { Search as SearchIcon } from '@carbon/icons-react';
import type { FC, FormEvent } from 'react';

import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import SearchResultsTable, { type Column } from '@/components/search/SearchResultsTable';
import { usePagedSearch } from '@/components/search/usePagedSearch';
import {
  EMPTY_CLIENT_CRITERIA,
  searchClients,
  type ClientSearchCriteria,
  type ClientSearchRow,
} from '@/services/clientSearch';

const COLUMNS: Column<ClientSearchRow>[] = [
  { key: 'clientAcronym', header: 'Client Acronym' },
  { key: 'clientNumber', header: 'Client Number' },
  { key: 'clientLocnCode', header: 'Location Code' },
  { key: 'displayName', header: 'Client Name' },
  { key: 'clientLocnName', header: 'Location' },
  { key: 'city', header: 'City' },
  { key: 'clientStatusCode', header: 'Status' },
];

/**
 * SIL21 Client Search (docs/legacy/screens.md "SIL21"). As a menu screen it
 * lists clients; with `onSelect` it is the client lookup used by other
 * screens (legacy `searchClient` sub-search) and each row offers Select.
 */
const ClientSearchPanel: FC<{ onSelect?: (row: ClientSearchRow) => void; persistKey?: string }> = ({
  onSelect,
  persistKey,
}) => {
  const s = usePagedSearch<ClientSearchCriteria, ClientSearchRow>(
    EMPTY_CLIENT_CRITERIA,
    searchClients,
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
              id="cs-acronym"
              labelText="Client Acronym"
              value={s.criteria.clientAcronym}
              onChange={(e) => s.set('clientAcronym', e.target.value)}
              maxLength={8}
            />
            <TextInput
              id="cs-number"
              labelText="Client Number"
              value={s.criteria.clientNumber}
              onChange={(e) => s.set('clientNumber', e.target.value)}
              maxLength={8}
              inputMode="numeric"
              invalid={!!fieldError(s.failure, 'clientNumber')}
              invalidText={fieldError(s.failure, 'clientNumber')}
            />
            <TextInput
              id="cs-name"
              labelText="Last Name"
              value={s.criteria.clientName}
              onChange={(e) => s.set('clientName', e.target.value)}
              maxLength={30}
            />
            <TextInput
              id="cs-first"
              labelText="First Name"
              value={s.criteria.legalFirstName}
              onChange={(e) => s.set('legalFirstName', e.target.value)}
              maxLength={30}
            />
            <TextInput
              id="cs-middle"
              labelText="Middle Name"
              value={s.criteria.legalMiddleName}
              onChange={(e) => s.set('legalMiddleName', e.target.value)}
              maxLength={30}
            />
          </div>
          <RuleErrorNotification failure={s.failure} inline={!!onSelect} />
          <div className="results-search__actions">
            <Button
              kind="tertiary"
              size="md"
              type="button"
              onClick={() => s.clear(EMPTY_CLIENT_CRITERIA)}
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
        rowKey={(r, i) => `${r.clientNumber}-${r.clientLocnCode}-${i}`}
      />
    </>
  );
};

export default ClientSearchPanel;
