import type { ActivityRow } from './activitiesApi';
import {
  A315_ADD_ACTIVITY,
  A315_ADD_DISTURBANCE,
  A315_COPY_REGIME,
  A315_DELETE,
  activityButtons,
  detailsPath,
  filterRows,
} from './activityButtons';
import { phaseOptions, systemOptions, variantOptions } from './silvSystemFilter';

const row = (id: number, resultsInd: string): ActivityRow => ({
  resultsInd,
  activityTreatmentUnitId: id,
  silvBaseCode: 'PL',
  silvTechniqueCode: '',
  silvMethodCode: '',
  silvObjective: '',
  atuStartDate: '',
  completionDate: '',
  plannedDate: '',
  treatmentAmount: '',
  silvFundSrceCode: '',
  projectId: '',
  cmt: 'N',
  map: 'N',
  revisionCount: 1,
});

describe('activityButtons (Results315ActivitiesForm)', () => {
  const all = () => true;

  it('enables everything on an approved opening with the actions', () => {
    expect(activityButtons('APP', true, all)).toEqual({
      details: true,
      showDelete: true,
      delete: true,
      copyRegime: true,
      addActivity: true,
      addDisturbance: true,
    });
  });

  it('hides Delete and disables the writes for RET, but keeps Details', () => {
    const b = activityButtons('RET', true, all);
    expect(b.showDelete).toBe(false);
    expect(b.details).toBe(true);
    expect(b.copyRegime || b.addActivity || b.addDisturbance || b.delete).toBe(false);
  });

  it('disables Details and the writes for AMG, Delete still shown', () => {
    const b = activityButtons('AMG', true, all);
    expect(b.details).toBe(false);
    expect(b.showDelete).toBe(true);
    expect(b.delete).toBe(false);
  });

  it('needs a loaded opening', () => {
    expect(activityButtons('APP', false, all).details).toBe(false);
    expect(activityButtons('APP', false, all).addActivity).toBe(false);
  });

  it('checks each button action separately', () => {
    const b = activityButtons('APP', true, (a) => a === A315_ADD_DISTURBANCE);
    expect(b.addDisturbance).toBe(true);
    expect(b.addActivity).toBe(false);
    expect(b.copyRegime).toBe(false);
    expect(b.delete).toBe(false);
    expect(activityButtons('APP', true, (a) => a === A315_DELETE).delete).toBe(true);
    expect(activityButtons('APP', true, (a) => a === A315_COPY_REGIME).copyRegime).toBe(true);
    expect(activityButtons('APP', true, (a) => a === A315_ADD_ACTIVITY).addActivity).toBe(true);
  });
});

describe('filterRows (doFilter)', () => {
  const rows = [row(1, 'Y'), row(2, 'N'), row(3, '')];
  it('BOTH shows all', () => expect(filterRows(rows, 'BOTH')).toHaveLength(3));
  it('COMPLETE hides planned rows only', () =>
    expect(filterRows(rows, 'COMPLETE').map((r) => r.activityTreatmentUnitId)).toEqual([1, 3]));
  it('PLANNED hides completed rows only', () =>
    expect(filterRows(rows, 'PLANNED').map((r) => r.activityTreatmentUnitId)).toEqual([2, 3]));
});

describe('detailsPath', () => {
  it('sends DN to 316 and the rest to 317', () => {
    expect(detailsPath(42, { activityTreatmentUnitId: 9, silvBaseCode: 'DN' })).toBe(
      '/openings/42/activities/disturbance/9',
    );
    expect(detailsPath(42, { activityTreatmentUnitId: 9, silvBaseCode: 'PL' })).toBe(
      '/openings/42/activities/activity/9',
    );
  });
});

describe('silvSystemFilter (silvSystemVariantPhaseFilter.js)', () => {
  const xref = [
    { code: 'CC; ;F', description: 'CC; ;F', effectiveDate: null, expiryDate: null },
    { code: 'CC;R;F', description: 'CC;R;F', effectiveDate: null, expiryDate: null },
    { code: 'CC;R;P', description: 'CC;R;P', effectiveDate: null, expiryDate: null },
    { code: 'SEL;G;R', description: 'SEL;G;R', effectiveDate: null, expiryDate: null },
  ];
  it('lists the code list systems then xref ones', () => {
    const systems = [
      { code: 'CC', description: 'Clearcut', effectiveDate: null, expiryDate: null },
    ];
    expect(systemOptions(systems, xref).map((o) => o.value)).toEqual(['CC', 'SEL']);
  });
  it('filters variants by system and phases by system and variant', () => {
    expect(variantOptions(xref, 'CC').map((o) => o.value)).toEqual(['R']);
    expect(phaseOptions(xref, 'CC', 'R').map((o) => o.value)).toEqual(['F', 'P']);
    expect(phaseOptions(xref, 'CC', '').map((o) => o.value)).toEqual(['F']);
    expect(phaseOptions(xref, 'SEL', 'R')).toEqual([]);
  });
});
