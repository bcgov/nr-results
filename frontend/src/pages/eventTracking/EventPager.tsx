import { Button } from '@carbon/react';
import type { FC } from 'react';

/** Legacy pg:pager maxPageItems (header.jsp maxRecords). */
export const PAGE_SIZE = 50;

export const pageCount = (rows: number) => Math.max(1, Math.ceil(rows / PAGE_SIZE));

/** The legacy "Result Pages: Prev 1 2 ... Next" index, shown above and below the list. */
export const EventPager: FC<{ page: number; pages: number; onPage: (page: number) => void }> = ({
  page,
  pages,
  onPage,
}) => (
  <nav className="event-tracking__pager" aria-label="Result pages">
    Result Pages:{' '}
    {page > 0 && (
      <Button size="sm" kind="ghost" onClick={() => onPage(page - 1)}>
        Prev
      </Button>
    )}
    {Array.from({ length: pages }, (_, i) => (
      <Button
        key={i}
        size="sm"
        kind={i === page ? 'primary' : 'ghost'}
        aria-current={i === page ? 'page' : undefined}
        onClick={() => onPage(i)}
      >
        {i + 1}
      </Button>
    ))}
    {page < pages - 1 && (
      <Button size="sm" kind="ghost" onClick={() => onPage(page + 1)}>
        Next
      </Button>
    )}
  </nav>
);
