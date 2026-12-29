import {
  Button,
  InlineNotification,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
  Tile,
} from '@carbon/react';
import { useEffect, useState, type FC, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import ClientComboBox from '@/components/ClientComboBox';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import OpeningLookup from '@/components/search/OpeningLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import { defaultCriteria } from '@/context/opening/OpeningProvider';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import PageLayout from '@/pages/PageLayout';
import type { Tombstone, TombstoneKeys } from '@/services/openingTombstone';

import {
  addToList,
  getCandidate,
  searchCandidate,
  selectPrimary,
  submitAmalgamation,
  type AmgOpening,
  type Candidate,
  type UiMessage,
} from './amalgamationRequestApi';

/** Legacy screen action; buttons are `${A345}/<label>` (webade-action-grants.csv). */
const A345 = 'RESULTS345OPENAMALGACTION';
export const A = {
  go: `${A345}/Go`,
  clear: `${A345}/Clear`,
  history: `${A345}/History`,
  searchClient: `${A345}/searchClient`,
  searchTenure: `${A345}/searchTenure`,
  selectPrimary: `${A345}/Select as Primary`,
  addToList: `${A345}/Add to Amalgamation List`,
  remove: `${A345}/Remove`,
  submit: `${A345}/Submit Amalgamation`,
} as const;

const LIST_FORM = 'amg345-list';

const FIELDS: readonly [keyof TombstoneKeys, string, number][] = [
  ['licenseeOpeningId', 'Licensee Opening Id', 30],
  ['forestFileId', 'Licence No', 10],
  ['cuttingPermitId', 'CP', 3],
  ['cutBlockId', 'Cut Block', 10],
  ['timberMark', 'Timber Mark', 6],
];

const COLUMNS = [
  'Opening Id',
  'Gross Area (ha)',
  'Actual Disturbance Start',
  'Post Harvest Declared',
  'Regeneration Due',
  'Free Growing Due',
  'Map',
] as const;

const OpeningTable: FC<{
  label: string;
  rows: AmgOpening[];
  /** What the empty state says is missing (legacy "No records found."). */
  emptyBody: string;
  canRemove: boolean;
  onRemove: (index: number) => void;
}> = ({ label, rows, emptyBody, canRemove, onRemove }) =>
  rows.length === 0 ? (
    <NoRecords compact body={emptyBody} />
  ) : (
    <TableContainer>
      <Table size="sm" aria-label={label}>
        <TableHead>
          <TableRow>
            {COLUMNS.map((c) => (
              <TableHeader key={c}>{c}</TableHeader>
            ))}
            <TableHeader>
              <span className="cds--visually-hidden">Remove</span>
            </TableHeader>
          </TableRow>
        </TableHead>
        <TableBody>
          {rows.map((r, i) => (
            <TableRow key={r.openingId} data-testid={`${label}-${r.openingId}`}>
              <TableCell>{r.openingId}</TableCell>
              <TableCell>{r.grossArea ?? ''}</TableCell>
              <TableCell>{r.actHarvStartDt ?? ''}</TableCell>
              <TableCell>{r.phDeclaredDt ?? ''}</TableCell>
              <TableCell>{r.rgDeclaredDt ?? ''}</TableCell>
              <TableCell>{r.fgDeclaredDt ?? ''}</TableCell>
              <TableCell>
                {/* SP Map (RESULTS335) arrives with the map work (phase 10). */}
                <Button kind="ghost" size="sm" disabled title="Spatial map is not available yet">
                  SP Map
                </Button>
              </TableCell>
              <TableCell>
                <Button kind="ghost" size="sm" disabled={!canRemove} onClick={() => onRemove(i)}>
                  Remove
                </Button>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </TableContainer>
  );

// Legacy openings can have negative IDs.
const num = (s: string | null) => (s && /^-?\d+$/.test(s) ? Number(s) : null);

/**
 * RESULTS345 Opening Amalgamation (legacy results345OpenAmalg.jsp, Results345OpenAmalgAction). The tombstone
 * (Go / Clear / History, client and tenure lookups) selects an opening; Select as Primary (status APP and no
 * primary yet) and Add to Amalgamation List (status APP) check it on the server (district, duplicates); Submit
 * Amalgamation (a primary and at least one listed opening) creates the AMG opening that RESULTS210 approves. As
 * legacy, Clear keeps the primary and the list, and a successful submit clears everything.
 */
const AmalgamationRequestScreen: FC = () => {
  const { me, can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [criteria, setCriteria] = useState<TombstoneKeys>(() => defaultCriteria(me));
  const [candidate, setCandidate] = useState<Candidate | null>(null);
  const [primary, setPrimary] = useState<AmgOpening | null>(null);
  const [list, setList] = useState<AmgOpening[]>([]);
  const [messages, setMessages] = useState<UiMessage[]>([]);
  const [failure, setFailure] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  // Display only (not a criterion): the client type-ahead's pick, or the text typed into it.
  const [picked, setPicked] = useState({ client: '', name: '' });
  // Remounts a licensee's client box to show their own client again after another is refused.
  const [clientBoxKey, setClientBoxKey] = useState(0);
  const licensee = me?.ministry === false;
  // ERROR messages go to the snackbar; the rest stay inline.
  const shownMessages = useMessageToasts(messages);
  useDirtyForm(LIST_FORM, primary !== null || list.length > 0);

  const fail = (e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e)));

  const loaded = (c: Candidate) => {
    setCandidate(c);
    setCriteria(c.tombstone.keys);
    setMessages(c.messages);
  };

  const run = (call: () => Promise<void>) => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    call()
      .catch(fail)
      .finally(() => setBusy(false));
  };

  // Legacy entry: p_new_opening_id = bucket.p_opening_id, then GET.
  const entryId = num(params.get('openingId'));
  useEffect(() => {
    if (entryId == null) return;
    let live = true;
    getCandidate(entryId)
      .then((c) => {
        if (!live) return;
        setCandidate(c);
        setCriteria(c.tombstone.keys);
        setMessages(c.messages);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      });
    return () => {
      live = false;
    };
  }, [entryId]);

  const go = (typed: TombstoneKeys) =>
    run(async () => loaded(await searchCandidate(typed, candidate?.tombstone.keys ?? null)));

  const submitCriteria = (e: FormEvent) => {
    e.preventDefault();
    go(criteria);
  };

  const clear = () => {
    setCandidate(null);
    setFailure(null);
    setMessages([]);
    setCriteria(defaultCriteria(me));
    setPicked({ client: '', name: '' });
  };

  const selection = (c: Candidate) => ({
    openingId: c.opening.openingId,
    primaryOpeningId: primary?.openingId ?? null,
    openingIds: list.map((o) => o.openingId),
  });

  const choosePrimary = (c: Candidate) =>
    run(async () => setPrimary(await selectPrimary(selection(c))));
  const addOpening = (c: Candidate) =>
    run(async () => {
      const row = await addToList(selection(c));
      setList((l) => [...l, row]);
    });

  const submit = () =>
    run(async () => {
      if (!primary) return;
      const result = await submitAmalgamation(
        primary.openingId,
        list.map((o) => o.openingId),
      );
      // Legacy clearAll(): primary, list and tombstone.
      setPrimary(null);
      setList([]);
      setCandidate(null);
      setCriteria(defaultCriteria(me));
      setPicked({ client: '', name: '' });
      setMessages(result.messages);
    });

  const tombstone: Tombstone | null = candidate?.tombstone ?? null;
  const app = candidate?.opening.openingStatusCode === 'APP';
  const clientName =
    picked.client === criteria.clientNumber && picked.name
      ? picked.name
      : tombstone && tombstone.keys.clientNumber === criteria.clientNumber
        ? tombstone.clientName
        : '';
  const canSubmit = primary !== null && list.length > 0 && can(A.submit);

  return (
    <PageLayout title="Opening Amalgamation">
      <Tile className="results-tombstone">
        <form className="results-tombstone__form" onSubmit={submitCriteria} noValidate>
          <div className="results-form-grid">
            <div className="results-field-with-lookup">
              <TextInput
                id="amg345-openingId"
                labelText="Opening Id"
                value={criteria.openingId}
                maxLength={10}
                invalid={!!fieldError(failure, 'openingId')}
                invalidText={fieldError(failure, 'openingId')}
                onChange={(e) => setCriteria({ ...criteria, openingId: e.target.value })}
              />
              {can(A.searchTenure) && (
                <OpeningLookup
                  onSelect={(row) => {
                    if (row.openingId === null) return;
                    go({ ...criteria, openingId: String(row.openingId) });
                  }}
                />
              )}
            </div>
            {FIELDS.map(([key, label, max]) => (
              <TextInput
                key={key}
                id={`amg345-${key}`}
                labelText={label}
                value={criteria[key]}
                maxLength={max}
                invalid={!!fieldError(failure, key)}
                invalidText={fieldError(failure, key)}
                onChange={(e) => setCriteria({ ...criteria, [key]: e.target.value })}
              />
            ))}
            {/* One type-ahead field for client and location (ClientComboBox, as nr-fta / nr-fsp-new)
                in place of legacy's client box, location box and SIL21 magnifier. A licensee keeps
                their own client (legacy made the box read-only for them, and processClientSearchResults
                refused any other client); the server only suggests their own clients. Legacy hid the
                magnifier without searchClient; the type-ahead has no lookup dialog to gate. */}
            <div
              className="results-form-grid__wide"
              onBlur={(e) => {
                // A licensee's typing is not a criterion: leaving the box shows their client again.
                if (licensee && !e.currentTarget.contains(e.relatedTarget as Node | null))
                  setClientBoxKey((k) => k + 1);
              }}
            >
              <ClientComboBox
                key={clientBoxKey}
                id="amg345-clientNumber"
                clientNumber={criteria.clientNumber}
                clientLocnCode={criteria.clientLocnCode}
                clientName={clientName}
                invalid={
                  !!fieldError(failure, 'clientNumber') || !!fieldError(failure, 'clientLocnCode')
                }
                invalidText={
                  fieldError(failure, 'clientNumber') ?? fieldError(failure, 'clientLocnCode')
                }
                onChange={(next) => {
                  if (licensee) {
                    // Typed text (no pick) leaves the licensee's client as it is.
                    if (!next.clientNumber || !next.clientName) return;
                    if (Number(next.clientNumber) !== Number(me?.clientNumber)) {
                      setClientBoxKey((k) => k + 1);
                      return;
                    }
                  }
                  setCriteria({
                    ...criteria,
                    clientNumber: next.clientNumber,
                    clientLocnCode: next.clientLocnCode,
                  });
                  setPicked({ client: next.clientNumber, name: next.clientName });
                }}
              />
            </div>
          </div>
          {tombstone && (
            <dl className="results-tombstone__areas" data-testid="amg345-tombstone">
              {(
                [
                  [
                    'Status',
                    tombstone.openingStatusCode
                      ? `${tombstone.openingStatusCode} - ${tombstone.openingStatusDesc}`
                      : '',
                  ],
                  ['Client', tombstone.clientName],
                  ['Opening Gross Area (ha)', tombstone.openingGrossArea],
                ] as const
              ).map(([label, value]) => (
                <div key={label} className="results-tombstone__area">
                  <dt className="cds--label">{label}</dt>
                  <dd>{value}</dd>
                </div>
              ))}
            </dl>
          )}
          <div className="results-tombstone__actions">
            <Button
              kind="tertiary"
              size="md"
              disabled={!tombstone || !can(A.history)}
              onClick={() =>
                tombstone &&
                confirmDiscard(() =>
                  navigate(`/event-tracking/history?type=O&openingId=${tombstone.keys.openingId}`),
                )
              }
            >
              History
            </Button>
            <Button kind="secondary" size="md" onClick={clear} disabled={!can(A.clear)}>
              Clear
            </Button>
            <Button type="submit" size="md" disabled={busy || !can(A.go)}>
              Go
            </Button>
          </div>
        </form>
      </Tile>

      <RuleErrorNotification failure={failure} />
      {shownMessages.map((m) => (
        <InlineNotification
          key={m.text}
          kind={m.kind === 'ERROR' ? 'error' : 'info'}
          lowContrast
          hideCloseButton
          title={m.text}
        />
      ))}

      {candidate && (
        <div className="amg345-selected">
          <ReadOnlyField label="Opening Id" compact>
            <strong>{candidate.opening.openingId}</strong>
          </ReadOnlyField>
          <Button
            size="md"
            disabled={busy || !app || primary !== null || !can(A.selectPrimary)}
            onClick={() => choosePrimary(candidate)}
          >
            Select as Primary
          </Button>
          <Button
            size="md"
            kind="secondary"
            disabled={busy || !app || !can(A.addToList)}
            onClick={() => addOpening(candidate)}
          >
            Add to Amalgamation List
          </Button>
        </div>
      )}

      <section className="results-section amg345-section" aria-labelledby="amg345-primary-title">
        <div className="results-section__header">
          <h2 id="amg345-primary-title" className="results-section__title">
            Primary Opening
          </h2>
        </div>
        <OpeningTable
          label="Primary Opening"
          rows={primary ? [primary] : []}
          emptyBody="No primary opening has been selected yet."
          canRemove={can(A.remove)}
          onRemove={() => setPrimary(null)}
        />
      </section>
      <section className="results-section amg345-section" aria-labelledby="amg345-list-title">
        <div className="results-section__header">
          <h2 id="amg345-list-title" className="results-section__title">
            Amalgamation List
          </h2>
        </div>
        <OpeningTable
          label="Amalgamation List"
          rows={list}
          emptyBody="No openings have been added to the amalgamation list yet."
          canRemove={can(A.remove)}
          onRemove={(i) => setList((l) => l.filter((_, j) => j !== i))}
        />
      </section>
      <div className="results-form-actions">
        <Button disabled={busy || !canSubmit} onClick={submit}>
          Submit Amalgamation
        </Button>
      </div>
    </PageLayout>
  );
};

export default AmalgamationRequestScreen;
