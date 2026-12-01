import {
  Button,
  RadioButton,
  RadioButtonGroup,
  Select,
  SelectItem,
  TextArea,
  TextInput,
} from '@carbon/react';
import { useEffect, useMemo, useState, type FC } from 'react';

import ClientComboBox from '@/components/ClientComboBox';
import { fieldError } from '@/components/search/RuleErrorNotification';
import { useDirtyForm } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';

import type { Std505Screen } from './std505Api';
import { headerForm, sameForm, setObligation, type HeaderForm } from './std505Model';
import { CLIENT_EXISTS } from './std505Texts';

/** Native multi-select (Carbon has none) with the legacy size of 10. */
const ListBox: FC<{
  id: string;
  label: string;
  options: { value: string; label: string }[];
  selected: string[];
  onSelect: (v: string[]) => void;
  disabled?: boolean;
}> = ({ id, label, options, selected, onSelect, disabled }) => (
  <div className="cds--form-item std505__listbox">
    <label htmlFor={id} className="cds--label">
      {label}
    </label>
    <select
      id={id}
      multiple
      size={10}
      disabled={disabled}
      value={selected}
      onChange={(e) => onSelect(Array.from(e.target.selectedOptions, (o) => o.value))}
    >
      {options.map((o) => (
        <option key={o.value} value={o.value}>
          {o.label}
        </option>
      ))}
    </select>
  </div>
);

/**
 * Section 1 (form 0) of RESULTS505: header, obligations, org units and clients (docs/legacy/screens.md "S505",
 * Section 1). Field enablement is the server's (StandardsButtonManager); the obligation radio buttons replay
 * clearObligationFields1/2.
 */
