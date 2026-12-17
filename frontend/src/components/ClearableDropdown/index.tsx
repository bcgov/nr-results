import { Close } from '@carbon/icons-react';
import { Dropdown, IconButton, type DropdownProps } from '@carbon/react';
import { useRef } from 'react';

import './ClearableDropdown.css';

export interface ClearableDropdownProps<ItemType> extends DropdownProps<ItemType> {
  /** Accessible label and tooltip text for the clear button (defaults to "Clear selection"). */
  clearLabel?: string;
}

/**
 * Single-select Carbon Dropdown following the FDS / Silva pattern: once a value is
 * selected, a compact `×` IconButton appears beside the chevron so the user can
 * clear the selection in one click without opening the menu.
 */
function ClearableDropdown<ItemType>({
  clearLabel = 'Clear selection',
  className,
  selectedItem,
  disabled,
  readOnly,
  invalid,
  onChange,
  ...rest
}: ClearableDropdownProps<ItemType>) {
  const toggleRef = useRef<HTMLButtonElement>(null);
  const hasValue = selectedItem !== null && selectedItem !== undefined;
  const canClear = hasValue && !disabled && !readOnly;

  const handleClear = () => {
    onChange?.({ selectedItem: null });
    toggleRef.current?.focus();
  };

  return (
    <div
      className={`results-clearable-dropdown${canClear ? ' results-clearable-dropdown--populated' : ''}${
        invalid ? ' results-clearable-dropdown--invalid' : ''
      }${className ? ` ${className}` : ''}`}
    >
      <Dropdown<ItemType>
        ref={toggleRef}
        selectedItem={selectedItem}
        disabled={disabled}
        readOnly={readOnly}
        invalid={invalid}
        onChange={onChange}
        {...rest}
      />
      {canClear && (
        <div className="results-clearable-dropdown__clear">
          <IconButton
            type="button"
            kind="ghost"
            size="xs"
            align="bottom"
            label={clearLabel}
            aria-label={clearLabel}
            onClick={handleClear}
          >
            <Close size={16} />
          </IconButton>
        </div>
      )}
    </div>
  );
}

export default ClearableDropdown;
