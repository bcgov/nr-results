import type { FC } from 'react';

import ReadOnlyField from '@/components/ReadOnlyField';

import type { EventOpeningHeader, EventStandardsHeader } from './eventTrackingApi';

/**
 * The read-only RESULTS610 / 615 header: type O shows Opening ID, CP, Timber Mark, Cut Block,
 * Licence No, Client Number, Locn, Name; type S shows Standards ID, Standards Name and (RESULTS610
 * only) Objective.
 */
const EventHeader: FC<{
  opening: EventOpeningHeader | null;
  standards: EventStandardsHeader | null;
  showObjective?: boolean;
}> = ({ opening, standards, showObjective = true }) => (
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

export default EventHeader;
