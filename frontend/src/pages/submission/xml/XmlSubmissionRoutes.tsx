import type { FC } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';

import XmlSubmissionDetailPage from './XmlSubmissionDetailPage';
import XmlSubmissionListPage from './XmlSubmissionListPage';

/**
 * XML submission (ESF replacement; docs/xml-submission.md), mounted at `/submission/xml/*`: the upload form and the
 * submission list (index), and one submission's outcome (`:submissionId`).
 */
const XmlSubmissionRoutes: FC = () => (
  <Routes>
    <Route index element={<XmlSubmissionListPage />} />
    <Route path=":submissionId" element={<XmlSubmissionDetailPage />} />
    <Route path="*" element={<Navigate to="." replace />} />
  </Routes>
);

export default XmlSubmissionRoutes;
