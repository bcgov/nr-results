import {
  A310_CORRECTION,
  A310_MAJOR,
  A310_MINOR,
  A310_SUBMIT,
  A310_VARIATION,
  amendmentPath,
  buttonStates,
  commentIsLink,
  commentsPath,
  editPath,
  initialIndex,
  showAmendmentProposed,
  type ButtonFacts,
} from './stockingButtons';
import { unit } from './stockingTestUtils';

const ALL = () => true;
const facts = (over: Partial<ButtonFacts> = {}): ButtonFacts => ({
  status: 'APP',
  unit: unit(),
  spatialRequired: false,
  saveEnabled: ALL,
  ...over,
});
const regime = unit({ standardsRegimeId: '55' });

describe('RESULTS310 button rules (Results310ButtonManager)', () => {
  it('shows the site-plan group only for an SU with a regime, the silviculture group otherwise', () => {
    const r = buttonStates(facts({ unit: regime }));
    expect([r.variation.shown, r.siteplan.shown, r.correction.shown, r.minor.shown]).toEqual([
      true,
      true,
      false,
      false,
    ]);
    const s = buttonStates(facts());
    expect([s.variation.shown, s.siteplan.shown, s.correction.shown, s.minor.shown]).toEqual([
      false,
      false,
      true,
      true,
    ]);
  });

  it('enables every mode button and Amendment on an APP opening for the right SU', () => {
    expect(buttonStates(facts({ unit: regime })).variation.enabled).toBe(true);
    expect(buttonStates(facts({ unit: regime })).siteplan.enabled).toBe(true);
    expect(buttonStates(facts()).correction.enabled).toBe(true);
    expect(buttonStates(facts()).minor.enabled).toBe(true);
    expect(buttonStates(facts()).amendment.enabled).toBe(true);
  });

  it.each(['RET', 'AMG'])('disables every button on a %s opening', (status) => {
    const r = buttonStates(facts({ status, unit: regime }));
    const s = buttonStates(facts({ status }));
    expect([
      r.variation.enabled,
      r.siteplan.enabled,
      s.correction.enabled,
      s.minor.enabled,
      s.amendment.enabled,
      s.submit.enabled,
    ]).toEqual([false, false, false, false, false, false]);
  });

  it.each(['AMD', 'SUB', 'FG'])('mode buttons need status APP (not %s)', (status) => {
    expect(buttonStates(facts({ status, unit: regime })).variation.enabled).toBe(false);
    expect(buttonStates(facts({ status })).correction.enabled).toBe(false);
  });

  it('Amendment is enabled in APP, AMD and SUB only, and never for an SU with a regime', () => {
    expect(buttonStates(facts({ status: 'AMD' })).amendment.enabled).toBe(true);
    expect(buttonStates(facts({ status: 'SUB' })).amendment.enabled).toBe(true);
    expect(buttonStates(facts({ status: 'FG' })).amendment.enabled).toBe(false);
    expect(buttonStates(facts({ unit: regime })).amendment.enabled).toBe(false);
  });

  it('an FG milestone past its due late month disables Approved Variation and Amendment only', () => {
    const late = unit({ standardsRegimeId: '55', fgDueLatePassed: true });
    expect(buttonStates(facts({ unit: late })).variation.enabled).toBe(false);
    expect(buttonStates(facts({ unit: late })).siteplan.enabled).toBe(true);
    const lateNoRegime = unit({ fgDueLatePassed: true });
    expect(buttonStates(facts({ unit: lateNoRegime })).amendment.enabled).toBe(false);
    expect(buttonStates(facts({ unit: lateNoRegime })).correction.enabled).toBe(true);
  });

  it('with no SU, Correction and Amendment need spatial not to be required; Minor needs an SU', () => {
    expect(buttonStates(facts({ unit: null })).correction.enabled).toBe(true);
    expect(buttonStates(facts({ unit: null })).amendment.enabled).toBe(true);
    expect(buttonStates(facts({ unit: null })).minor.enabled).toBe(false);
    const spatial = buttonStates(facts({ unit: null, spatialRequired: true }));
    expect(spatial.correction.enabled).toBe(false);
    expect(spatial.amendment.enabled).toBe(false);
    // With an SU the spatial rule does not apply.
    expect(buttonStates(facts({ spatialRequired: true })).correction.enabled).toBe(true);
  });

  it('Submit Amendment shows for AMD and SUB, enabled for AMD only', () => {
    expect(buttonStates(facts({ status: 'AMD' })).submit).toEqual({ shown: true, enabled: true });
    expect(buttonStates(facts({ status: 'SUB' })).submit).toEqual({ shown: true, enabled: false });
    expect(buttonStates(facts()).submit.shown).toBe(false);
  });

  it('checks each button against its legacy action (Site Plan uses "Minor Amendment")', () => {
    const only = (a: string) => (x: string) => x === a;
    expect(
      buttonStates(facts({ unit: regime, saveEnabled: only(A310_VARIATION) })).variation.enabled,
    ).toBe(true);
    expect(
      buttonStates(facts({ unit: regime, saveEnabled: only(A310_MINOR) })).siteplan.enabled,
    ).toBe(true);
    expect(buttonStates(facts({ saveEnabled: only(A310_CORRECTION) })).correction.enabled).toBe(
      true,
    );
    expect(buttonStates(facts({ saveEnabled: only(A310_MINOR) })).minor.enabled).toBe(true);
    expect(buttonStates(facts({ saveEnabled: only(A310_MAJOR) })).amendment.enabled).toBe(true);
    expect(
      buttonStates(facts({ status: 'AMD', saveEnabled: only(A310_SUBMIT) })).submit.enabled,
    ).toBe(true);
    const none = buttonStates(facts({ status: 'AMD', saveEnabled: () => false }));
    expect([none.correction.enabled, none.amendment.enabled, none.submit.enabled]).toEqual([
      false,
      false,
      false,
    ]);
  });

  it('Amendment Proposed shows while AMD or SUB', () => {
    expect(showAmendmentProposed('AMD')).toBe(true);
    expect(showAmendmentProposed('SUB')).toBe(true);
    expect(showAmendmentProposed('APP')).toBe(false);
  });

  it('Comment is a link with comments, or when the opening is neither RET nor AMG', () => {
    expect(commentIsLink(unit(), 'APP')).toBe(true);
    expect(commentIsLink(unit(), 'RET')).toBe(false);
    expect(commentIsLink(unit({ commentYn: 'Y' }), 'AMG')).toBe(true);
  });

  it('opens the SU comments on the type of its first comment', () => {
    expect(commentsPath(unit({ silvCommentTypeCd: 'STOCKING' }))).toBe(
      'comments/100/list?type=STOCKING',
    );
    expect(commentsPath(unit())).toBe('comments/100/list');
  });

  it('builds the 311 and 312 routes', () => {
    expect(editPath('variation', unit())).toBe('edit?suId=100&mode=variation');
    expect(editPath('correction', null)).toBe('edit?mode=correction');
    expect(amendmentPath(unit())).toBe('amendment?suId=100');
    expect(amendmentPath(null)).toBe('amendment');
  });

  it('positions the pager by ?suId=, else by ?su= (label, case-insensitive), else the first SU', () => {
    const units = [unit(), unit({ stockingStandardUnitId: 101, standardsUnitId: 'B ' })];
    expect(initialIndex(units, '101', null)).toBe(1);
    expect(initialIndex(units, null, 'b')).toBe(1);
    expect(initialIndex(units, '999', 'zz')).toBe(0);
  });
});
