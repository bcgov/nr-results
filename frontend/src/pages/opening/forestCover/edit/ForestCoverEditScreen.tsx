import {
  Button,
  Checkbox,
  InlineNotification,
  Link as CarbonLink,
  SkeletonText,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useMemo, useState, type FC } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import ReadOnlyField from '@/components/ReadOnlyField';
import { fieldError } from '@/components/search/RuleErrorNotification';
import { useErrorToast, useMessageToasts } from '@/context/notification/useErrorToast';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import {
  getForestCoverEdit,
  saveForestCover,
  type Fc328Polygon,
  type Fc328Screen,
} from './fc328Api';
import { CodeSelect, OptionSelect, StratumEditor } from './Fc328Parts';
import {
  addDamage,
  addLayer,
  addNma,
  addPolygon,
  addSilviculture,
  addSpecies,
  applyToggle,
  deleteDamage,
  deleteNma,
  deletePolygon,
  deleteSpecies,
  deleteStratum,
  exhibitAEnabled,
  layerPlan,
  pagerEnabled,
  pagerLabel,
  parseXref,
  siSpeciesEnabled,
  statusOptions,
  toggleLabel,
  typeAfterStatusChange,
  typeOptions,
  updateDamage,
  updateNma,
  updateSpecies,
  updateStratum,
} from './fc328Rules';
import './ForestCoverEditScreen.scss';

/** Legacy screen action; the edit buttons all follow `${SCREEN}/Save` (legacy getSaveEnabled). */
export const SCREEN = 'RESULTS321OPENFORESTCOVEDITACTION';
export const SAVE = `${SCREEN}/Save`;

/** Dirty-form id (legacy multiformSaveCheck). */
export const FORM_ID = 'forest-cover-edit';

/** Legacy texts, verbatim. */
export const CONFIRM_DELETE = 'Are you sure you want to delete?';
export const CONFIRM_COMMENTS =
  'If you have made changes to this forest cover, you must save them before navigating to another page. Click Cancel to return to Forest Cover Edit and save your changes, or click Ok to continue to the comments screen.';

type Message = { kind: 'success' | 'error'; text: string };
type Pending = { heading: string; text: string; label: string; run: () => void };

/** Carried through navigation after saving a new forest cover (the screen re-opens it in edit mode). */
interface EditState {
  messages?: Message[];
}

/** A failed load or save as an error snackbar; inline only without a NotificationProvider (unit tests). */
const ErrorList: FC<{ failure: Error | null }> = ({ failure }) => {
  const toasted = useErrorToast(failure);
  if (!failure || toasted) return null;
  const rules = failure instanceof ApiRuleFailure ? failure.rules : [];
  return (
    <InlineNotification
      kind="error"
      lowContrast
      hideCloseButton
      title={rules.length > 0 ? 'Please correct the following' : failure.message}
    >
      {rules.length > 0 && (
        <ul className="fc328__rules">
          {rules.map((r, i) => (
            // eslint-disable-next-line @eslint-react/no-array-index-key -- legacy can repeat a message
            <li key={i}>{r.message}</li>
          ))}
        </ul>
      )}
    </InlineNotification>
  );
};

/**
 * RESULTS328 Forest Cover Edit (legacy results321OpenForestCovEdit.jsp + results321LayerEdit.jsp):
 * the whole forest cover of the opening, one polygon at a time, edited in the browser and saved
 * together (Save Forest Cover). Entered from RESULTS321 Edit (`edit?forestCoverId=`) or RESULTS320
 * New Forest Cover (`edit/new`). As legacy, the screen stays here after a save, showing the saved
 * forest cover with "Save successful.".
 */
