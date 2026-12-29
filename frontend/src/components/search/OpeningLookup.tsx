import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import OpeningSearchPanel from '@/pages/search/OpeningSearchPanel';
import { OPENING_SEARCH_GUIDANCE } from '@/pages/search/openingSearchGuidance';
import type { OpeningSearchRow } from '@/services/openingSearch';

import LookupModal from './LookupModal';

/** Opens SIL56 as a lookup (legacy searchTenure / searchBlock) and returns the picked row. */
const OpeningLookup: FC<{
  onSelect: (row: OpeningSearchRow) => void;
  disabled?: boolean;
  label?: string;
  disableDetails?: boolean;
}> = ({ onSelect, disabled, label = 'Search for an opening', disableDetails }) => {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button
        kind="tertiary"
        size="sm"
        hasIconOnly
        iconDescription={label}
        renderIcon={Search}
        onClick={() => setOpen(true)}
        disabled={disabled}
      />
      <LookupModal open={open} title="Opening search" onClose={() => setOpen(false)}>
        <p className="results-search__subtitle">{OPENING_SEARCH_GUIDANCE}</p>
        <OpeningSearchPanel
          disableDetails={disableDetails}
          onSelect={(row) => {
            setOpen(false);
            onSelect(row);
          }}
        />
      </LookupModal>
    </>
  );
};

export default OpeningLookup;
