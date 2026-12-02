import { Route, Routes } from 'react-router-dom';

import AmalgamationScreen from './amalgamation/AmalgamationScreen';
import InboxSearchScreen from './InboxSearchScreen';
import StandardsProposalScreen from './standards/StandardsProposalScreen';

/**
 * Routes under /inbox: RESULTS201 Inbox Search, and the approval screens it opens (RESULTS205 Standards
 * Proposal, RESULTS210 Amalgamation). Entry gates are in routes/access.ts.
 */
const InboxRoutes = () => (
  <Routes>
    <Route index element={<InboxSearchScreen />} />
    <Route path="standards/:regimeId" element={<StandardsProposalScreen />} />
    <Route path="amalgamations/:amalgamationId" element={<AmalgamationScreen />} />
  </Routes>
);

export default InboxRoutes;
