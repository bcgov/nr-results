import { Button, TextInput, Tile } from '@carbon/react';
import type { FC, FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';

import OpeningLookup from '@/components/search/OpeningLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import type { Tombstone, TombstoneKeys } from '@/services/openingTombstone';

import { A } from './frpa108Rules';

const FIELDS: readonly [keyof TombstoneKeys, string, number][] = [
  ['licenseeOpeningId', 'Licensee Opening Id', 30],
  ['forestFileId', 'Licence No', 10],
  ['cuttingPermitId', 'CP', 3],
  ['cutBlockId', 'Cut Block', 10],
  ['timberMark', 'Timber Mark', 6],
];

/**
 * The RESULTS108 tombstone (tombstone.jsp on the 108 screen): the opening key criteria with Go / Clear and the
 * SIL56 lookup (legacy searchTenure, auto-Go on return), and the loaded opening's status, client and areas.
 * Go and Clear use the 108 actions, as legacy checked `results108FRPAAppAction/<button>`.
 */
const Frpa108Criteria: FC<{
  criteria: TombstoneKeys;
  onChange: (next: TombstoneKeys) => void;
  tombstone: Tombstone | null;
  failure: Error | null;
  busy: boolean;
  onGo: (criteria: TombstoneKeys) => void;
  onClear: () => void;
}> = ({ criteria, onChange, tombstone, failure, busy, onGo, onClear }) => {
  const { can } = useMe();
  const navigate = useNavigate();
  const { confirmDiscard } = useUnsavedChanges();
  const submit = (e: FormEvent) => {
    e.preventDefault();
    onGo(criteria);
  };
  return (
    <Tile className="results-tombstone">
      <form className="results-tombstone__form" onSubmit={submit} noValidate>
        <div className="results-form-grid">
          <div className="results-field-with-lookup">
            <TextInput
              id="frpa108-openingId"
              labelText="Opening Id"
              value={criteria.openingId}
              maxLength={10}
              invalid={!!fieldError(failure, 'openingId')}
              invalidText={fieldError(failure, 'openingId')}
              onChange={(e) => onChange({ ...criteria, openingId: e.target.value })}
            />
            {can(A.searchTenure) && (
              <OpeningLookup
                onSelect={(row) => {
                  if (row.openingId === null) return;
                  onGo({ ...criteria, openingId: String(row.openingId) });
                }}
              />
            )}
          </div>
          {FIELDS.map(([key, label, max]) => (
            <TextInput
              key={key}
              id={`frpa108-${key}`}
              labelText={label}
              value={criteria[key]}
              maxLength={max}
              invalid={!!fieldError(failure, key)}
              invalidText={fieldError(failure, key)}
              onChange={(e) => onChange({ ...criteria, [key]: e.target.value })}
            />
          ))}
        </div>
        {tombstone && (
          <dl className="results-tombstone__areas" data-testid="frpa108-tombstone">
            {(
              [
                [
                  'Status',
                  tombstone.openingStatusCode
                    ? `${tombstone.openingStatusCode} - ${tombstone.openingStatusDesc}`
                    : '',
                ],
                ['Client', tombstone.clientName],
                ['NAR (ha)', tombstone.narArea],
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
          {/* Tombstone History (TombstoneAction.performHistory): RESULTS610 type O for the opening. */}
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
          <Button kind="secondary" size="md" onClick={onClear} disabled={!can(A.clear)}>
            Clear
          </Button>
          <Button type="submit" size="md" disabled={busy || !can(A.go)}>
            Go
          </Button>
        </div>
      </form>
      <RuleErrorNotification failure={failure} />
    </Tile>
  );
};

export default Frpa108Criteria;
