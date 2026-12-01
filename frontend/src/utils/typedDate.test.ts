import { parseTypedDate } from './typedDate';

describe('parseTypedDate', () => {
  it('takes a whole date, with or without dashes', () => {
    expect(parseTypedDate('2024-12-01')).toBe('2024-12-01');
    expect(parseTypedDate(' 20241201 ')).toBe('2024-12-01');
  });

  it('ignores partial text and impossible dates', () => {
    expect(parseTypedDate('2')).toBeNull();
    expect(parseTypedDate('2024-12')).toBeNull();
    expect(parseTypedDate('2026-02-30')).toBeNull();
  });
});
