import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import SilvSystemSearchPanel from '@/pages/search/SilvSystemSearchPanel';
import type { SilvSystemSearchRow } from '@/services/silvSystemSearch';

import LookupModal from './LookupModal';

/**
 * The magnifier next to RESULTS316's silviculture system fields (legacy
 * `searchSystem`): opens SIL35 and returns the picked row. The caller copies
 * silvSystemCode, silvSystemVariantCode and silvCutPhaseCode (legacy
 * Results316DisturbRsltsAction.processSystemSearchResults).
 */
const SilvSystemLookup: FC<{
  onSelect: (row: SilvSystemSearchRow) => void;
  disabled?: boolean;
}> = ({ onSelect, disabled }) => {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button
        kind="ghost"
        size="md"
        hasIconOnly
        iconDescription="Search for a silviculture system"
        renderIcon={Search}
        onClick={() => setOpen(true)}
        disabled={disabled}
        className="results-search__lookup-button"
      />
      <LookupModal open={open} title="Silviculture System Search" onClose={() => setOpen(false)}>
        <SilvSystemSearchPanel
          onSelect={(row) => {
            setOpen(false);
            onSelect(row);
          }}
        />
      </LookupModal>
    </>
  );
};

export default SilvSystemLookup;
