import type { FC } from 'react';
import { Route, Routes } from 'react-router-dom';

import { OpeningCommentRoutes } from '@/pages/opening/comments/CommentRoutes';

import OpeningInquiryScreen from './OpeningInquiryScreen';

/**
 * The "inquiry" tab (register in pages/opening/tabScreens.ts as `inquiry: OpeningInquiryTab`):
 * RESULTS301 itself, plus its "Opening Comments" link target RESULTS130-132 at `comments/*`.
 */
const OpeningInquiryTab: FC = () => (
  <Routes>
    <Route path="comments/*" element={<OpeningCommentRoutes />} />
    <Route path="*" element={<OpeningInquiryScreen />} />
  </Routes>
);

export default OpeningInquiryTab;
