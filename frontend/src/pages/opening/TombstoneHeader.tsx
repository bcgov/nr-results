import { Button, Select, SelectItem, TextInput, Tile } from '@carbon/react';
import { useEffect, useState, type FC, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';

import ClientComboBox from '@/components/ClientComboBox';
import OpeningLookup from '@/components/search/OpeningLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import { DEFAULT_OPENING_TAB, openingPath } from '@/routes/openingTabs';
import { A335, sitePlanMapPath } from '@/pages/maps/mapPaths';
import { getClientName } from '@/services/clients';
import type { Tombstone, TombstoneKeys } from '@/services/openingTombstone';

/** Legacy screen action used for the tombstone buttons when no tab is shown (menu pick: 301). */
const MENU_SCREEN_ACTION = 'RESULTS301OPENINGINQUIRYACTION';

/** Placeholder text for buttons whose target screen is not ported yet. */
const NOT_YET = 'Not yet available in the new RESULTS application';

const OPENING_PARTS = [
  ['openingNumber1', 4, 'Mapsheet grid and letter'],
  ['openingNumber2', 3, 'Mapsheet square'],
  ['openingNumber3', 3, 'Quadrant.subquadrant'],
  ['openingNumber4', 4, 'Opening number'],
] as const;

/**
 * The opening tombstone (legacy tombstone.jsp, docs/legacy/screens.md C2):
 * criteria fields with Go / Clear, the read-only status, the client (with its
 * name, in the client type-ahead) and areas, and the SP Map / Map View / History / FTA buttons.
 *
 * Buttons are gated with the shown tab's legacy actions (`<SCREEN>/Go`,
 * `/Clear`, `/searchClient`, `/searchTenure`, `/History`), as legacy
 * checked `<struts path>/<button>` for whichever tab the tombstone sat on.
 */
const TombstoneHeader: FC<{ preferredTab?: string }> = ({ preferredTab = DEFAULT_OPENING_TAB }) => {
  const navigate = useNavigate();
  const { me, can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const { tombstone, criteria, setCriteria, failure, loading, search, clear, tab } = useOpening();
  const orgUnits = useCodeList('sil.lookup.orgunit');

  const screenAction = tab?.action ?? MENU_SCREEN_ACTION;
  const licensee = me ? !me.ministry : true;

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

  const openingLoaded = !!tombstone;
  const status = tombstone?.openingStatusCode
    ? `${tombstone.openingStatusCode} - ${tombstone.openingStatusDesc}`
    : '';

  return (
    <Tile className="results-tombstone">
      <form className="results-tombstone__form" onSubmit={handleSubmit} noValidate>
        <div className="results-tombstone__grid">
          <Select
            id="ts-orgUnit"
            labelText="Org Unit"
            value={criteria.orgUnitNo}
            onChange={(e) => set('orgUnitNo', e.target.value)}
            invalid={!!fieldError(failure, 'orgUnitNo')}
            invalidText={fieldError(failure, 'orgUnitNo')}
          >
            <SelectItem value="" text="" />
            {orgUnits.entries.map((o) => (
              <SelectItem key={o.code} value={o.code} text={o.description} />
            ))}
          </Select>

          <div className="results-tombstone__readonly results-tombstone__status">
            <span className="cds--label">Status</span>
            <span data-testid="tombstone-status">{status}</span>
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

          <fieldset className="results-search__opening">
            <legend className="cds--label">Opening</legend>
            <div className="results-search__opening-parts">
              {OPENING_PARTS.map(([key, max, aria]) => (
                <TextInput
                  key={key}
                  id={`ts-${key}`}
                  labelText=""
                  hideLabel
                  aria-label={aria}
                  value={criteria[key]}
                  onChange={(e) => set(key, e.target.value)}
                  maxLength={max}
                  invalid={key === 'openingNumber1' && !!fieldError(failure, 'openingNumber')}
                  invalidText={
                    key === 'openingNumber1' ? fieldError(failure, 'openingNumber') : undefined
                  }
                />
              ))}
            </div>
          </fieldset>

          <div className="results-search__with-lookup">
            <TextInput
              id="ts-openingId"
              labelText="Opening Id"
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
                disableDetails={screenAction === 'RESULTS301OPENINGINQUIRYACTION'}
                onSelect={(row) => {
                  if (row.openingId === null) return;
                  go({ ...criteria, openingId: String(row.openingId) });
                }}
              />
            )}
          </div>

          <TextInput
            id="ts-licenseeOpeningId"
            labelText="Licensee Opening Id"
            value={criteria.licenseeOpeningId}
            onChange={(e) => set('licenseeOpeningId', e.target.value)}
            maxLength={30}
          />
          <TextInput
            id="ts-licence"
            labelText="Licence No"
            value={criteria.forestFileId}
            onChange={(e) => set('forestFileId', e.target.value)}
            maxLength={10}
          />
          <TextInput
            id="ts-cp"
            labelText="CP"
            value={criteria.cuttingPermitId}
            onChange={(e) => set('cuttingPermitId', e.target.value)}
            maxLength={3}
          />
          <TextInput
            id="ts-block"
            labelText="Cut Block"
            value={criteria.cutBlockId}
            onChange={(e) => set('cutBlockId', e.target.value)}
            maxLength={10}
          />
          <TextInput
            id="ts-timberMark"
            labelText="Timber Mark"
            value={criteria.timberMark}
            onChange={(e) => set('timberMark', e.target.value)}
            maxLength={6}
          />
        </div>

        <dl className="results-tombstone__areas">
          {(
            [
              ['Exhibit A Area (ha)', tombstone?.exhibitAArea],
              ['Disturbance Area (ha)', tombstone?.disturbanceGrossArea],
              ['NAR (ha)', tombstone?.narArea],
              ['Forest Cover Area (ha)', tombstone?.forestCoverArea],
              ['Opening Gross Area (ha)', tombstone?.openingGrossArea],
            ] as const
          ).map(([label, value]) => (
            <div key={label} className="results-tombstone__area">
              <dt className="cds--label">{label}</dt>
              <dd>{value ?? ''}</dd>
            </div>
          ))}
        </dl>

        <div className="results-tombstone__actions">
          {/* SP Map: RESULTS335 live map (setSubmitAction('results335SpmapAction.do'); disabled
              without an opening). MapView (offered on the map screens) and FTA are not ported. */}
          <Button
            kind="tertiary"
            size="md"
            disabled={!openingLoaded || !can(A335)}
            onClick={() =>
              tombstone && confirmDiscard(() => navigate(sitePlanMapPath(tombstone.keys.openingId)))
            }
          >
            SP Map
          </Button>
          <Button kind="tertiary" size="md" disabled title={NOT_YET}>
            Map View
          </Button>
          <Button
            kind="tertiary"
            size="md"
            disabled={!openingLoaded || !can(`${screenAction}/History`)}
            onClick={() =>
              tombstone &&
              confirmDiscard(() =>
                navigate(`/event-tracking/history?type=O&openingId=${tombstone.keys.openingId}`),
              )
            }
          >
            History
          </Button>
          <Button kind="tertiary" size="md" disabled title={NOT_YET}>
            FTA
          </Button>
          <Button
            kind="secondary"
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
