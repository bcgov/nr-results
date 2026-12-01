import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import OpeningSearchPanel from '@/pages/search/OpeningSearchPanel';
import type { OpeningSearchRow } from '@/services/openingSearch';

import LookupModal from './LookupModal';

/** Opens SIL56 as a lookup (legacy searchTenure / searchBlock) and returns the picked row. */
const OpeningLookup: FC<{
  onSelect: (row: OpeningSearchRow) => void;
  disabled?: boolean;
  label?: string;
}> = ({ onSelect, disabled, label = 'Search for an opening' }) => {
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
      />
      <LookupModal open={open} title="Opening Tenure Search" onClose={() => setOpen(false)}>
        <OpeningSearchPanel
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
