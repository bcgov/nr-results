import {
  addSuAllowed,
  childEditsAllowed,
  clearRegenObligations,
  convertDirection,
  copyEnabled,
  defaultLayer,
  fieldLocks,
  isSingleLayer,
  MODE_SLUGS,
} from './su311Rules';

const NONE = { regen: '', freeGrow: '', noRegen: '' };

describe('RESULTS311 client rules', () => {
  it('maps the 310 route modes to audit codes', () => {
    expect(MODE_SLUGS).toEqual({
      correction: 'COR',
      variation: 'VAR',
      minor: 'MIN',
      siteplan: 'SPA',
    });
  });

  it('locks the child panels in a Minor Amendment and the regime outside SPA / MIN', () => {
    expect(fieldLocks('MIN', NONE)).toEqual({
      childPanels: false,
      standardsRegimeId: true,
      offsetRadios: false,
      regenOffset: false,
      regenEarlyLate: false,
      noRegenEarlyLate: false,
    });
    expect(fieldLocks('COR', NONE).standardsRegimeId).toBe(false);
    expect(fieldLocks('VAR', NONE).standardsRegimeId).toBe(false);
    expect(fieldLocks('SPA', { ...NONE, freeGrow: '2020-01-01' }).standardsRegimeId).toBe(false);
  });

  it('locks offsets by declared milestone', () => {
    const rg = fieldLocks('COR', { ...NONE, regen: '2010-01-01' });
    expect(rg).toMatchObject({
      offsetRadios: false,
      regenOffset: false,
      regenEarlyLate: true,
      noRegenEarlyLate: false,
    });
    const fg = fieldLocks('COR', { ...NONE, freeGrow: '2010-01-01' });
    expect(fg).toMatchObject({ regenOffset: true, regenEarlyLate: false });
    const nr = fieldLocks('COR', { ...NONE, noRegen: '2010-01-01' });
    expect(nr).toMatchObject({
      regenOffset: false,
      regenEarlyLate: false,
      noRegenEarlyLate: false,
    });
  });

  it('allows Add / Delete SU in COR and SPA without spatial required, child edits outside MIN', () => {
    expect(addSuAllowed('COR', false)).toBe(true);
    expect(addSuAllowed('SPA', false)).toBe(true);
    expect(addSuAllowed('VAR', false)).toBe(false);
    expect(addSuAllowed('COR', true)).toBe(false);
    expect(childEditsAllowed('MIN')).toBe(false);
    expect(childEditsAllowed('VAR')).toBe(true);
  });

  it('clearRegenObligations blanks the other group', () => {
    const f = {
      regenObligationInd: 'Y',
      regenDelayOffsetYrs: '3',
      freeGrowEarlyOffsetYrs: '5',
      freeGrowLateOffsetYrs: '10',
      noRegenEarlyOffsetYrs: '1',
      noRegenLateOffsetYrs: '2',
    };
    expect(clearRegenObligations(f, 'N')).toEqual({
      ...f,
      regenObligationInd: 'N',
      regenDelayOffsetYrs: '',
      freeGrowEarlyOffsetYrs: '',
      freeGrowLateOffsetYrs: '',
    });
    expect(clearRegenObligations(f, 'Y')).toEqual({
      ...f,
      noRegenEarlyOffsetYrs: '',
      noRegenLateOffsetYrs: '',
    });
  });

  it('picks the default layer, single-layer display and the convert direction', () => {
    expect(defaultLayer(['1', '2', 'I'])).toBe('I');
    expect(defaultLayer(['1', '3'])).toBe('3');
    expect(defaultLayer([])).toBe('');
    expect(isSingleLayer([])).toBe(true);
    expect(isSingleLayer(['4', '1'])).toBe(false);
    expect(convertDirection('I')).toBe('MULTI');
    expect(convertDirection('')).toBe('MULTI');
    expect(convertDirection('4')).toBe('SINGLE');
  });

  it('enables Copy Layers only when the layer has a stocking value', () => {
    expect(copyEnabled(null)).toBe(false);
    expect(copyEnabled({ targetStocking: '', treeSizeUnitCode: 'CM' })).toBe(false);
    expect(copyEnabled({ maxConifer: '1000' })).toBe(true);
  });
});
