import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import BgcSearchPanel from '@/pages/search/BgcSearchPanel';
import { becFromSelection, type BecFields } from '@/services/bgcSearch';

import LookupModal from './LookupModal';

/**
 * The "Search Series" magnifier after the BEC fields (legacy `searchBgc`):
 * opens SIL52 pre-filled with the caller's current seven values (legacy
 * `loadBECInterfaceBean` / session `BECControlTagBean`) and returns the seven
 * values the caller should now hold: all cleared, then the picked row's
 * values when it has a zone (legacy `processBGCSearchResults`).
 */
const BgcLookup: FC<{
  current: BecFields;
  onSelect: (bec: BecFields) => void;
  disabled?: boolean;
}> = ({ current, onSelect, disabled }) => {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button
        kind="ghost"
        size="md"
        hasIconOnly
        iconDescription="Search Series"
        renderIcon={Search}
        onClick={() => setOpen(true)}
        disabled={disabled}
        className="results-search__lookup-button"
      />
      <LookupModal open={open} title="BGC Zone Search" onClose={() => setOpen(false)}>
        <BgcSearchPanel
          initialCriteria={current}
          onSelect={(row) => {
            setOpen(false);
            onSelect(becFromSelection(row));
          }}
        />
      </LookupModal>
    </>
  );
};

export default BgcLookup;
