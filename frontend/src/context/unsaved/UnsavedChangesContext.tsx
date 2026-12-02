import { createContext } from 'react';

/** Legacy submit.js multiformSaveCheck texts, verbatim. */
export const MULTI_DIRTY_MESSAGE =
  'You have made changes to other sections on this screen that you will lose by continuing this action.\n\nAre you sure that you would like to continue?';
export const OTHER_DIRTY_MESSAGE =
  'Changes have been made to another section on this screen that you will lose by continuing this action.\n\nAre you sure that you would like to continue?';

/**
 * Which confirm legacy multiformSaveCheck showed: more than one dirty form
 * gives the "other sections" text; exactly one dirty form that is not the one
 * being submitted gives the "another section" text; otherwise no prompt.
 */
export function dirtyPrompt(dirtyForms: string[], submittingFormId?: string): string | null {
  if (dirtyForms.length > 1) return MULTI_DIRTY_MESSAGE;
  if (dirtyForms.length === 1 && dirtyForms[0] !== submittingFormId) return OTHER_DIRTY_MESSAGE;
  return null;
}

export interface UnsavedChangesShape {
  /** Marks a form (any stable id) dirty or clean. Prefer `useDirtyForm`. */
  setDirty: (formId: string, dirty: boolean) => void;
  /**
   * Runs `proceed` at once, or after the user confirms in a Carbon modal that
   * changes in other forms will be lost (legacy multiformSaveCheck). Use it for
   * tab switches, Go/Clear and every Save button (pass the saving form's id).
   */
  confirmDiscard: (proceed: () => void, submittingFormId?: string) => void;
  /** Ids of the forms currently dirty. */
  dirtyForms: string[];
}

export const UnsavedChangesContext = createContext<UnsavedChangesShape | null>(null);
