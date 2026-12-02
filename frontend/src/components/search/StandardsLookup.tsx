import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import StandardsSearchPanel from '@/pages/search/StandardsSearchPanel';
import type { StandardsSearchRow } from '@/services/standardsSearch';

import LookupModal from './LookupModal';

/**
 * The magnifier next to a Standards ID field: opens RESULTS501 as a lookup
 * (legacy `searchStandards` from RESULTS311/312, 201 and 110) and returns the
 * picked row; callers take `standardsRegimeId` and `standardsRegimeName`.
 */
const StandardsLookup: FC<{
  onSelect: (row: StandardsSearchRow) => void;
  disabled?: boolean;
  label?: string;
}> = ({ onSelect, disabled, label = 'Search for a standards regime' }) => {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button
        kind="ghost"
        size="md"
        hasIconOnly
        iconDescription={label}
        renderIcon={Search}
        onClick={() => setOpen(true)}
        disabled={disabled}
        className="results-search__lookup-button"
      />
      <LookupModal open={open} title="Standards Search" onClose={() => setOpen(false)}>
        <StandardsSearchPanel
          onSelect={(row) => {
            setOpen(false);
            onSelect(row);
          }}
        />
      </LookupModal>
    </>
  );
};

export default StandardsLookup;
