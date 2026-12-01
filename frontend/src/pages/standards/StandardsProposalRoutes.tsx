import { Route, Routes, useParams } from 'react-router-dom';

import { UnsavedChangesProvider } from '@/context/unsaved/UnsavedChangesProvider';

import StandardsEditorScreen from './StandardsEditorScreen';
import StandardsReviewScreen from './StandardsReviewScreen';

const Editor = () => {
  const { regimeId } = useParams();
  // Keyed by id so a Copy / first Save re-mounts the screen on the new regime.
  return <StandardsEditorScreen key={regimeId} regimeId={Number(regimeId)} />;
};

const Review = () => {
  const { regimeId } = useParams();
  return <StandardsReviewScreen key={regimeId} regimeId={Number(regimeId)} />;
};

/**
 * /standards/*: RESULTS505 Standards Proposal (`new`, `:regimeId`) and RESULTS205 entered from RESULTS501
 * (`:regimeId/review`: Copy / Save of the dates). The inbox entry of RESULTS205 is /inbox/standards/:regimeId.
 */
const StandardsProposalRoutes = () => (
  <UnsavedChangesProvider>
    <Routes>
      <Route path="new" element={<StandardsEditorScreen key="new" regimeId={null} />} />
      <Route path=":regimeId" element={<Editor />} />
      <Route path=":regimeId/review" element={<Review />} />
    </Routes>
  </UnsavedChangesProvider>
);

export default StandardsProposalRoutes;
