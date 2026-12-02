import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import ActivityCodeSearchPanel from '@/pages/search/ActivityCodeSearchPanel';
import type { ActivityCodeSearchRow } from '@/services/activityCodeSearch';

import LookupModal from './LookupModal';

/**
 * The magnifier next to a Method field: opens SIL67 as a lookup (legacy
 * `searchMethod` / `searchActivityCode`) and returns the picked row. Callers
 * copy base, technique and method from it.
 */
const ActivityCodeLookup: FC<{
  onSelect: (row: ActivityCodeSearchRow) => void;
  disabled?: boolean;
  label?: string;
}> = ({ onSelect, disabled, label = 'Search for an activity code' }) => {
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
      <LookupModal open={open} title="Activity Code Search" onClose={() => setOpen(false)}>
        <ActivityCodeSearchPanel
          onSelect={(row) => {
            setOpen(false);
            onSelect(row);
          }}
        />
      </LookupModal>
    </>
  );
};

export default ActivityCodeLookup;
