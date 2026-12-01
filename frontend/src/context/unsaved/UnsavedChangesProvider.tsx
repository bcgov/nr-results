import { Button } from '@carbon/react';
import { useCallback, useMemo, useRef, useState, type FC, type ReactNode } from 'react';

import { Modal } from '@/components/Modal';

import {
  UnsavedChangesContext,
  dirtyPrompt,
  type UnsavedChangesShape,
} from './UnsavedChangesContext';

/**
 * Tracks which forms on the screen are dirty (legacy hidden `dirtyFlg` per
 * form) and asks before an action would lose their changes, in a Carbon modal
 * instead of legacy's `confirm()`.
 */
export const UnsavedChangesProvider: FC<{ children: ReactNode }> = ({ children }) => {
  const [dirty, setDirtyState] = useState<string[]>([]);
  const [prompt, setPrompt] = useState<string | null>(null);
  const pendingRef = useRef<(() => void) | null>(null);

  const setDirty = useCallback((formId: string, isDirty: boolean) => {
    setDirtyState((cur) => {
      const has = cur.includes(formId);
      if (isDirty === has) return cur;
      return isDirty ? [...cur, formId] : cur.filter((f) => f !== formId);
    });
  }, []);

  const confirmDiscard = useCallback(
    (proceed: () => void, submittingFormId?: string) => {
      const text = dirtyPrompt(dirty, submittingFormId);
      if (!text) {
        proceed();
        return;
      }
      pendingRef.current = proceed;
      setPrompt(text);
    },
    [dirty],
  );

  const close = () => {
    pendingRef.current = null;
    setPrompt(null);
  };

  const accept = () => {
    const run = pendingRef.current;
    pendingRef.current = null;
    setPrompt(null);
    // The other forms' changes are abandoned with the action.
    setDirtyState([]);
    run?.();
  };

  const value = useMemo<UnsavedChangesShape>(
    () => ({ setDirty, confirmDiscard, dirtyForms: dirty }),
    [setDirty, confirmDiscard, dirty],
  );

  return (
    <UnsavedChangesContext.Provider value={value}>
      {children}
      <Modal
        open={prompt !== null}
        modalHeading="Unsaved changes"
        passiveModal
        size="sm"
        className="results-dialog"
        preventCloseOnClickOutside
        onRequestClose={close}
      >
        {(prompt ?? '').split('\n\n').map((p) => (
          <p key={p} className="results-unsaved__text">
            {p}
          </p>
        ))}
        <div className="results-dialog__actions">
          <Button kind="tertiary" onClick={close}>
            Cancel
          </Button>
          <Button kind="danger" onClick={accept}>
            Continue
          </Button>
        </div>
      </Modal>
    </UnsavedChangesContext.Provider>
  );
};

export default UnsavedChangesProvider;
