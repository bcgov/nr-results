import { coIterate, compareParts, speciesRowKind } from './compareText';
import type { StdsHistorySpecies } from './historyApi';

const both = { baseId: '20', compareId: '10' };
const text = (p: ReturnType<typeof compareParts>) =>
  p.map((x) => (x.br ? '|' : x.changed ? `*${x.text}*` : x.text)).join(' ');

describe('CompareSSHistTextTag', () => {
  it('shows nothing when both values are blank', () => {
    expect(compareParts({ base: '', compare: ' ', ...both })).toEqual([]);
  });

  it('shows the previous value only when unchanged', () => {
    expect(text(compareParts({ base: '12', compare: '12', ...both }))).toBe('12');
  });

  it('adds the current value in parentheses, in the changed style, when it differs', () => {
    expect(text(compareParts({ base: '13', compare: '12', ...both }))).toBe('12 *(13)*');
  });

  it('puts the <br/> delimiter only between two non-blank values', () => {
    expect(text(compareParts({ base: 'New', compare: 'Old', br: true, ...both }))).toBe(
      'Old | *(New)*',
    );
    expect(text(compareParts({ base: '', compare: 'Old', br: true, ...both }))).toBe('Old *()*');
  });

  it('compare side only: the value, plus "()" when the base layer exists', () => {
    expect(text(compareParts({ base: '', compare: '9', baseId: '', compareId: '1' }))).toBe('9');
    expect(
      text(compareParts({ base: '', compare: '9', baseId: '', compareId: '1', baseLayerId: '5' })),
    ).toBe('9 *()*');
  });

  it('base side only: the value in the changed style', () => {
    expect(text(compareParts({ base: '9', compare: '', baseId: '1', compareId: '' }))).toBe('*9*');
  });

  it('the normal style is red after a single/multi conversion', () => {
    expect(text(compareParts({ base: '5', compare: '5', ...both, normalChanged: true }))).toBe(
      '*5*',
    );
  });
});

const sp = (code: string, pref: string, h = '1'): StdsHistorySpecies => ({
  speciesCode: code,
  speciesDesc: code.toLowerCase(),
  minHeight: h,
  preferredInd: pref,
});

describe('CoIterator over species', () => {
  it('pairs equal codes and lets the smaller code through alone, sorted by code', () => {
    const pairs = coIterate([sp('PL', 'Y'), sp('FD', 'Y')], [sp('FD', 'Y'), sp('CW', 'N')]);
    expect(pairs.map((p) => [p.base?.speciesCode ?? '', p.compare?.speciesCode ?? ''])).toEqual([
      ['', 'CW'],
      ['FD', 'FD'],
      ['PL', ''],
    ]);
  });

  it('a species moved from preferred to acceptable is deleted in one table and added in the other', () => {
    const [moved] = coIterate([sp('FD', 'N')], [sp('FD', 'Y')]);
    expect(speciesRowKind(moved, 'preferred')).toBe('movedOut');
    expect(speciesRowKind(moved, 'acceptable')).toBe('movedIn');
  });

  it('the reverse move too', () => {
    const [moved] = coIterate([sp('FD', 'Y')], [sp('FD', 'N')]);
    expect(speciesRowKind(moved, 'preferred')).toBe('movedIn');
    expect(speciesRowKind(moved, 'acceptable')).toBe('movedOut');
  });

  it('a species stays in its own table only', () => {
    const [acc] = coIterate([sp('SX', 'N')], []);
    expect(speciesRowKind(acc, 'preferred')).toBe('hidden');
    expect(speciesRowKind(acc, 'acceptable')).toBe('normal');
  });
});
