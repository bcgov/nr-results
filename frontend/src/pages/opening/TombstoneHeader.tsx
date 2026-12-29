import { Button, TextInput, Tile } from '@carbon/react';
import { useEffect, useMemo, useState, type FC, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';

import ClearableDropdown from '@/components/ClearableDropdown';
import ClientComboBox from '@/components/ClientComboBox';
import MapsheetKeyField from '@/components/MapsheetKeyField/MapsheetKeyField';
import OpeningLookup from '@/components/search/OpeningLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { openingStatus } from '@/components/StatusTag/openingStatus';
import StatusTag from '@/components/StatusTag/StatusTag';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import { DEFAULT_OPENING_TAB, openingPath } from '@/routes/openingTabs';
import { getClientName } from '@/services/clients';
import type { Tombstone, TombstoneKeys } from '@/services/openingTombstone';

import { orEmpty } from './openingFormat';

/** Legacy screen action used for the tombstone buttons when no tab is shown (menu pick: 301). */
const MENU_SCREEN_ACTION = 'RESULTS301OPENINGINQUIRYACTION';

interface DropdownOption {
  value: string;
  label: string;
}

/**
 * The Opening summary card (legacy tombstone.jsp, docs/legacy/screens.md C2, Figma Inquiry-01):
 * 4-column criteria fields (`size="sm"`), read-only Status tag (name only), Client type-ahead,
 * Opening ID + bordered tertiary lookup, Mapsheet key + Opening number (`MapsheetKeyField`),
 * read-only areas (`—` when empty), and left-aligned Clear (tertiary) + Go (primary).
 *
 * Opening-level actions (Site plan map, Map view, History, Create an opening, Delete, Retire)
 * live in the shared page header Actions menu (`OpeningHeaderActions`).
 */
const TombstoneHeader: FC<{ preferredTab?: string }> = ({ preferredTab = DEFAULT_OPENING_TAB }) => {
  const navigate = useNavigate();
  const { me, can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const { tombstone, criteria, setCriteria, failure, loading, search, clear, tab } = useOpening();
  const orgUnits = useCodeList('sil.lookup.orgunit');

  const screenAction = tab?.action ?? MENU_SCREEN_ACTION;
  const licensee = me ? !me.ministry : true;

  const orgUnitOptions = useMemo<DropdownOption[]>(() => {
    const items = orgUnits.entries.map((o) => ({ value: o.code, label: o.description }));
    if (criteria.orgUnitNo && !items.some((i) => i.value === criteria.orgUnitNo)) {
      items.unshift({ value: criteria.orgUnitNo, label: criteria.orgUnitNo });
    }
    return items;
  }, [orgUnits.entries, criteria.orgUnitNo]);

  const selectedOrgUnit = orgUnitOptions.find((o) => o.value === criteria.orgUnitNo) ?? null;

  // Name shown with the client: a type-ahead pick, the tombstone's, or (licensee) their own.
  const [pickedName, setPickedName] = useState<{ client: string; name: string } | null>(null);
  const [ownName, setOwnName] = useState('');
  useEffect(() => {
    if (!licensee || !me?.clientNumber) return;
    let cancelled = false;
    getClientName(me.clientNumber)
      .then((n) => {
        if (!cancelled) setOwnName(n ?? '');
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [licensee, me?.clientNumber]);

  const clientName =
    pickedName && pickedName.client === criteria.clientNumber && pickedName.name
      ? pickedName.name
      : tombstone && tombstone.keys.clientNumber === criteria.clientNumber
        ? tombstone.clientName
        : licensee && criteria.clientNumber === me?.clientNumber
          ? ownName
          : '';

  // A licensee's client box is remounted to show their own client again after another is refused
  // (the box owns its text, and the criteria did not change).
  const [clientBoxKey, setClientBoxKey] = useState(0);

  const set = (key: keyof TombstoneKeys, value: string) =>
    setCriteria({ ...criteria, [key]: value });

  const show = (t: Tombstone) => {
    // Stay on the shown tab (legacy: Go re-ran the same screen); from the menu page, open the preferred tab.
    navigate(openingPath(t.keys.openingId, tab?.slug ?? preferredTab), { state: { tombstone: t } });
  };

  const go = (typed: TombstoneKeys) =>
    confirmDiscard(() => {
      search(typed)
        .then(show)
        .catch(() => undefined);
    });

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    go(criteria);
  };

  const handleClear = () =>
    confirmDiscard(() => {
      clear();
      setPickedName(null);
      if (tombstone) navigate(`/openings?tab=${tab?.slug ?? preferredTab}`);
    });

  const statusTag = openingStatus(tombstone?.openingStatusCode);

  return (
    <Tile className="results-tombstone results-tombstone--summary">
      <form className="results-tombstone__form" onSubmit={handleSubmit} noValidate>
        <div className="results-tombstone__grid">
          {/* Row 1: Org unit · Status · Client · Opening ID (+ lookup) */}
          <ClearableDropdown<DropdownOption | null>
            id="ts-orgUnit"
            size="sm"
            titleText="Org unit"
            label="Choose an option"
            items={orgUnitOptions}
            selectedItem={selectedOrgUnit}
            itemToString={(item) => item?.label ?? ''}
            invalid={!!fieldError(failure, 'orgUnitNo')}
            invalidText={fieldError(failure, 'orgUnitNo')}
            onChange={({ selectedItem }) => set('orgUnitNo', selectedItem?.value ?? '')}
          />

          <div className="results-tombstone__readonly results-tombstone__status">
            <span className="cds--label">Status</span>
            <span data-testid="tombstone-status">
              {statusTag ? (
                <StatusTag status={statusTag.label} tagType={statusTag.type} />
              ) : (
                orEmpty('')
              )}
            </span>
          </div>

          {/* One type-ahead field for client and location (ClientComboBox, as nr-fta / nr-fsp-new) in
              place of legacy's client box, location box, SIL21 magnifier and read-only Name cell. A
              licensee keeps their own client (legacy disabled the box for BCeID users, and
              processClientSearchResults refused any other client); the server only suggests their
              own clients. Legacy hid the magnifier without `<screen>/searchClient`; the type-ahead
              has no lookup dialog to gate, so it is always shown. */}
          <div
            onBlur={(e) => {
              // A licensee's typing is not a criterion: leaving the box shows their client again.
              if (licensee && !e.currentTarget.contains(e.relatedTarget as Node | null))
                setClientBoxKey((k) => k + 1);
            }}
          >
            <ClientComboBox
              key={clientBoxKey}
              id="ts-client"
              size="sm"
              titleText="Client"
              helperText="Enter a client number or name"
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
                  const picked = !!next.clientNumber && !!next.clientName;
                  if (!picked) return;
                  if (next.clientNumber !== me?.clientNumber) {
                    setClientBoxKey((k) => k + 1);
                    return;
                  }
                }
                setCriteria({
                  ...criteria,
                  clientNumber: next.clientNumber,
                  clientLocnCode: next.clientLocnCode,
                });
                setPickedName({ client: next.clientNumber, name: next.clientName });
              }}
            />
          </div>

          <div className="results-search__with-lookup">
            <TextInput
              id="ts-openingId"
              size="sm"
              labelText="Opening ID"
              value={criteria.openingId}
              onChange={(e) => set('openingId', e.target.value)}
              maxLength={10}
              inputMode="numeric"
              invalid={!!fieldError(failure, 'openingId')}
              invalidText={fieldError(failure, 'openingId')}
            />
            {can(`${screenAction}/searchTenure`) && (
              // Legacy searchTenure: SIL56 as a lookup; the picked opening is retrieved at once (autoSearch).
              <OpeningLookup
                label="Search an opening ID"
                disableDetails={screenAction === 'RESULTS301OPENINGINQUIRYACTION'}
                onSelect={(row) => {
                  if (row.openingId === null) return;
                  go({ ...criteria, openingId: String(row.openingId) });
                }}
              />
            )}
          </div>

          {/* Row 2: Licensee opening ID · Opening number · Mapsheet key (2 columns) */}
          <TextInput
            id="ts-licenseeOpeningId"
            size="sm"
            labelText="Licensee opening ID"
            helperText="ID the licensee uses for this opening"
            value={criteria.licenseeOpeningId}
            onChange={(e) => set('licenseeOpeningId', e.target.value)}
            maxLength={30}
          />

          <MapsheetKeyField
            id="ts-openingKey"
            value={{
              openingNumber1: criteria.openingNumber1,
              openingNumber2: criteria.openingNumber2,
              openingNumber3: criteria.openingNumber3,
              openingNumber4: criteria.openingNumber4,
            }}
            invalidText={fieldError(failure, 'openingNumber')}
            onChange={(parts) => setCriteria({ ...criteria, ...parts })}
          />

          {/* Row 3: Licence number · Cutting permit · Cut block · Timber mark */}
          <TextInput
            id="ts-licence"
            size="sm"
            labelText="Licence number"
            value={criteria.forestFileId}
            onChange={(e) => set('forestFileId', e.target.value)}
            maxLength={10}
          />
          <TextInput
            id="ts-cp"
            size="sm"
            labelText="Cutting permit"
            value={criteria.cuttingPermitId}
            onChange={(e) => set('cuttingPermitId', e.target.value)}
            maxLength={3}
          />
          <TextInput
            id="ts-block"
            size="sm"
            labelText="Cut block"
            value={criteria.cutBlockId}
            onChange={(e) => set('cutBlockId', e.target.value)}
            maxLength={10}
          />
          <TextInput
            id="ts-timberMark"
            size="sm"
            labelText="Timber mark"
            value={criteria.timberMark}
            onChange={(e) => set('timberMark', e.target.value)}
            maxLength={6}
          />
        </div>

        <dl className="results-tombstone__areas">
          {(
            [
              ['Exhibit A area (ha)', tombstone?.exhibitAArea],
              ['Disturbance area (ha)', tombstone?.disturbanceGrossArea],
              ['NAR (ha)', tombstone?.narArea],
              ['Forest cover area (ha)', tombstone?.forestCoverArea],
              ['Opening gross area (ha)', tombstone?.openingGrossArea],
            ] as const
          ).map(([label, value]) => (
            <div key={label} className="results-tombstone__area">
              <dt className="cds--label">{label}</dt>
              <dd>{orEmpty(value)}</dd>
            </div>
          ))}
        </dl>

        <div className="results-tombstone__actions">
          <Button
            kind="tertiary"
            size="md"
            onClick={handleClear}
            disabled={!can(`${screenAction}/Clear`)}
          >
            Clear
          </Button>
          <Button type="submit" size="md" disabled={loading || !can(`${screenAction}/Go`)}>
            Go
          </Button>
        </div>
      </form>
      <RuleErrorNotification failure={failure} />
    </Tile>
  );
};

export default TombstoneHeader;
