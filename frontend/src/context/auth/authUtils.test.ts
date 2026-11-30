import {
  capabilityRoles,
  highestRole,
  listClientOrgs,
  parseFamRole,
  parseToken,
} from './authUtils';

describe('RESULTS role model (mirrors backend ResultsRoles)', () => {
  it('parses FAM scope suffixes from the right', () => {
    expect(parseFamRole('RESULTS_UPDATE_FOREST_CLIENT-00012345')).toEqual({
      base: 'RESULTS_UPDATE',
      scopes: { FOREST_CLIENT: '00012345' },
    });
    expect(parseFamRole('RESULTS_APPROVAL_DISTRICT-DCK').base).toBe('RESULTS_APPROVAL');
  });

  it('ranks PREVIEW above DECLARATION, like legacy hasAuthority', () => {
    expect(highestRole(['RESULTS_DECLARATION', 'RESULTS_PREVIEW'])).toBe('RESULTS_PREVIEW');
  });

  it('grants the highest role plus every role below, and project roles apart', () => {
    expect(capabilityRoles(['RESULTS_DECLARATION', 'RESULTS_PROJECT_VIEW'])).toEqual([
      'RESULTS_DECLARATION',
      'RESULTS_UPDATE',
      'RESULTS_REPORTING',
      'RESULTS_VIEW_ONLY',
      'RESULTS_PROJECT_VIEW',
    ]);
    expect(capabilityRoles(['RESULTS_PROJECT_UPDATE'])).toEqual(['RESULTS_PROJECT_UPDATE']);
  });

  it('ignores FAM sidecars and other applications’ roles', () => {
    const user = parseToken({
      identity_provider: 'bceidbusiness',
      bceid_username: 'jdoe',
      client_roles: [
        'FAM:EXPIRES:2030-01-01:RESULTS_SYSTEM_ADMIN',
        'FSPTS_SUBMITTER_FOREST_CLIENT-00012345',
        'RESULTS_UPDATE_FOREST_CLIENT-00012345',
        'RESULTS_VIEW_ONLY_FOREST_CLIENT-00099999',
      ],
    });
    expect(user?.effectiveRole).toBe('RESULTS_UPDATE');
    expect(user?.idpProvider).toBe('BCEIDBUSINESS');
    expect(listClientOrgs(user!.privileges)).toEqual([
      { clientNumber: '00012345', role: 'RESULTS_UPDATE' },
      { clientNumber: '00099999', role: 'RESULTS_VIEW_ONLY' },
    ]);
  });
});
