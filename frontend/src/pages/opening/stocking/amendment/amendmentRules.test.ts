import {
  A,
  becChanged,
  copyEnabled,
  defaultLayer,
  deleteAmendmentEnabled,
  fieldManager,
  isChanged,
  printerParagraphs,
  saveChildEnabled,
  saveLayerChildEnabled,
  saveSuEnabled,
  showSingleLayer,
  speciesStyle,
  type ButtonContext,
} from './amendmentRules';

const ctx = (over: Partial<ButtonContext> = {}): ButtonContext => ({
  status: 'AMD',
  update: true,
  saveEnabled: () => true,
  can: () => true,
  spatialRequired: false,
  listSize: 1,
  ssuId: 7,
  layerIdExists: true,
  ...over,
});

const EMPTY_BEC = {
  bgcZoneCode: '',
  bgcSubzoneCode: '',
  bgcVariant: '',
  bgcPhase: '',
  becSiteSeriesCd: '',
  becSiteSeriesPhaseCd: '',
  becSeral: '',
};

describe('RESULTS312 changed-vs-approved rules', () => {
  it('compareText is an exact string compare', () => {
    expect(isChanged('12.5', '12.5')).toBe(false);
    expect(isChanged('12.50', '12.5')).toBe(true);
    expect(isChanged('', undefined)).toBe(false);
    expect(isChanged('A', '')).toBe(true);
  });

  it('BEC fields compare trimmed', () => {
    const d = becChanged(
      { ...EMPTY_BEC, bgcZoneCode: 'IDF ', bgcSubzoneCode: 'dk' },
      { ...EMPTY_BEC, bgcZoneCode: 'IDF', bgcSubzoneCode: 'xh' },
    );
    expect(d.bgcZoneCode).toBe(false);
    expect(d.bgcSubzoneCode).toBe(true);
    expect(d.becSeral).toBe(false);
  });

  it('species not approved are red; a different height only colours the value', () => {
    const approved = [{ silvTreeSpeciesCode: 'FD', minHeight: '1.5' }];
    expect(speciesStyle('fd', '1.5', approved)).toEqual({
      codeChanged: false,
      valueChanged: false,
    });
    expect(speciesStyle('FD', '2', approved)).toEqual({ codeChanged: false, valueChanged: true });
    expect(speciesStyle('PL', '1.5', approved)).toEqual({ codeChanged: true, valueChanged: true });
  });
});

describe('RESULTS312 button and field managers', () => {
  it('nothing saves while the opening is submitted', () => {
    expect(saveSuEnabled(ctx({ status: 'SUB' }))).toBe(false);
    expect(saveChildEnabled(ctx({ status: 'SUB' }), A.saveLayer)).toBe(false);
    expect(deleteAmendmentEnabled(ctx({ status: 'SUB' }))).toBe(false);
    expect(saveSuEnabled(ctx())).toBe(true);
  });

  it('child buttons need a saved SU, and the layer ones a layer id', () => {
    expect(saveChildEnabled(ctx({ ssuId: null }), A.saveLayer)).toBe(false);
    expect(saveLayerChildEnabled(ctx({ layerIdExists: false }), A.deleteLayer)).toBe(false);
    expect(saveLayerChildEnabled(ctx(), A.deleteLayer)).toBe(true);
    expect(saveChildEnabled(ctx({ update: false }), A.saveLayer)).toBe(false);
  });

  it('copy needs AMD and a layer value (the unit alone does not count)', () => {
    const blank = {
      targetStocking: '',
      minHorizontalDistance: '',
      minPrefStockingStandard: '',
      minStockingStandard: '',
      residualBasalArea: '',
      minPostSpacing: '',
      maxPostSpacing: '',
      maxConifer: '',
      hghtRelativeToComp: '',
    };
    expect(copyEnabled(ctx(), blank)).toBe(false);
    expect(copyEnabled(ctx(), { ...blank, maxConifer: '5' })).toBe(true);
    expect(copyEnabled(ctx({ status: 'SUB' }), { ...blank, maxConifer: '5' })).toBe(false);
  });

  it('declarations disable the obligation fields and FG the Standards ID', () => {
    const none = fieldManager({
      regenDeclaredDate: '',
      freeGrowDeclaredDate: '',
      noRegenDeclaredDate: '',
    });
    expect(Object.values(none).every(Boolean)).toBe(true);
    const rg = fieldManager({
      regenDeclaredDate: '2015-01-01',
      freeGrowDeclaredDate: '',
      noRegenDeclaredDate: '',
    });
    expect(rg).toEqual({
      radios: false,
      regenDelay: false,
      freeGrow: true,
      noRegen: false,
      standardsId: true,
    });
    expect(
      fieldManager({
        regenDeclaredDate: '',
        freeGrowDeclaredDate: '2020-01-01',
        noRegenDeclaredDate: '',
      }).standardsId,
    ).toBe(false);
  });

  it('default layer and single-layer test', () => {
    expect(defaultLayer({ '3': 1, '4': 2 })).toBe('4');
    expect(defaultLayer({})).toBe('I');
    expect(showSingleLayer({})).toBe(true);
    expect(showSingleLayer({ '1': 1 })).toBe(false);
  });

  it('printer rationale collapses line breaks', () => {
    expect(printerParagraphs('a\r\n\r\nb\nc')).toEqual(['a', 'b', 'c']);
  });
});
