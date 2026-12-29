import { Tile } from '@carbon/react';
import type { FC } from 'react';

import ReadOnlyField from '@/components/ReadOnlyField';

import type { EventOpeningHeader, EventStandardsHeader } from './eventTrackingApi';

const EmptyValue: FC = () => (
  <span>
    <span aria-hidden="true">—</span>
    <span className="cds--visually-hidden">No value</span>
  </span>
);

const orEmpty = (value: string) => (value.trim() !== '' ? value : <EmptyValue />);

const formatClient = (opening: EventOpeningHeader): string => {
  const idPart = [opening.clientNumber.trim(), opening.location.trim()].filter(Boolean).join(' ');
  const namePart = opening.clientName.trim();
  if (idPart && namePart) return `${idPart} — ${namePart}`;
  return idPart || namePart;
};

/**
 * The read-only RESULTS610 / 615 header:
 * - `variant="legacy"` (default, used by RESULTS615 EventDetailScreen): 8-field Opening header or
 *   Standards header without changing existing layout.
 * - `variant="summary"` (used by RESULTS610 EventHistoryScreen): modernized white summary card with
 *   6 Opening fields (including combined `Client`) or Standards summary fields, using `—` for
 *   empty values.
 */
const EventHeader: FC<{
  opening: EventOpeningHeader | null;
  standards: EventStandardsHeader | null;
  showObjective?: boolean;
  variant?: 'legacy' | 'summary';
}> = ({ opening, standards, showObjective = true, variant = 'legacy' }) => {
  if (variant === 'summary') {
    return (
      <>
        {opening && (
          <Tile className="event-tracking__summary-card" role="group" aria-label="Opening">
            <div className="event-tracking__summary-grid">
              <ReadOnlyField label="Opening ID" compact>
                {orEmpty(opening.openingId)}
              </ReadOnlyField>
              <ReadOnlyField label="Licence number" compact>
                {orEmpty(opening.forestFileId)}
              </ReadOnlyField>
              <ReadOnlyField label="Cutting permit" compact>
                {orEmpty(opening.cuttingPermitId)}
              </ReadOnlyField>
              <ReadOnlyField label="Cut block" compact>
                {orEmpty(opening.cutBlockId)}
              </ReadOnlyField>
              <ReadOnlyField label="Timber mark" compact>
                {orEmpty(opening.timberMark)}
              </ReadOnlyField>
              <ReadOnlyField label="Client" compact>
                {orEmpty(formatClient(opening))}
              </ReadOnlyField>
            </div>
          </Tile>
        )}
        {standards && (
          <Tile className="event-tracking__summary-card" role="group" aria-label="Standards">
            <div className="event-tracking__summary-grid">
              <ReadOnlyField label="Standards ID" compact>
                {orEmpty(standards.standardsId)}
              </ReadOnlyField>
              <ReadOnlyField label="Standards name" compact>
                {orEmpty(standards.standardsName)}
              </ReadOnlyField>
              {showObjective && (
                <ReadOnlyField label="Objective" compact>
                  {orEmpty(standards.objective)}
                </ReadOnlyField>
              )}
            </div>
          </Tile>
        )}
      </>
    );
  }

  return (
    <>
      {opening && (
        <div className="results-form-grid" role="group" aria-label="Opening">
          <ReadOnlyField label="Opening ID" compact>
            {opening.openingId}
          </ReadOnlyField>
          <ReadOnlyField label="CP" compact>
            {opening.cuttingPermitId}
          </ReadOnlyField>
          <ReadOnlyField label="Timber Mark" compact>
            {opening.timberMark}
          </ReadOnlyField>
          <ReadOnlyField label="Cut Block" compact>
            {opening.cutBlockId}
          </ReadOnlyField>
          <ReadOnlyField label="Licence No" compact>
            {opening.forestFileId}
          </ReadOnlyField>
          <ReadOnlyField label="Client Number" compact>
            {opening.clientNumber}
          </ReadOnlyField>
          <ReadOnlyField label="Locn" compact>
            {opening.location}
          </ReadOnlyField>
          <ReadOnlyField label="Name" compact>
            {opening.clientName}
          </ReadOnlyField>
        </div>
      )}
      {standards && (
        <div className="results-form-grid" role="group" aria-label="Standards">
          <ReadOnlyField label="Standards ID" compact>
            {standards.standardsId}
          </ReadOnlyField>
          <ReadOnlyField label="Standards Name" compact>
            {standards.standardsName}
          </ReadOnlyField>
          {showObjective && (
            <ReadOnlyField label="Objective" compact>
              {standards.objective}
            </ReadOnlyField>
          )}
        </div>
      )}
    </>
  );
};

export default EventHeader;