const ForestCoverEditBody: FC<{
  openingId: number;
  isNew: boolean;
  forestCoverId: string | null;
}> = ({ openingId, isNew, forestCoverId }) => {
  const { saveEnabled, keyCheck, reload } = useOpening();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const location = useLocation();

  const [screenData, setScreenData] = useState<Fc328Screen | null>(null);
  const [polygons, setPolygons] = useState<Fc328Polygon[]>([]);
  const [baseline, setBaseline] = useState<Fc328Polygon[]>([]);
  const [index, setIndex] = useState(0);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<Message[]>(
    () => (location.state as EditState | null)?.messages ?? [],
  );
  const [pending, setPending] = useState<Pending | null>(null);

  const reserveCodes = useCodeList('results.lookup.silvReserveCodes');
  const objectiveCodes = useCodeList('results.lookup.resObjectiveCodes');
  const siteIndexSources = useCodeList('results.lookup.siteIndexSrcCodes');
  const speciesCodes = useCodeList('results.lookup.treeSpeciesCodes');
  const coverPatterns = useCodeList('results.lookup.treeCovPattCodes');
  const damageCodes = useCodeList('results.lookup.silvDamAgenCodes');
  const xrefList = useCodeList('results.lookup.stockingStatusTypeXref');
  const xref = useMemo(() => parseXref(xrefList.entries), [xrefList.entries]);
  const statuses = useMemo(() => statusOptions(xref), [xref]);

  const dirty = useMemo(
    () => JSON.stringify(polygons) !== JSON.stringify(baseline),
    [polygons, baseline],
  );
  useDirtyForm(FORM_ID, dirty);

  const show = useCallback((s: Fc328Screen) => {
    setScreenData(s);
    setPolygons(s.polygons);
    setBaseline(s.polygons);
    setIndex(s.polygonIndex);
  }, []);

  useEffect(() => {
    let live = true;
    getForestCoverEdit(openingId, forestCoverId, isNew)
      .then((s) => {
        if (live) show(s);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [openingId, forestCoverId, isNew, show]);

  // Legacy ERROR messages after a save go to the error snackbar; the confirmations stay inline.
  const shownMessages = useMessageToasts(messages);

  const polygon = polygons[index];
  const count = polygons.length;
  const enabled = !!screenData && !screenData.locked && saveEnabled(SAVE) && !busy;
  const path = `polygons[${index}]`;
  const err = (f: string) => fieldError(failure, `${path}.${f}`);

  const setPolygon = (fn: (p: Fc328Polygon) => Fc328Polygon) =>
    setPolygons((ps) => ps.map((p, i) => (i === index ? fn(p) : p)));
  const set = (patch: Partial<Fc328Polygon>) => setPolygon((p) => ({ ...p, ...patch }));

  const confirmDelete = (run: () => void) =>
    setPending({ heading: 'Delete', text: CONFIRM_DELETE, label: 'Delete', run });

  const save = async () => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      const result = await saveForestCover(openingId, {
        keyCheck: keyCheck(),
        newForestCover: screenData?.newForestCover ?? isNew,
        polygons,
        polygonIndex: index,
      });
      const done: Message[] = result.messages.map((m) => ({
        kind: m.kind === 'ERROR' ? 'error' : 'success',
        text: m.text,
      }));
      await reload();
      if (isNew) {
        // Legacy re-read the saved forest cover (no longer "new"): continue on the edit route.
        const id = result.screen.polygons[result.screen.polygonIndex]?.forestCoverId ?? '';
        void navigate(
          `/openings/${openingId}/forest-cover/edit${id ? `?forestCoverId=${encodeURIComponent(id)}` : ''}`,
          { replace: true, state: { messages: done } satisfies EditState },
        );
        return;
      }
      show(result.screen);
      setMessages(done);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const onSave = () => confirmDiscard(() => void save(), FORM_ID);

  const goComments = () =>
    setPending({
      heading: 'Comments',
      text: CONFIRM_COMMENTS,
      label: 'Ok',
      run: () => void navigate(`/openings/${openingId}/forest-cover/comments`),
    });

  if (loading) return <SkeletonText paragraph lineCount={6} />;
  if (!screenData || !polygon) {
    return (
      <div className="fc328">
        <ErrorList failure={failure} />
      </div>
    );
  }

  const newFc = screenData.newForestCover;
  const pager = pagerEnabled(index, count);
  const label = toggleLabel(polygon);
  const plan = layerPlan(polygon);
  const siEnabled = siSpeciesEnabled(polygon);
  const exhibitShown = screenData.exhibitAApplies;
  const exhibitOn = exhibitShown && exhibitAEnabled(count) && polygon.includeExhibitA;

  const saveButton = (
    <Button size="md" disabled={!enabled} onClick={onSave}>
      Save Forest Cover
    </Button>
  );

  return (
    <section className="results-section fc328">
      <div className="results-section__header">
        <h2 className="results-section__title">Forest Cover Edit</h2>
        <div className="results-section__actions">{saveButton}</div>
      </div>

      <ErrorList failure={failure} />
      {shownMessages.map((m) => (
        <InlineNotification key={m.text} kind={m.kind} lowContrast hideCloseButton title={m.text} />
      ))}

      <div className="fc328__toolbar">
        <nav className="fc328__pager" aria-label="Polygons">
          <span>{pagerLabel(index, count)}</span>
          <Button size="sm" kind="ghost" disabled={!pager.back} onClick={() => setIndex(0)}>
            |&lt;
          </Button>
          <Button size="sm" kind="ghost" disabled={!pager.back} onClick={() => setIndex(index - 1)}>
            &lt;
          </Button>
          <Button
            size="sm"
            kind="ghost"
            disabled={!pager.forward}
            onClick={() => setIndex(index + 1)}
          >
            &gt;
          </Button>
          <Button
            size="sm"
            kind="ghost"
            disabled={!pager.forward}
            onClick={() => setIndex(count - 1)}
          >
            &gt;|
          </Button>
        </nav>
        {newFc && (
          <div className="fc328__polygon-actions">
            <Button
              size="sm"
              kind="danger--tertiary"
              disabled={!enabled}
              onClick={() =>
                confirmDelete(() => {
                  const r = deletePolygon(polygons, index);
                  setPolygons(r.polygons);
                  setIndex(r.index);
                })
              }
            >
              Delete Polygon
            </Button>
            <Button
              size="sm"
              kind="tertiary"
              disabled={!enabled || exhibitOn}
              onClick={() => {
                const r = addPolygon(polygons);
                setPolygons(r.polygons);
                setIndex(r.index);
              }}
            >
              Add Polygon
            </Button>
          </div>
        )}
      </div>

      <div className="results-form-grid" aria-label="Polygon">
        <ReadOnlyField label="Last Action Date">{polygon.lastActionDate}</ReadOnlyField>
        <ReadOnlyField label="Comments">
          <CarbonLink
            href="#"
            onClick={(e) => {
              e.preventDefault();
              goComments();
            }}
          >
            {polygon.hasComment ? 'Yes' : 'No'}
          </CarbonLink>
        </ReadOnlyField>
        <OptionSelect
          id="fc328-su"
          label="SU"
          value={polygon.stockingStandardUnitId}
          options={screenData.suOptions.map((o) => ({
            code: o.stockingStandardUnitId,
            label: o.standardsUnitId,
          }))}
          disabled={!enabled}
          error={err('stockingStandardUnitId')}
          onChange={(v) => set({ stockingStandardUnitId: v })}
        />
        <ReadOnlyField label="Forest Cover ID">{polygon.forestCoverId}</ReadOnlyField>
        {newFc ? (
          <>
            <TextInput
              id="fc328-polygon"
              labelText="Polygon"
              maxLength={30}
              value={polygon.polygonNo}
              disabled={!enabled}
              onChange={(e) => set({ polygonNo: e.target.value })}
            />
            <TextInput
              id="fc328-gross"
              labelText="Gross Area(ha)"
              maxLength={8}
              value={polygon.polygonArea}
              disabled={!enabled}
              invalid={!!err('polygonArea')}
              invalidText={err('polygonArea')}
              onChange={(e) => set({ polygonArea: e.target.value })}
            />
          </>
        ) : (
          <>
            <ReadOnlyField label="Polygon">{polygon.polygonNo}</ReadOnlyField>
            <ReadOnlyField label="Gross Area(ha)">{polygon.polygonArea}</ReadOnlyField>
          </>
        )}
        <ReadOnlyField label="Net Area(ha)">{polygon.polygonNetArea}</ReadOnlyField>
        <TextInput
          id="fc328-ref-year"
          labelText="Reference Year"
          maxLength={4}
          value={polygon.referenceYear}
          disabled={!enabled}
          invalid={!!err('referenceYear')}
          invalidText={err('referenceYear')}
          onChange={(e) => set({ referenceYear: e.target.value })}
        />
        <CodeSelect
          id="fc328-reserve"
          label="Reserve Type"
          value={polygon.reserveTypeCode}
          entries={reserveCodes.entries}
          disabled={!enabled}
          error={err('reserveTypeCode')}
          onChange={(v) => set({ reserveTypeCode: v })}
        />
        <CodeSelect
          id="fc328-objective"
          label="Reserve Objective"
          value={polygon.reserveObjectiveCode}
          entries={objectiveCodes.entries}
          disabled={!enabled}
          error={err('reserveObjectiveCode')}
          onChange={(v) => set({ reserveObjectiveCode: v })}
        />
        <ReadOnlyField label="Site Class">{polygon.siteClassCode}</ReadOnlyField>
        <TextInput
          id="fc328-site-index"
          labelText="Site Index"
          maxLength={5}
          value={polygon.siteIndex}
          disabled={!enabled}
          invalid={!!err('siteIndex')}
          invalidText={err('siteIndex')}
          onChange={(e) => {
            const v = e.target.value;
            // SiSpeciesEdit(): without a Site Index, SI Species goes back to its loaded value.
            setPolygon((p) => ({
              ...p,
              siteIndex: v,
              treeSpeciesCode: v.trim()
                ? p.treeSpeciesCode
                : (baseline[index]?.treeSpeciesCode ?? ''),
            }));
          }}
        />
        <CodeSelect
          id="fc328-si-source"
          label="Site Index Source"
          value={polygon.siteIndexSourceCode}
          entries={siteIndexSources.entries}
          disabled={!enabled}
          error={err('siteIndexSourceCode')}
          onChange={(v) => set({ siteIndexSourceCode: v })}
        />
        <OptionSelect
          id="fc328-status"
          label="Stocking Status"
          value={polygon.stockingStatusCode}
          options={statuses}
          disabled={!enabled}
          error={err('stockingStatusCode')}
          onChange={(v) =>
            set({
              stockingStatusCode: v,
              stockingTypeCode: typeAfterStatusChange(xref, v, polygon.stockingTypeCode),
            })
          }
        />
        <OptionSelect
          id="fc328-type"
          label="Stocking Type"
          value={polygon.stockingTypeCode}
          options={typeOptions(xref, polygon.stockingStatusCode)}
          disabled={!enabled}
          error={err('stockingTypeCode')}
          onChange={(v) => set({ stockingTypeCode: v })}
        />
        <CodeSelect
          id="fc328-si-species"
          label="SI Species"
          value={polygon.treeSpeciesCode}
          entries={speciesCodes.entries}
          disabled={!enabled || !siEnabled}
          onChange={(v) => set({ treeSpeciesCode: v })}
        />
        <CodeSelect
          id="fc328-pattern"
          label="Tree Cover Pattern"
          value={polygon.treeCoverPatternCode}
          entries={coverPatterns.entries}
          disabled={!enabled}
          error={err('treeCoverPatternCode')}
          onChange={(v) => set({ treeCoverPatternCode: v })}
        />
        <TextInput
          id="fc328-reentry"
          labelText="Re-Entry Year"
          maxLength={4}
          value={polygon.reEntryYear}
          disabled={!enabled}
          invalid={!!err('reEntryYear')}
          invalidText={err('reEntryYear')}
          onChange={(e) => set({ reEntryYear: e.target.value })}
        />
        {exhibitShown && (
          <Checkbox
            id="fc328-exhibit-a"
            labelText="Include Exhibit A Spatial"
            checked={exhibitOn}
            disabled={!enabled || !exhibitAEnabled(count)}
            onChange={(_, { checked }) => set({ includeExhibitA: checked })}
          />
        )}
      </div>

      <section className="fc328__nma" aria-label="Non Mapped Area">
        <h3 className="results-section__subtitle">Non Mapped Area</h3>
        <table className="fc328__table">
          <thead>
            <tr>
              <th scope="col">Id</th>
              <th scope="col">Area</th>
              <th scope="col">Status</th>
              <th scope="col">Type</th>
              <th scope="col">
                <Button
                  size="sm"
                  kind="ghost"
                  disabled={!enabled}
                  onClick={() => setPolygon(addNma)}
                >
                  Add NMA
                </Button>
              </th>
            </tr>
          </thead>
          <tbody>
            {polygon.nonMappedAreas.map((n, i) => {
              const e = (f: string) => fieldError(failure, `${path}.nonMappedAreas[${i}].${f}`);
              return (
                // eslint-disable-next-line @eslint-react/no-array-index-key -- rows have no identity, as legacy
                <tr key={i}>
                  <td>
                    <TextInput
                      id={`fc328-nma${i}-id`}
                      labelText="Id"
                      hideLabel
                      maxLength={3}
                      value={n.nonMappedAreaId}
                      disabled={!enabled}
                      invalid={!!e('nonMappedAreaId')}
                      invalidText={e('nonMappedAreaId')}
                      onChange={(ev) =>
                        setPolygon((p) => updateNma(p, i, { nonMappedAreaId: ev.target.value }))
                      }
                    />
                  </td>
                  <td>
                    <TextInput
                      id={`fc328-nma${i}-area`}
                      labelText="Area"
                      hideLabel
                      maxLength={8}
                      value={n.nonMappedArea}
                      disabled={!enabled}
                      invalid={!!e('nonMappedArea')}
                      invalidText={e('nonMappedArea')}
                      onChange={(ev) =>
                        setPolygon((p) => updateNma(p, i, { nonMappedArea: ev.target.value }))
                      }
                    />
                  </td>
                  <td>
                    <OptionSelect
                      id={`fc328-nma${i}-status`}
                      label="Status"
                      hideLabel
                      value={n.stockingStatusCode}
                      options={statuses}
                      disabled={!enabled}
                      error={e('stockingStatusCode')}
                      onChange={(v) =>
                        setPolygon((p) =>
                          updateNma(p, i, {
                            stockingStatusCode: v,
                            stockingTypeCode: typeAfterStatusChange(xref, v, n.stockingTypeCode),
                          }),
                        )
                      }
                    />
                  </td>
                  <td>
                    <OptionSelect
                      id={`fc328-nma${i}-type`}
                      label="Type"
                      hideLabel
                      value={n.stockingTypeCode}
                      options={typeOptions(xref, n.stockingStatusCode)}
                      disabled={!enabled}
                      error={e('stockingTypeCode')}
                      onChange={(v) => setPolygon((p) => updateNma(p, i, { stockingTypeCode: v }))}
                    />
                  </td>
                  <td>
                    <Button
                      size="sm"
                      kind="ghost"
                      disabled={!enabled}
                      onClick={() => confirmDelete(() => setPolygon((p) => deleteNma(p, i)))}
                    >
                      Delete
                    </Button>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </section>

      <div className="results-form-actions">
        <Button
          size="sm"
          kind="tertiary"
          disabled={!enabled}
          onClick={() => setPolygon(applyToggle)}
        >
          {label}
        </Button>
      </div>

      {plan.map((row) => (
        <div key={row.row} className="fc328__row">
          {row.addSilviculture && (
            <div className="fc328__row-actions">
              <Button
                size="sm"
                kind="ghost"
                disabled={!enabled || row.addSilvicultureDisabled}
                onClick={() => setPolygon((p) => addSilviculture(p, row.row))}
              >
                Add Silviculture Layer
              </Button>
            </div>
          )}
          {row.items.map((item) =>
            item.kind === 'addLayer' ? (
              <div key="add" className="fc328__layer-head">
                <h3 className="results-section__subtitle">Layer {item.label}</h3>
                <Button
                  size="sm"
                  kind="ghost"
                  disabled={!enabled}
                  onClick={() => setPolygon((p) => addLayer(p, row.row))}
                >
                  Add Layer
                </Button>
              </div>
            ) : (
              <StratumEditor
                key={item.stratum}
                idPrefix={`fc328-l${row.row}-${item.stratum}`}
                path={`${path}.layers[${row.row}].strata[${item.stratum}]`}
                label={item.label}
                stratumIndex={item.stratum}
                value={polygon.layers[row.row].strata[item.stratum]}
                enabled={enabled}
                failure={failure}
                speciesCodes={speciesCodes.entries}
                damageCodes={damageCodes.entries}
                on={{
                  change: (patch) =>
                    setPolygon((p) => updateStratum(p, row.row, item.stratum, patch)),
                  remove: () =>
                    confirmDelete(() => setPolygon((p) => deleteStratum(p, row.row, item.stratum))),
                  addSpecies: () => setPolygon((p) => addSpecies(p, row.row, item.stratum)),
                  removeSpecies: (k) =>
                    confirmDelete(() =>
                      setPolygon((p) => deleteSpecies(p, row.row, item.stratum, k)),
                    ),
                  changeSpecies: (k, patch) =>
                    setPolygon((p) => updateSpecies(p, row.row, item.stratum, k, patch)),
                  addDamage: () => setPolygon((p) => addDamage(p, row.row, item.stratum)),
                  removeDamage: (k) =>
                    confirmDelete(() =>
                      setPolygon((p) => deleteDamage(p, row.row, item.stratum, k)),
                    ),
                  changeDamage: (k, patch) =>
                    setPolygon((p) => updateDamage(p, row.row, item.stratum, k, patch)),
                }}
              />
            ),
          )}
        </div>
      ))}

      <div className="results-form-actions">{saveButton}</div>

      {pending && (
        <ConfirmationModal
          open
          onClose={() => setPending(null)}
          heading={pending.heading}
          confirmLabel={pending.label}
          danger={pending.label === 'Delete'}
          onConfirm={() => {
            const p = pending;
            setPending(null);
            p.run();
          }}
        >
          {pending.text}
        </ConfirmationModal>
      )}
    </section>
  );
};

/**
 * Mounted by the forest cover tab at `edit` (`?forestCoverId=`) and `edit/new`. A new location
 * remounts the body with fresh state (legacy re-entered the action).
 */
const ForestCoverEditScreen: FC = () => {
  const { openingId } = useOpening();
  const location = useLocation();
  const [params] = useSearchParams();
  if (openingId == null) return null;
  const isNew = /\/edit\/new\/?$/.test(location.pathname);
  const forestCoverId = isNew ? null : params.get('forestCoverId');
  return (
    <ForestCoverEditBody
      key={location.key}
      openingId={openingId}
      isNew={isNew}
      forestCoverId={forestCoverId}
    />
  );
};

export default ForestCoverEditScreen;
