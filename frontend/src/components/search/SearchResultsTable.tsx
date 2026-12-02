import {
  Button,
  DataTable,
  DataTableSkeleton,
  InlineNotification,
  Pagination,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
} from '@carbon/react';
import type { ReactNode } from 'react';

import { isNoRecordsMessage, NoSearchResults } from '@/components/EmptyState/NoResults';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import type { PagedResult } from '@/services/paged';

export interface Column<T> {
  key: string;
  header: string;
  /** Cell content; defaults to the row's value for `key`. */
  render?: (row: T) => ReactNode;
  numeric?: boolean;
}

interface Props<T> {
  columns: Column<T>[];
  result: PagedResult<T> | null;
  loading: boolean;
  onPage: (page: number) => void;
  /** Row buttons (legacy Details / History / Update...). */
  actions?: (row: T) => ReactNode;
  /** When set the table is in lookup mode: each row gets a Select button (legacy sub-search). */
  onSelect?: (row: T) => void;
  rowKey: (row: T, index: number) => string;
  /**
   * Keep ERROR messages in the table (inside a lookup modal); otherwise they go to the error
   * snackbar. Defaults to lookup mode (`onSelect` set).
   */
  inline?: boolean;
}

/**
 * The results half of every legacy search: messages, "N rows returned",
 * the grid, 50-row pages, and Select in lookup mode
 * (docs/legacy/screens.md 0.1, 0.5).
 */
function SearchResultsTable<T>({
  columns,
  result,
  loading,
  onPage,
  actions,
  onSelect,
  rowKey,
  inline = onSelect !== undefined,
}: Props<T>) {
  // Error messages go to the snackbar; the rest ("No records found.") stay above the grid.
  const toasted = useMessageToasts(inline ? null : result?.messages);
  if (!loading && !result) return null;
  const headers = [
    ...columns.map((c) => ({ key: c.key, header: c.header })),
    ...(actions || onSelect ? [{ key: '__actions', header: '' }] : []),
  ];
  // An empty result shows the empty state, so the server's "No records found." is not repeated.
  const empty = !!result && result.totalElements === 0;
  const messages = (inline ? (result?.messages ?? []) : toasted).filter(
    (m) => !(empty && m.kind !== 'ERROR' && isNoRecordsMessage(m.text)),
  );
  return (
    <div className="results-search__results-fullbleed">
      <div className="results-search__results">
        {messages.map((m) => (
          <InlineNotification
            key={m.text}
            kind={m.kind === 'ERROR' ? 'error' : 'info'}
            lowContrast
            hideCloseButton
            title={m.text}
          />
        ))}
        {loading ? (
          <div className="results-search__table-container">
            <DataTableSkeleton
              headers={headers}
              rowCount={10}
              showHeader={false}
              showToolbar={false}
            />
          </div>
        ) : result && result.totalElements > 0 ? (
          <>
            <div className="results-search__results-header">
              <span className="results-search__results-count">
                {result.totalElements.toLocaleString()} rows returned
              </span>
            </div>
            <div className="results-search__table-container">
              <div className="results-search__table">
                <DataTable
                  rows={result.content.map((r, i) => ({ id: rowKey(r, i) }))}
                  headers={headers}
                >
                  {({ rows, headers: hs, getTableProps, getHeaderProps, getRowProps }) => (
                    <TableContainer>
                      <Table {...getTableProps()} size="md">
                        <TableHead>
                          <TableRow>
                            {hs.map((h) => {
                              const { key, ...headerProps } = getHeaderProps({ header: h });
                              return (
                                <TableHeader key={key} {...headerProps}>
                                  {h.header}
                                </TableHeader>
                              );
                            })}
                          </TableRow>
                        </TableHead>
                        <TableBody>
                          {rows.map((row, i) => {
                            const data = result.content[i];
                            const { key: rk, ...rowProps } = getRowProps({ row });
                            return (
                              <TableRow key={rk} {...rowProps}>
                                {columns.map((c) => (
                                  <TableCell
                                    key={c.key}
                                    className={c.numeric ? 'results-search__numeric' : undefined}
                                  >
                                    {c.render
                                      ? c.render(data)
                                      : String((data as Record<string, unknown>)[c.key] ?? '')}
                                  </TableCell>
                                ))}
                                {(actions || onSelect) && (
                                  <TableCell className="results-search__row-actions">
                                    {actions?.(data)}
                                    {onSelect && (
                                      <Button kind="ghost" size="sm" onClick={() => onSelect(data)}>
                                        Select
                                      </Button>
                                    )}
                                  </TableCell>
                                )}
                              </TableRow>
                            );
                          })}
                        </TableBody>
                      </Table>
                    </TableContainer>
                  )}
                </DataTable>
              </div>
            </div>
            <Pagination
              page={result.page + 1}
              pageSize={result.size}
              pageSizes={[result.size]}
              totalItems={result.totalElements}
              onChange={({ page }) => onPage(page - 1)}
              size="md"
            />
          </>
        ) : (
          empty && <NoSearchResults />
        )}
      </div>
    </div>
  );
}

export default SearchResultsTable;
