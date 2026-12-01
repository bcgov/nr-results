import type { CodeEntry } from '@/services/codeLists';

import type { Act317Activity } from './act317Api';
import {
  EMPTY_FIELDS,
  applyActivityCode,
  baseOptions,
  display,
  fieldsOf,
  fundOptions,
  gridBlocksDeleteOnLoad,
  initialGrid,
  methodOptions,
  normalizeSelections,
  pageTitle,
  parseXref,
  plannedFieldsEnabled,
  removeRow,
  sectionOf,
  techniqueOptions,
  typeOf,
  blankGridRow,
} from './act317Rules';

const e = (code: string, description: string): CodeEntry => ({
  code,
  description,
  effectiveDate: '1900-01-01',
  expiryDate: '9999-12-31',
});

const BTM = parseXref([
  e('PL;CG;BAGS', 'PL - Planting;CG - Container grown;BAGS - Bags'),
  e('PL;PL;CTAIN', 'PL - Planting;PL - Plant;CTAIN - Container'),
  e('PL;PL;LAYOT', 'PL - Planting;PL - Plant;LAYOT - Layout'),
  e('SU; ; ', 'SU - Survey;  - ;  - '),
  e('SU;RA; ', '* SU - Survey *;RA - Regen assessment;  - '),
]);
const BF = parseXref([
  e('PL;FIL', 'PL - Planting;FIL - Forest licensee'),
  e('SU;BCT', 'SU - Survey;BCT - BCTS'),
]);

const activity = (over: Partial<Act317Activity> = {}): Act317Activity => ({
  ...EMPTY_FIELDS,
  activityTreatmentUnitId: 9,
  resultsInd: 'N',
  silvActivityMeasurementCode: 'HA',
  actPlantedNum: '',
  commentsInd: 'N',
  spatialInd: 'N',
  revisionCount: 3,
  plantingStock: [],
  ...over,
});

