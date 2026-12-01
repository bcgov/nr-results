import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import ObjectiveSearchPanel from '@/pages/search/ObjectiveSearchPanel';
import type { ObjectiveSearchRow } from '@/services/objectiveSearch';

import LookupModal from './LookupModal';

/**
 * The magnifier next to a RESULTS317 objective field (legacy
 * `searchObjective1/2/3`): opens RESULTS120 and returns the picked row.
 * Pass the activity's `baseCode`: when it has a value the search runs at once
 * with Base and Search disabled, as legacy did for 317.
 */
const ObjectiveLookup: FC<{
  onSelect: (row: ObjectiveSearchRow) => void;
  baseCode?: string;
  disabled?: boolean;
  label?: string;
}> = ({ onSelect, baseCode, disabled, label = 'Search for an objective' }) => {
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
      <LookupModal open={open} title="Objective Search" onClose={() => setOpen(false)}>
        <ObjectiveSearchPanel
          initialBaseCode={baseCode || undefined}
          onSelect={(row) => {
            setOpen(false);
            onSelect(row);
          }}
        />
      </LookupModal>
    </>
  );
};

export default ObjectiveLookup;
