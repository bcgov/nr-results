import type { FC } from 'react';
import { Route, Routes, useParams } from 'react-router-dom';

import ScreenUnavailable from '@/components/ScreenUnavailable';
import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';
import { CommentRoutes } from '@/pages/opening/comments/CommentRoutes';

import MaintainProjectScreen from './MaintainProjectScreen';

/** Shown as the error snackbar (one module-level Error, so the toast is raised once). */
const BadId: FC = () => (
  <ScreenUnavailable title="Project not found" message="Project ID not found in RESULTS." />
);

const ProjectById: FC = () => {
  const id = Number(useParams().projectId);
  return Number.isInteger(id) && id > 0 ? <MaintainProjectScreen projectId={id} /> : <BadId />;
};

/**
 * RESULTS131 / 132 for the project (legacy 525 "Project Comments"): the shared comment screens with source PROJ,
 * outside the opening shell. Writes need no opening fence (legacy had none for project comments); the buttons
 * still need the RESULTS131 / 132 actions.
 */
const ProjectComments: FC = () => {
  const id = Number(useParams().projectId);
  return (
    <CommentRoutes
      owner={{ source: 'PROJ', silvicultureProjectId: id }}
      exitTo=".."
      scope={{ openingId: id, canUpdate: true }}
    />
  );
};

/**
 * Menu: Projects > Maintain Project (RESULTS525), mounted at `/projects/maintain/*`:
 * `` and `new` (blank form), `:projectId` (520 / 521 Details), `:projectId/comments/*` (project comments).
 */
const MaintainProjectRoutes: FC = () => (
  <UnsavedChangesProvider>
    <Routes>
      <Route index element={<MaintainProjectScreen key="blank" projectId={null} />} />
      <Route path="new" element={<MaintainProjectScreen key="new" projectId={null} />} />
      <Route path=":projectId" element={<ProjectById />} />
      <Route path=":projectId/comments/*" element={<ProjectComments />} />
    </Routes>
  </UnsavedChangesProvider>
);

export default MaintainProjectRoutes;
