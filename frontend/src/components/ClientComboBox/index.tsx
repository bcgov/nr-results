import { ComboBox, type ComboBoxProps } from '@carbon/react';
import { useEffect, useMemo, useRef, useState, type FC } from 'react';

import { clientStatus } from '@/components/StatusTag/clientStatus';
import StatusTag from '@/components/StatusTag/StatusTag';
import { suggestClients, type ClientSearchRow } from '@/services/clientSearch';

import './ClientComboBox.css';

/** Characters typed before the first request — shorter text matches far too much. */
const MIN_CHARS = 3;

/** Idle time before the request goes out, so a fast typist makes one call, not eight. */
const DEBOUNCE_MS = 350;

type ClientOption = {
  id: string;
  clientNumber: string;
  clientLocnCode: string;
  /** The client's display name (SIL21 display_name). */
  name: string;
  label: string;
  /** CLIENT_STATUS_CODE; absent on a pin rebuilt from the criteria. */
  statusCode?: string;
};

const optionFrom = (c: ClientSearchRow, withLocation: boolean): ClientOption => {
  const name = c.displayName || c.clientName || '';
  const place = c.city || c.clientLocnName || '';
  const locn = withLocation ? (c.clientLocnCode ?? '') : '';
  return {
    id: `${c.clientNumber}|${locn}`,
    clientNumber: c.clientNumber ?? '',
    clientLocnCode: locn,
    name,
    label: withLocation
      ? `${c.clientNumber} ${locn} — ${name}${place ? ` (${place})` : ''}`
      : `${c.clientNumber} — ${name}`,
    statusCode: c.clientStatusCode ?? undefined,
  };
};

/** A suggestion in the open list: its label, then the client's status pill. */
const OptionRow: FC<{ item: ClientOption }> = ({ item }) => {
  const status = clientStatus(item.statusCode);
  return (
    <span className="client-combo__option">
      <span className="client-combo__label">{item.label}</span>
      {status && <StatusTag status={status.label} variant={status.variant} />}
    </span>
  );
};

export type ClientPick = {
  clientNumber: string;
  clientLocnCode: string;
  /**
   * The picked client's display name; while nothing is picked, the text typed (not a criterion,
   * only kept so the field holds it). '' when cleared or a number is typed.
   */
  clientName: string;
};

interface ClientComboBoxProps {
  /** Unique per screen. */
  id: string;
  /** Client number criterion (8 digits once picked). */
  clientNumber?: string;
  /** Client location criterion. */
  clientLocnCode?: string;
  /** Display name of the pinned client, shown in the field with its number. */
  clientName?: string;
  onChange: (next: ClientPick) => void;
  /**
   * Suggest one entry per client LOCATION (number + location criteria, the default) or one per
   * client (screens whose criterion is the client number only).
   */
  withLocation?: boolean;
  titleText?: string;
  helperText?: string;
  size?: 'sm' | 'md' | 'lg';
  invalid?: boolean;
  invalidText?: string;
  disabled?: boolean;
  /** Shows the pinned client but cannot be changed (a licensee fixed to their own client). */
  readOnly?: boolean;
  /** In a dialog: the list floats over the page instead of being clipped by the dialog. */
  inDialog?: boolean;
}

/**
 * The client field on every RESULTS screen, ported from nr-fta's ClientComboBox (the type-ahead
 * nr-fsp-new also uses), in place of legacy's separate client number and location boxes and the
 * SIL21 magnifier lookup. Type 3+ characters of a client number or name and pick a client (and
 * location) from the server's suggestions (`client-search/suggest`, which keeps a licensee to their
 * own clients).
 *
 * RESULTS criteria have no client-name search, so typed text that is not picked only counts when it
 * is a client number (digits): it becomes the client number criterion with no location, as typing
 * the number into legacy's box did. Other text is not a criterion.
 */
