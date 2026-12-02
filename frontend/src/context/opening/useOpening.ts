import { useContext } from 'react';

import { OpeningContext, type OpeningContextShape } from './OpeningContext';

/** The current opening of the opening shell. Use inside an opening tab (`/openings/:id/<tab>`). */
export const useOpening = (): OpeningContextShape => {
  const ctx = useContext(OpeningContext);
  if (!ctx) throw new Error('useOpening() must be used inside <OpeningProvider>');
  return ctx;
};
