import { useContext, useEffect } from 'react';

import { UnsavedChangesContext, type UnsavedChangesShape } from './UnsavedChangesContext';

const NOOP: UnsavedChangesShape = {
  setDirty: () => undefined,
  confirmDiscard: (proceed) => proceed(),
  dirtyForms: [],
};

/**
 * The screen's unsaved-changes tracker (legacy multiformSaveCheck). Outside
 * an `UnsavedChangesProvider` it is a no-op that always proceeds.
 */
export const useUnsavedChanges = (): UnsavedChangesShape =>
  useContext(UnsavedChangesContext) ?? NOOP;

/**
 * Registers a form's dirty state for as long as the component is mounted:
 * `useDirtyForm('multi-tenure-edit', isDirty)`. Then wrap actions with
 * `confirmDiscard(() => save(), 'multi-tenure-edit')`.
 */
export function useDirtyForm(formId: string, dirty: boolean): void {
  const { setDirty } = useUnsavedChanges();
  useEffect(() => {
    setDirty(formId, dirty);
  }, [formId, dirty, setDirty]);
  useEffect(() => () => setDirty(formId, false), [formId, setDirty]);
}