const ClientComboBox: FC<ClientComboBoxProps> = ({
  id,
  clientNumber,
  clientLocnCode,
  clientName,
  onChange,
  withLocation = true,
  titleText = 'Client',
  helperText = 'Type a client number or name, then pick a client',
  size,
  invalid,
  invalidText,
  disabled,
  readOnly,
  inDialog = false,
}) => {
  const [options, setOptions] = useState<ClientOption[]>([]);
  const [typed, setTyped] = useState('');
  // The input's current text, read in onChange (Carbon reports a null selection on blur when the
  // text matches no suggestion; typed client-number digits must survive that).
  const typedRef = useRef('');
  // A pick the screen refused (it kept its own criteria, e.g. a licensee's own client): bumping the
  // key remounts the box so it shows the screen's value again instead of the refused pick.
  const [revision, setRevision] = useState(0);
  // The screen's latest criteria, read just after a pick to see whether it was taken.
  const current = useRef({ clientNumber, clientLocnCode });
  current.current = { clientNumber, clientLocnCode };
  // Guards against an earlier, slower response overwriting a later one.
  const latest = useRef(0);
  // Carbon reports the label it writes into the input through onInputChange too (for a click,
  // BEFORE onChange); recognising the text as an offered label is order-independent.
  const offeredLabels = useMemo(() => new Set(options.map((o) => o.label)), [options]);

  // Enter picks the first suggestion (as nr-fsp-new / nr-fta).
  const actions: ComboBoxProps<ClientOption>['downshiftActions'] = useRef(undefined);
  useEffect(() => {
    if (typed.trim().length >= MIN_CHARS && options.length > 0) {
      actions.current?.setHighlightedIndex(0);
    }
  }, [options, typed]);

  useEffect(() => {
    const text = typed.trim();
    if (text.length < MIN_CHARS) {
      setOptions([]);
      return;
    }
    const ticket = ++latest.current;
    const timer = setTimeout(() => {
      suggestClients(text)
        .then((rows) => {
          if (latest.current !== ticket) return;
          const seen = new Set<string>();
          setOptions(
            rows
              .map((r) => optionFrom(r, withLocation))
              .filter((o) => (seen.has(o.id) ? false : (seen.add(o.id), true))),
          );
        })
        .catch(() => {
          // A failed suggest is not worth a snackbar: the user is mid-word.
          if (latest.current === ticket) setOptions([]);
        });
    }, DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [typed, withLocation]);

  // A pinned client shows as a selection, derived from the criteria, so a screen's Clear empties it.
  const selectedItem = useMemo(() => {
    if (!clientNumber) return null;
    const locn = withLocation ? (clientLocnCode ?? '') : '';
    return (
      options.find((o) => o.clientNumber === clientNumber && o.clientLocnCode === locn) ?? {
        id: `${clientNumber}|${locn}`,
        clientNumber,
        clientLocnCode: locn,
        name: clientName ?? '',
        label: `${`${clientNumber} ${locn}`.trim()}${clientName ? ` — ${clientName}` : ''}`,
      }
    );
  }, [options, clientNumber, clientLocnCode, clientName, withLocation]);

  // Carbon owns the input's text, so emptying the criteria from outside (a screen's Clear) remounts
  // the box; a user deleting the text clears `typed` in the same render, so their focus is kept.
  const clearedFromOutside = !clientNumber && !clientName && typed !== '';

  return (
    <ComboBox
      key={`${clearedFromOutside ? 'cleared' : 'live'}-${revision}`}
      id={id}
      titleText={titleText}
      placeholder="Client number or name"
      helperText={readOnly ? undefined : helperText}
      size={size}
      invalid={invalid}
      invalidText={invalidText}
      disabled={disabled}
      readOnly={readOnly}
      autoAlign={inDialog}
      className={inDialog ? 'client-combo--floating' : undefined}
      items={options}
      downshiftActions={actions}
      itemToString={(item) => item?.label ?? ''}
      itemToElement={(item) => <OptionRow item={item} />}
      selectedItem={selectedItem}
      // The server has already filtered.
      shouldFilterItem={() => true}
      // Keeps typed text that matches no suggestion (a client number typed in full).
      allowCustomValue
      onInputChange={(value) => {
        const text = value ?? '';
        if (offeredLabels.has(text) || text === selectedItem?.label) return;
        typedRef.current = text;
        setTyped(text);
        const digits = text.trim();
        const isNumber = /^\d{1,8}$/.test(digits);
        // Typed but not picked: a client number counts (no location). Other text is no criterion,
        // but is handed back as `clientName` so the field keeps it, and a screen's Clear (which
        // empties both) can be told apart from typing.
        onChange({
          clientNumber: isNumber ? digits : '',
          clientLocnCode: '',
          clientName: isNumber ? '' : text,
        });
      }}
      onChange={({ selectedItem: raw }) => {
        // With allowCustomValue, leaving the box reports the typed text itself (a string) as the
        // selection, and a null selection while text is still typed: keep what typing already
        // reported (a client number). Clearing the box empties the text first, so it still clears.
        const picked = typeof raw === 'string' ? null : raw;
        if (!picked && (typeof raw === 'string' || typedRef.current.trim() !== '')) return;
        const next = {
          clientNumber: picked?.clientNumber ?? '',
          clientLocnCode: picked?.clientLocnCode ?? '',
          clientName: picked?.name ?? '',
        };
        typedRef.current = '';
        onChange(next);
        if (picked) {
          // A screen may refuse a pick and keep its criteria (a licensee's own client); then nothing
          // re-renders and Carbon would go on showing the refused client, so remount the box.
          setTimeout(() => {
            const now = current.current;
            const locn = withLocation ? (now.clientLocnCode ?? '') : '';
            if ((now.clientNumber ?? '') !== next.clientNumber || locn !== next.clientLocnCode) {
              setRevision((r) => r + 1);
            }
          }, 0);
        }
      }}
    />
  );
};

export default ClientComboBox;
