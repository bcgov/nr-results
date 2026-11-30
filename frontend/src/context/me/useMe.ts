import { useContext } from 'react';

import { MeContext, type MeContextShape } from './MeContext';

export const useMe = (): MeContextShape => {
  const ctx = useContext(MeContext);
  if (!ctx) throw new Error('useMe() must be used inside <MeProvider>');
  return ctx;
};
