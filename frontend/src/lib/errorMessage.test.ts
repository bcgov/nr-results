import { GENERIC_ERROR_MESSAGE, safeErrorMessage } from './errorMessage';

describe('safeErrorMessage', () => {
  it('keeps a list of rule messages, one per line', () => {
    const list = 'Opening Id is required.\nLicence No must be 6 characters.';
    expect(safeErrorMessage(list)).toBe(list);
  });

  it('replaces technical text', () => {
    expect(safeErrorMessage('ORA-00942: table or view does not exist')).toBe(GENERIC_ERROR_MESSAGE);
    expect(safeErrorMessage(`Failed\n${'x'.repeat(300)}`)).toBe(GENERIC_ERROR_MESSAGE);
  });
});
