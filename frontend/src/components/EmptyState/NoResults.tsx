import type { FC, ReactNode } from 'react';

import EmptyState from './EmptyState';

/**
 * The legacy "nothing found" messages the API sends with an empty result. When the result is
 * empty, the empty state below says it instead, so these are not shown again as a notice.
 */
export const isNoRecordsMessage = (text: string): boolean =>
  /^no (?:[\w-]+ )*(?:records?|results?) (?:were )?found\.?$/i.test(text.trim());

/** A search that came back empty — nr-fsp-new's wording and pictogram. */
export const NoSearchResults: FC = () => (
  <EmptyState
    title="No results found"
    body={
      <>
        No records match your search criteria.
        <br />
        Try adjusting your filters and searching again.
      </>
    }
  />
);

/**
 * A list on a screen with nothing in it (an opening's activities, a submission's openings):
 * "No records found" with a line saying what is missing. `compact` inside a section of a larger
 * screen; full size when the list is the screen's main content.
 */
export const NoRecords: FC<{
  body: ReactNode;
  title?: string;
  compact?: boolean;
  action?: ReactNode;
}> = ({ body, title = 'No records found', compact, action }) => (
  <EmptyState title={title} body={body} compact={compact} action={action} />
);