describe('RESULTS317 client rules (silvBaseTechMethFundFilter.js, displayForm)', () => {
  it('filters bases, techniques, methods and funds like the filter tag (first label wins, blanks skipped)', () => {
    expect(baseOptions(BTM)).toEqual([
      { code: 'PL', label: 'PL - Planting' },
      { code: 'SU', label: 'SU - Survey' },
    ]);
    expect(techniqueOptions(BTM, 'PL').map((o) => o.code)).toEqual(['CG', 'PL']);
    expect(techniqueOptions(BTM, 'SU').map((o) => o.code)).toEqual(['RA']);
    expect(methodOptions(BTM, 'PL', 'PL').map((o) => o.code)).toEqual(['CTAIN', 'LAYOT']);
    expect(methodOptions(BTM, 'SU', '')).toEqual([]);
    expect(fundOptions(BF, 'PL')).toEqual([{ code: 'FIL', label: 'FIL - Forest licensee' }]);
  });

  it('cuts filter tokens to 30 characters', () => {
    const [r] = parseXref([e('AB;CD', `AB - ${'x'.repeat(40)};CD - y`)]);
    expect(r.labels[0]).toHaveLength(30);
  });

  it('blanks a stored code missing from the filtered options (legacy saved it blank)', () => {
    const f = {
      ...EMPTY_FIELDS,
      silvBaseCode: 'PL',
      silvTechniqueCode: 'XX',
      silvMethodCode: 'CTAIN',
    };
    expect(normalizeSelections(f, BTM, BF)).toMatchObject({
      silvTechniqueCode: '',
      silvMethodCode: '',
    });
    const ok = { ...f, silvTechniqueCode: 'PL', silvFundSourceCode: 'BCT' };
    expect(normalizeSelections(ok, BTM, BF)).toMatchObject({
      silvTechniqueCode: 'PL',
      silvMethodCode: 'CTAIN',
      silvFundSourceCode: '',
    });
  });

  it('displayForm: the type choice, then the planned / complete rows', () => {
    expect(display(true, '', '', '')).toEqual({
      selection: true,
      entry: false,
      hidePlanned: false,
      hideComplete: false,
    });
    expect(display(true, 'PL', 'COMPLETE', '')).toMatchObject({
      selection: false,
      entry: true,
      hidePlanned: true,
    });
    expect(display(true, '', 'PLANNED', '')).toMatchObject({
      hideComplete: true,
      hidePlanned: false,
    });
    // A saved activity: PLANNED elements only when it has a planned date.
    expect(display(false, 'JS', '', '')).toMatchObject({ entry: true, hidePlanned: true });
    expect(display(false, 'JS', '', '2026-01-01')).toMatchObject({ hidePlanned: false });
  });

  it('page title, sections, field locks and ?pl', () => {
    expect(pageTitle('Y')).toBe(' - Complete');
    expect(pageTitle('N')).toBe(' - Planned');
    expect(pageTitle('')).toBe('');
    expect(sectionOf('BR')).toBe('BASE');
    expect(sectionOf('PL')).toBe('PL');
    expect(plannedFieldsEnabled(activity({ resultsInd: 'Y' }))).toBe(false);
    expect(plannedFieldsEnabled(activity())).toBe(true);
    expect(plannedFieldsEnabled(null)).toBe(true);
    expect(typeOf('complete')).toBe('COMPLETE');
    expect(typeOf(null)).toBe('');
    expect(fieldsOf(null, 'PLANNED').newActivityType).toBe('PLANNED');
  });

  it('the grid: one blank row (DS defaults CBST No), loaded rows with blank CBST shown as Yes', () => {
    expect(initialGrid(null, 'DS')[0].climateBasedSeedXferInd).toBe('N');
    expect(initialGrid(null, 'PL')[0].climateBasedSeedXferInd).toBe('Y');
    const g = initialGrid(
      activity({
        plantingStock: [
          {
            plantRsltSeqNo: 1,
            silvTreeSpeciesCode: 'PLI',
            silvTreeSpeciesDesc: 'Lodgepole',
            numberPlanted: '500',
            plantedNoBeyondXferLimit: '',
            climateBasedSeedXferInd: '',
            bidPricePerTree: '',
            seedlotNumber: '60012',
            sparRequestId: '',
            seedlingStockTypeCode: 'PSB',
            seedlingContainerCode: '410',
            seedlingStockAgeCode: '1+0',
          },
        ],
      }),
      'PL',
    );
    expect(g[0]).toMatchObject({ climateBasedSeedXferInd: 'Y', stockType: 'PSB', age: '1+0' });
  });

  it('Delete is blocked by a multi-row grid; removing the last row blanks it and unblocks', () => {
    expect(gridBlocksDeleteOnLoad('PL', 2)).toBe(true);
    expect(gridBlocksDeleteOnLoad('PL', 1)).toBe(false);
    expect(gridBlocksDeleteOnLoad('SU', 3)).toBe(false);
    const two = [{ ...blankGridRow(), silvTreeSpeciesCode: 'PLI' }, blankGridRow('N')];
    expect(removeRow(two, 0)).toEqual({ rows: [blankGridRow('N')], blocksDelete: true });
    expect(removeRow([two[0]], 0)).toEqual({ rows: [blankGridRow('Y')], blocksDelete: false });
  });

  it('SIL67 pick sets base, technique and method only for a blank or the same base', () => {
    const row = { silvBaseCode: 'PL', silvTechniqueCode: 'CG', silvMethodCode: null };
    expect(applyActivityCode(EMPTY_FIELDS, row)).toMatchObject({
      silvBaseCode: 'PL',
      silvTechniqueCode: 'CG',
      silvMethodCode: '',
    });
    const su = { ...EMPTY_FIELDS, silvBaseCode: 'SU' };
    expect(applyActivityCode(su, row)).toBe(su);
  });
});
