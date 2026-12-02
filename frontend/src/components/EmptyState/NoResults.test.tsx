import { isNoRecordsMessage } from './NoResults';

describe('isNoRecordsMessage', () => {
  it('recognises the legacy nothing-found messages', () => {
    expect(isNoRecordsMessage('No records found.')).toBe(true);
    expect(isNoRecordsMessage('No disturbance result records found.')).toBe(true);
    expect(isNoRecordsMessage('No results found')).toBe(true);
  });

  it('leaves other messages alone', () => {
    expect(isNoRecordsMessage('No changes were saved.')).toBe(false);
    expect(isNoRecordsMessage('Save successful.')).toBe(false);
  });
});
