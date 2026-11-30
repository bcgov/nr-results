import { createContext } from 'react';

/** GET /v1/results/me — mirrors backend struct.v1.MeResponse. */
export interface Me {
  userId: string;
  displayName: string;
  identityProvider: 'IDIR' | 'BCEID' | '';
  effectiveRole: string | null;
  roles: string[];
  ministry: boolean;
  orgUnitNo: number | null;
  orgLevel: string;
  clientNumber: string;
  clientNumbers: string[];
  /** Legacy WebADE actions the user may perform (screen entry and buttons). */
  actions: string[];
}

export interface MeContextShape {
  me: Me | null;
  isLoading: boolean;
  error: string | null;
  /**
   * Legacy WebADE `user.canPerformAction(action)`, e.g.
   * `can('RESULTS301OPENINGINQUIRYACTION/Save')`. False while loading.
   */
  can: (action: string) => boolean;
  reload: () => void;
}

export const MeContext = createContext<MeContextShape | null>(null);
