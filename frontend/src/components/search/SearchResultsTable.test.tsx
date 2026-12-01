import { render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';

import { NotificationProvider } from '@/context/notification/NotificationProvider';
import type { PagedResult } from '@/services/paged';

import SearchResultsTable from './SearchResultsTable';

type Row = { id: string };

const RESULT: PagedResult<Row> = {
  content: [],
  page: 0,
  size: 50,
  totalElements: 0,
  messages: [
    { kind: 'ERROR', text: 'Org unit is required.' },
    { kind: 'INFO', text: 'No records found.' },
  ],
};

const toast = () => document.querySelector('.cds--toast-notification');

const table = (onSelect?: (row: Row) => void) => (
  <NotificationProvider>
    <SearchResultsTable<Row>
      columns={[{ key: 'id', header: 'Id' }]}
      result={RESULT}
      loading={false}
      onPage={() => {}}
      onSelect={onSelect}
      rowKey={(r) => r.id}
    />
  </NotificationProvider>
);

describe('SearchResultsTable messages', () => {
  it('raises ERROR messages as the error snackbar and shows the empty state for no rows', async () => {
    render(table());
    await waitFor(() => expect(toast()).toHaveTextContent('Org unit is required.'));
    expect(screen.getAllByText('Org unit is required.')).toHaveLength(1);
    // "No records found." is said by the empty state, not repeated as a notice.
    expect(screen.queryByText('No records found.')).not.toBeInTheDocument();
    expect(screen.getByText('No results found')).toBeInTheDocument();
  });

  it('keeps every message inline in lookup mode (inside a modal)', () => {
    render(table(() => {}));
    expect(toast()).toBeNull();
    expect(screen.getByText('Org unit is required.')).toBeInTheDocument();
    expect(screen.getByText('No results found')).toBeInTheDocument();
  });
});