const HeaderSection: FC<{
  screen: Std505Screen;
  busy: boolean;
  failure: Error | null;
  onSave: (form: HeaderForm) => void;
}> = ({ screen, busy, failure, onSave }) => {
  const regulations = useCodeList('results.lookup.regulationCodes');
  const initial = useMemo(() => headerForm(screen), [screen]);
  const [form, setForm] = useState<HeaderForm>(initial);
  const [availablePick, setAvailablePick] = useState<string[]>([]);
  const [actualPick, setActualPick] = useState<string[]>([]);
  const [clientPick, setClientPick] = useState<string[]>([]);
  const [client, setClient] = useState({ clientNumber: '', clientName: '' });
  const [clientError, setClientError] = useState<string | undefined>();
  useEffect(() => setForm(initial), [initial]);
  useDirtyForm('std505-header', !sameForm(form, initial));

  const b = screen.buttons;
  const h = screen.regime?.header;
  const set = <K extends keyof HeaderForm>(k: K, v: HeaderForm[K]) =>
    setForm((f) => ({ ...f, [k]: v }));
  const err = (f: string) => fieldError(failure, f);

  // getShownOrgUnitCodes; the regime's org units always show as selected (legacy dropped those outside the
  // filtered list from the selection, and Save then deleted them: fixed).
  const orgName = (no: number) =>
    screen.orgUnitOptions.find((o) => o.code === String(no))?.description ??
    screen.regime?.orgUnits.find((o) => o.orgUnitNo === no)?.orgUnitName ??
    String(no);
  const available = screen.orgUnitOptions
    .filter((o) => !form.orgUnitNos.includes(Number(o.code)))
    .map((o) => ({ value: o.code, label: o.description }));
  const actual = form.orgUnitNos.map((n) => ({ value: String(n), label: orgName(n) }));

  const move = (values: string[], toActual: boolean) => {
    const nos = values.map(Number);
    set(
      'orgUnitNos',
      toActual
        ? [...form.orgUnitNos, ...nos.filter((n) => !form.orgUnitNos.includes(n))]
        : form.orgUnitNos.filter((n) => !nos.includes(n)),
    );
    setAvailablePick([]);
    setActualPick([]);
  };

  const addClient = () => {
    if (!client.clientNumber) return;
    if (form.clients.some((c) => c.clientNumber === client.clientNumber)) {
      setClientError(CLIENT_EXISTS);
      return;
    }
    setClientError(undefined);
    set('clients', [
      ...form.clients,
      { clientNumber: client.clientNumber, clientName: client.clientName || client.clientNumber },
    ]);
    setClient({ clientNumber: '', clientName: '' });
  };

  const yes = form.regenObligationInd !== 'N';

  return (
    <section className="results-section" aria-label="Standards">
      <div className="results-form-grid">
        <TextInput
          id="std505-id"
          labelText="Standards ID"
          value={h ? String(h.standardsRegimeId) : ''}
          readOnly
        />
        <TextInput
          id="std505-name"
          labelText="Name"
          value={form.standardsRegimeName}
          maxLength={50}
          invalid={!!err('standardsRegimeName')}
          invalidText={err('standardsRegimeName')}
          onChange={(e) => set('standardsRegimeName', e.target.value)}
        />
        <Select
          id="std505-default"
          labelText="Ministry Default Standard"
          value={form.mofDefaultStandardInd}
          disabled={!b.defaultIndEditable}
          onChange={(e) => set('mofDefaultStandardInd', e.target.value)}
        >
          <SelectItem value="Y" text="Yes" />
          <SelectItem value="N" text="No" />
        </Select>
        <TextInput
          id="std505-objective"
          labelText="Objective"
          value={form.standardsObjective}
          maxLength={50}
          invalid={!!err('standardsObjective')}
          invalidText={err('standardsObjective')}
          onChange={(e) => set('standardsObjective', e.target.value)}
        />
        <Select
          id="std505-regulation"
          labelText="Regulation"
          value={form.regulationCode}
          onChange={(e) => set('regulationCode', e.target.value)}
        >
          <SelectItem value="" text="" />
          {regulations.entries.map((r) => (
            <SelectItem key={r.code} value={r.code} text={`${r.code} - ${r.description}`} />
          ))}
        </Select>
        <TextInput
          id="std505-geographic"
          labelText="Geographic"
          value={form.geographicDescription}
          maxLength={50}
          invalid={!!err('geographicDescription')}
          invalidText={err('geographicDescription')}
          onChange={(e) => set('geographicDescription', e.target.value)}
        />
        <TextInput
          id="std505-status"
          labelText="Status"
          value={h?.statusDescription ?? ''}
          readOnly
        />
        <TextInput
          id="std505-effective"
          labelText="Effective (YYYY-MM-DD)"
          value={form.effectiveDate}
          maxLength={10}
          disabled={b.effectiveDisabled}
          invalid={!!err('effectiveDate')}
          invalidText={err('effectiveDate')}
          onChange={(e) => set('effectiveDate', e.target.value)}
        />
        <TextInput
          id="std505-expiry"
          labelText="Expiry (YYYY-MM-DD)"
          value={form.expiryDate}
          maxLength={10}
          invalid={!!err('expiryDate')}
          invalidText={err('expiryDate')}
          onChange={(e) => set('expiryDate', e.target.value)}
        />
      </div>

      <RadioButtonGroup
        legendText="Obligations"
        name="std505-obligation"
        valueSelected={yes ? 'Y' : 'N'}
        onChange={(v) => setForm((f) => setObligation(f, v === 'N' ? 'N' : 'Y'))}
      >
        <RadioButton id="std505-obligation-y" labelText="Regen Obligations" value="Y" />
        <RadioButton id="std505-obligation-n" labelText="No Regen Obligations" value="N" />
      </RadioButtonGroup>
      <div className="results-form-grid">
        {(
          [
            ['regenDelayOffsetYrs', 'Regen Delay', yes],
            ['freeGrowingEarlyOffsetYrs', 'Early (Regen)', yes],
            ['freeGrowingLateOffsetYrs', 'Late (Regen)', yes],
            ['noRegenEarlyOffsetYrs', 'Early (No Regen)', !yes],
            ['noRegenLateOffsetYrs', 'Late (No Regen)', !yes],
          ] as const
        ).map(([k, label, open]) => (
          <TextInput
            key={k}
            id={`std505-${k}`}
            labelText={label}
            value={form[k]}
            maxLength={2}
            readOnly={!open}
            invalid={!!err(k)}
            invalidText={err(k)}
            onChange={(e) => set(k, e.target.value)}
          />
        ))}
      </div>
      <TextArea
        id="std505-additional"
        labelText="Additional Standards"
        rows={6}
        maxCount={4000}
        enableCounter
        value={form.additionalStandards}
        invalid={!!err('additionalStandards')}
        invalidText={err('additionalStandards')}
        onChange={(e) => set('additionalStandards', e.target.value)}
      />

      <div className="std505__dual">
        <ListBox
          id="std505-org-available"
          label="Org Unit(s)"
          options={available}
          selected={availablePick}
          onSelect={setAvailablePick}
        />
        <div className="std505__dual-buttons">
          {(
            [
              [
                '>>',
                () =>
                  move(
                    available.map((o) => o.value),
                    true,
                  ),
              ],
              ['>', () => move(availablePick, true)],
              ['<', () => move(actualPick, false)],
              [
                '<<',
                () =>
                  move(
                    actual.map((o) => o.value),
                    false,
                  ),
              ],
            ] as const
          ).map(([label, onClick]) => (
            <Button
              key={label}
              size="sm"
              kind="tertiary"
              disabled={busy || !b.selection}
              onClick={onClick}
            >
              {label}
            </Button>
          ))}
        </div>
        <ListBox
          id="std505-org-actual"
          label="Selected Org Unit(s)"
          options={actual}
          selected={actualPick}
          onSelect={setActualPick}
        />
      </div>
      {err('orgUnitNos') && <p className="std505__error">{err('orgUnitNos')}</p>}

      <div className="std505__clients">
        {/* The client to add: one type-ahead (ClientComboBox, as nr-fta / nr-fsp-new) in place of legacy's
            number box and SIL21 magnifier; client number only (the regime's clients have no location).
            Legacy's box and magnifier were both off without the client button state. */}
        <div className="std505__client">
          <ClientComboBox
            id="std505-client"
            titleText="Client(s)"
            withLocation={false}
            clientNumber={client.clientNumber}
            clientName={client.clientName}
            disabled={!b.client}
            invalid={!!clientError || !!err('clientNumbers')}
            invalidText={clientError ?? err('clientNumbers')}
            onChange={(next) =>
              setClient({ clientNumber: next.clientNumber, clientName: next.clientName })
            }
          />
        </div>
        <div className="std505__dual-buttons">
          <Button size="sm" kind="tertiary" disabled={busy || !b.client} onClick={addClient}>
            Select Client
          </Button>
          <Button
            size="sm"
            kind="tertiary"
            disabled={busy || !b.client}
            onClick={() => set('clients', [])}
          >
            {'<<'}
          </Button>
          <Button
            size="sm"
            kind="tertiary"
            disabled={busy || !b.client}
            onClick={() => {
              set(
                'clients',
                form.clients.filter((c) => !clientPick.includes(c.clientNumber)),
              );
              setClientPick([]);
            }}
          >
            {'<'}
          </Button>
        </div>
        <ListBox
          id="std505-clients"
          label="Selected Client(s)"
          options={form.clients.map((c) => ({ value: c.clientNumber, label: c.clientName }))}
          selected={clientPick}
          onSelect={setClientPick}
        />
      </div>

      <div className="results-form-actions">
        <Button disabled={busy || !b.save} onClick={() => onSave(form)}>
          Save
        </Button>
      </div>
    </section>
  );
};

export default HeaderSection;
