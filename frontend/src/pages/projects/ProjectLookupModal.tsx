import { Button } from '@carbon/react';
import { Search } from '@carbon/icons-react';
import { useState, type FC } from 'react';

import LookupModal from '@/components/search/LookupModal';

import ProjectSearchPanel from './ProjectSearchPanel';
import type { ProjectRow } from './projectsApi';

/**
 * The Project Id magnifier (legacy `searchProjectId` on RESULTS317, sub-search to RESULTS520): opens the
 * Projects Search as a lookup, pre-filled as legacy clearSearch did (the activity's base as Project Type, the
 * typed Project Id, then the defaults), and returns the picked row (its `projectId` goes into the field).
 */
export const ProjectLookupModal: FC<{
  onSelect: (row: ProjectRow) => void;
  /** The calling activity's base (Project Type criterion). */
  silvBaseCode?: string;
  /** The Project Id typed in the calling field. */
  projectId?: string;
  disabled?: boolean;
  label?: string;
}> = ({ onSelect, silvBaseCode, projectId, disabled, label = 'Search for a project' }) => {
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
      <LookupModal open={open} title="Projects Search" onClose={() => setOpen(false)}>
        <ProjectSearchPanel
          initial={{
            ...(silvBaseCode ? { projectTypeCode: silvBaseCode } : {}),
            ...(projectId ? { searchProjectId: projectId } : {}),
          }}
          onSelect={(row) => {
            setOpen(false);
            onSelect(row);
          }}
        />
      </LookupModal>
    </>
  );
};

export default ProjectLookupModal;
